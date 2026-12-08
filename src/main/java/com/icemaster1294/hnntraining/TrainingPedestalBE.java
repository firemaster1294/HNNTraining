package com.icemaster1294.hnntraining;

import com.icemaster1294.hnntraining.compat.HnnBridge;
import com.icemaster1294.hnntraining.entity.SystemGlitchEntity;
import com.icemaster1294.hnntraining.compat.ModelProgress;
import com.icemaster1294.hnntraining.compat.ModelProgress.Status;
import com.icemaster1294.hnntraining.wave.TrainingSet.EnemyEntry;
import com.icemaster1294.hnntraining.wave.TrainingSet.WaveEntry;
import com.icemaster1294.hnntraining.wave.TrainingWaveManager;
import com.icemaster1294.hnntraining.wave.WaveSpawner;
import com.icemaster1294.hnntraining.wave.WaveSummary;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.util.Mth;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.network.PacketDistributor;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public class TrainingPedestalBE extends BlockEntity implements MenuProvider {
    private static final Logger LOG = LogUtils.getLogger();

    public static final int ARENA_RADIUS = 10;     // 21x21
    public static final int ARENA_HEIGHT = 5;      // 5 blocks tall, starting at the pedestal's own level
    /** Warnings about leaving the arena start this long before the fight would be aborted. */
    private static final int MAX_HIGHLIGHTS = 256;
    public static final net.minecraft.resources.ResourceKey<DamageType> DOOMED =
        net.minecraft.resources.ResourceKey.create(Registries.DAMAGE_TYPE, new ResourceLocation(HnnTraining.MODID, "doomed"));
    private static final int FLOURISH_TICKS = 50;

    public enum Phase { IDLE, FIGHTING, FLOURISH }

    private static final Set<UUID> ACTIVE_SESSIONS = ConcurrentHashMap.newKeySet();
    /** Server: pedestals with a fight running (their arenas are locked against placing and breaking). */
    private static final Set<TrainingPedestalBE> FIGHTS = ConcurrentHashMap.newKeySet();
    /** Server: pedestals whose arena is being watched (outline on, or someone has the screen open). */
    private static final Set<TrainingPedestalBE> WATCHERS = ConcurrentHashMap.newKeySet();
    /** Client: pedestals currently known to be fighting; the HUD reads this instead of searching the world. */
    public static final Set<TrainingPedestalBE> CLIENT_FIGHTS = ConcurrentHashMap.newKeySet();
    /** Aquatic arenas: water layers under the arena, and the share of those blocks that must be water. */
    private static final int AQUATIC_DEPTH = 3;
    private static final double AQUATIC_MIN_WATER = 0.9;
    private static final int SCAN_DELAY = 10; // ticks to wait after the last block change before re-scanning

    /** True if {@code pos} is inside the arena of a pedestal that has a fight running. */
    public static boolean inActiveArena(Level level, BlockPos pos) {
        for (TrainingPedestalBE be : FIGHTS) {
            if (be.level == level && be.isInArenaRegion(pos)) return true;
        }
        return false;
    }

    /** A block was placed or broken at {@code pos}: pedestals that are being watched re-scan their arena shortly. */
    public static void onArenaEdited(Level level, BlockPos pos) {
        for (TrainingPedestalBE be : WATCHERS) {
            if (be.level == level && be.isInArenaRegion(pos)) be.requestScan(SCAN_DELAY);
        }
    }

    private boolean isInArenaRegion(BlockPos p) {
        int dy = p.getY() - worldPosition.getY();
        return Math.abs(p.getX() - worldPosition.getX()) <= ARENA_RADIUS && Math.abs(p.getZ() - worldPosition.getZ()) <= ARENA_RADIUS
            && dy >= (isAquaticArena() ? -2 : -1) && dy < ARENA_HEIGHT;
    }

    /** True if the model being trained is a water mob: the arena then needs 2 blocks of water under it and reaches into them. */
    public boolean isAquatic() {
        int i = selected >= 0 ? selected : (!isLearner() && options.size() == 1 ? 0 : -1);
        return i >= 0 && i < options.size() && TrainingWaveManager.isAquatic(options.get(i));
    }

    /** The arena type to use right now: fixed while a fight runs, otherwise following the selected model. */
    public boolean isAquaticArena() {
        return phase != Phase.IDLE ? aquaticFight : isAquatic();
    }

    /** Admin/other code: the pedestal whose running fight carries this session id. */
    public static void adoptChild(UUID session, UUID parent, Mob child) {
        for (TrainingPedestalBE be : FIGHTS) {
            if (session.equals(be.sessionId)) {
                Integer wave = be.aliveByWave.get(parent);
                be.aliveByWave.put(child.getUUID(), wave != null ? wave : Math.max(0, be.curWave - 1)); // "mobs left" grows by one
                return;
            }
        }
    }

    public static boolean isSessionActive(UUID id) {
        return ACTIVE_SESSIONS.contains(id);
    }

    /** A spawn that has been scheduled but has not happened yet. */
    private static final class Pending {
        long time;
        final EnemyEntry enemy;
        final int wave;
        int retries;

        Pending(long time, EnemyEntry enemy, int wave) {
            this.time = time;
            this.enemy = enemy;
            this.wave = wave;
        }
    }

    // ---- persistent state. Holds exactly one item: a data model OR a whole Deep Learner.
    public final ItemStackHandler inventory = new ItemStackHandler(1) {
        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return HnnBridge.isModelItem(stack) || HnnBridge.isLearnerItem(stack);
        }

        @Override
        public int getSlotLimit(int slot) {
            return 1;
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (stack.isEmpty() || !getStackInSlot(0).isEmpty()) return stack; // only one item at a time
            return super.insertItem(slot, stack, simulate);
        }

        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
            if (level != null && !level.isClientSide) {
                if (phase == Phase.IDLE) selected = -1; // during a fight the chosen model stays chosen
                refresh();
                requestScan(0);
            }
        }
    };
    /** Index into {@link #options}. */
    private int selected = -1;

    // ---- synced (server computes, client displays)
    /** Model mode: the model's mobs (main + variants). Learner mode: the main mob of each model in the learner. */
    private List<ResourceLocation> options = new ArrayList<>();
    /** Parallel to options: {@link Status} ordinal of that option (learner mode can mix ready and not-ready models). */
    private int[] optionStatus = new int[0];
    private int[] optionKills = new int[0];
    private Status status = Status.NO_MODEL;
    private int kills = -1;
    private boolean arenaValid;
    private Component arenaProblem = Component.empty();
    private long[] blockers = new long[0]; // packed positions that stop the arena from being valid (red outlines)
    private Phase phase = Phase.IDLE;
    private CompoundTag summary = new CompoundTag();
    private int curWave, totalWaves, remaining, awayTicks, awayTotal;
    private boolean abortAllowed = true;
    /** 1 for a challenge fight (its first wave is "wave 0"), else 0. */
    private int waveOffset;

    // ---- derived from the inventory on both sides (not synced): the models inside a learner, parallel to options
    private List<HnnBridge.Held> learnerModels = List.of();

    // ---- server-only fight state
    private boolean needsRefresh = true;
    private UUID sessionId;
    private UUID ownerId;
    private int fightSlot = -1;                 // slot inside the learner, or -1 when a bare model is in the pedestal
    private List<WaveEntry> waves = List.of();
    private long fightStart;
    private long[] waveStart = new long[0];
    private long[] waveClearedAt = new long[0];
    private final List<Pending> pending = new ArrayList<>();
    private final Map<UUID, Integer> aliveByWave = new HashMap<>();
    private int flourishTicks;
    private boolean challenge;
    private int fightTierIndex;
    /** This fight's departure time limits in seconds (-1 = off), taken from the config for the model's tier when it starts. */
    private int consecutiveSeconds = -1, totalSeconds = -1;
    /** Whether the players inside at the start have been recorded as the fight's participants. */
    private boolean rosterTaken;
    private boolean aquaticFight;
    private int departureLimit = -1;  // blocks (-1 = time limits), see TrainingConfig.departureLimit
    private final Set<UUID> participants = new java.util.HashSet<>();
    private final java.util.Map<UUID, Integer> beyondTicks = new java.util.HashMap<>();
    /** allPlayersInArenaFightingRequired: per participant {ticks away in a row, ticks away in total}. */
    private final java.util.Map<UUID, int[]> playerAway = new java.util.HashMap<>();
    private Set<UUID> insideNow = new java.util.HashSet<>();
    private Set<UUID> insideScratch = new java.util.HashSet<>();
    private boolean showArena;      // synced + saved: the arena outline toggle (eye button)
    private int viewers;            // server: players with the screen open
    private long scanAt = -1;       // server: game time of a pending arena scan, or -1
    private final List<UUID> resyncPlayers = new ArrayList<>();
    private long resyncAt;
    private ItemStack displayed = ItemStack.EMPTY; // what learnerModels was last built from
    private int lastSyncedRemaining = -1, lastSyncedWave = -1;

    public TrainingPedestalBE(BlockPos pos, BlockState state) {
        super(HnnTraining.PEDESTAL_BE.get(), pos, state);
    }

    // ------------------------------------------------------------------ getters (used by the client too)

    public boolean isBusy() { return phase != Phase.IDLE; }
    public Phase getPhase() { return phase; }
    public List<ResourceLocation> getOptions() { return options; }
    public Status getOptionStatus(int i) { return i >= 0 && i < optionStatus.length ? Status.values()[optionStatus[i]] : Status.NO_MODEL; }
    public int getOptionKills(int i) { return i >= 0 && i < optionKills.length ? optionKills[i] : -1; }
    public int getSelected() { return selected; }
    public boolean isArenaValid() { return arenaValid; }
    public boolean isShowArena() { return showArena; }
    public Component getArenaProblem() { return arenaProblem; }
    public long[] getBlockers() { return blockers; }
    public Status getStatus() { return status; }
    public int getKills() { return kills; }
    public CompoundTag getSummary() { return summary; }
    public int getCurWave() { return curWave; }
    public int getTotalWaves() { return totalWaves; }
    public int getRemaining() { return remaining; }
    /** Wave number to show: a challenge fight starts at wave 0. */
    public int getDisplayWave() { return Math.max(0, curWave - waveOffset); }
    public int getDisplayTotal() { return Math.max(0, totalWaves - waveOffset); }
    public boolean isAbortAllowed() { return abortAllowed; }

    /** Whatever is in the pedestal's slot: a data model or a Deep Learner. */
    public ItemStack getContainerStack() { return inventory.getStackInSlot(0); }
    public boolean isLearner() { return HnnBridge.isLearnerItem(getContainerStack()); }
    public List<HnnBridge.Held> getLearnerModels() { return learnerModels; }

    /** The data model a fight would use / is using: the bare model, or the selected model inside a learner. */
    public ItemStack getSelectedModel() {
        ItemStack c = getContainerStack();
        if (HnnBridge.isModelItem(c)) return c;
        if (isLearner() && selected >= 0 && selected < learnerModels.size()) return learnerModels.get(selected).model();
        return ItemStack.EMPTY;
    }

    @Override
    public AABB getRenderBoundingBox() {
        if (showArena || phase == Phase.FIGHTING) { // the outline covers the whole arena, so the renderer must run even when the pedestal itself is off-screen
            return new AABB(worldPosition).inflate(ARENA_RADIUS + 1, 0, ARENA_RADIUS + 1).expandTowards(0, ARENA_HEIGHT, 0).expandTowards(0, isAquaticArena() ? -2 : 0, 0);
        }
        return new AABB(worldPosition).inflate(1.5, 0, 1.5).expandTowards(0, 2, 0);
    }

    // ------------------------------------------------------------------ menu

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.hnntraining.training_pedestal");
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new TrainingPedestalMenu(id, inv, this);
    }

    // ------------------------------------------------------------------ player actions (server)

    public void select(int index) {
        if (phase != Phase.IDLE || index < 0 || index >= options.size()) return;
        if (!selectable(getOptionStatus(index))) return;
        selected = index;
        rebuildSummary();
        requestScan(0); // aquatic and land models need different arenas
        sync();
    }

    /** Starts a normal fight (model is ready) or, with {@code challengeFight}, the challenge for a model with too few kills. */
    public void startFight(ServerPlayer player, boolean challengeFight) {
        if (!(level instanceof ServerLevel sl) || phase != Phase.IDLE) return;
        if (isInFight(player.getUUID())) { // one fight at a time per player
            player.displayClientMessage(Component.translatable("message.hnntraining.already_in_fight"), true);
            return;
        }
        if (selected < 0 || selected >= options.size()) return;
        Status wanted = challengeFight ? Status.CHALLENGE : Status.READY;
        if (getOptionStatus(selected) != wanted) return;
        ItemStack model = getSelectedModel();
        if (effectiveStatus(model) != wanted) return;

        revalidate();
        if (!arenaValid) {
            player.displayClientMessage(Component.translatable("message.hnntraining.invalid_arena"), true);
            return;
        }

        ResourceLocation mob = options.get(selected);
        String tier = HnnBridge.tierName(model);
        int tierIndex = HnnBridge.tierIndex(model);
        List<WaveEntry> chosen = buildWaves(mob, model, challengeFight);
        if (chosen.isEmpty()) return;
        double glitchChance = TrainingConfig.SYSTEM_GLITCH_CHANCE.get();
        if (glitchChance > 0 && sl.random.nextDouble() < glitchChance) chosen = withGlitch(chosen);
        fightTierIndex = tierIndex;
        aquaticFight = isAquatic();
        departureLimit = TrainingConfig.departureLimit(tierIndex);
        participants.clear();
        beyondTicks.clear();
        rosterTaken = false;
        consecutiveSeconds = TrainingConfig.consecutiveLimit(tierIndex);
        totalSeconds = TrainingConfig.totalLimit(tierIndex);

        fightSlot = isLearner() ? learnerModels.get(selected).slot() : -1;
        abortAllowed = TrainingWaveManager.INSTANCE.allowAbort(mob, tier, tierIndex);
        challenge = challengeFight;
        waveOffset = challengeFight ? 1 : 0;
        waves = chosen;
        sessionId = UUID.randomUUID();
        ownerId = player.getUUID();
        ACTIVE_SESSIONS.add(sessionId);
        fightStart = sl.getGameTime();
        waveStart = new long[waves.size()];
        waveClearedAt = new long[waves.size()];
        Arrays.fill(waveStart, -1);
        Arrays.fill(waveClearedAt, -1);
        pending.clear();
        aliveByWave.clear();
        awayTicks = 0;
        awayTotal = 0;
        playerAway.clear();
        curWave = 0;
        totalWaves = waves.size();
        remaining = 0;
        lastSyncedRemaining = lastSyncedWave = -1;
        phase = Phase.FIGHTING;
        FIGHTS.add(this);

        sl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0f, 0.8f);
        notifyNearby(sl, Component.translatable(challengeFight ? "message.hnntraining.started_challenge" : "message.hnntraining.started"));
        sync();
    }

    /** The Abort button. Not possible when the wave JSON says "allowAbort": false. */
    public void abortByPlayer(ServerPlayer player) {
        if (!(level instanceof ServerLevel sl) || phase != Phase.FIGHTING) return;
        if (!abortAllowed) {
            player.displayClientMessage(Component.translatable("message.hnntraining.abort_not_allowed"), true);
            return;
        }
        endFightEarly(sl, "message.hnntraining.aborted");
    }

    /** The pedestal whose running fight has a player standing at {@code pos} inside its arena (aquatic arenas reach 2 blocks deeper), or null. */
    /** Whether the player takes part in a running fight (any pedestal). */
    public static boolean isInFight(UUID player) {
        for (TrainingPedestalBE be : FIGHTS) {
            if (be.participants.contains(player) || player.equals(be.ownerId)) return true;
        }
        return false;
    }

    /** Whether the entity is outside the arena of the fight with this session (false if there is no such fight). */
    public static boolean isOutsideArena(UUID session, Entity entity) {
        for (TrainingPedestalBE be : FIGHTS) {
            if (session.equals(be.sessionId)) {
                return be.level != entity.level() || be.distanceOutside(entity.getX(), entity.getY(), entity.getZ()) > 0.0;
            }
        }
        return false;
    }

    /** failOnAnyDeath: a mob of this fight killed a player, so the fight ends without a reward. */
    public static void failFight(UUID session) {
        for (TrainingPedestalBE be : FIGHTS) {
            if (session.equals(be.sessionId) && be.level instanceof ServerLevel sl) {
                be.endFightEarly(sl, "message.hnntraining.fail_death");
                return;
            }
        }
    }

    public static TrainingPedestalBE findActive(Level level, Vec3 pos) {
        for (TrainingPedestalBE be : FIGHTS) {
            if (be.level == level && be.distanceOutside(pos.x, pos.y, pos.z) <= 0.0) return be;
        }
        return null;
    }

    /**
     * After a refused creative break the client has already thrown away its copy of this block entity; the server's
     * correction arrives before the client re-creates it, so the full data is sent once more a few ticks later.
     */
    public void resyncLater(ServerPlayer player) {
        if (level == null) return;
        if (!resyncPlayers.contains(player.getUUID())) resyncPlayers.add(player.getUUID());
        resyncAt = level.getGameTime() + 3;
    }

    // ---- admin commands (see TrainingCommands)

    /** Ends the fight with no reward: mobs vanish, the model is untouched. */
    public boolean adminAbort() {
        if (!(level instanceof ServerLevel sl) || phase != Phase.FIGHTING) return false;
        discardMobs(sl);
        endSession();
        notifyNearby(sl, Component.translatable("message.hnntraining.aborted"));
        refresh();
        return true;
    }

    /** Ends the fight as a win: mobs vanish and the model advances a tier. */
    public boolean adminComplete() {
        if (!(level instanceof ServerLevel sl) || phase != Phase.FIGHTING) return false;
        discardMobs(sl);
        complete(sl);
        return true;
    }

    /** Kills every mob of the current wave (including ones still waiting to spawn), so the next wave comes. Returns -1 if no fight. */
    public int adminKillWave() {
        if (!(level instanceof ServerLevel sl) || phase != Phase.FIGHTING) return -1;
        int killed = 0;
        for (UUID id : new ArrayList<>(aliveByWave.keySet())) {
            if (sl.getEntity(id) instanceof Mob mob && mob.isAlive()) {
                mob.kill();
                killed++;
            }
        }
        aliveByWave.clear();
        pending.clear();
        return killed;
    }

    /** Summons a System Glitch into the running fight. */
    public boolean adminSpawnGlitch() {
        if (!(level instanceof ServerLevel sl) || phase != Phase.FIGHTING || sessionId == null) return false;
        EnemyEntry glitch = new EnemyEntry(HnnTraining.SYSTEM_GLITCH.getId(), null, 1.0, List.of(), List.of(), 1, 1.0, 0, List.of());
        WaveSpawner.Result result = WaveSpawner.spawn(sl, glitch, worldPosition, sessionId, true, fightTierIndex, aquaticFight);
        if (result.status() != WaveSpawner.Status.SPAWNED) return false;
        aliveByWave.put(result.mob().getUUID(), Math.max(0, curWave - 1));
        notifyNearby(sl, Component.translatable("message.hnntraining.glitch_appeared"));
        return true;
    }

    /** The eye button: show or hide the arena outline. */
    public void toggleArena() {
        showArena = !showArena;
        updateWatch();
        if (showArena) requestScan(0);
        sync();
    }

    public void viewerOpened() {
        viewers++;
        updateWatch();
    }

    public void viewerClosed() {
        viewers = Math.max(0, viewers - 1);
        updateWatch();
    }

    /** Only watched pedestals react to block changes; everything else never scans on its own. */
    private void updateWatch() {
        if (showArena || viewers > 0) WATCHERS.add(this);
        else WATCHERS.remove(this);
    }

    private void requestScan(int delay) {
        if (level == null || level.isClientSide) return;
        long t = level.getGameTime() + delay;
        if (scanAt < 0 || t < scanAt) scanAt = t;
    }

    /** Re-checks the arena right away (used when a player opens the pedestal). */
    public void revalidate() {
        if (level instanceof ServerLevel sl && phase == Phase.IDLE) {
            List<BlockPos> found = new ArrayList<>();
            Component problem = scanArena(sl, found, MAX_HIGHLIGHTS);
            boolean valid = problem == null;
            Component text = valid ? Component.empty() : problem;
            long[] packed = found.stream().mapToLong(BlockPos::asLong).toArray();
            if (valid != arenaValid || !text.getString().equals(arenaProblem.getString()) || !Arrays.equals(packed, blockers)) {
                arenaValid = valid;
                arenaProblem = text;
                blockers = packed;
                sync();
            }
        }
    }

    // ------------------------------------------------------------------ ticking

    public static void tick(Level level, BlockPos pos, BlockState state, TrainingPedestalBE be) {
        if (level instanceof ServerLevel sl) be.serverTick(sl);
    }

    private void serverTick(ServerLevel level) {
        long now = level.getGameTime();
        if (!resyncPlayers.isEmpty() && now >= resyncAt) {
            Packet<ClientGamePacketListener> packet = getUpdatePacket();
            for (UUID id : resyncPlayers) {
                if (level.getPlayerByUUID(id) instanceof ServerPlayer sp) sp.connection.send(packet);
            }
            resyncPlayers.clear();
        }
        if (needsRefresh) {
            needsRefresh = false;
            refresh();
        }
        switch (phase) {
            case IDLE -> {
                if (scanAt >= 0 && now >= scanAt) { // the arena is only scanned on request (screen opened, item changed, block edited)
                    scanAt = -1;
                    revalidate();
                }
            }
            case FIGHTING -> tickFight(level, now);
            case FLOURISH -> tickFlourish(level);
        }
    }

    private void tickFight(ServerLevel level, long now) {
        // ---- presence: nobody in the arena for too long (in a row, or in total) aborts the fight; warn first
        boolean inside = trackPresence(level);
        if (departureLimit >= 0) enforceDeparture(level); // the distance rules work alongside the time limits
        if (absenceAbortsFight(level, inside)) return;

        scheduleWaves(level, now);

        Iterator<Pending> it = pending.iterator();
        while (it.hasNext()) {
            Pending p = it.next();
            if (p.time > now) continue;
            WaveSpawner.Result result = WaveSpawner.spawn(level, p.enemy, worldPosition, sessionId, p.retries >= 20, fightTierIndex, aquaticFight);
            if (result.status() == WaveSpawner.Status.RETRY) {
                p.retries++;
                p.time = now + 10;
                continue;
            }
            if (result.status() == WaveSpawner.Status.SPAWNED) {
                aliveByWave.put(result.mob().getUUID(), p.wave);
                if (result.rider() != null) aliveByWave.put(result.rider().getUUID(), p.wave); // a jockey is two mobs to defeat
                if (result.mob() instanceof SystemGlitchEntity) notifyNearby(level, Component.translatable("message.hnntraining.glitch_appeared"));
            }
            it.remove();
        }

        // ---- once every 5 ticks, one pass over the living mobs: drop dead ones, keep the rest inside the arena and hunting
        // players. (Mobs are NOT staggered across ticks: with the small default waves a pass is a handful of comparisons.)
        if (now % 5 == 0 && !aliveByWave.isEmpty()) {
            boolean retarget = now % 10 == 0;
            boolean checkWall = now % 20 == 0; // isInWall() is the only costly check, so it runs less often
            Iterator<UUID> ids = aliveByWave.keySet().iterator();
            while (ids.hasNext()) {
                Entity e = level.getEntity(ids.next());
                if (!(e instanceof Mob mob) || !mob.isAlive()) {
                    ids.remove();
                    continue;
                }
                if (aquaticFight) mob.setAirSupply(mob.getMaxAirSupply()); // water mobs that leap out of the water do not suffocate
                WaveSpawner.keepInArena(level, mob, worldPosition, checkWall);
                if (retarget) WaveSpawner.retarget(mob, level.players());
            }
        }

        boolean allStarted = waveStart.length > 0 && waveStart[waveStart.length - 1] >= 0;
        if (allStarted && pending.isEmpty() && aliveByWave.isEmpty()) {
            complete(level);
            return;
        }

        // ---- counters for the screen and the HUD overlay
        int started = 0;
        for (long s : waveStart) if (s >= 0) started++;
        int left = aliveByWave.size() + pending.size();
        if (started != lastSyncedWave || left != lastSyncedRemaining) {
            curWave = started;
            remaining = left;
            lastSyncedWave = started;
            lastSyncedRemaining = left;
            // only the counters changed: a tiny packet instead of re-sending the whole block entity
            HnnTraining.CHANNEL.send(PacketDistributor.TRACKING_CHUNK.with(() -> level.getChunkAt(worldPosition)),
                new FightProgressPacket(worldPosition, curWave, totalWaves, remaining));
        }
    }

    private void scheduleWaves(ServerLevel level, long now) {
        for (int i = 0; i < waves.size(); i++) {
            if (waveStart[i] >= 0) continue;
            WaveEntry w = waves.get(i);
            long startAt;
            if (i == 0) {
                startAt = fightStart + w.delay();
            } else {
                if (waveStart[i - 1] < 0) break;
                if (w.after()) {
                    if (!isWaveCleared(i - 1)) break;
                    if (waveClearedAt[i - 1] < 0) waveClearedAt[i - 1] = now;
                    startAt = waveClearedAt[i - 1] + w.delay();
                } else {
                    startAt = waveStart[i - 1] + w.delay();
                }
            }
            if (now < startAt) break;

            waveStart[i] = now;
            for (EnemyEntry e : w.enemies()) {
                if (!WaveSpawner.isSpawnable(e)) {
                    LOG.warn("[hnntraining] Unknown enemy {} in wave {}; skipped", e.enemy(), i + 1);
                    continue;
                }
                for (int k = 0; k < e.amount(); k++) {
                    // very large groups (the challenge wave) are spread out a little instead of spawning in one tick
                    long stagger = e.amount() > 12 ? (long) k * 2 : 0;
                    if (level.random.nextDouble() < e.chance()) pending.add(new Pending(now + e.delay() + stagger, e, i));
                }
            }
        }
    }

    private boolean isWaveCleared(int wave) {
        if (waveStart[wave] < 0) return false;
        for (Pending p : pending) if (p.wave == wave) return false;
        return !aliveByWave.containsValue(wave);
    }

    /**
     * The time limits. By default (group) the arena being empty counts; with allPlayersInArenaFightingRequired every participant
     * has their own timers and one absence is enough. Returns true if the fight was aborted.
     */
    private boolean absenceAbortsFight(ServerLevel level, boolean anyoneInside) {
        int consecutiveLimit = TrainingConfig.ticksOrNever(consecutiveSeconds); // -1 = off
        int totalLimit = TrainingConfig.ticksOrNever(totalSeconds);
        if (TrainingConfig.ALL_PLAYERS_REQUIRED.get() && !participants.isEmpty()) {
            for (UUID id : participants) {
                int[] away = playerAway.computeIfAbsent(id, k -> new int[2]);
                if (insideNow.contains(id)) {
                    away[0] = 0;
                    continue;
                }
                away[0]++;
                away[1]++;
                if (away[0] > consecutiveLimit || away[1] > totalLimit) {
                    endFightEarly(level, "message.hnntraining.abandoned_timeout");
                    return true;
                }
                Component warning = abortWarning(away[0], Math.min(consecutiveLimit - away[0], totalLimit - away[1]));
                if (warning != null && level.getPlayerByUUID(id) instanceof ServerPlayer p) p.displayClientMessage(warning, true);
            }
            return false;
        }
        if (anyoneInside) {
            awayTicks = 0;
            return false;
        }
        awayTicks++;
        awayTotal++;
        if (awayTicks > consecutiveLimit || awayTotal > totalLimit) {
            endFightEarly(level, "message.hnntraining.abandoned_timeout");
            return true;
        }
        Component warning = abortWarning(awayTicks, Math.min(consecutiveLimit - awayTicks, totalLimit - awayTotal));
        if (warning != null) {
            for (ServerPlayer p : level.players()) {
                if (p.getUUID().equals(ownerId) || p.distanceToSqr(Vec3.atCenterOf(worldPosition)) < 96 * 96) p.displayClientMessage(warning, true);
            }
        }
        return false;
    }

    /**
     * The countdown shown once a second (from the moment of leaving) while the time left before an abort is within
     * departureTimeWarning seconds; null when it is not to be shown now.
     */
    private static Component abortWarning(int awayTicks, int ticksLeft) {
        int warnTicks = TrainingConfig.DEPARTURE_TIME_WARNING.get() * 20;
        if (warnTicks <= 0 || ticksLeft > warnTicks || (awayTicks - 1) % 20 != 0) return null;
        return Component.translatable("message.hnntraining.warn_abort", Math.max(1, (ticksLeft + 19) / 20));
    }

    /**
     * True while somebody is inside the arena. Also tells a player straight away (action bar) when they step out of it.
     */
    private boolean trackPresence(ServerLevel level) {
        boolean any = false;
        Set<UUID> now = insideScratch;
        now.clear();
        for (ServerPlayer p : level.players()) {
            if (!p.isAlive() || p.isSpectator() || distanceOutside(p.getX(), p.getY(), p.getZ()) > 0.0) continue;
            if (p.isCreative()) { // creative players come and go freely: they keep the arena "occupied" but are never participants
                any = true;
                continue;
            }
            // the players inside on the first tick are the participants; later arrivals only count with arenaDepartureAppliesToJoiners
            if (!rosterTaken || TrainingConfig.DEPARTURE_APPLIES_TO_JOINERS.get()) participants.add(p.getUUID());
            if (!participants.contains(p.getUUID())) continue;
            any = true;
            now.add(p.getUUID());
        }
        if (!participants.isEmpty()) rosterTaken = true;
        for (UUID id : insideNow) {
            if (!now.contains(id) && level.getPlayerByUUID(id) instanceof ServerPlayer left && left.isAlive()) {
                Component msg = departureWarning(id, any);
                if (msg != null) left.displayClientMessage(msg, true);
            }
        }
        insideScratch = insideNow; // swap, so no set is allocated per tick
        insideNow = now;
        return any;
    }

    /**
     * What a player is warned of the moment they step out of the arena: that the fight aborts after so many seconds (only if
     * their absence can abort it: always with allPlayersInArenaFightingRequired, otherwise only if nobody else is inside) and
     * the distance they must keep (damage beyond the safety range, a hard limit at the limit). Null if there is nothing to say.
     */
    private Component departureWarning(UUID id, boolean othersInside) {
        int seconds = othersInside && !TrainingConfig.ALL_PLAYERS_REQUIRED.get() ? -1 : secondsUntilAbort(id);
        if (seconds >= 0) return Component.translatable("message.hnntraining.warn_abort", seconds); // the more urgent of the two
        if (departureLimit <= 0) return null; // (with a limit of 0 nobody can step out: they are moved back at once and told so)
        int safe = safeRange();
        return safe < departureLimit ? Component.translatable("message.hnntraining.warn_distance_damage", safe)
            : Component.translatable("message.hnntraining.warn_distance_limit", departureLimit);
    }

    /** Seconds before this player's absence aborts the fight, from the moment they leave; -1 if no time limit is set. */
    private int secondsUntilAbort(UUID id) {
        int used = TrainingConfig.ALL_PLAYERS_REQUIRED.get() ? playerAway.getOrDefault(id, new int[2])[1] : awayTotal;
        int total = totalSeconds < 0 ? -1 : Math.max(0, (totalSeconds * 20 - used + 19) / 20);
        if (consecutiveSeconds < 0) return total;
        return total < 0 ? consecutiveSeconds : Math.min(consecutiveSeconds, total);
    }

    /** Blocks beyond the arena edge where damage starts: arenaDepartureSafetyRange (-1 = never), but never more than the limit. */
    private int safeRange() {
        int range = TrainingConfig.DEPARTURE_SAFETY_RANGE.get();
        return range < 0 ? departureLimit : Math.min(range, departureLimit); // -1: no damage zone at all
    }

    /** Lowest feet height that still counts as inside: aquatic arenas reach 2 blocks into the water. */
    private double floorY() {
        return worldPosition.getY() - (aquaticFight ? 3 : 1);
    }

    /** How many blocks the point is away from the arena (0 = inside). */
    private double distanceOutside(double x, double y, double z) {
        double dx = Math.abs(x - (worldPosition.getX() + 0.5)) - (ARENA_RADIUS + 0.5);
        double dz = Math.abs(z - (worldPosition.getZ() + 0.5)) - (ARENA_RADIUS + 0.5);
        double below = floorY() - y;
        double above = y - (worldPosition.getY() + ARENA_HEIGHT + 1);
        return Math.max(0.0, Math.max(Math.max(dx, dz), Math.max(below, above)));
    }

    /**
     * arenaDepartureLimit rules for everybody who has been inside this fight. Within arenaDepartureSafetyRange: free. Between
     * it and the limit: damage every second (rate x seconds spent there), and doom once a hit would be lethal. Beyond the
     * limit (0 = beyond the arena edge, also when falling or knocked there): moved back into the arena.
     */
    private void enforceDeparture(ServerLevel level) {
        int safe = safeRange();
        for (UUID id : participants) {
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(id);
            if (p == null || !p.isAlive()) { // offline or dead: nothing to enforce (a respawn elsewhere must not be punished)
                beyondTicks.remove(id);
                continue;
            }
            if (p.level() != level || p.isSpectator() || p.isCreative()) continue;
            double out = distanceOutside(p.getX(), p.getY(), p.getZ());
            if (out <= safe) {
                beyondTicks.remove(id);
            } else if (out > departureLimit) {
                rescue(level, p);
            } else {
                int ticks = beyondTicks.merge(id, 1, Integer::sum);
                if (ticks == 1 || ticks % 20 == 0) punish(level, p, ticks / 20);
            }
        }
    }

    /**
     * A player is where they must not be (walked, fell, or was knocked beyond the distance limit): puts them on the nearest safe
     * spot inside the arena, standing on its floor (the water surface in aquatic arenas), and tells them why.
     */
    private void rescue(ServerLevel level, ServerPlayer p) {
        double cx = worldPosition.getX() + 0.5, cz = worldPosition.getZ() + 0.5;
        double r = ARENA_RADIUS - 0.5;
        double x = Mth.clamp(p.getX(), cx - r, cx + r);
        double z = Mth.clamp(p.getZ(), cz - r, cz + r);
        Vec3 spot = null;
        for (int up = 0; up < ARENA_HEIGHT - 1 && spot == null; up++) { // the first height at that spot with room to stand
            Vec3 candidate = new Vec3(x, worldPosition.getY() + up, z);
            if (level.noCollision(p, p.getBoundingBox().move(candidate.subtract(p.position())))) spot = candidate;
        }
        if (spot == null) spot = new Vec3(cx, worldPosition.getY() + 1.0, cz); // on top of the pedestal
        p.stopRiding();
        p.connection.teleport(spot.x, spot.y, spot.z, p.getYRot(), p.getXRot());
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0.0f;
        p.hurtMarked = true;
        p.displayClientMessage(departureLimit == 0 ? Component.translatable("message.hnntraining.cannot_leave")
            : Component.translatable("message.hnntraining.beyond_limit", departureLimit), true);
    }

    /** Beyond the safety range: a warning every second and, from the 2nd second on, damage that grows each second. */
    private void punish(ServerLevel level, ServerPlayer p, int secondsBeyond) {
        p.displayClientMessage(Component.translatable("message.hnntraining.beyond_limit", departureLimit), true);
        double hearts = TrainingConfig.DEPARTURE_DAMAGE_PER_SECOND.get() * secondsBeyond;
        if (secondsBeyond <= 0 || hearts <= 0.0) return;
        float damage = (float) (hearts * 2.0);
        Holder<DamageType> type = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(DOOMED);
        Mob culprit = null;
        for (UUID id : aliveByWave.keySet()) {
            if (level.getEntity(id) instanceof Mob m && m.isAlive()) {
                culprit = m;
                break;
            }
        }
        DamageSource source = culprit != null ? new DamageSource(type, culprit) : new DamageSource(type); // "Doomed by <mob>"
        boolean lethal = damage >= p.getHealth() + p.getAbsorptionAmount();
        p.hurt(source, lethal ? Float.MAX_VALUE : damage);
    }

    // ------------------------------------------------------------------ outcomes

    /**
     * Players left the arena for too long, or pressed Abort. Mobs vanish (no drops); optionally the model loses its
     * kill progress.
     */
    private void endFightEarly(ServerLevel level, String messageKey) {
        discardMobs(level);
        endSession();
        notifyNearby(level, Component.translatable(messageKey));
        if (TrainingConfig.RESET_KILLS_ON_ABANDON.get()) {
            ItemStack container = getContainerStack().copy();
            if (modifyFightModel(container, ModelProgress::resetProgress)) {
                inventory.setStackInSlot(0, container); // triggers refresh()
                notifyNearby(level, Component.translatable("message.hnntraining.progress_reset"));
                return;
            }
        }
        refresh();
    }

    /** Applies an action to the model that is being trained, whether it sits bare in the pedestal or inside a learner. */
    private boolean modifyFightModel(ItemStack container, Consumer<ItemStack> action) {
        if (fightSlot < 0) {
            if (!HnnBridge.isModelItem(container)) return false;
            action.accept(container);
            return true;
        }
        return HnnBridge.modifyModelInLearner(container, fightSlot, action);
    }

    private void discardMobs(ServerLevel level) {
        for (UUID id : new ArrayList<>(aliveByWave.keySet())) {
            Entity e = level.getEntity(id);
            if (e != null) {
                level.sendParticles(ParticleTypes.POOF, e.getX(), e.getY() + e.getBbHeight() / 2.0, e.getZ(), 6, 0.2, 0.2, 0.2, 0.02);
                e.discard();
            }
        }
        aliveByWave.clear();
        pending.clear();
    }

    private void endSession() {
        if (sessionId != null) ACTIVE_SESSIONS.remove(sessionId);
        FIGHTS.remove(this);
        if (showArena || viewers > 0) requestScan(0); // the arena may have been changed by mobs or players meanwhile
        sessionId = null;
        phase = Phase.IDLE;
        curWave = totalWaves = remaining = awayTicks = awayTotal = 0;
        flourishTicks = 0;
        abortAllowed = true;
        challenge = false;
        waveOffset = 0;
        playerAway.clear();
        insideNow.clear();
        participants.clear();
        beyondTicks.clear();
        aquaticFight = false;
        departureLimit = -1;
        rosterTaken = false;
    }

    private void complete(ServerLevel level) {
        phase = Phase.FLOURISH;
        flourishTicks = 0;
        pending.clear();
        aliveByWave.clear();

        ItemStack container = getContainerStack().copy();
        try {
            if (!modifyFightModel(container, HnnBridge::upgrade)) throw new IllegalStateException("the model is no longer in the pedestal");
            inventory.setStackInSlot(0, container);
            notifyNearby(level, Component.translatable("message.hnntraining.victory"));
        } catch (RuntimeException ex) {
            LOG.error("[hnntraining] Could not upgrade model after a won fight: {}", ex.getMessage());
            notifyNearby(level, Component.translatable("message.hnntraining.upgrade_failed"));
        }
        //level.playSound(null, worldPosition, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.BLOCKS, 1.0f, 1.0f);
        sync();
    }

    private void tickFlourish(ServerLevel level) {
        flourishTicks++;
        double cx = worldPosition.getX() + 0.5, cz = worldPosition.getZ() + 0.5;
        double angle = flourishTicks * 0.45;
        double height = 1.0 + flourishTicks * 0.06;
        for (int k = 0; k < 2; k++) {
            double a = angle + k * Math.PI;
            level.sendParticles(ParticleTypes.END_ROD, cx + Math.cos(a) * 1.1, worldPosition.getY() + height, cz + Math.sin(a) * 1.1, 1, 0, 0, 0, 0.0);
        }
        if (flourishTicks == FLOURISH_TICKS) {
            level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, cx, worldPosition.getY() + 1.5, cz, 60, 0.4, 0.6, 0.4, 0.4);
            level.playSound(null, worldPosition, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 1.0f, 1.0f);
            endSession();
            selected = -1;
            refresh();
        }
    }

    private void notifyNearby(ServerLevel level, Component message) {
        for (ServerPlayer p : level.players()) {
            if (p.getUUID().equals(ownerId) || p.distanceToSqr(Vec3.atCenterOf(worldPosition)) < 32 * 32) {
                p.displayClientMessage(message, true); // action bar, never the chat
            }
        }
    }

    /** Called when the block is removed or its chunk unloads. */
    public void abortFight() {
        if (phase != Phase.IDLE && level instanceof ServerLevel sl) {
            discardMobs(sl);
            endSession();
        }
    }

    public void dropContents() {
        if (level == null) return;
        Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, inventory.getStackInSlot(0));
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) updateWatch();
    }

    @Override
    public void setRemoved() {
        WATCHERS.remove(this);
        FIGHTS.remove(this);
        CLIENT_FIGHTS.remove(this);
        super.setRemoved();
    }

    /** Fight progress from the server (see FightProgressPacket). */
    public void applyProgress(int wave, int total, int left) {
        curWave = wave;
        totalWaves = total;
        remaining = left;
    }

    /** Client: every update (chunk load or block-entity packet) lands here; keeps the HUD's list of fights current. */
    @Override
    public void handleUpdateTag(CompoundTag tag) {
        load(tag);
        trackClientFight();
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt) {
        super.onDataPacket(net, pkt);
        trackClientFight();
    }

    private void trackClientFight() {
        if (level == null || !level.isClientSide) return;
        if (phase == Phase.FIGHTING) CLIENT_FIGHTS.add(this);
        else CLIENT_FIGHTS.remove(this);
    }

    @Override
    public void onChunkUnloaded() {
        abortFight();
        super.onChunkUnloaded();
    }

    // ------------------------------------------------------------------ arena

    /**
     * The pedestal must be the centre of a 21x21 floor of solid blocks, with 5 blocks of empty space above it
     * (the pedestal's own layer counts as the first). Returns a description of the first problem, or null if fine.
     * The pedestal block itself is the only block allowed to be in the way.
     */
    public Component findArenaProblem(ServerLevel level) {
        return scanArena(level, null, 0);
    }

    /**
     * Walks the whole arena. With {@code out == null} it stops at the first problem; otherwise it collects up to
     * {@code cap} offending positions (for the red outlines) and still returns the first problem found.
     */
    private Component scanArena(ServerLevel level, List<BlockPos> out, int cap) {
        Component first = null;
        boolean aquatic = isAquatic();
        int water = 0, needed = 0;
        List<BlockPos> dry = aquatic ? new ArrayList<>() : null; // aquatic: layers that are not water (only a problem if there are too many)
        for (int dx = -ARENA_RADIUS; dx <= ARENA_RADIUS; dx++) {
            for (int dz = -ARENA_RADIUS; dz <= ARENA_RADIUS; dz++) {
                BlockPos floor = worldPosition.offset(dx, -1, dz);
                if (!level.isLoaded(floor)) return Component.translatable("message.hnntraining.arena_unloaded");
                if (aquatic) {
                    if (!(dx == 0 && dz == 0)) { // under the pedestal anything goes
                        for (int dyw = -1; dyw >= -AQUATIC_DEPTH; dyw--) {
                            BlockPos wp = worldPosition.offset(dx, dyw, dz);
                            needed++;
                            BlockState ws = level.getBlockState(wp);
                            if (ws.getFluidState().is(FluidTags.WATER) && ws.getCollisionShape(level, wp).isEmpty()) water++;
                            else if (dry.size() < Math.max(cap, 1)) dry.add(wp);
                        }
                    }
                } else {
                    BlockState fs = level.getBlockState(floor);
                    Component floorProblem = null;
                    if (fs.isAir() || fs.getCollisionShape(level, floor).isEmpty()) {
                        floorProblem = Component.translatable("message.hnntraining.arena_no_floor", floor.getX(), floor.getY(), floor.getZ());
                    } else if (!fs.isFaceSturdy(level, floor, Direction.UP) || !fs.getFluidState().isEmpty()) {
                        floorProblem = problem("message.hnntraining.arena_floor", floor, fs);
                    }
                    if (floorProblem != null) {
                        if (out == null) return floorProblem;
                        if (first == null) first = floorProblem;
                        if (out.size() < cap) out.add(floor);
                    }
                }
                for (int dy = 0; dy < ARENA_HEIGHT; dy++) {
                    if (dx == 0 && dz == 0 && dy == 0) continue; // the pedestal itself
                    BlockPos bp = worldPosition.offset(dx, dy, dz);
                    BlockState bs = level.getBlockState(bp);
                    if (bs.is(Blocks.SNOW)) continue; // snow layers (notably a snow golem's trail) do not count as blocks
                    if (!bs.getCollisionShape(level, bp).isEmpty() || !bs.getFluidState().isEmpty()) {
                        if (out == null) return problem("message.hnntraining.arena_blocked", bp, bs);
                        if (first == null) first = problem("message.hnntraining.arena_blocked", bp, bs);
                        if (out.size() < cap) out.add(bp.immutable());
                    }
                }
            }
        }
        if (aquatic && water < needed * AQUATIC_MIN_WATER) { // at least 90% water; whether it is connected does not matter
            Component problem = Component.translatable("message.hnntraining.arena_no_water", String.valueOf((int) (100.0 * water / needed)));
            if (first == null) first = problem;
            if (out != null) {
                for (BlockPos wp : dry) if (out.size() < cap) out.add(wp);
            }
        }
        return first;
    }

    private static Component problem(String key, BlockPos pos, BlockState state) {
        return Component.translatable(key, state.getBlock().getName(), pos.getX(), pos.getY(), pos.getZ());
    }

    // ------------------------------------------------------------------ state refresh

    /** Recomputes the learner's model list from the inventory. Runs on both sides (the stack's NBT is synced). */
    private void rebuildDisplay() {
        ItemStack container = getContainerStack();
        if (ItemStack.isSameItemSameTags(container, displayed)) return; // unchanged: skip re-reading the learner's NBT
        displayed = container.copy();
        learnerModels = HnnBridge.modelsInLearner(container);
    }

    private static boolean selectable(Status s) {
        return s == Status.READY || s == Status.CHALLENGE;
    }

    /** Like ModelProgress.status, but a model with too few kills that is old enough may take the challenge instead. */
    private static Status effectiveStatus(ItemStack model) {
        Status s = ModelProgress.status(model);
        int minTier = TrainingConfig.MIN_CHALLENGE_TIER.get(); // 5 or more: no tier can take the challenge
        if (s == Status.NEEDS_KILLS && minTier < 5 && HnnBridge.tierIndex(model) + 1 >= minTier
            && ModelProgress.killsNeeded(model) > 0) {
            ResourceLocation mob = HnnBridge.primaryMob(model);
            if (mob == null || TrainingWaveManager.INSTANCE.allowChallenge(mob, HnnBridge.tierName(model))) return Status.CHALLENGE;
        }
        return s;
    }

    /**
     * The waves for a fight. A challenge fight gets an extra first wave ("wave 0") holding one mob for every kill the
     * model is still missing, so the whole upgrade is earned in one go.
     */
    private List<WaveEntry> buildWaves(ResourceLocation mob, ItemStack model, boolean withChallenge) {
        List<WaveEntry> normal = TrainingWaveManager.INSTANCE.wavesFor(mob, HnnBridge.tierName(model), HnnBridge.tierIndex(model));
        if (!withChallenge) return normal;
        int undefeated = Math.max(1, ModelProgress.killsNeeded(model));
        EnemyEntry horde = new EnemyEntry(mob, null, 1.0, List.of(), List.of(), undefeated, 1.0, 0, List.of());
        List<WaveEntry> all = new ArrayList<>();
        all.add(new WaveEntry(true, 40, List.of(horde)));
        all.addAll(normal);
        return all;
    }

    /** Adds a System Glitch (a surprise: it is not in the preview) to the last wave. */
    private static List<WaveEntry> withGlitch(List<WaveEntry> normal) {
        List<WaveEntry> all = new ArrayList<>(normal);
        WaveEntry last = all.remove(all.size() - 1);
        List<EnemyEntry> enemies = new ArrayList<>(last.enemies());
        enemies.add(new EnemyEntry(HnnTraining.SYSTEM_GLITCH.getId(), null, 1.0, List.of(), List.of(), 1, 1.0, 60, List.of()));
        all.add(new WaveEntry(last.after(), last.delay(), enemies));
        return all;
    }

    private void refresh() {
        rebuildDisplay();
        ItemStack container = getContainerStack();
        List<ResourceLocation> opts = new ArrayList<>();
        List<Integer> statuses = new ArrayList<>();
        List<Integer> killList = new ArrayList<>();
        kills = -1;

        if (HnnBridge.isLearnerItem(container)) {
            boolean anyReady = false, anyChallenge = false, anyNeeds = false;
            for (HnnBridge.Held h : learnerModels) {
                ResourceLocation mob = HnnBridge.primaryMob(h.model());
                if (mob == null) continue;
                Status s = effectiveStatus(h.model());
                opts.add(mob);
                statuses.add(s.ordinal());
                killList.add(s == Status.NEEDS_KILLS || s == Status.CHALLENGE ? ModelProgress.killsNeeded(h.model()) : -1);
                anyReady |= s == Status.READY;
                anyChallenge |= s == Status.CHALLENGE;
                anyNeeds |= s == Status.NEEDS_KILLS;
            }
            status = opts.isEmpty() ? Status.NO_MODEL : anyReady ? Status.READY : anyChallenge ? Status.CHALLENGE
                : anyNeeds ? Status.NEEDS_KILLS : Status.MAX_TIER;
        } else {
            status = effectiveStatus(container);
            if (status == Status.NEEDS_KILLS || status == Status.CHALLENGE) kills = ModelProgress.killsNeeded(container);
            if (selectable(status)) {
                for (ResourceLocation mob : HnnBridge.mobs(container)) {
                    opts.add(mob);
                    statuses.add(status.ordinal());
                    killList.add(status == Status.CHALLENGE ? kills : -1);
                }
            }
        }

        if (container.isEmpty() && blockers.length > 0) blockers = new long[0];
        options = opts;
        optionStatus = statuses.stream().mapToInt(Integer::intValue).toArray();
        optionKills = killList.stream().mapToInt(Integer::intValue).toArray();
        if (selected >= options.size() || (phase == Phase.IDLE && selected >= 0 && !selectable(getOptionStatus(selected)))) selected = -1;
        rebuildSummary();
        sync();
    }

    private void rebuildSummary() {
        ItemStack model = getSelectedModel();
        Status os = selected >= 0 && selected < options.size() ? getOptionStatus(selected) : Status.NO_MODEL;
        if (!selectable(os) || model.isEmpty()) {
            summary = new CompoundTag();
            return;
        }
        boolean withChallenge = os == Status.CHALLENGE;
        List<WaveEntry> w = buildWaves(options.get(selected), model, withChallenge);
        summary = WaveSummary.build(w);
        if (withChallenge) {
            summary.putInt("Waves", w.size() - 1); // "wave 0" is not counted
            summary.putBoolean("Challenge", true);
        }
    }

    // ------------------------------------------------------------------ sync + save

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    private CompoundTag writeSync() {
        CompoundTag t = new CompoundTag();
        ListTag opts = new ListTag();
        for (ResourceLocation id : options) opts.add(StringTag.valueOf(id.toString()));
        t.put("Options", opts);
        t.putIntArray("OptionStatus", optionStatus);
        t.putIntArray("OptionKills", optionKills);
        t.putInt("Selected", selected);
        t.putInt("Status", status.ordinal());
        t.putInt("Kills", kills);
        t.putBoolean("Arena", arenaValid);
        t.putString("ArenaProblem", Component.Serializer.toJson(arenaProblem));
        t.putLongArray("Blockers", blockers);
        t.putInt("Phase", phase.ordinal());
        t.putInt("Wave", curWave);
        t.putInt("Waves", totalWaves);
        t.putInt("WaveOffset", waveOffset);
        t.putInt("Remaining", remaining);
        t.putBoolean("ShowArena", showArena);
        t.putBoolean("AquaticFight", aquaticFight); // the client sizes the outline from it
        t.putBoolean("AbortAllowed", abortAllowed);
        t.put("Summary", summary);
        return t;
    }

    private void readSync(CompoundTag t) {
        options = new ArrayList<>();
        for (Tag tag : t.getList("Options", Tag.TAG_STRING)) {
            ResourceLocation id = ResourceLocation.tryParse(tag.getAsString());
            if (id != null) options.add(id);
        }
        optionStatus = t.getIntArray("OptionStatus");
        optionKills = t.getIntArray("OptionKills");
        selected = t.getInt("Selected");
        status = Status.values()[Math.min(Math.max(t.getInt("Status"), 0), Status.values().length - 1)];
        kills = t.getInt("Kills");
        arenaValid = t.getBoolean("Arena");
        arenaProblem = Component.empty();
        try {
            Component problem = Component.Serializer.fromJson(t.getString("ArenaProblem"));
            if (problem != null) arenaProblem = problem;
        } catch (RuntimeException ignored) {
            // keep the empty text
        }
        blockers = t.getLongArray("Blockers");
        phase = Phase.values()[Math.min(Math.max(t.getInt("Phase"), 0), Phase.values().length - 1)];
        curWave = t.getInt("Wave");
        totalWaves = t.getInt("Waves");
        waveOffset = t.getInt("WaveOffset");
        remaining = t.getInt("Remaining");
        showArena = t.getBoolean("ShowArena");
        aquaticFight = t.getBoolean("AquaticFight");
        abortAllowed = !t.contains("AbortAllowed") || t.getBoolean("AbortAllowed");
        summary = t.getCompound("Summary");
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.put("Inventory", inventory.serializeNBT());
        tag.putInt("Selected", selected);
        tag.putBoolean("ShowArena", showArena);
    }

    /**
     * Used for BOTH disk loading and for client updates: Forge feeds block-entity update packets into load(), so the
     * update tag must carry everything (inventory included) or the client would lose its copy on every sync.
     */
    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        inventory.deserializeNBT(tag.getCompound("Inventory"));
        selected = tag.getInt("Selected");
        showArena = tag.getBoolean("ShowArena");
        if (tag.contains("Sync")) readSync(tag.getCompound("Sync"));
        rebuildDisplay();
        needsRefresh = true; // server: fights are never persisted; options are rebuilt on the first tick
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        tag.put("Inventory", inventory.serializeNBT());
        tag.putInt("Selected", selected);
        tag.put("Sync", writeSync());
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
