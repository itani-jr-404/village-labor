package com.villagelabor.mod;

import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public class DestinationChestBlockEntity extends AbstractWorkerChestBlockEntity {

    public static final int SIZE = 27;
    private NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);

    public DestinationChestBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.DESTINATION_CHEST_BE.get(), pos, state);
    }

    @Override
    protected NonNullList<ItemStack> getItems() { return items; }

    @Override
    protected void setItems(NonNullList<ItemStack> items) { this.items = items; }

    @Override
    public int getContainerSize() { return SIZE; }

    @Override
    protected Component getDefaultName() {
        if (level != null) {
            var state = level.getBlockState(getBlockPos());
            if (state.hasProperty(DestinationChestBlock.CATEGORY)) {
                String cat = state.getValue(DestinationChestBlock.CATEGORY)
                        .getSerializedName().toUpperCase();
                return Component.literal("Destination Chest [" + cat + "]");
            }
        }
        return Component.translatable("container.village_labor.destination_chest");
    }

    @Override
    protected AbstractContainerMenu createMenu(int id, Inventory playerInv) {
        return ChestMenu.threeRows(id, playerInv, this);
    }

    @Override
    public void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        for (int i = 0; i < SIZE; i++) {
            items.set(i, input.read("slot_" + i, ItemStack.CODEC).orElse(ItemStack.EMPTY));
        }
    }

    @Override
    public void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        for (int i = 0; i < SIZE; i++) {
            if (!items.get(i).isEmpty()) {
                output.store("slot_" + i, ItemStack.CODEC, items.get(i));
            }
        }
    }

    /** True if every slot is occupied and no slot has room to merge. */
    public boolean isFull() {
        for (int i = 0; i < SIZE; i++) {
            ItemStack s = items.get(i);
            if (s.isEmpty() || s.getCount() < s.getMaxStackSize()) return false;
        }
        return true;
    }

    public boolean hasSpaceFor(ItemStack stack) {
        for (int i = 0; i < SIZE; i++) {
            ItemStack slot = items.get(i);
            if (slot.isEmpty()) return true;
            if (ItemStack.isSameItemSameComponents(slot, stack) && slot.getCount() < slot.getMaxStackSize()) return true;
        }
        return false;
    }

    /**
     * Inserts as much of the given stack as possible.
     * Returns a stack with the remainder (empty if fully inserted).
     */
    public ItemStack insert(ItemStack incoming) {
        ItemStack remaining = incoming.copy();
        // First pass: merge into existing stacks
        for (int i = 0; i < SIZE && !remaining.isEmpty(); i++) {
            ItemStack slot = items.get(i);
            if (!slot.isEmpty() && ItemStack.isSameItemSameComponents(slot, remaining)) {
                int space = slot.getMaxStackSize() - slot.getCount();
                int move = Math.min(space, remaining.getCount());
                slot.grow(move);
                remaining.shrink(move);
                setChanged();
            }
        }
        // Second pass: fill empty slots
        for (int i = 0; i < SIZE && !remaining.isEmpty(); i++) {
            if (items.get(i).isEmpty()) {
                items.set(i, remaining.copy());
                remaining = ItemStack.EMPTY;
                setChanged();
            }
        }
        return remaining;
    }
}
