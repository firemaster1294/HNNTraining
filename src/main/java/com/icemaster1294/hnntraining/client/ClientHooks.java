package com.icemaster1294.hnntraining.client;

import com.icemaster1294.hnntraining.HnnTraining;
import com.icemaster1294.hnntraining.compat.HnnBridge;
import com.icemaster1294.hnntraining.compat.ModelProgress;
import com.mojang.logging.LogUtils;
import dev.shadowsoffire.hostilenetworks.data.CachedModel;
import dev.shadowsoffire.hostilenetworks.gui.DeepLearnerScreen;
import dev.shadowsoffire.hostilenetworks.util.Color;
import dev.shadowsoffire.placebo.screen.TickableText;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Client-side display changes for models that are ready to upgrade. No mixins: events plus a little reflection. */
@Mod.EventBusSubscriber(modid = HnnTraining.MODID, value = Dist.CLIENT)
public final class ClientHooks {
    private static final Logger LOG = LogUtils.getLogger();
    private static final ResourceLocation HNN_HUD = new ResourceLocation("hostilenetworks", "deep_learner");

    private static final Map<Screen, TickableText> INSERTED = new WeakHashMap<>();
    private static Field textsField, modelsField, selectedField;
    private static boolean learnerPatchFailed;
    /** HNN draws these lines starting at x=49 inside a panel that ends around x=290. */
    private static final int LINE_LEFT = 49, LINE_RIGHT = 285;

    private ClientHooks() {}

    /** Hover text under a model that has enough kills. */
    @SubscribeEvent
    public static void tooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (!HnnBridge.isModelItem(stack) || !ModelProgress.isReady(stack)) return;
        fixDataCollected(stack, event.getToolTip());
        event.getToolTip().add(Component.translatable("gui.hnntraining.upgrade_available").withStyle(style -> style.withColor(Color.LIME)));
        event.getToolTip().add(Component.translatable("tooltip.hnntraining.use_pedestal").withStyle(ChatFormatting.GRAY));
    }

    /**
     * A ready model is held one data point short of the next tier so HNN does not upgrade it by itself, so HNN's
     * "Data Collected: 5/6" line would read one too low. Show the full amount instead (6/6).
     */
    private static void fixDataCollected(ItemStack stack, List<Component> tip) {
        for (int i = 0; i < tip.size(); i++) {
            if (tip.get(i).getContents() instanceof TranslatableContents tc && tc.getKey().equals("hostilenetworks.info.data")) {
                CachedModel cm = new CachedModel(stack, 0);
                if (!cm.isValid()) return;
                int max = cm.getNextTierData() - cm.getTierData();
                tip.set(i, Component.translatable("hostilenetworks.info.data",
                    Component.translatable("hostilenetworks.info.dprog", max, max).withStyle(ChatFormatting.GRAY)));
                return;
            }
        }
    }

    /** HNN's HUD is replaced by ReadyHud, which is the same apart from the ready text. */
    @SubscribeEvent
    public static void replaceHud(RenderGuiOverlayEvent.Pre event) {
        if (event.getOverlay().id().equals(HNN_HUD)) event.setCanceled(true);
    }

    /**
     * In the Deep Learner screen, swap "in N kills" for "Upgrade available" on a ready model. HNN builds that line in a
     * private list, so it is edited via reflection; if HNN's internals ever differ this switches itself off.
     */
    @SubscribeEvent
    public static void deepLearnerScreen(ScreenEvent.Render.Pre event) {
        if (learnerPatchFailed || !(event.getScreen() instanceof DeepLearnerScreen screen)) return;
        try {
            patch(screen);
        } catch (Throwable t) {
            learnerPatchFailed = true;
            LOG.warn("[hnntraining] Could not adjust the Deep Learner screen ({}); it will show HNN's kill count instead.", t.toString());
        }
    }

    @SuppressWarnings("unchecked")
    private static void patch(DeepLearnerScreen screen) throws ReflectiveOperationException {
        if (textsField == null) {
            textsField = field("texts");
            modelsField = field("models");
            selectedField = field("selectedModel");
        }
        List<TickableText> texts = (List<TickableText>) textsField.get(screen);
        CachedModel[] models = (CachedModel[]) modelsField.get(screen);
        int selected = selectedField.getInt(screen);
        if (selected < 0 || selected >= models.length) return;

        CachedModel model = models[selected];
        if (model == null || !model.isValid() || !ModelProgress.isReady(model.getSourceStack())) return;
        if (model.getTier() == model.getTier().next() || texts.size() < 2) return;

        TickableText ours = INSERTED.get(screen);
        if (ours != null && texts.contains(ours)) return; // already swapped

        // HNN ends this branch with: "Next Tier: " + tier name (same line), then " in N " + "kills" (ends the line).
        // Measure the line so far; "Upgrade available" stays on it when it fits, otherwise it starts a new line.
        net.minecraft.client.gui.Font font = Minecraft.getInstance().font;
        int used = 0;
        for (int i = texts.size() - 3; i >= 0; i--) {
            TickableText prev = texts.get(i);
            if (prev.causesNewLine()) break;
            used += prev.getWidth(font);
        }
        texts.remove(texts.size() - 1);
        texts.remove(texts.size() - 1);
        TickableText replacement;
        String inline = I18n.get("gui.hnntraining.upgrade_available_inline");
        if (LINE_LEFT + used + font.width(inline) <= LINE_RIGHT) {
            replacement = new TickableText(inline, Color.LIME, true, 2f);
        } else {
            texts.add(new TickableText("", Color.WHITE, true, 2f)); // ends the "Next Tier" line
            replacement = new TickableText(I18n.get("gui.hnntraining.upgrade_available"), Color.LIME, true, 2f);
        }
        texts.add(replacement);
        INSERTED.put(screen, replacement);
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field f = DeepLearnerScreen.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
}
