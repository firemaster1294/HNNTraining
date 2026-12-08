package com.icemaster1294.hnntraining.wave;

import com.icemaster1294.hnntraining.TrainingConfig;
import com.icemaster1294.hnntraining.TrainingPedestalBE;
import com.icemaster1294.hnntraining.entity.AquaticLeapGoal;
import com.icemaster1294.hnntraining.entity.FlankGoal;
import com.icemaster1294.hnntraining.entity.RetaliationGoal;
import com.icemaster1294.hnntraining.entity.SystemGlitchEntity;
import com.icemaster1294.hnntraining.wave.TrainingSet.DropEntry;
import com.icemaster1294.hnntraining.wave.TrainingSet.EffectEntry;
import com.icemaster1294.hnntraining.wave.TrainingSet.EnemyEntry;
import com.icemaster1294.hnntraining.wave.TrainingSet.RiderEntry;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import java.util.List;
import java.util.UUID;

public final class WaveSpawner {
    private static final Logger LOG = LogUtils.getLogger();
    /** Scoreboard team that gives every simulated mob HNN's blue-green glow outline. */
    private static final String TEAM_PREFIX = "hnnsim_";
    private static final UUID SPEED_MOD_ID = UUID.fromString("5d7a6f1e-0b6c-4f43-9a58-2c2f1c1f7a02");
    private static final UUID HEALTH_MOD_ID = UUID.fromString("5d7a6f1e-0b6c-4f43-9a58-2c2f1c1f7a01");

    public enum Status { SPAWNED, RETRY, SKIP }

    /** {@code rider} is the mob riding {@code mob} (jockeys), or null. */
    public record Result(Status status, Mob mob, Mob rider) {
        static Result of(Status s) { return new Result(s, null, null); }
    }

    private WaveSpawner() {}

    /** True when the enemy's entity type exists and is a Mob (checked before scheduling). */
    public static boolean isSpawnable(EnemyEntry e) {
        return ForgeRegistries.ENTITY_TYPES.containsKey(e.enemy());
    }

    private static boolean isFlying(Mob mob) {
        return mob instanceof FlyingMob || mob instanceof Blaze || mob instanceof Vex;
    }

    /** Where a mob stands when it appears: on the floor, in the air for flyers, or at the bottom of the water for aquatic fights. */
    private static void place(Mob mob, BlockPos center, double x, double z, float yRot, boolean aquatic) {
        double y = aquatic ? center.getY() - 2 + 0.01 : center.getY() + (isFlying(mob) ? 1.5 : 0.0);
        mob.moveTo(x, y, z, yRot, 0f);
    }

    private static Mob create(ServerLevel level, ResourceLocation id) {
        EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(id);
        Entity entity = type == null ? null : type.create(level);
        if (entity instanceof Mob mob) return mob;
        if (entity != null) {
            entity.discard();
            LOG.warn("[hnntraining] {} is not a Mob; skipping", id);
        }
        return null;
    }

