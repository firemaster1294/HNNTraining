package com.icemaster1294.hnntraining.wave;

import com.icemaster1294.hnntraining.wave.TrainingSet.DropEntry;
import com.icemaster1294.hnntraining.wave.TrainingSet.EffectEntry;
import com.icemaster1294.hnntraining.wave.TrainingSet.EnemyEntry;
import com.icemaster1294.hnntraining.wave.TrainingSet.RiderEntry;
import com.icemaster1294.hnntraining.wave.TrainingSet.WaveEntry;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.EntityType;

import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads jsons. Files are indexed by their "source_enemy_model" field,
 * not by file name, so datapacks can override a mob by providing another file with the same source.
 */
public class TrainingWaveManager extends SimpleJsonResourceReloadListener {
    // Order matters: static fields initialize top to bottom, and INSTANCE's constructor needs GSON already set.
    private static final Gson GSON = new GsonBuilder().create();
    private static final Logger LOG = LogUtils.getLogger();
    public static final TrainingWaveManager INSTANCE = new TrainingWaveManager();

    private Map<ResourceLocation, TrainingSet> sets = Map.of();

    private TrainingWaveManager() {
        super(GSON, "training_waves");
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager rm, ProfilerFiller profiler) {
        Map<ResourceLocation, TrainingSet> out = new HashMap<>();
        for (var e : files.entrySet()) {
            try {
                TrainingSet set = parse(e.getValue().getAsJsonObject());
                out.put(set.source(), set);
            } catch (Exception ex) {
                LOG.error("[hnntraining] Failed to parse wave file {}: {}", e.getKey(), ex.toString());
            }
        }
        this.sets = out;
        LOG.info("[hnntraining] Loaded {} training wave files", out.size());
    }

    public TrainingSet get(ResourceLocation mob) {
        return sets.get(mob);
    }

    /** The file used for mobs without waves of their own; its enemy "hnntraining:self" is the model's mob. */
    public static final ResourceLocation DEFAULT_ID = new ResourceLocation("hnntraining", "default");
    private static final ResourceLocation SELF = new ResourceLocation("hnntraining", "self");

    /** Waves for a mob: its own file, else default.json, else (if that is missing too) a generated set. */
    public List<WaveEntry> wavesFor(ResourceLocation mob, String tier, int tierIndex) {
        TrainingSet set = sets.get(mob);
        List<WaveEntry> own = set == null ? null : set.wavesFor(tier);
        if (own != null) return own;
        List<WaveEntry> template = defaultWaves(tier);
        if (template == null) return fallback(mob, tierIndex);
        List<WaveEntry> out = new ArrayList<>();
        for (WaveEntry w : template) {
            List<EnemyEntry> enemies = new ArrayList<>();
            for (EnemyEntry e : w.enemies()) {
                enemies.add(!SELF.equals(e.enemy()) ? e : new EnemyEntry(mob, e.weapon(), e.healthMultiplier(), e.armour(), e.effects(),
                    e.amount(), e.chance(), e.delay(), e.drops(), e.rider()));
            }
            out.add(new WaveEntry(w.after(), w.delay(), enemies));
        }
        return out;
    }

    private List<WaveEntry> defaultWaves(String tier) {
        TrainingSet def = sets.get(DEFAULT_ID);
        return def == null ? null : def.wavesFor(tier);
    }

    /**
     * Whether the pedestal's Abort button works for this fight. Set per tier (or per file) with "allow-abort" in the JSON.
     * Mobs without a file use default.json (or, without it, generated waves that allow it except for the last upgrade).
     */
    public boolean allowAbort(ResourceLocation mob, String tier, int tierIndex) {
        TrainingSet set = sets.get(mob);
        if (set != null && set.wavesFor(tier) != null) return set.allowAbort(tier);
        TrainingSet def = sets.get(DEFAULT_ID);
        if (def != null && def.wavesFor(tier) != null) return def.allowAbort(tier);
        return tierIndex < 3;
    }

    /** Whether a model of this mob at this tier may take the "challenge undefeated mobs" fight (the wave file can forbid it). */
    public boolean allowChallenge(ResourceLocation mob, String tier) {
        TrainingSet set = sets.get(mob);
        return set == null || set.allowChallenge(tier);
    }

    /** Mobs that live in water: their arena needs 2 blocks of water under it instead of a solid floor. */
    public static final TagKey<EntityType<?>> AQUATIC_TAG = TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation("hnntraining", "aquatic"));

