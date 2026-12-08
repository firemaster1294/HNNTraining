package com.icemaster1294.hnntraining.compat;

import dev.shadowsoffire.hostilenetworks.item.DeepLearnerItem;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Finds a player's Deep Learners the same way HNN's own kill handler and HUD do. */
public final class Learners {
    private static Method curiosMethod;
    private static boolean curiosLookedUp;

    private Learners() {}

    /** Every learner HNN would credit a kill to: main inventory, offhand, curios slot. */
    public static List<ItemStack> all(Player player) {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack s : player.getInventory().items) if (s.getItem() instanceof DeepLearnerItem) out.add(s);
        ItemStack off = player.getOffhandItem();
        if (off.getItem() instanceof DeepLearnerItem) out.add(off);
        ItemStack curio = curios(player);
        if (curio.getItem() instanceof DeepLearnerItem) out.add(curio);
        return out;
    }

    /** The learner the HUD shows: main hand, then offhand, then curios. */
    public static ItemStack held(Player player) {
        ItemStack s = player.getMainHandItem();
        if (s.getItem() instanceof DeepLearnerItem) return s;
        s = player.getOffhandItem();
        if (s.getItem() instanceof DeepLearnerItem) return s;
        return curios(player);
    }

    private static ItemStack curios(Player player) {
        if (!ModList.get().isLoaded("curios")) return ItemStack.EMPTY;
        try {
            if (!curiosLookedUp) {
                curiosLookedUp = true;
                Class<?> c = Class.forName("dev.shadowsoffire.hostilenetworks.curios.CuriosCompat");
                for (Method m : c.getMethods()) {
                    if (m.getName().equals("getDeepLearner") && m.getParameterCount() == 1) {
                        curiosMethod = m;
                        break;
                    }
                }
            }
            if (curiosMethod == null) return ItemStack.EMPTY;
            Object r = curiosMethod.invoke(null, player);
            return r instanceof ItemStack stack ? stack : ItemStack.EMPTY;
        } catch (Throwable t) {
            return ItemStack.EMPTY;
        }
    }
}