    public static Result spawn(ServerLevel level, EnemyEntry e, BlockPos center, UUID session, boolean force, int tierIndex, boolean aquatic) {
        Mob mob = create(level, e.enemy());
        if (mob == null) return Result.of(Status.SKIP);

        RandomSource r = level.random;
        double cx = center.getX() + 0.5, cz = center.getZ() + 0.5;
        double spread = TrainingPedestalBE.ARENA_RADIUS - 0.5;
        boolean placed = false;
        for (int attempt = 0; attempt < 12 && !placed; attempt++) {
            double x = cx + (r.nextDouble() * 2.0 - 1.0) * spread;
            double z = cz + (r.nextDouble() * 2.0 - 1.0) * spread;
            if (Math.abs(x - cx) < 1.6 && Math.abs(z - cz) < 1.6) continue;
            place(mob, center, x, z, r.nextFloat() * 360f, aquatic);
            if (force || level.noCollision(mob)) placed = true;
        }
        if (!placed) {
            mob.discard();
            return Result.of(Status.RETRY);
        }

        mob.finalizeSpawn(level, level.getCurrentDifficultyAt(mob.blockPosition()), MobSpawnType.EVENT, null, null);
        if (mob instanceof Hoglin hoglin) hoglin.setImmuneToZombification(true); // otherwise it turns into an untracked zoglin
        applyEquipment(mob, e);
        applyHealth(mob, e.healthMultiplier());
        applyEffects(mob, e);
        if (mob instanceof SystemGlitchEntity glitch) glitch.applyTier(tierIndex);

        CompoundTag data = mob.getPersistentData();
        ListTag drops = new ListTag();
        for (DropEntry d : e.drops()) {
            CompoundTag dt = new CompoundTag();
            dt.putString("item", d.item().toString());
            dt.putInt("count", d.count());
            drops.add(dt);
        }
        data.put(TrainingKeys.DROPS, drops);
        enroll(level, mob, center, session, aquatic);

        Mob rider = e.rider() == null ? null : createRider(level, mob, e, center, session, aquatic);
        if (rider == null) { // a mounted mob is steered by its rider, so it gets no behaviour of its own
            addFlank(mob, center);
            if (isPassive(mob)) slowDown(mob);
            makeFightBack(level, mob);
            if (aquatic && !(mob instanceof Guardian)) mob.goalSelector.addGoal(0, new AquaticLeapGoal(mob));
        }
        retarget(mob, level.players());

        level.addFreshEntity(mob);
        if (rider != null) {
            rider.startRiding(mob, true);
            retarget(rider, level.players());
            level.addFreshEntity(rider);
        }
        return new Result(Status.SPAWNED, mob, rider);
    }

    /** Mounts! Usually a baby zombie on a chicken, a skeleton on a spider or on a skeleton horse. */
    private static Mob createRider(ServerLevel level, Mob mount, EnemyEntry e, BlockPos center, UUID session, boolean aquatic) {
        RiderEntry spec = e.rider();
        Mob rider = create(level, spec.enemy());
        if (rider == null) return null;
        rider.moveTo(mount.getX(), mount.getY(), mount.getZ(), mount.getYRot(), 0f);
        rider.finalizeSpawn(level, level.getCurrentDifficultyAt(mount.blockPosition()), MobSpawnType.EVENT, null, null);
        rider.setBaby(spec.baby());
        if (spec.weapon() != null) giveWeapon(rider, spec.weapon());
        applyHealth(rider, e.healthMultiplier());
        protectFromSun(rider);
        if (mount instanceof AbstractHorse horse) horse.setTamed(true);
        enroll(level, rider, center, session, aquatic);
        return rider;
    }

    /** Marks a mob as part of a fight: arena data, no gear drops, persistence, name tag, glow outline and a leash to the arena. */
    private static void enroll(ServerLevel level, Mob mob, BlockPos center, UUID session, boolean aquatic) {
        CompoundTag data = mob.getPersistentData();
        data.putUUID(TrainingKeys.SESSION, session);
        data.putLong(TrainingKeys.CENTER, center.asLong());
        data.putBoolean(TrainingKeys.AQUATIC, aquatic);
        decorate(level, mob, center);
    }

    private static void decorate(ServerLevel level, Mob mob, BlockPos center) {
        for (EquipmentSlot slot : EquipmentSlot.values()) mob.setDropChance(slot, 0f);
        mob.setPersistenceRequired();
        if (TrainingConfig.NAME_MOBS.get() && !(mob instanceof SystemGlitchEntity)) {
            mob.setCustomName(Component.translatable("entity.hnntraining.simulated_named", mob.getType().getDescription()));
            mob.setCustomNameVisible(true);
        }
        if (TrainingConfig.MOB_OUTLINE.get()) {
            mob.setGlowingTag(true);
            level.getScoreboard().addPlayerToTeam(mob.getStringUUID(), team(level));
        }
        if (isConfined(mob)) mob.restrictTo(center, TrainingPedestalBE.ARENA_RADIUS + 2); // wander-AI stays home; keepInArena() enforces the rest
    }

    /** Passive mobs. Animals, fish, squid, bats, snow golems, etc. */
    public static boolean isPassive(Mob mob) {
        return !(mob instanceof Enemy) && !(mob instanceof NeutralMob);
    }