public static boolean isAquatic(ResourceLocation mob) {
    return BuiltInRegistries.ENTITY_TYPE.getOptional(mob).map(type -> type.is(AQUATIC_TAG)).orElse(false);
}

    // parse the files

    private static TrainingSet parse(JsonObject root) {
        ResourceLocation source = new ResourceLocation(GsonHelper.getAsString(root, "source_enemy_model"));
        List<WaveEntry> defaults = parseWaves(GsonHelper.getAsJsonArray(root, "waves", new JsonArray()));
        boolean defaultAbort = readAllowAbort(root, true);
        boolean defaultChallenge = !root.has("allowChallenge") || GsonHelper.getAsBoolean(root, "allowChallenge");
        Map<String, List<WaveEntry>> perTier = new HashMap<>();
        Map<String, Boolean> perTierAbort = new HashMap<>();
        Map<String, Boolean> perTierChallenge = new HashMap<>();
        for (var t : GsonHelper.getAsJsonObject(root, "tiers", new JsonObject()).entrySet()) {
            JsonObject body = t.getValue().getAsJsonObject();
            perTier.put(t.getKey(), parseWaves(GsonHelper.getAsJsonArray(body, "waves")));
            perTierAbort.put(t.getKey(), readAllowAbort(body, defaultAbort));
            perTierChallenge.put(t.getKey(), body.has("allowChallenge") ? GsonHelper.getAsBoolean(body, "allowChallenge") : defaultChallenge);
        }
        return new TrainingSet(source, defaults, perTier, defaultAbort, perTierAbort, defaultChallenge, perTierChallenge);
    }

    /** Reads "allow-abort" (or "allow_abort"). */
    private static boolean readAllowAbort(JsonObject obj, boolean fallback) {
        if (obj.has("allowAbort")) return GsonHelper.getAsBoolean(obj, "allowAbort");
        if (obj.has("allow-abort")) return GsonHelper.getAsBoolean(obj, "allow-abort");
        if (obj.has("allow_abort")) return GsonHelper.getAsBoolean(obj, "allow_abort");
        return fallback;
    }

    private static List<WaveEntry> parseWaves(JsonArray arr) {
        List<WaveEntry> waves = new ArrayList<>();
        for (JsonElement el : arr) {
            JsonObject w = el.getAsJsonObject();
            boolean after = !"with".equalsIgnoreCase(GsonHelper.getAsString(w, "trigger", "after"));
            int delay = GsonHelper.getAsInt(w, "delay", 0);
            List<EnemyEntry> enemies = new ArrayList<>();
            for (JsonElement ee : GsonHelper.getAsJsonArray(w, "enemies", new JsonArray())) {
                enemies.add(parseEnemy(ee.getAsJsonObject()));
            }
            waves.add(new WaveEntry(after, delay, enemies));
        }
        return waves;
    }

    private static EnemyEntry parseEnemy(JsonObject o) {
        ResourceLocation enemy = new ResourceLocation(GsonHelper.getAsString(o, "enemy"));
        String weaponStr = GsonHelper.getAsString(o, "weapon", "");
        ResourceLocation weapon = (weaponStr.isEmpty() || weaponStr.equals("as_applicable")) ? null : new ResourceLocation(weaponStr);
        double hm = GsonHelper.getAsDouble(o, "health_multiplier", 1.0);
        int amount = Math.max(1, GsonHelper.getAsInt(o, "amount", 1));
        double chance = GsonHelper.getAsDouble(o, "chance", 1.0);
        chance = Math.max(0.0, Math.min(1.0, chance)); // a decimal from 0 to 1
        int delay = GsonHelper.getAsInt(o, "delay", 0);

        List<ResourceLocation> armour = new ArrayList<>();
        for (JsonElement a : GsonHelper.getAsJsonArray(o, "armour", new JsonArray())) armour.add(new ResourceLocation(a.getAsString()));

        List<EffectEntry> effects = new ArrayList<>();
        for (JsonElement fx : GsonHelper.getAsJsonArray(o, "potion_effects", new JsonArray())) {
            if (fx.isJsonPrimitive()) {
                effects.add(new EffectEntry(new ResourceLocation(fx.getAsString()), 0, -1));
            } else {
                JsonObject f = fx.getAsJsonObject();
                effects.add(new EffectEntry(new ResourceLocation(GsonHelper.getAsString(f, "effect")),
                    GsonHelper.getAsInt(f, "amplifier", 0), GsonHelper.getAsInt(f, "duration", -1)));
            }
        }

        List<DropEntry> drops = new ArrayList<>();
        for (JsonElement d : GsonHelper.getAsJsonArray(o, "drops", new JsonArray())) {
            JsonObject dj = d.getAsJsonObject();
            drops.add(new DropEntry(new ResourceLocation(GsonHelper.getAsString(dj, "item")), Math.max(1, GsonHelper.getAsInt(dj, "count", 1))));
        }
        RiderEntry rider = null;
        if (o.has("rider")) {
            JsonObject r = GsonHelper.getAsJsonObject(o, "rider");
            String riderWeapon = GsonHelper.getAsString(r, "weapon", "");
            rider = new RiderEntry(new ResourceLocation(GsonHelper.getAsString(r, "enemy")), GsonHelper.getAsBoolean(r, "baby", false),
                riderWeapon.isEmpty() ? null : new ResourceLocation(riderWeapon));
        }
        return new EnemyEntry(enemy, weapon, hm, armour, effects, amount, chance, delay, drops, rider);
    }

    // fallback option

    /** 3-5 waves, 5-10 enemies per wave, scaling with tier. Used when no JSON exists for a mob. */
    static List<WaveEntry> fallback(ResourceLocation mob, int tierIndex) {
        int t = Math.max(0, Math.min(3, tierIndex));
        int waveCount = 3 + (t + 1) / 2;
        List<WaveEntry> waves = new ArrayList<>();
        for (int w = 0; w < waveCount; w++) {
            int amount = (Math.min(10, 5 + t + w) + 1) / 2;
            List<EffectEntry> fx = new ArrayList<>();
            if (t >= 2 && w >= 1) fx.add(new EffectEntry(new ResourceLocation("minecraft:speed"), 0, -1));
            if (t >= 3 && w >= 2) fx.add(new EffectEntry(new ResourceLocation("minecraft:strength"), 0, -1));
            EnemyEntry e = new EnemyEntry(mob, null, 1.0 + 0.2 * t + 0.05 * w, List.of(), fx, amount, 1.0, 0, List.of());
            waves.add(new WaveEntry(true, w == 0 ? 40 : 60, List.of(e)));
        }
        return waves;
    }
}
