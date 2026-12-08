package com.icemaster1294.hnntraining.entity;

import com.icemaster1294.hnntraining.TrainingConfig;
import com.icemaster1294.hnntraining.wave.TrainingKeys;
import com.icemaster1294.hnntraining.wave.WaveSpawner;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;

/**
 * Every tick there is a small chance (systemGlitchTeleportChance) that the glitch blinks to a random spot a couple of
 * blocks from its target, as long as it is at least systemGlitchTeleportMinDistance away. After a teleport it waits
 * systemGlitchTeleportDelay ticks. Never leaves the arena it belongs to.
 */
public class GlitchTeleportGoal extends Goal {
    private final SystemGlitchEntity glitch;
    private int cooldown;

    public GlitchTeleportGoal(SystemGlitchEntity glitch) {
        this.glitch = glitch;
    }

    @Override
    public boolean canUse() {
        LivingEntity target = glitch.getTarget();
        return TrainingConfig.SYSTEM_GLITCH_TELEPORT_CHANCE.get() > 0 && target != null && target.isAlive();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void stop() {
        cooldown = 0;
    }

    @Override
    public void tick() {
        if (cooldown > 0) cooldown--;
        LivingEntity target = glitch.getTarget();
        if (target == null || cooldown > 0 || !(glitch.level() instanceof ServerLevel level)) return;
        if (glitch.getRandom().nextDouble() >= TrainingConfig.SYSTEM_GLITCH_TELEPORT_CHANCE.get()) return;
        double min = TrainingConfig.SYSTEM_GLITCH_TELEPORT_MIN_DISTANCE.get();
        if (target.distanceToSqr(glitch) < min * min) return;

        int radius = TrainingConfig.SYSTEM_GLITCH_TELEPORT_RADIUS.get();
        for (int attempt = 0; attempt < 6; attempt++) {
            double x = target.getX() + (glitch.getRandom().nextInt(radius * 2 + 1) - radius);
            double z = target.getZ() + (glitch.getRandom().nextInt(radius * 2 + 1) - radius);
            double y = target.getY();
            if (WaveSpawner.isConfined(glitch) && !WaveSpawner.insideArena(glitch, x, y, z)) continue;
            if (!level.noCollision(glitch, glitch.getBoundingBox().move(x - glitch.getX(), y - glitch.getY(), z - glitch.getZ()))) continue;
            level.sendParticles(ParticleTypes.PORTAL, glitch.getX(), glitch.getY() + 1.0, glitch.getZ(), 24, 0.3, 0.6, 0.3, 0.5);
            glitch.moveTo(x, y, z, glitch.getYRot(), glitch.getXRot());
            glitch.getNavigation().stop();
            level.sendParticles(ParticleTypes.PORTAL, x, y + 1.0, z, 24, 0.3, 0.6, 0.3, 0.5);
            level.playSound(null, x, y, z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1.0f, 0.6f);
            cooldown = TrainingConfig.SYSTEM_GLITCH_TELEPORT_DELAY.get();
            return;
        }
    }
}
