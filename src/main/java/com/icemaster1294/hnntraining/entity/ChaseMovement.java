package com.icemaster1294.hnntraining.entity;

import com.icemaster1294.hnntraining.TrainingConfig;
import com.icemaster1294.hnntraining.wave.WaveSpawner;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ambient.Bat;
import net.minecraft.world.entity.animal.Squid;
import net.minecraft.world.phys.Vec3;

/** How a mob of any kind moves towards a point: squid jet, bats flutter, swimmers swim, walkers path. Shared by the chase and flank goals. */
final class ChaseMovement {
    /** Speed multiplier of a normal chase; flanking uses a fraction of it. */
    static final double CHASE_SPEED = 1.3;

    private ChaseMovement() {}

    /** Heads for {@code to}. {@code repath} says whether walkers may ask for a new path now (every few ticks is enough). */
    static void steer(Mob mob, Vec3 to, double speed, boolean repath) {
        Vec3 delta = to.subtract(mob.position().add(0, mob.getBbHeight() * 0.5, 0));
        double scale = speed / CHASE_SPEED * (WaveSpawner.isPassive(mob) ? TrainingConfig.PASSIVE_SPEED.get() : 1.0);
        if (mob instanceof Squid squid) {
            if (delta.lengthSqr() > 1.0E-4) {
                Vec3 dir = delta.normalize().scale(0.2 * scale);
                squid.setMovementVector((float) dir.x, (float) dir.y, (float) dir.z);
            }
        } else if (mob instanceof Bat) {
            if (delta.lengthSqr() > 1.0E-4) mob.setDeltaMovement(mob.getDeltaMovement().add(delta.normalize().scale(0.05 * scale)));
        } else if (mob.isInWaterOrBubble()) { // swimmers go straight at it
            mob.getMoveControl().setWantedPosition(to.x, to.y, to.z, speed * 1.25);
        } else if (repath && !mob.getNavigation().moveTo(to.x, to.y, to.z, speed)) {
            mob.getMoveControl().setWantedPosition(to.x, to.y, to.z, speed * 1.25);
        }
    }
}
