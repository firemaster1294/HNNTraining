package com.icemaster1294.hnntraining.wave;

import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;

/**
 * One parsed wave file. {@code defaultWaves} is the top-level "waves" array; {@code tierWaves} holds optional
 * per-tier overrides keyed by the model's current tier name ("faulty", "basic", ...). "allow-abort" may be set at the
 * top level (default for the file) and/or inside a tier (overrides the default for that tier); it defaults to true.
 */
public record TrainingSet(ResourceLocation source, List<WaveEntry> defaultWaves, Map<String, List<WaveEntry>> tierWaves,
                          boolean defaultAllowAbort, Map<String, Boolean> tierAllowAbort,
                          boolean defaultAllowChallenge, Map<String, Boolean> tierAllowChallenge) {

    public record WaveEntry(boolean after, int delay, List<EnemyEntry> enemies) {}

    public record EnemyEntry(ResourceLocation enemy, ResourceLocation weapon, double healthMultiplier,
                             List<ResourceLocation> armour, List<EffectEntry> effects,
                             int amount, double chance, int delay, List<DropEntry> drops, RiderEntry rider) {
        public EnemyEntry(ResourceLocation enemy, ResourceLocation weapon, double healthMultiplier, List<ResourceLocation> armour,
                          List<EffectEntry> effects, int amount, double chance, int delay, List<DropEntry> drops) {
            this(enemy, weapon, healthMultiplier, armour, effects, amount, chance, delay, drops, null);
        }
    }

    /** A mob that rides each spawned enemy (jockeys, skeleton horsemen): "rider": {"enemy": ..., "baby": true, "weapon": ...}. */
    public record RiderEntry(ResourceLocation enemy, boolean baby, ResourceLocation weapon) {}

    public record EffectEntry(ResourceLocation id, int amplifier, int duration) {}

    public record DropEntry(ResourceLocation item, int count) {}

    /** Waves to use for a model that is currently at {@code tier}, or null if this file has none. */
    public List<WaveEntry> wavesFor(String tier) {
        List<WaveEntry> specific = tierWaves.get(tier);
        if (specific != null && !specific.isEmpty()) return specific;
        return defaultWaves.isEmpty() ? null : defaultWaves;
    }

    /** Whether a model at {@code tier} may take the challenge ("allowChallenge" in the JSON, default true). */
    public boolean allowChallenge(String tier) {
        return tierAllowChallenge.getOrDefault(tier, defaultAllowChallenge);
    }

    /** Whether a fight for a model at {@code tier} may be aborted from the pedestal. */
    public boolean allowAbort(String tier) {
        return tierAllowAbort.getOrDefault(tier, defaultAllowAbort);
    }
}
