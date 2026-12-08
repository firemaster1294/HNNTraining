package com.icemaster1294.hnntraining;

import com.icemaster1294.hnntraining.compat.HnnBridge;
import com.icemaster1294.hnntraining.compat.Learners;
import com.icemaster1294.hnntraining.compat.ModelProgress;
import com.icemaster1294.hnntraining.wave.TrainingKeys;
import com.icemaster1294.hnntraining.wave.TrainingWaveManager;
import com.icemaster1294.hnntraining.wave.WaveSpawner;
import dev.shadowsoffire.hostilenetworks.HostileConfig;
import dev.shadowsoffire.hostilenetworks.item.DeepLearnerItem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.EntityMobGriefingEvent;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingExperienceDropEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.function.Predicate;

@Mod.EventBusSubscriber(modid = HnnTraining.MODID)
public final class TrainingEvents {
    private TrainingEvents() {}

    private static boolean isArenaMob(Entity e) {
        return e.getPersistentData().hasUUID(TrainingKeys.SESSION);
    }

    @SubscribeEvent
    public static void onReload(AddReloadListenerEvent event) {
        event.addListener(TrainingWaveManager.INSTANCE);
    }

    // ***************
    // HNN Event overrides
    // ***************

    private static boolean killFlagSwapped;
    private static boolean savedKillFlag;

