package com.villagelabor.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

public class SalaryChestBlock extends AbstractWorkerChestBlock {

    public SalaryChestBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SalaryChestBlockEntity(pos, state);
    }

    @Override
    public @Nullable <E extends BlockEntity> BlockEntityTicker<E> getTicker(Level level, BlockState state, BlockEntityType<E> type) {
        return level.isClientSide()
            ? createTickerHelper(type, ModBlockEntities.SALARY_CHEST_BE.get(), AbstractWorkerChestBlockEntity::lidAnimateTick)
            : null;
    }
}