    /** passiveSpeedMultiplier: passive mobs move slower (or faster) than normal. */
    private static void slowDown(Mob mob) {
        double factor = TrainingConfig.PASSIVE_SPEED.get();
        if (factor == 1.0) return;
        for (Attribute attribute : List.of(Attributes.MOVEMENT_SPEED, Attributes.FLYING_SPEED)) {
            AttributeInstance instance = mob.getAttribute(attribute);
            if (instance == null) continue;
            instance.removeModifier(SPEED_MOD_ID);
            instance.addPermanentModifier(new AttributeModifier(SPEED_MOD_ID, "hnntraining_passive_speed", factor - 1.0, AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
    }

    /** Flanking. Some mobs take a longer way round the arena to reach the player. */
    private static void addFlank(Mob mob, BlockPos center) {
        double chance = TrainingConfig.FLANK_CHANCE.get();
        if (chance > 0 && mob.getRandom().nextDouble() < chance) {
            mob.getPersistentData().putBoolean(TrainingKeys.FLANKER, true);
            mob.goalSelector.addGoal(0, new FlankGoal(mob, center)); // added before the retaliation goal, which has the same priority
        }
    }

    /**
     * Passive mobs (animals, fish, squid, bats, snow golems) get a goal that chases and bites the player. Some of them wait
     * 1-3 seconds before they start moving, so the player is not swarmed all at once.
     */
    private static void makeFightBack(ServerLevel level, Mob mob) {
       if (!isPassive(mob)) return;
        if (TrainingConfig.PROJECTILE_MOBS_USE_PROJECTILES.get() && mob instanceof net.minecraft.world.entity.monster.RangedAttackMob) {
            // for snow golems, their own ranged goal throws the snowballs, so all they need is the player as a target
            mob.targetSelector.addGoal(0, new net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal<>(mob, net.minecraft.world.entity.player.Player.class, true));
            return;
        }
        if (!TrainingConfig.PASSIVE_MOBS_ATTACK.get()) return;
        AttributeInstance damage = mob.getAttribute(Attributes.ATTACK_DAMAGE); // added to these mobs in HnnTraining#modifyAttributes
        if (damage == null) return;
        damage.setBaseValue(TrainingConfig.PASSIVE_MOB_ATTACK_DAMAGE.get());
        if (level.random.nextDouble() < TrainingConfig.PASSIVE_REACTION_LATENCY.get()) {
            mob.getPersistentData().putLong(TrainingKeys.HOLD_UNTIL, level.getGameTime() + 20 + level.random.nextInt(41));
        }
        mob.goalSelector.addGoal(0, new RetaliationGoal(mob)); // priority 0: wins over the panic / flee goals
    }

    /**
     * A slime or magma cube was hit: spawns a smaller copy (half the size, at least 1) that belongs to the same fight.
     * Returns the child, or null if it could not be created.
     */
    public static Mob spawnChild(ServerLevel level, Slime parent) {
        if (!(create(level, EntityType.getKey(parent.getType())) instanceof Slime child)) return null;
        child.setSize(Math.max(1, parent.getSize() / 2), true);
        AttributeInstance parentHealth = parent.getAttribute(Attributes.MAX_HEALTH);
        AttributeModifier multiplier = parentHealth == null ? null : parentHealth.getModifier(HEALTH_MOD_ID);
        if (multiplier != null) applyHealth(child, multiplier.getAmount() + 1.0);

        CompoundTag data = child.getPersistentData();
        data.merge(parent.getPersistentData()); // session, arena centre: the child belongs to the same fight
        data.remove(TrainingKeys.DROPS);        // only the original mob drops the wave's loot
        data.putLong(TrainingKeys.NO_HIT_UNTIL, level.getGameTime() + 10);
        double w = Math.max(0.3, parent.getBbWidth());
        child.moveTo(parent.getX() + (level.random.nextDouble() - 0.5) * w, parent.getY() + 0.3,
            parent.getZ() + (level.random.nextDouble() - 0.5) * w, level.random.nextFloat() * 360f, 0f);
        decorate(level, child, centerOf(parent));
        child.setTarget(parent.getTarget());
        level.addFreshEntity(child);
        return child;
    }

    private static void giveWeapon(Mob mob, ResourceLocation id) {
        Item item = ForgeRegistries.ITEMS.getValue(id);
        if (item != null) mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(item));
    }

    private static void applyEquipment(Mob mob, EnemyEntry e) {
        if (e.weapon() == null && e.armour().isEmpty()) return;
        for (EquipmentSlot slot : EquipmentSlot.values()) mob.setItemSlot(slot, ItemStack.EMPTY);
        if (e.weapon() != null) giveWeapon(mob, e.weapon());
        for (var id : e.armour()) {
            Item item = ForgeRegistries.ITEMS.getValue(id);
            if (item == null) continue;
            ItemStack stack = new ItemStack(item);
            mob.setItemSlot(Mob.getEquipmentSlotForItem(stack), stack);
        }
    }

    private static void applyHealth(Mob mob, double multiplier) {
        if (multiplier == 1.0) return;
        AttributeInstance max = mob.getAttribute(Attributes.MAX_HEALTH);
        if (max == null) return;
        max.removeModifier(HEALTH_MOD_ID);
        max.addPermanentModifier(new AttributeModifier(HEALTH_MOD_ID, "hnntraining_health", multiplier - 1.0, AttributeModifier.Operation.MULTIPLY_TOTAL));
        mob.setHealth(mob.getMaxHealth());
    }

    private static void applyEffects(Mob mob, EnemyEntry e) {
        for (EffectEntry fx : e.effects()) {
            MobEffect effect = ForgeRegistries.MOB_EFFECTS.getValue(fx.id());
            if (effect == null) continue;
            int duration = fx.duration() <= 0 ? 1_000_000 : fx.duration();
            mob.addEffect(new MobEffectInstance(effect, duration, fx.amplifier(), false, false));
        }
        protectFromSun(mob);
    }

    /** Sunlight would otherwise kill helmetless undead in the open-air arena. */
    private static void protectFromSun(Mob mob) {
        if ((mob instanceof Zombie || mob instanceof AbstractSkeleton) && mob.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) {
            mob.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 1_000_000, 0, false, false));
        }
    }

