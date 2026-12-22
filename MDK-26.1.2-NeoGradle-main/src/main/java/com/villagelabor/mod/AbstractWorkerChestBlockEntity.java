package com.villagelabor.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ContainerUser;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.ChestLidController;
import net.minecraft.world.level.block.entity.ContainerOpenersCounter;
import net.minecraft.world.level.block.entity.LidBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public abstract class AbstractWorkerChestBlockEntity extends BaseContainerBlockEntity implements LidBlockEntity {

    private final ChestLidController lidController = new ChestLidController();

    private final ContainerOpenersCounter openersCounter = new ContainerOpenersCounter() {
        @Override
        protected void onOpen(Level level, BlockPos pos, BlockState blockState) {
            AbstractWorkerChestBlock.playOpenSound(level, pos);
        }

        @Override
        protected void onClose(Level level, BlockPos pos, BlockState blockState) {
            AbstractWorkerChestBlock.playCloseSound(level, pos);
        }

        @Override
        protected void openerCountChanged(Level level, BlockPos pos, BlockState blockState, int previous, int current) {
            level.blockEvent(pos, blockState.getBlock(), 1, current);
        }

        @Override
        public boolean isOwnContainer(Player player) {
            if (!(player.containerMenu instanceof ChestMenu menu)) return false;
            return menu.getContainer() == AbstractWorkerChestBlockEntity.this;
        }
    };

    protected AbstractWorkerChestBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public static void lidAnimateTick(Level level, BlockPos pos, BlockState state, AbstractWorkerChestBlockEntity be) {
        be.lidController.tickLid();
    }

    @Override
    public boolean triggerEvent(int id, int param) {
        if (id == 1) {
            this.lidController.shouldBeOpen(param > 0);
            return true;
        }
        return super.triggerEvent(id, param);
    }

    @Override
    public void startOpen(ContainerUser containerUser) {
        if (!this.isRemoved() && !containerUser.getLivingEntity().isSpectator()) {
            this.openersCounter.incrementOpeners(
                containerUser.getLivingEntity(), this.getLevel(), this.getBlockPos(), this.getBlockState(),
                containerUser.getContainerInteractionRange()
            );
        }
    }

    @Override
    public void stopOpen(ContainerUser containerUser) {
        if (!this.isRemoved() && !containerUser.getLivingEntity().isSpectator()) {
            this.openersCounter.decrementOpeners(
                containerUser.getLivingEntity(), this.getLevel(), this.getBlockPos(), this.getBlockState()
            );
        }
    }

    public void recheckOpen() {
        if (!this.isRemoved()) {
            this.openersCounter.recheckOpeners(this.getLevel(), this.getBlockPos(), this.getBlockState());
        }
    }

    @Override
    public float getOpenNess(float partialTick) {
        return this.lidController.getOpenness(partialTick);
    }
}
