package com.icemaster1294.hnntraining;

import com.icemaster1294.hnntraining.compat.HnnBridge;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.SlotItemHandler;

import java.util.Objects;

public class TrainingPedestalMenu extends AbstractContainerMenu {
    /** Button ids sent by the screen: 0-3 pick a mob, 4 starts the fight, 5 aborts a running fight. */
    public static final int BTN_FIGHT = 4;
    public static final int BTN_ABORT = 5;
    /** Starts the "challenge undefeated mobs" fight (model has too few kills). */
    public static final int BTN_CHALLENGE = 6;
    /** The eye button: show / hide the arena outline. */
    public static final int BTN_ARENA = 7;

    private final TrainingPedestalBE be;
    private final ContainerLevelAccess access;

    public TrainingPedestalMenu(int id, Inventory inv, FriendlyByteBuf buf) {
        this(id, inv, (TrainingPedestalBE) Objects.requireNonNull(inv.player.level().getBlockEntity(buf.readBlockPos()),
            "Training pedestal block entity missing on client"));
    }

    public TrainingPedestalMenu(int id, Inventory inv, TrainingPedestalBE be) {
        super(HnnTraining.MENU.get(), id);
        this.be = be;
        this.access = ContainerLevelAccess.create(Objects.requireNonNull(be.getLevel()), be.getBlockPos());
        if (!be.getLevel().isClientSide) be.viewerOpened(); // while the screen is open the arena is watched for block changes

        // Same placement as HNN's Simulation Chamber: model slot hangs off the left of the panel.
        addSlot(new ModelSlot(be, -13, 1));
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inv, col + row * 9 + 9, 36 + col * 18, 153 + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inv, col, 36 + col * 18, 211));
        }
    }

    public TrainingPedestalBE getBE() {
        return be;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (id >= 0 && id < 4) {
            be.select(id);
            return true;
        }
        if (id == BTN_ARENA) {
            be.toggleArena();
            return true;
        }
        if (id == BTN_FIGHT && player instanceof ServerPlayer sp) {
            be.startFight(sp, false);
            return true;
        }
        if (id == BTN_CHALLENGE && player instanceof ServerPlayer sp) {
            be.startFight(sp, true);
            return true;
        }
        if (id == BTN_ABORT && player instanceof ServerPlayer sp) {
            be.abortByPlayer(sp);
            return true;
        }
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index == 0) {
            if (!slot.mayPickup(player)) return ItemStack.EMPTY;
            if (!moveItemStackTo(stack, 1, slots.size(), true)) return ItemStack.EMPTY;
        } else {
            if (!slots.get(0).mayPlace(stack) || !moveItemStackTo(stack, 0, 1, false)) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!be.getLevel().isClientSide) be.viewerClosed();
    }

    @Override
    public boolean stillValid(Player player) {
        return stillValid(access, player, HnnTraining.PEDESTAL.get());
    }

    /** One data model OR one whole Deep Learner; locked while a fight is running. */
    private static class ModelSlot extends SlotItemHandler {
        private final TrainingPedestalBE be;

        ModelSlot(TrainingPedestalBE be, int x, int y) {
            super(be.inventory, 0, x, y);
            this.be = be;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return !be.isBusy() && !hasItem() && (HnnBridge.isModelItem(stack) || HnnBridge.isLearnerItem(stack));
        }

        @Override
        public boolean mayPickup(Player player) {
            return !be.isBusy();
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        @Override
        public int getMaxStackSize(ItemStack stack) {
            return 1;
        }
    }
}
