package com.icemaster1294.hnntraining.entity;

import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * A water mob at the surface leaps out of the water towards a target it cannot reach by swimming (the target stands on dry
 * ground or on the pedestal); once stranded on dry land it keeps hopping towards the target. It takes no control of the
 * mob, so chasing and biting carry on as usual.
 */
public class AquaticLeapGoal extends Goal {
    private final Mob mob;
    private int cooldown;

    public AquaticLeapGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.noneOf(Flag.class));
    }

    @Override
    public boolean canUse() {
        if (cooldown > 0) {
            cooldown--;
            return false;
        }
        LivingEntity target = mob.getTarget();
        if (target == null || !target.isAlive()) return false;
        if (!mob.isInWater()) return mob.onGround(); // stranded on dry land: keep hopping towards the player
        if (mob.level().getFluidState(mob.blockPosition().above()).is(FluidTags.WATER)) return false; // only from the top water block
        boolean dry = !target.isInWater() || target.getY() > mob.getY() + 1.0;
        double dx = target.getX() - mob.getX(), dz = target.getZ() - mob.getZ();
        return dry && dx * dx + dz * dz <= 7.0 * 7.0;
    }

    @Override
    public boolean canContinueToUse() {
        return false;
    }

    @Override
    public void start() {
        LivingEntity target = mob.getTarget();
        if (target == null) return;
        boolean land = !mob.isInWater();
        Vec3 flat = new Vec3(target.getX() - mob.getX(), 0, target.getZ() - mob.getZ());
        flat = flat.lengthSqr() < 1.0E-4 ? Vec3.ZERO : flat.normalize().scale(land ? 0.3 : 0.45);
        double up = land ? 0.4 : Math.min(0.9, 0.55 + Math.max(0.0, target.getY() - mob.getY()) * 0.12);
        mob.setDeltaMovement(flat.x, up, flat.z);
        mob.getLookControl().setLookAt(target, 60.0f, 60.0f);
        cooldown = land ? 8 + mob.getRandom().nextInt(8) : 30 + mob.getRandom().nextInt(20);
    }
}