    /** Runs before HNN's kill handler (it has a NORMAL priority). */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void beforeKill(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide) return;
        if (isArenaMob(event.getEntity())) {
            // Arena mobs aren't normal kills, so we switch HNN's kill credit off
            savedKillFlag = HostileConfig.killModelUpgrade;
            HostileConfig.killModelUpgrade = false;
            killFlagSwapped = true;
            return;
        }
        if (event.getSource().getEntity() instanceof ServerPlayer player) {
            forEachLearnerModel(player, ModelProgress::recordTier);
        }
    }

    /** Runs after HNN's kill handler: hold any model that just crossed a tier boundary at "upgrade available". */
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void afterKill(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide) return;
        if (killFlagSwapped) {
            HostileConfig.killModelUpgrade = savedKillFlag;
            killFlagSwapped = false;
            return;
        }
        if (event.getSource().getEntity() instanceof ServerPlayer player) {
            forEachLearnerModel(player, ModelProgress::enforce);
        }
    }

    private static void forEachLearnerModel(ServerPlayer player, Predicate<ItemStack> action) {
        for (ItemStack learner : Learners.all(player)) {
            ItemStackHandler handler = DeepLearnerItem.getItemHandler(learner);
            boolean changed = false;
            for (int i = 0; i < handler.getSlots(); i++) {
                ItemStack model = handler.getStackInSlot(i);
                if (HnnBridge.isModelItem(model)) changed |= action.test(model);
            }
            if (changed) DeepLearnerItem.saveItems(learner, handler);
        }
    }

    /** Keeps the Simulation Chamber from pushing models over a tier boundary (configurable). */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && TrainingConfig.BLOCK_SIM_CHAMBER_UPGRADES.get()) {
            HostileConfig.simModelUpgrade = 0;
        }
    }


    // ***************
    // Simulated mob properties
    // ***************

    /**
     * Simulated mobs only ever target players, and nothing else (iron golems, wolves, other mobs) ever targets a
     * simulated mob.
     */
    @SubscribeEvent
    public static void onChangeTarget(LivingChangeTargetEvent event) {
        if (event.getEntity().level().isClientSide || event.getNewTarget() == null) return;
        if (isArenaMob(event.getEntity())) {
            if (!(event.getNewTarget() instanceof Player)) event.setCanceled(true);
        } else if (isArenaMob(event.getNewTarget())) {
            event.setCanceled(true);
        }
    }

    /** Simulated mobs never burn (from ANYTHING. Sunlight, lava, fire aspect, fire charges...) */
    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        LivingEntity e = event.getEntity();
        if (e.isOnFire() && !e.level().isClientSide && isArenaMob(e)) e.clearFire();
    }

    /** Takes a leaving simulated mob out of the glow team. */
    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel sl && isArenaMob(event.getEntity())) WaveSpawner.leaveTeam(sl, event.getEntity());
    }

    /** Endermen and friends :D cannot teleport out of the arena unless mobsCanLeaveArena / glitchCanLeaveArena allow it */
    @SubscribeEvent
    public static void onTeleport(EntityTeleportEvent event) {
        Entity e = event.getEntity();
        if (e.level().isClientSide || !isArenaMob(e)) return;
        if (WaveSpawner.isConfined(e) && !WaveSpawner.insideArena(e, event.getTargetX(), event.getTargetY(), event.getTargetZ())) event.setCanceled(true);
    }

    /** Was this damage dealt by a player (directly, by a projectile, or as damage-over-time from a recent player hit)? */
    private static boolean playerCaused(LivingEntity victim, DamageSource source) {
        if (source.getEntity() instanceof Player) return true;
        return source.getEntity() == null && victim.getLastHurtByMob() instanceof Player
            && victim.tickCount - victim.getLastHurtByMobTimestamp() < 200;
    }

    private static boolean protectedFromNonPlayers(LivingEntity victim, DamageSource source) {
        return !victim.level().isClientSide && TrainingConfig.PLAYER_KILLS_ONLY.get() && isArenaMob(victim)
            && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) // /kill and the void do their own thing
            && !playerCaused(victim, source);
    }

    /** A flanking mob that hits a player is remembered: when the player gets away it flanks again. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onPlayerHurt(LivingDamageEvent event) {
        if (event.getSource().getEntity() instanceof net.minecraft.world.entity.Mob attacker
            && attacker.getPersistentData().getBoolean(TrainingKeys.FLANKER) &&
            event.getEntity() instanceof Player && event.getAmount() > 0.0f
            ) {
            attacker.getPersistentData().putBoolean(TrainingKeys.FLANK_HIT, true);
        }
    }

    /** arenaRequiredForPlayersToAttack: no hitting arena mobs from outside the arena unless allowed (creative players excepted). */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttackFromOutside(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide || !TrainingConfig.ARENA_REQUIRED_TO_ATTACK.get() || !isArenaMob(victim)
            || !(event.getSource().getEntity() instanceof ServerPlayer player) || player.isCreative() || player.isSpectator()
            || event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return;
        }
        if (TrainingPedestalBE.isOutsideArena(victim.getPersistentData().getUUID(TrainingKeys.SESSION), player)) {
            event.setCanceled(true);
            player.displayClientMessage(Component.translatable("message.hnntraining.attack_outside"), true);
        }
    }

    /** Make it so simulated snow golem snowballs deal passiveMobAttackDamage. */
    @SubscribeEvent
    public static void onSnowball(net.minecraftforge.event.entity.ProjectileImpactEvent event) {
        if (event.getProjectile().level().isClientSide ||
            !(event.getProjectile() instanceof net.minecraft.world.entity.projectile.Snowball ball) ||
            !(ball.getOwner() instanceof net.minecraft.world.entity.animal.SnowGolem golem) ||
            !isArenaMob(golem) ||
            !(event.getRayTraceResult() instanceof net.minecraft.world.phys.EntityHitResult hit) || !(hit.getEntity() instanceof Player player)) {
            return;
        }
        float damage = TrainingConfig.PASSIVE_MOB_ATTACK_DAMAGE.get().floatValue();
        if (damage > 0.0f) player.hurt(ball.level().damageSources().thrown(ball, golem), damage);
    }

    /** Water mobs that leap out of the water for the player must not drown or dry out in the air. */
    @SubscribeEvent
    public static void onAquaticAirDamage(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.getPersistentData().getBoolean(TrainingKeys.AQUATIC) && isArenaMob(victim)
            && (event.getSource().is(net.minecraft.world.damagesource.DamageTypes.DROWN) || event.getSource().is(net.minecraft.world.damagesource.DamageTypes.DRY_OUT))) {
            event.setCanceled(true);
        }
    }

    /**
     * Damage that does not come from a player is scaled by nonPlayerDamageModifier, and with playerKillsOnly it can never take
     * a simulated mob below 1 health.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDamage(LivingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide || !isArenaMob(victim) || event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY) // /kill and the void
            || playerCaused(victim, event.getSource())) {
            return;
        }
        float amount = (float) (event.getAmount() * TrainingConfig.NON_PLAYER_DAMAGE_MODIFIER.get());
        event.setAmount(amount);
        if (!TrainingConfig.PLAYER_KILLS_ONLY.get()) return;
        float lethal = victim.getHealth() + victim.getAbsorptionAmount();
        if (amount >= lethal) {
            float safe = lethal - 1.0f;
            if (safe <= 0.0f) event.setCanceled(true);
            else event.setAmount(safe);
        }
    }

    /**
     * A big slime or magma cube splits into smaller tracked copies of itself when it dies (they add to the mobs left). It then
     * dies as a size-1 cube, which keeps vanilla from spawning its own untracked children.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onSlimeDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof net.minecraft.world.entity.monster.Slime slime) || !(slime.level() instanceof ServerLevel level)
            || !isArenaMob(slime) || slime.getSize() <= 1) {
            return;
        }
        net.minecraft.nbt.CompoundTag data = slime.getPersistentData();
        int max = TrainingConfig.SLIME_CHILDREN_ON_DEATH.get();
        int children = max <= 1 ? max : 2 + level.random.nextInt(max - 1);
        for (int i = 0; i < children && data.hasUUID(TrainingKeys.SESSION); i++) {
            net.minecraft.world.entity.Mob child = WaveSpawner.spawnChild(level, slime);
            if (child != null) TrainingPedestalBE.adoptChild(data.getUUID(TrainingKeys.SESSION), slime.getUUID(), child);
        }
        slime.setSize(1, false);
    }

    // We must protec the slimey children
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onSpawnShield(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide || !(event.getSource().getEntity() instanceof Player) || event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        net.minecraft.nbt.CompoundTag data = victim.getPersistentData();
        if (data.contains(TrainingKeys.NO_HIT_UNTIL) && data.getLong(TrainingKeys.NO_HIT_UNTIL) > victim.level().getGameTime()) event.setCanceled(true);
}

    /** failOnAnyDeath: a player killed by a mob of a fight ends that fight. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerKilled(LivingDeathEvent event) {
        if (!TrainingConfig.FAIL_ON_ANY_DEATH.get() || !(event.getEntity() instanceof ServerPlayer)
            || !(event.getSource().getEntity() instanceof LivingEntity killer) || !isArenaMob(killer)
            || !killer.getPersistentData().hasUUID(TrainingKeys.SESSION)) {
            return;
        }
        TrainingPedestalBE.failFight(killer.getPersistentData().getUUID(TrainingKeys.SESSION));
    }

    /** Backstop for deaths that skip the damage path (setHealth(0) from another mod, etc). */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onDeathGuard(LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();
        if (protectedFromNonPlayers(victim, event.getSource())) {
            event.setCanceled(true);
            if (victim.getHealth() <= 0.0f) victim.setHealth(1.0f);
        }
    }

    // ------------------------------------------------------------------ arena mob rules

    /** Arena mobs drop what the wave JSON lists, plus their normal loot only with mobsDropLoot. */
    @SubscribeEvent
    public static void onDrops(LivingDropsEvent event) {
        LivingEntity mob = event.getEntity();
        if (!isArenaMob(mob)) return;
        if (!TrainingConfig.MOBS_DROP_LOOT.get()) event.getDrops().clear();
        ListTag drops = mob.getPersistentData().getList(TrainingKeys.DROPS, Tag.TAG_COMPOUND);
        for (int i = 0; i < drops.size(); i++) {
            CompoundTag d = drops.getCompound(i);
            ResourceLocation id = ResourceLocation.tryParse(d.getString("item"));
            Item item = id == null ? null : ForgeRegistries.ITEMS.getValue(id);
            if (item == null) continue;
            event.getDrops().add(new ItemEntity(mob.level(), mob.getX(), mob.getY(), mob.getZ(), new ItemStack(item, Math.max(1, d.getInt("count")))));
        }
    }

    @SubscribeEvent
    public static void onXp(LivingExperienceDropEvent event) {
        if (isArenaMob(event.getEntity()) && !TrainingConfig.MOBS_DROP_LOOT.get()) event.setDroppedExperience(0);
    }

    /** Mobs left over from a session that no longer exists (crash, restart) are removed on load. */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        CompoundTag data = event.getEntity().getPersistentData();
        if (data.hasUUID(TrainingKeys.SESSION) && !TrainingPedestalBE.isSessionActive(data.getUUID(TrainingKeys.SESSION))) {
            event.setCanceled(true);
        }
    }

    /**
     * During a fight nothing in the arena can be broken (this includes the pedestal itself, even in creative). Otherwise
     * a watched pedestal is told to re-scan its arena.
     */
    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof Level level) || level.isClientSide) return;
        if (TrainingPedestalBE.inActiveArena(level, event.getPos())) {
            event.setCanceled(true);
            event.getPlayer().displayClientMessage(Component.translatable("message.hnntraining.no_break_in_fight"), true);
            // In creative the client has already removed the block and lost the pedestal's data; send it again shortly.
            if (level.getBlockEntity(event.getPos()) instanceof TrainingPedestalBE be && event.getPlayer() instanceof net.minecraft.server.level.ServerPlayer sp) {
                be.resyncLater(sp);
            }
        } else {
            TrainingPedestalBE.onArenaEdited(level, event.getPos());
        }
    }

    /** No placing blocks in a fighting arena. */
    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof Level level) || level.isClientSide) return;
        if (TrainingPedestalBE.inActiveArena(level, event.getPos())) {
            event.setCanceled(true);
            if (event.getEntity() instanceof Player p) p.displayClientMessage(Component.translatable("message.hnntraining.no_place_in_fight"), true);
        } else {
            TrainingPedestalBE.onArenaEdited(level, event.getPos());
        }
    }

    /** Buckets place and remove fluid without going through the events above. */
    @SubscribeEvent
    public static void onBucket(FillBucketEvent event) {
        Level level = event.getLevel();
        if (level.isClientSide || !(event.getTarget() instanceof BlockHitResult hit)) return;
        BlockPos at = hit.getBlockPos(), next = at.relative(hit.getDirection());
        if (TrainingPedestalBE.inActiveArena(level, at) || TrainingPedestalBE.inActiveArena(level, next)) {
            event.setCanceled(true);
            event.getEntity().displayClientMessage(Component.translatable("message.hnntraining.no_place_in_fight"), true);
        } else {
            TrainingPedestalBE.onArenaEdited(level, at);
            TrainingPedestalBE.onArenaEdited(level, next);
        }
    }

    /** Creeper/ghast blasts hurt entities but never break the arena. */
    @SubscribeEvent
    public static void onDetonate(ExplosionEvent.Detonate event) {
        event.getAffectedBlocks().removeIf(p -> TrainingPedestalBE.inActiveArena(event.getLevel(), p)); // any blast, not just arena mobs
        Entity source = event.getExplosion().getExploder();
        Entity indirect = event.getExplosion().getIndirectSourceEntity();
        if ((source != null && isArenaMob(source)) || (indirect != null && isArenaMob(indirect))) {
            event.getAffectedBlocks().clear();
        }
    }

    /** Stops endermen picking up arena blocks, etc. */
    @SubscribeEvent
    public static void onGriefing(EntityMobGriefingEvent event) {
         if (event.getEntity() == null || !isArenaMob(event.getEntity())) return;
        // snow golems may leave their snow trail; everything else (endermen, ...) may not touch the arena
        event.setResult(event.getEntity() instanceof net.minecraft.world.entity.animal.SnowGolem ? Event.Result.ALLOW : Event.Result.DENY);
    }
}
