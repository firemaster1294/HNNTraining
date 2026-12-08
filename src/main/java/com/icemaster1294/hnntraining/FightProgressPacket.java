package com.icemaster1294.hnntraining;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server to client: the wave and mobs-left counters of a fighting pedestal (the only thing that changes during a fight). */
public record FightProgressPacket(BlockPos pos, int wave, int total, int remaining) {
    public static void encode(FightProgressPacket m, FriendlyByteBuf buf) {
        buf.writeBlockPos(m.pos);
        buf.writeVarInt(m.wave);
        buf.writeVarInt(m.total);
        buf.writeVarInt(m.remaining);
    }

    public static FightProgressPacket decode(FriendlyByteBuf buf) {
        return new FightProgressPacket(buf.readBlockPos(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
    }

    public static void handle(FightProgressPacket m, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.icemaster1294.hnntraining.client.ClientPackets.progress(m)));
        ctx.get().setPacketHandled(true);
    }
}
