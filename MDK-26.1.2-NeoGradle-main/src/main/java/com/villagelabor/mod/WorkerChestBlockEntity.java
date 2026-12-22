// src/main/java/com/villagelabor/mod/WorkerChestBlockEntity.java
package com.villagelabor.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public class WorkerChestBlockEntity extends AbstractWorkerChestBlockEntity {

    public static final int SIZE = 27;
    private NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);

    public WorkerChestBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.WORKER_CHEST_BE.get(), pos, state);
    }

    @Override
    protected NonNullList<ItemStack> getItems() { return items; }

    @Override
    protected void setItems(NonNullList<ItemStack> items) { this.items = items; }

    @Override
    public int getContainerSize() { return SIZE; }

    @Override
    protected Component getDefaultName() {
        return Component.translatable("container.village_labor.worker_chest");
    }

    // No loadAdditional or saveAdditional needed at all.
    // BaseContainerBlockEntity handles inventory persistence automatically
    // via getItems() and setItems() which are already overridden above.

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
}