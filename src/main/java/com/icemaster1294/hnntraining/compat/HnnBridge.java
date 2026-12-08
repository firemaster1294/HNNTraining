package com.icemaster1294.hnntraining.compat;

import dev.shadowsoffire.hostilenetworks.data.DataModel;
import dev.shadowsoffire.hostilenetworks.data.ModelTier;
import dev.shadowsoffire.hostilenetworks.item.DataModelItem;
import dev.shadowsoffire.hostilenetworks.item.DeepLearnerItem;
import net.minecraftforge.items.ItemStackHandler;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Thin wrapper over Hostile Neural Networks 5.3.3 (1.20 branch). */
public final class HnnBridge {
    private HnnBridge() {}

    public static boolean isModelItem(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof DataModelItem;
    }

    public static boolean isLearnerItem(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof DeepLearnerItem;
    }

    /** Data models held inside a Deep Learner, as copies, with the learner slot each came from. */
    public record Held(int slot, ItemStack model) {}

    public static List<Held> modelsInLearner(ItemStack learner) {
        List<Held> out = new ArrayList<>();
        if (!isLearnerItem(learner)) return out;
        ItemStackHandler handler = DeepLearnerItem.getItemHandler(learner);
        for (int i = 0; i < handler.getSlots(); i++) {
            ItemStack m = handler.getStackInSlot(i);
            if (model(m) != null) out.add(new Held(i, m.copy()));
        }
        return out;
    }

    /** Applies {@code action} to the model in one slot of a Deep Learner and saves it back into the learner's NBT. */
    public static boolean modifyModelInLearner(ItemStack learner, int slot, java.util.function.Consumer<ItemStack> action) {
        if (!isLearnerItem(learner)) return false;
        ItemStackHandler handler = DeepLearnerItem.getItemHandler(learner);
        if (slot < 0 || slot >= handler.getSlots()) return false;
        ItemStack m = handler.getStackInSlot(slot).copy();
        if (model(m) == null) return false;
        action.accept(m);
        handler.setStackInSlot(slot, m);
        DeepLearnerItem.saveItems(learner, handler);
        return true;
    }

    /** The bound data model on this stack, or null. */
    public static DataModel model(ItemStack stack) {
        if (!isModelItem(stack)) return null;
        DynamicHolder<DataModel> holder = DataModelItem.getStoredModel(stack);
        return holder.isBound() ? holder.get() : null;
    }

    public static Component modelName(ItemStack stack) {
        DataModel m = model(stack);
        return m == null ? Component.empty() : m.name();
    }

    /** The model's main mob followed by its variants, at most four. */
    public static List<ResourceLocation> mobs(ItemStack stack) {
        DataModel m = model(stack);
        if (m == null) return List.of();
        Set<ResourceLocation> out = new LinkedHashSet<>();
        add(out, m.type());
        for (EntityType<?> t : m.subtypes()) add(out, t);
        List<ResourceLocation> list = new ArrayList<>(out);
        return list.size() > 4 ? new ArrayList<>(list.subList(0, 4)) : list;
    }

    /** The model's own mob (not a variant), or null. */
    public static ResourceLocation primaryMob(ItemStack stack) {
        List<ResourceLocation> m = mobs(stack);
        return m.isEmpty() ? null : m.get(0);
    }

    private static void add(Set<ResourceLocation> out, EntityType<?> type) {
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(type);
        if (id != null) out.add(id);
    }

    public static ModelTier tier(ItemStack stack) {
        DataModel m = model(stack);
        return m == null ? ModelTier.FAULTY : ModelTier.getByData(m, DataModelItem.getData(stack));
    }

    /** Lower-case tier name used as the wave-file key: faulty, basic, advanced, superior, self_aware. */
    public static String tierName(ItemStack stack) {
        return tier(stack).name;
    }

    public static int tierIndex(ItemStack stack) {
        return tier(stack).ordinal();
    }

    /** Raises the model by exactly one tier and clears its "upgrade available" state. */
    public static void upgrade(ItemStack stack) {
        DataModel m = model(stack);
        if (m == null) throw new IllegalStateException("Stack is not a bound data model");
        ModelTier current = ModelTier.getByData(m, DataModelItem.getData(stack));
        if (current == ModelTier.SELF_AWARE) throw new IllegalStateException("Model is already at max tier");
        DataModelItem.setData(stack, m.getTierData(current.next()));
        ModelProgress.afterTierChange(stack);
    }
}
