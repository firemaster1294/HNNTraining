package com.icemaster1294.hnntraining.client;

import com.icemaster1294.hnntraining.HnnTraining;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = HnnTraining.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientSetup {
    private ClientSetup() {}

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> MenuScreens.register(HnnTraining.MENU.get(), TrainingPedestalScreen::new));
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(HnnTraining.SYSTEM_GLITCH.get(), SystemGlitchRenderer::new);
        event.registerBlockEntityRenderer(HnnTraining.PEDESTAL_BE.get(), PedestalRenderer::new);
    }

    /** Replacement for HNN's deep learner HUD (see ClientHooks), identical except for "Upgrade available". */
    @SubscribeEvent
    public static void registerOverlays(RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("deep_learner_ready", new ReadyHud());
        event.registerAboveAll("fight_status", new FightHud());
    }
}
