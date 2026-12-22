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

public class DepositChestBlockEntity extends AbstractWorkerChestBlockEntity {

    public static final int SIZE = 27;
    private NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);

    public DepositChestBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.DEPOSIT_CHEST_BE.get(), pos, state);
    }

    @Override
    protected NonNullList<ItemStack> getItems() { return items; }

    @Override
    protected void setItems(NonNullList<ItemStack> items) { this.items = items; }

    @Override
    public int getContainerSize() { return SIZE; }

    @Override
    protected Component getDefaultName() {
        return Component.translatable("container.village_labor.deposit_chest");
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
}