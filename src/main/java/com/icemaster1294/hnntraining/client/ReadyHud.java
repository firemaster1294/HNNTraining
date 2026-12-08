package com.icemaster1294.hnntraining.client;

import com.icemaster1294.hnntraining.compat.Learners;
import com.icemaster1294.hnntraining.compat.ModelProgress;
import dev.shadowsoffire.hostilenetworks.client.WeirdRenderThings;
import dev.shadowsoffire.hostilenetworks.data.CachedModel;
import dev.shadowsoffire.hostilenetworks.data.ModelTier;
import dev.shadowsoffire.hostilenetworks.item.DeepLearnerItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import net.minecraftforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * HNN's deep learner HUD, copied so one line can differ: a model that is ready for the Training Pedestal shows
 * "Upgrade available" (and a full bar) where HNN would show "N Remaining". HNN's own overlay is cancelled in ClientHooks.
 */
public class ReadyHud implements IGuiOverlay {
    private static final ResourceLocation DL_HUD = new ResourceLocation("hostilenetworks", "textures/gui/deep_learner_hud.png");

    private record Entry(CachedModel model, ItemStack stack) {}

    @Override
    public void render(ForgeGui gui, GuiGraphics gfx, float partialTick, int screenWidth, int screenHeight) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || !(mc.screen instanceof ChatScreen) && mc.screen != null) return;

        ItemStack learner = Learners.held(player);
        if (!(learner.getItem() instanceof DeepLearnerItem)) return;

        ItemStackHandler inv = DeepLearnerItem.getItemHandler(learner);
        List<Entry> renderable = new ArrayList<>(4);
        for (int i = 0; i < 4; i++) {
            ItemStack model = inv.getStackInSlot(i);
            if (model.isEmpty()) continue;
            CachedModel cModel = new CachedModel(model, 0);
            if (!cModel.isValid()) continue;
            renderable.add(new Entry(cModel, model));
        }
        if (renderable.isEmpty()) return;

        int spacing = 28;
        int x = 6;
        int y = 6;

        WeirdRenderThings.TRANSLUCENT_TRANSPARENCY.setupRenderState();
        gfx.blit(DL_HUD, 3, 3, 0, 23, 113, 1, 256, 256);
        for (int i = 0; i < renderable.size(); i++) {
            gfx.blit(DL_HUD, 3, 4 + spacing * i, 0, 24, 113, spacing, 256, 256);
            CachedModel cModel = renderable.get(i).model();
            gfx.blit(DL_HUD, x + 18, y + i * spacing + 10, 0, 0, 89, 12, 256, 256);
            int width = 87;
            if (cModel.getTier() != ModelTier.SELF_AWARE && !ModelProgress.isReady(renderable.get(i).stack())) {
                int prev = cModel.getTierData();
                width = Mth.ceil(width * (cModel.getData() - prev) / (float) (cModel.getNextTierData() - prev));
            }
            gfx.blit(DL_HUD, x + 19, y + i * spacing + 11, 0, 12, width, 10, 256, 256);
        }
        gfx.blit(DL_HUD, 3, 4 + spacing * renderable.size(), 0, 122, 113, 2, 256, 256);
        WeirdRenderThings.TRANSLUCENT_TRANSPARENCY.clearRenderState();

        for (int i = 0; i < renderable.size(); i++) {
            gfx.renderItem(renderable.get(i).stack(), x, y + i * spacing + 9);
        }

        // Text area inside the bar: starts at x + 21 and the bar's inner fill is 87 px wide (x + 19 .. x + 106).
        final int maxTextWidth = 84;
        for (int i = 0; i < renderable.size(); i++) {
            CachedModel cModel = renderable.get(i).model();
            Component comp = cModel.getTier().getComponent();
            gfx.drawString(mc.font, comp, x + 4, y + spacing * i, 0xFFFFFF, true);
            gfx.drawString(mc.font, Component.translatable("hostilenetworks.hud.model"), x + mc.font.width(comp) + 4, y + spacing * i, 0xFFFFFF, true);
            if (cModel.getTier() == ModelTier.SELF_AWARE) continue;
            String text = ModelProgress.isReady(renderable.get(i).stack())
                ? I18n.get("gui.hnntraining.upgrade_available")
                : I18n.get("hostilenetworks.hud.kills", cModel.getKillsNeeded());

            int textWidth = mc.font.width(text);
            float scale = textWidth > maxTextWidth ? maxTextWidth / (float) textWidth : 1.0F;
            float textY = y + 12 + i * spacing + (8 - 8 * scale) / 2.0F; // keep the smaller text centred on the same line
            gfx.pose().pushPose();
            gfx.pose().translate(x + 21, textY, 0);
            gfx.pose().scale(scale, scale, 1.0F);
            gfx.drawString(mc.font, text, 0, 0, 0xFFFFFF, true);
            gfx.pose().popPose();
        }
    }
}
