package com.icemaster1294.hnntraining.client;

import com.icemaster1294.hnntraining.HnnTraining;
import com.icemaster1294.hnntraining.entity.SystemGlitchEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.resources.ResourceLocation;

/** Plain humanoid with the glitch texture from the Fabric version. */
public class SystemGlitchRenderer extends HumanoidMobRenderer<SystemGlitchEntity, HumanoidModel<SystemGlitchEntity>> {
    private static final ResourceLocation TEXTURE = new ResourceLocation(HnnTraining.MODID, "textures/entity/system_glitch.png");

    public SystemGlitchRenderer(EntityRendererProvider.Context context) {
        super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER)), 0.5f);
    }

    @Override
    public ResourceLocation getTextureLocation(SystemGlitchEntity entity) {
        return TEXTURE;
    }
}
