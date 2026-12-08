package com.icemaster1294.hnntraining.entity;

import com.icemaster1294.hnntraining.TrainingConfig;
import com.icemaster1294.hnntraining.TrainingPedestalBE;
import com.icemaster1294.hnntraining.wave.TrainingKeys;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Takes a longer way round to the player: a waypoint to one side such that the route mob -> waypoint -> player is flankAmount
 * longer than the straight line (0.3 = 30% longer), walked at flankSpeedMultiplier. After the mob has hit the player, it
 * flanks again whenever the player gets more than flankRepositionTrigger blocks away. Only mobs picked by flankChance have it.
 */
public class FlankGoal extends Goal {
    private static final int GIVE_UP_TICKS = 160;
    private static final double FIRST_FLANK_DISTANCE = 8.0;
    private final Mob mob;
    private final BlockPos center;
    private boolean done;
    private int ticks;
    private Vec3 waypoint = Vec3.ZERO;

    public FlankGoal(Mob mob, BlockPos center) {
        this.mob = mob;
        this.center = center;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        LivingEntity target = mob.getTarget();
        if (target == null || !target.isAlive() || mob.level().getGameTime() < mob.getPersistentData().getLong(TrainingKeys.HOLD_UNTIL)) return false;
        double distance = mob.distanceTo(target);
        if (done) { // flanked before: again only after a hit, once the player has got away
            if (!mob.getPersistentData().getBoolean(TrainingKeys.FLANK_HIT) || distance <= TrainingConfig.FLANK_REPOSITION_TRIGGER.get()) return false;
            done = false;
            mob.getPersistentData().putBoolean(TrainingKeys.FLANK_HIT, false);
            return true;
        }
        return distance > FIRST_FLANK_DISTANCE;
    }

    @Override
    public void start() {
        ticks = 0;
        LivingEntity target = mob.getTarget();
        Vec3 from = mob.position(), to = target.position();
        Vec3 line = new Vec3(to.x - from.x, 0, to.z - from.z);
        double d = line.length();
        // an isosceles detour: both legs are (1 + flankAmount) * d / 2 long, so the waypoint stands h to the side of the midpoint
        double leg = (1.0 + TrainingConfig.FLANK_AMOUNT.get()) * d / 2.0;
        double h = Math.sqrt(Math.max(0.0, leg * leg - d * d / 4.0));
        Vec3 side = new Vec3(-line.z, 0, line.x).normalize().scale(mob.getRandom().nextBoolean() ? h : -h);
        double x = (from.x + to.x) / 2.0 + side.x, z = (from.z + to.z) / 2.0 + side.z;
        if (!TrainingConfig.FLANK_MOBS_LEAVE_ARENA.get()) { // stay inside the arena
            double r = TrainingPedestalBE.ARENA_RADIUS - 1.0;
            x = Mth.clamp(x, center.getX() + 0.5 - r, center.getX() + 0.5 + r);
            z = Mth.clamp(z, center.getZ() + 0.5 - r, center.getZ() + 0.5 + r);
        }
        waypoint = new Vec3(x, from.y, z);
        allowLeavingArena(10);
    }

    @Override
    public boolean canContinueToUse() {
        LivingEntity target = mob.getTarget();
        return target != null && target.isAlive() && ticks < GIVE_UP_TICKS
            && mob.distanceToSqr(waypoint) > 2.5 * 2.5 && mob.distanceToSqr(target) > 3.0 * 3.0;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        ticks++;
        allowLeavingArena(10);
        mob.getLookControl().setLookAt(waypoint.x, waypoint.y, waypoint.z);
        ChaseMovement.steer(mob, waypoint, TrainingConfig.FLANK_SPEED.get() * ChaseMovement.CHASE_SPEED, ticks % 10 == 1);
    }

    @Override
    public void stop() {
        done = true;
        allowLeavingArena(100); // a few seconds to attack from behind before the arena holds it again
        mob.getNavigation().stop();
    }

    private void allowLeavingArena(int ticksFromNow) {
        mob.getPersistentData().putLong(TrainingKeys.FLANK_FREE_UNTIL, mob.level().getGameTime() + ticksFromNow);
    }
}
