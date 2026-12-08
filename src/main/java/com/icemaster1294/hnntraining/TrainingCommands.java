package com.icemaster1294.hnntraining;

import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.function.Function;

/**
 * Admin commands (permission level 2) for the fight whose arena the player is standing in:
 * <pre>
 * /hnntraining fight abort     end it, no reward
 * /hnntraining fight complete  end it as a win (the model advances)
 * /hnntraining fight killwave  kill the current wave's mobs, so the next wave comes
 * /hnntraining fight glitch    summon a System Glitch
 * </pre>
 * Replies go to the action bar, like every other message of this mod.
 */
@Mod.EventBusSubscriber(modid = HnnTraining.MODID)
public final class TrainingCommands {
    private TrainingCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("hnntraining")
            .requires(source -> source.hasPermission(2))
            .then(Commands.literal("fight")
                .then(Commands.literal("abort").executes(c -> run(c, be -> be.adminAbort() ? "message.hnntraining.cmd_aborted" : null)))
                .then(Commands.literal("complete").executes(c -> run(c, be -> be.adminComplete() ? "message.hnntraining.cmd_completed" : null)))
                .then(Commands.literal("killwave").executes(c -> killWave(c)))
                .then(Commands.literal("glitch").executes(c -> run(c, be -> be.adminSpawnGlitch() ? "message.hnntraining.cmd_glitch" : "message.hnntraining.cmd_glitch_failed")))));
    }

    private static TrainingPedestalBE fightAround(ServerPlayer player) {
        return TrainingPedestalBE.findActive(player.level(), player.position());
    }

    private static int run(CommandContext<CommandSourceStack> context, Function<TrainingPedestalBE, String> action) {
        ServerPlayer player = context.getSource().getPlayer();
        if (player == null) return 0;
        TrainingPedestalBE be = fightAround(player);
        if (be == null) {
            player.displayClientMessage(Component.translatable("message.hnntraining.cmd_not_in_fight"), true);
            return 0;
        }
        String key = action.apply(be);
        if (key == null) return 0;
        player.displayClientMessage(Component.translatable(key), true);
        return 1;
    }

    private static int killWave(CommandContext<CommandSourceStack> context) {
        ServerPlayer player = context.getSource().getPlayer();
        if (player == null) return 0;
        TrainingPedestalBE be = fightAround(player);
        if (be == null) {
            player.displayClientMessage(Component.translatable("message.hnntraining.cmd_not_in_fight"), true);
            return 0;
        }
        int killed = be.adminKillWave();
        player.displayClientMessage(Component.translatable("message.hnntraining.cmd_killed", Math.max(0, killed)), true);
        return Math.max(0, killed);
    }
}
