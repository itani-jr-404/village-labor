package com.villagelabor.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

public class DestinationChestBlock extends AbstractWorkerChestBlock {

    public static final EnumProperty<DestinationCategory> CATEGORY =
            EnumProperty.create("category", DestinationCategory.class);

    public DestinationChestBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(this.stateDefinition.any()
                .setValue(CATEGORY, DestinationCategory.WOOD)
                .setValue(FACING, net.minecraft.core.Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<net.minecraft.world.level.block.Block, BlockState> builder) {
        super.createBlockStateDefinition(builder); // FACING from AbstractWorkerChestBlock
        builder.add(CATEGORY);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DestinationChestBlockEntity(pos, state);
    }

    @Override
    public @Nullable <E extends BlockEntity> BlockEntityTicker<E> getTicker(Level level, BlockState state, BlockEntityType<E> type) {
        return level.isClientSide()
            ? createTickerHelper(type, ModBlockEntities.DESTINATION_CHEST_BE.get(), AbstractWorkerChestBlockEntity::lidAnimateTick)
            : null;
    }

    /**
     * Sneak + right-click → cycle category.
     * Regular right-click → open inventory (handled by super).
     */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (!level.isClientSide() && player.isShiftKeyDown()) {
            DestinationCategory next = state.getValue(CATEGORY).next();
            level.setBlockAndUpdate(pos, state.setValue(CATEGORY, next));
            player.sendSystemMessage(Component.literal("Destination: " + next.getSerializedName().toUpperCase())
                    .withStyle(ChatFormatting.GREEN));
            return InteractionResult.SUCCESS;
        }
        return super.useWithoutItem(state, level, pos, player, hit);
    }
}
