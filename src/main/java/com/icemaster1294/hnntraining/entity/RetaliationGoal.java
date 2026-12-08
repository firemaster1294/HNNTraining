package com.icemaster1294.hnntraining.entity;

import com.icemaster1294.hnntraining.TrainingConfig;
import com.icemaster1294.hnntraining.wave.TrainingKeys;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Lets a passive mob chase and bite its target instead of fleeing: land animals path to it, fish swim at it, squid
 * jet towards it and bats flutter at it. The bite uses the mob's attack damage attribute; how often it bites is
 * passiveAttackFrequency.
 */
public class RetaliationGoal extends Goal {
    private final Mob mob;
    private int attackCooldown;
    private int repath;

    public RetaliationGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        LivingEntity target = mob.getTarget();
        return target != null && target.isAlive()
            && mob.level().getGameTime() >= mob.getPersistentData().getLong(TrainingKeys.HOLD_UNTIL); // some mobs wait a moment first
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
    }

    @Override
    public void tick() {
        LivingEntity target = mob.getTarget();
        if (target == null) return;
        mob.getLookControl().setLookAt(target, 30.0f, 30.0f);
        boolean pathNow = --repath <= 0; // walkers ask for a fresh path every 10 ticks
        if (pathNow) repath = 10;
        ChaseMovement.steer(mob, target.position().add(0, target.getBbHeight() * 0.5, 0), ChaseMovement.CHASE_SPEED, pathNow);

        if (attackCooldown > 0) attackCooldown--;
        double reach = mob.getBbWidth() * 2.0 + target.getBbWidth();
        if (attackCooldown <= 0 && mob.distanceToSqr(target) <= reach * reach && mob.hasLineOfSight(target)) {
            attackCooldown = Math.max(1, (int) Math.round(20.0 / TrainingConfig.PASSIVE_ATTACK_FREQUENCY.get()));
            mob.swing(InteractionHand.MAIN_HAND);
            mob.doHurtTarget(target);
        }
    }
}
