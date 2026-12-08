package com.icemaster1294.hnntraining.compat;

import dev.shadowsoffire.hostilenetworks.data.CachedModel;
import dev.shadowsoffire.hostilenetworks.data.DataModel;
import dev.shadowsoffire.hostilenetworks.data.ModelTier;
import dev.shadowsoffire.hostilenetworks.item.DataModelItem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/**
 * "Upgrade available" bookkeeping for data models.
 *
 * HNN derives a model's tier from its data count, so a model that has earned enough kills would upgrade by itself.
 * Instead, once a kill pushes a model over a tier boundary we clamp its data to (boundary - 1) and set a READY flag
 * on the stack. Only the Training Pedestal removes the flag and moves the model to the next tier.
 */
public final class ModelProgress {
    public static final String ROOT = "hnntraining";
    private static final String READY_TIER = "ReadyTier"; // tier ordinal the model may be upgraded FROM
    private static final String LAST_TIER = "Tier";       // tier ordinal seen before the latest kill

    /**
     * CHALLENGE is never returned by {@link #status}; the pedestal uses it for a model that has too few kills but is
     * allowed to take the "challenge undefeated mobs" fight (it depends on a config value). Keep it last: ordinals are synced.
     */
    public enum Status { NO_MODEL, NEEDS_KILLS, READY, MAX_TIER, CHALLENGE }

    private ModelProgress() {}

    public static Status status(ItemStack stack) {
        DataModel m = HnnBridge.model(stack);
        if (m == null) return Status.NO_MODEL;
        if (HnnBridge.tier(stack) == ModelTier.SELF_AWARE) return Status.MAX_TIER;
        return isReady(stack) ? Status.READY : Status.NEEDS_KILLS;
    }

    public static boolean isReady(ItemStack stack) {
        DataModel m = HnnBridge.model(stack);
        if (m == null) return false;
        CompoundTag root = stack.getTagElement(ROOT);
        if (root == null || !root.contains(READY_TIER)) return false;
        ModelTier tier = ModelTier.getByData(m, DataModelItem.getData(stack));
        return tier != ModelTier.SELF_AWARE && root.getInt(READY_TIER) == tier.ordinal();
    }

    /** Kills still needed for the next tier, or -1 if unknown (e.g. kill training disabled). */
    public static int killsNeeded(ItemStack stack) {
        CachedModel cm = new CachedModel(stack, 0);
        if (!cm.isValid() || cm.getDataPerKill() <= 0) return -1;
        return cm.getKillsNeeded();
    }

    /** Called BEFORE HNN processes a kill: remember the tier each model is at. Returns true if the stack changed. */
    public static boolean recordTier(ItemStack stack) {
        if (HnnBridge.model(stack) == null) return false;
        CompoundTag root = stack.getTagElement(ROOT);
        if (root != null && root.contains(READY_TIER)) return false;
        int tier = HnnBridge.tierIndex(stack);
        if (root != null && root.contains(LAST_TIER) && root.getInt(LAST_TIER) == tier) return false;
        stack.getOrCreateTagElement(ROOT).putInt(LAST_TIER, tier);
        return true;
    }

    /** Called AFTER HNN processes a kill: if a tier boundary was crossed, hold the model at "upgrade available". */
    public static boolean enforce(ItemStack stack) {
        DataModel m = HnnBridge.model(stack);
        if (m == null) return false;
        CompoundTag root = stack.getTagElement(ROOT);
        int data = DataModelItem.getData(stack);
        ModelTier[] tiers = ModelTier.values();

        if (root != null && root.contains(READY_TIER)) {
            ModelTier ready = tiers[Mth.clamp(root.getInt(READY_TIER), 0, tiers.length - 1)];
            if (ready == ModelTier.SELF_AWARE || data < m.getTierData(ready)) {
                clearReady(stack); // data was lowered by something else; no longer ready
                return true;
            }
            int cap = m.getTierData(ready.next()) - 1;
            if (data > cap) {
                DataModelItem.setData(stack, cap);
                return true;
            }
            return false;
        }

        if (root != null && root.contains(LAST_TIER)) {
            ModelTier prev = tiers[Mth.clamp(root.getInt(LAST_TIER), 0, tiers.length - 1)];
            ModelTier now = ModelTier.getByData(m, data);
            if (prev != ModelTier.SELF_AWARE && now.ordinal() > prev.ordinal()) {
                stack.getOrCreateTagElement(ROOT).putInt(READY_TIER, prev.ordinal());
                DataModelItem.setData(stack, m.getTierData(prev.next()) - 1);
                return true;
            }
        }
        return false;
    }

    /** Back to the start of the current tier: all kills must be earned again. */
    public static void resetProgress(ItemStack stack) {
        DataModel m = HnnBridge.model(stack);
        if (m == null) return;
        DataModelItem.setData(stack, m.getTierData(HnnBridge.tier(stack)));
        afterTierChange(stack);
    }

    public static void afterTierChange(ItemStack stack) {
        clearReady(stack);
        stack.getOrCreateTagElement(ROOT).putInt(LAST_TIER, HnnBridge.tierIndex(stack));
    }

    private static void clearReady(ItemStack stack) {
        CompoundTag root = stack.getTagElement(ROOT);
        if (root != null) root.remove(READY_TIER);
    }
}
