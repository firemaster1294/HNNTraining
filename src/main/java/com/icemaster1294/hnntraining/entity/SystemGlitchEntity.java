package com.icemaster1294.hnntraining.entity;

import com.icemaster1294.hnntraining.TrainingConfig;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.UUID;

/**
 * The System Glitch: a fast, hard-hitting humanoid that teleports next to its target. Recreated from the glitched mob of
 * the Fabric Deep Mob Learning version (teleport towards a player, damage limiter per hit, immune to poison and wither,
 * cannot be ridden, never despawns). It can appear as an extra mob in the last wave of a fight (see TrainingConfig).
 */
public class SystemGlitchEntity extends Monster {
    private static final UUID TIER_DAMAGE_ID = UUID.fromString("3b0f8a54-6d1e-4a9c-9c52-6f0a1d7e5a11");
    private static final UUID TIER_HEALTH_ID = UUID.fromString("c41d2b7e-8f3a-4e60-b1a5-2d9e7c0f6b22");

    private double tierFactor = 1.0;

    /** x0.5 (Faulty) to x1.5 (Self-Aware); also scales the special attacks. */
    public double getTierFactor() {
        return tierFactor;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
            .add(Attributes.MAX_HEALTH, 100.0)
            .add(Attributes.ATTACK_DAMAGE, 12.0)
            .add(Attributes.ATTACK_KNOCKBACK, 0.5)
            .add(Attributes.MOVEMENT_SPEED, 0.34)
            .add(Attributes.FOLLOW_RANGE, 48.0)
            .add(Attributes.KNOCKBACK_RESISTANCE, 0.4);
    }

    public SystemGlitchEntity(EntityType<? extends SystemGlitchEntity> type, Level level) {
        super(type, level);
        this.xpReward = 0;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.0, true));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 16.0f));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        goalSelector.addGoal(1, new GlitchTeleportGoal(this));
        goalSelector.addGoal(1, new GlitchSpecialAttackGoal(this));
        targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    /**
     * Scales the glitch with the tier of the model being trained: x0.5 at Faulty up to x1.5 at Self-Aware, for both
     * attack damage and health (health also follows the systemGlitchHealthMultiplier config).
     */
    public void applyTier(int tierIndex) {
        tierFactor = 0.5 + 0.25 * Math.max(0, tierIndex);
        AttributeInstance damage = getAttribute(Attributes.ATTACK_DAMAGE);
        if (damage != null) {
            damage.removeModifier(TIER_DAMAGE_ID);
            damage.addPermanentModifier(new AttributeModifier(TIER_DAMAGE_ID, "hnntraining_tier_damage", tierFactor - 1.0, AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
        AttributeInstance health = getAttribute(Attributes.MAX_HEALTH);
        if (health != null) {
            health.removeModifier(TIER_HEALTH_ID);
            health.addPermanentModifier(new AttributeModifier(TIER_HEALTH_ID, "hnntraining_tier_health",
                tierFactor * TrainingConfig.SYSTEM_GLITCH_HEALTH_MULTIPLIER.get() - 1.0, AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
        setHealth(getMaxHealth());
    }

    /** Every normal attack that lands also gives the player a random effect. */
    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit && target instanceof LivingEntity living) inflictGlitchEffect(living);
        return hit;
    }

    private static final java.util.List<net.minecraft.world.effect.MobEffect> GLITCH_EFFECTS = java.util.List.of(
        MobEffects.MOVEMENT_SLOWDOWN, MobEffects.WEAKNESS, MobEffects.BLINDNESS, MobEffects.CONFUSION, MobEffects.DIG_SLOWDOWN,
        MobEffects.HUNGER, MobEffects.LEVITATION, MobEffects.DARKNESS, MobEffects.POISON);

    /** A random effect for 2 seconds at the base level, if systemGlitchAttackEffects is on. */
    public void inflictGlitchEffect(LivingEntity target) {
        if (!(target instanceof Player) || !TrainingConfig.SYSTEM_GLITCH_ATTACK_EFFECTS.get()) return;
        target.addEffect(new MobEffectInstance(GLITCH_EFFECTS.get(random.nextInt(GLITCH_EFFECTS.size())), 40, 0), this);
    }

    /** Each hit can take at most systemGlitchDamageLimit health (0 = no limit), so no single blow ends the fight. */
    @Override
    protected void actuallyHurt(DamageSource source, float amount) {
        double limit = TrainingConfig.SYSTEM_GLITCH_DAMAGE_LIMIT.get();
        if (limit > 0 && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) amount = (float) Math.min(amount, limit);
        super.actuallyHurt(source, amount);
    }

    @Override
    public boolean canBeAffected(MobEffectInstance effect) {
        return effect.getEffect() != MobEffects.POISON && effect.getEffect() != MobEffects.WITHER && super.canBeAffected(effect);
    }

    @Override
    public boolean startRiding(Entity entity, boolean force) {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide && random.nextInt(3) == 0) {
            level().addParticle(ParticleTypes.PORTAL, getRandomX(0.5), getRandomY() - 0.25, getRandomZ(0.5),
                (random.nextDouble() - 0.5) * 2.0, -random.nextDouble(), (random.nextDouble() - 0.5) * 2.0);
        }
    }
}