    // ------------------------------------------------------------------ arena rules for living mobs

    public static BlockPos centerOf(Entity mob) {
        return BlockPos.of(mob.getPersistentData().getLong(TrainingKeys.CENTER));
    }

    /** Whether the arena holds this mob in (mobsCanLeaveArena, glitchCanLeaveArena for the System Glitch; not while it flanks). */
    public static boolean isConfined(Entity mob) {
        if (TrainingConfig.FLANK_MOBS_LEAVE_ARENA.get() && mob.level().getGameTime() < mob.getPersistentData().getLong(TrainingKeys.FLANK_FREE_UNTIL)) return false;
        return !(mob instanceof SystemGlitchEntity ? TrainingConfig.GLITCH_CAN_LEAVE_ARENA.get() : TrainingConfig.MOBS_CAN_LEAVE_ARENA.get());
    }

    private static boolean isAquatic(Entity mob) {
        return mob.getPersistentData().getBoolean(TrainingKeys.AQUATIC);
    }

    /** True if the point lies inside the 21x21x5 arena belonging to {@code mob}. */
    public static boolean insideArena(Entity mob, double x, double y, double z) {
        if (!mob.getPersistentData().contains(TrainingKeys.CENTER)) return true;
        BlockPos c = centerOf(mob);
        double r = TrainingPedestalBE.ARENA_RADIUS + 0.5;
        double depth = isAquatic(mob) ? 2.0 : 0.0; // aquatic arenas reach into the water
        return Math.abs(x - (c.getX() + 0.5)) <= r && Math.abs(z - (c.getZ() + 0.5)) <= r
            && y >= c.getY() - depth - 0.5 && y <= c.getY() + TrainingPedestalBE.ARENA_HEIGHT;
    }

