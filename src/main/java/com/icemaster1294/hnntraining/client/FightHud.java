package com.icemaster1294.hnntraining.client;

import com.icemaster1294.hnntraining.TrainingPedestalBE;
import dev.shadowsoffire.hostilenetworks.client.WeirdRenderThings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;

/**
 * Shows the wave count and the mobs left while a Training Pedestal fight is running near the player. Drawn in the
 * style of HNN's Deep Learner HUD (same texture and bar), in the top-right corner so the two never overlap.
 */
public class FightHud implements IGuiOverlay {
    private static final ResourceLocation DL_HUD = new ResourceLocation("hostilenetworks", "textures/gui/deep_learner_hud.png");
    private static final double SHOW_RADIUS = 20.0;

    private TrainingPedestalBE cached;
    private int lastTick = -1;

    @Override
    public void render(ForgeGui gui, GuiGraphics gfx, float partialTick, int screenWidth, int screenHeight) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || (mc.screen != null && !(mc.screen instanceof ChatScreen))) return;

        if (mc.player.tickCount != lastTick) { // searching is cheap but there is no need to do it every frame
            lastTick = mc.player.tickCount;
            cached = findFight(mc);
        }
        TrainingPedestalBE be = cached;
        if (be == null || be.isRemoved() || be.getPhase() != TrainingPedestalBE.Phase.FIGHTING) return;

        int panelW = 113;
        int px = screenWidth - panelW - 3;   // panel left edge
        int x = px + 3;                      // content left edge (HNN uses +3 as well)
        int y = 6;

        WeirdRenderThings.TRANSLUCENT_TRANSPARENCY.setupRenderState();
        gfx.blit(DL_HUD, px, 3, 0, 23, panelW, 1, 256, 256);
        gfx.blit(DL_HUD, px, 4, 0, 24, panelW, 28, 256, 256);
        gfx.blit(DL_HUD, px, 32, 0, 122, panelW, 2, 256, 256);
        gfx.blit(DL_HUD, x + 18, y + 10, 0, 0, 89, 12, 256, 256);
        int total = Math.max(1, be.getTotalWaves());
        int width = Mth.ceil(87 * Mth.clamp(be.getCurWave() / (float) total, 0f, 1f));
        if (width > 0) gfx.blit(DL_HUD, x + 19, y + 11, 0, 12, width, 10, 256, 256);
        WeirdRenderThings.TRANSLUCENT_TRANSPARENCY.clearRenderState();

        if (!be.getSelectedModel().isEmpty()) gfx.renderItem(be.getSelectedModel(), x, y + 9);

        gfx.drawString(mc.font, I18n.get("gui.hnntraining.hud.wave", be.getDisplayWave(), be.getDisplayTotal()), x + 4, y, 0xFFFFFF, true);
        int left = be.getRemaining();
        gfx.drawString(mc.font, I18n.get(left == 1 ? "gui.hnntraining.hud.mob_left" : "gui.hnntraining.hud.mobs_left", left), x + 21, y + 12, 0xFFFFFF, true);
    }

    /** The nearest fighting pedestal within range, from the list the pedestals keep. */
    private static TrainingPedestalBE findFight(Minecraft mc) {
        TrainingPedestalBE best = null;
        double bestDist = SHOW_RADIUS * SHOW_RADIUS;
        // the pedestals register themselves here when the server tells the client they are fighting; no world search
        for (TrainingPedestalBE p : TrainingPedestalBE.CLIENT_FIGHTS) {
            if (p.isRemoved() || p.getLevel() != mc.level || p.getPhase() != TrainingPedestalBE.Phase.FIGHTING) {
                TrainingPedestalBE.CLIENT_FIGHTS.remove(p);
                continue;
            }
            double d = mc.player.distanceToSqr(p.getBlockPos().getX() + 0.5, p.getBlockPos().getY() + 0.5, p.getBlockPos().getZ() + 0.5);
            if (d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }
}
