package com.icemaster1294.hnntraining.client;

import com.icemaster1294.hnntraining.TrainingConfig;
import com.icemaster1294.hnntraining.TrainingPedestalBE;
import com.icemaster1294.hnntraining.compat.HnnBridge;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Draws what is in the pedestal floating above it.
 * <ul>
 *   <li>A data model: one model, spinning in place.</li>
 *   <li>A Deep Learner: every model inside it, smaller, orbiting the centre evenly spaced
 *       (2 models 180 degrees apart, 3 at 120, 4 at 90). A single model sits in the middle.
 *       While a fight is running only the model being trained is shown, in the middle.</li>
 * </ul>
 * Models are drawn with the GROUND display context, which is how HNN shows a dropped data model: the plate lies flat
 * and the mob stands upright on it (the FIXED context is the item-frame pose, with the plate upright).
 */
public class PedestalRenderer implements BlockEntityRenderer<TrainingPedestalBE> {
    private static final float SINGLE_SCALE = 1.5f;
    private static final float ORBIT_SCALE = 0.9f;
    private static final double ORBIT_RADIUS = 0.62;
    private static final double HEIGHT = 1.3;

    private final BlockEntityRendererProvider.Context context;

    public PedestalRenderer(BlockEntityRendererProvider.Context context) {
        this.context = context;
    }

    @Override
    public void render(TrainingPedestalBE be, float partialTick, PoseStack pose, MultiBufferSource buffer, int packedLight, int packedOverlay) {
        ItemStack container = be.getContainerStack();
        Level level = be.getLevel();
        if (level == null) return;
        // the outline shows when switched on with the eye button, and always while a fight runs and the player is outside the arena
        if ((be.isShowArena() || (be.getPhase() == TrainingPedestalBE.Phase.FIGHTING && playerOutside(be))) && inOutlineRange(be)) {
            drawArena(be, pose, buffer, level);
        }
        if (container.isEmpty()) return;

        float time = level.getGameTime() + partialTick;
        float fast = be.isBusy() ? 2.5f : 1f; // spins up while a fight is running
        int light = LevelRenderer.getLightColor(level, be.getBlockPos().above());

        if (!be.isLearner()) {
            draw(container, 0.5, 0.5, time, time * 2.0f * fast, SINGLE_SCALE, pose, buffer, light, level, be);
            return;
        }

        if (be.isBusy() && !be.getSelectedModel().isEmpty()) { // during a fight only the model being trained is shown
            draw(be.getSelectedModel(), 0.5, 0.5, time, time * 2.0f * fast, SINGLE_SCALE, pose, buffer, light, level, be);
            return;
        }

        List<HnnBridge.Held> models = be.getLearnerModels();
        int n = models.size();
        if (n == 0) { // an empty learner: just show the learner itself
            draw(container, 0.5, 0.5, time, time * 2.0f * fast, 1.2f, pose, buffer, light, level, be);
        } else if (n == 1) {
            draw(models.get(0).model(), 0.5, 0.5, time, time * 2.0f * fast, SINGLE_SCALE, pose, buffer, light, level, be);
        } else {
            double orbit = time * 1.4 * fast; // degrees; the whole ring turns slowly
            for (int i = 0; i < n; i++) {
                double angle = Math.toRadians(orbit + i * (360.0 / n));
                double x = 0.5 + Math.cos(angle) * ORBIT_RADIUS;
                double z = 0.5 + Math.sin(angle) * ORBIT_RADIUS;
                draw(models.get(i).model(), x, z, time + i * 7, time * 2.5f * fast + i * 90f, ORBIT_SCALE, pose, buffer, light, level, be);
            }
        }
    }

    private static boolean playerOutside(TrainingPedestalBE be) {
        Player player = Minecraft.getInstance().player;
        if (player == null) return false;
        BlockPos c = be.getBlockPos();
        double r = TrainingPedestalBE.ARENA_RADIUS + 0.5;
        return Math.abs(player.getX() - (c.getX() + 0.5)) > r || Math.abs(player.getZ() - (c.getZ() + 0.5)) > r
            || player.getY() < c.getY() - (be.isAquaticArena() ? 3 : 1) || player.getY() >= c.getY() + TrainingPedestalBE.ARENA_HEIGHT + 1;
    }

    private static boolean inOutlineRange(TrainingPedestalBE be) {
        double max = TrainingConfig.OUTLINE_RENDER_DISTANCE.get();
        Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        return be.getBlockPos().distToCenterSqr(cam.x, cam.y, cam.z) <= max * max;
    }

    /**
     * The arena outline (the eye button): a box around the whole 21x21x5 arena in HNN turquoise when it is valid, or red
     * when it is not, plus red boxes around the blocks that make it invalid.
     */
    private void drawArena(TrainingPedestalBE be, PoseStack pose, MultiBufferSource buffer, Level level) {
        VertexConsumer lines = buffer.getBuffer(RenderType.lines());
        int r = TrainingPedestalBE.ARENA_RADIUS;
        boolean valid = be.isArenaValid();
        float cr = valid ? 0.0f : 1.0f, cg = valid ? 1.0f : 0.1f, cb = valid ? 0.75f : 0.1f; // 0x00FFC0 is HNN's turquoise
        double bottom = be.isAquaticArena() ? -2 : 0; // aquatic arenas reach 2 blocks down into the water
        LevelRenderer.renderLineBox(pose, lines, -r, bottom, -r, r + 1, TrainingPedestalBE.ARENA_HEIGHT, r + 1, cr, cg, cb, 1.0f);
        long[] blockers = be.getBlockers();
        if (valid || blockers.length == 0) return;
        BlockPos origin = be.getBlockPos();
        double pulse = 0.65 + 0.35 * Math.sin((level.getGameTime() % 40) / 40.0 * Math.PI * 2);
        for (long packed : blockers) {
            BlockPos p = BlockPos.of(packed);
            double x = p.getX() - origin.getX(), y = p.getY() - origin.getY(), z = p.getZ() - origin.getZ();
            LevelRenderer.renderLineBox(pose, lines, x - 0.005, y - 0.005, z - 0.005, x + 1.005, y + 1.005, z + 1.005,
                1.0f, 0.1f, 0.1f, (float) pulse);
        }
    }

    private void draw(ItemStack stack, double x, double z, float bobTime, float spinDegrees, float scale,
                      PoseStack pose, MultiBufferSource buffer, int light, Level level, TrainingPedestalBE be) {
        pose.pushPose();
        pose.translate(x, HEIGHT + Math.sin(bobTime / 10.0) * 0.05, z);
        pose.mulPose(Axis.YP.rotationDegrees(spinDegrees));
        pose.scale(scale, scale, scale);
        context.getItemRenderer().renderStatic(stack, ItemDisplayContext.GROUND, light, OverlayTexture.NO_OVERLAY, pose, buffer, level, (int) be.getBlockPos().asLong());
        pose.popPose();
    }
}