    /** Called a few times a second: pulls a mob that wandered, was knocked, or teleported out back inside the arena. */
    public static void keepInArena(ServerLevel level, Mob mob, BlockPos c, boolean checkWall) {
        if (mob.isPassenger() || !isConfined(mob)) return; // a rider is kept inside by its mount
        if (checkWall && mob.isInWall()) { // a mob stuck inside a block could never be killed, so give it a fresh spot
            relocate(level, mob, c);
            return;
        }
        double half = Math.max(0.5, TrainingPedestalBE.ARENA_RADIUS + 0.5 - mob.getBbWidth() / 2.0 - 0.05);
        double cx = c.getX() + 0.5, cz = c.getZ() + 0.5;
        double x = Mth.clamp(mob.getX(), cx - half, cx + half);
        double z = Mth.clamp(mob.getZ(), cz - half, cz + half);
        double minY = c.getY() - (isAquatic(mob) ? 2 : 0);
        double maxY = Math.max(minY, c.getY() + TrainingPedestalBE.ARENA_HEIGHT - mob.getBbHeight());
        double y = Mth.clamp(mob.getY(), minY - 0.5, maxY);
        if (y < minY) y = minY;
        if (Math.abs(x - mob.getX()) > 0.01 || Math.abs(z - mob.getZ()) > 0.01 || Math.abs(y - mob.getY()) > 0.01) {
            mob.moveTo(x, y, z, mob.getYRot(), mob.getXRot());
            mob.setDeltaMovement(Vec3.ZERO);
            mob.getNavigation().stop();
        }
    }

    private static void relocate(ServerLevel level, Mob mob, BlockPos center) {
        RandomSource r = level.random;
        double cx = center.getX() + 0.5, cz = center.getZ() + 0.5;
        double spread = TrainingPedestalBE.ARENA_RADIUS - 0.5;
        for (int attempt = 0; attempt < 16; attempt++) {
            place(mob, center, cx + (r.nextDouble() * 2.0 - 1.0) * spread, cz + (r.nextDouble() * 2.0 - 1.0) * spread, mob.getYRot(), isAquatic(mob));
            if (level.noCollision(mob)) break;
        }
        mob.setDeltaMovement(Vec3.ZERO);
        mob.getNavigation().stop();
    }

    /**
     * Simulated mobs only ever hunt players: keeps (or picks) a survival-mode player as the target. The player list is
     * passed in so one pedestal does a single lookup for all its mobs.
     */
    public static void retarget(Mob mob, List<? extends Player> players) {
        LivingEntity current = mob.getTarget();
        if (current instanceof Player p && p.isAlive() && !p.isCreative() && !p.isSpectator()
            && p.distanceToSqr(mob) < 48.0 * 48.0) {
            return;
        }
        Player nearest = null;
        double best = 48.0 * 48.0;
        for (Player p : players) {
            if (!p.isAlive() || p.isCreative() || p.isSpectator()) continue;
            double d = p.distanceToSqr(mob);
            if (d < best) {
                best = d;
                nearest = p;
            }
        }
        mob.setTarget(nearest); // null clears a stale non-player target
    }

    // here we GLOOOOOW
    // :DDDDDDDDD

    /** The configured outline colour (one of Minecraft's 16 colour names; default to aqua if invalid). */
    private static ChatFormatting outlineColor() {
        ChatFormatting named = TrainingConfig.namedColor(TrainingConfig.MOB_OUTLINE_COLOR.get());
        return named != null ? named : ChatFormatting.AQUA;
    }

    /** One team per outline colour; the team's colour is what the glowing outline is drawn in. */
    private static PlayerTeam team(ServerLevel level) {
        ChatFormatting color = outlineColor();
        Scoreboard sb = level.getScoreboard();
        String name = TEAM_PREFIX + color.getId();
        PlayerTeam team = sb.getPlayerTeam(name);
        if (team == null) team = sb.addPlayerTeam(name);
        if (team.getColor() != color) team.setColor(color);
        return team;
    }

    /** Called when a simulated mob leaves the world so the scoreboard doesn't clog with dead mobs. */
    public static void leaveTeam(ServerLevel level, Entity mob) {
        Scoreboard sb = level.getScoreboard();
        PlayerTeam team = sb.getPlayersTeam(mob.getStringUUID());
        if (team != null && team.getName().startsWith(TEAM_PREFIX)) sb.removePlayerFromTeam(mob.getStringUUID(), team);
    }

}
