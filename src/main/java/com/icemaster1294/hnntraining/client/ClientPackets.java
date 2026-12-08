package com.icemaster1294.hnntraining.client;

import com.icemaster1294.hnntraining.FightProgressPacket;
import com.icemaster1294.hnntraining.TrainingPedestalBE;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;

/** Client side of the packets (kept apart so the server never loads client classes). */
public final class ClientPackets {
    private ClientPackets() {}

    public static void progress(FightProgressPacket m) {
        Level level = Minecraft.getInstance().level;
        if (level != null && level.getBlockEntity(m.pos()) instanceof TrainingPedestalBE be) {
            be.applyProgress(m.wave(), m.total(), m.remaining());
        }
    }
}
