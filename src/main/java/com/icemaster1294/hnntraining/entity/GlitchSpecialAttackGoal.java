package com.icemaster1294.hnntraining.entity;

import com.icemaster1294.hnntraining.TrainingConfig;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * The glitch's rare special attacks, borrowed from other mobs: the Guardian's laser (a charged beam of magic damage)
 * and the Warden's sonic boom (armour-ignoring damage and a hard knockback). Every {@link #ROLL_PERIOD} ticks, while
 * it has a target in sight, the glitch rolls systemGlitchSpecialAttackChance (0 - 1) for starting one.
 */
public class GlitchSpecialAttackGoal extends Goal {
    private static final int ROLL_PERIOD = 40;
    private static final double MIN_RANGE = 3.0, MAX_RANGE = 16.0;

    private final SystemGlitchEntity glitch;
    private long nextRoll;
    private int charge;
    private boolean laser;

    public GlitchSpecialAttackGoal(SystemGlitchEntity glitch) {
        this.glitch = glitch;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        long now = glitch.level().getGameTime();
        if (now < nextRoll) return false;
        nextRoll = now + ROLL_PERIOD;
        double chance = TrainingConfig.SYSTEM_GLITCH_SPECIAL_CHANCE.get();
        LivingEntity target = glitch.getTarget();
        if (chance <= 0 || target == null || !target.isAlive() || !glitch.hasLineOfSight(target)) return false;
        double dist = glitch.distanceTo(target);
        return dist >= MIN_RANGE && dist <= MAX_RANGE && glitch.getRandom().nextDouble() < chance;
    }

    @Override
    public boolean canContinueToUse() {
        LivingEntity target = glitch.getTarget();
        return charge > 0 && target != null && target.isAlive();
    }

    @Override
    public void start() {
        laser = glitch.getRandom().nextBoolean();
        charge = laser ? 40 : 25;
        glitch.getNavigation().stop();
        glitch.playSound(laser ? SoundEvents.GUARDIAN_ATTACK : SoundEvents.WARDEN_SONIC_CHARGE, 2.0f, 1.0f);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        LivingEntity target = glitch.getTarget();
        if (target == null) return;
        glitch.getLookControl().setLookAt(target, 60.0f, 60.0f);
        charge--;
        if (laser && glitch.level() instanceof ServerLevel level && charge % 2 == 0) { // the beam builds up towards the target
            Vec3 from = glitch.getEyePosition();
            Vec3 to = target.getEyePosition().subtract(from);
            int steps = (int) Math.min(24, Math.ceil(to.length() * 2));
            double reach = 1.0 - charge / 40.0;
            for (int i = 1; i <= steps; i++) {
                Vec3 p = from.add(to.scale(reach * i / steps));
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.x, p.y, p.z, 1, 0, 0, 0, 0);
            }
        }
        if (charge <= 0) fire(target);
    }

    @Override
    public void stop() {
        charge = 0;
        nextRoll = glitch.level().getGameTime() + ROLL_PERIOD;
    }

    private void fire(LivingEntity target) {
        if (!(glitch.level() instanceof ServerLevel level) || !glitch.hasLineOfSight(target)) return;
        double scale = glitch.getTierFactor();
        Vec3 from = glitch.getEyePosition();
        Vec3 toTarget = target.getEyePosition().subtract(from);
        Vec3 dir = toTarget.normalize();
        if (laser) {
            level.playSound(null, target.blockPosition(), SoundEvents.GUARDIAN_ATTACK, SoundSource.HOSTILE, 1.5f, 1.4f);
            if (target.hurt(level.damageSources().indirectMagic(glitch, glitch), (float) (6.0 * scale))) glitch.inflictGlitchEffect(target);
        } else {
            for (int i = 1; i < Mth.floor(toTarget.length()) + 7; i++) {
                Vec3 p = from.add(dir.scale(i));
                level.sendParticles(ParticleTypes.SONIC_BOOM, p.x, p.y, p.z, 1, 0, 0, 0, 0);
            }
            level.playSound(null, glitch.blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 3.0f, 1.0f);
            if (target.hurt(level.damageSources().sonicBoom(glitch), (float) (10.0 * scale))) {
                double vertical = 0.5 * (1.0 - target.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE));
                double horizontal = 2.5 * (1.0 - target.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE));
                target.push(dir.x * horizontal, dir.y * vertical, dir.z * horizontal);
                target.hurtMarked = true;
                glitch.inflictGlitchEffect(target);
            }
        }
    }
}
