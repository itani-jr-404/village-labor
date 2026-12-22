package com.villagelabor.mod;

import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

public class SorterStationBlock extends BaseEntityBlock {

    public static final MapCodec<SorterStationBlock> CODEC = simpleCodec(SorterStationBlock::new);

    public SorterStationBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SorterStationBlockEntity(pos, state);
    }

    /** Empty hand right-click: increase radius. Sneak + right-click: decrease radius. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof SorterStationBlockEntity be)) return InteractionResult.PASS;

        if (player.isShiftKeyDown()) {
            if (!be.decreaseRadius()) {
                player.sendSystemMessage(Component.literal(
                        "Minimum radius reached (" + SorterStationBlockEntity.MIN_RADIUS + " blocks)").withStyle(ChatFormatting.RED));
                return InteractionResult.SUCCESS;
            }
        } else {
            if (!be.increaseRadius()) {
                player.sendSystemMessage(Component.literal(
                        "Maximum radius reached (" + SorterStationBlockEntity.MAX_RADIUS + " blocks)").withStyle(ChatFormatting.RED));
                return InteractionResult.SUCCESS;
            }
        }
        player.sendSystemMessage(Component.literal(
                "Sorter Station radius: " + be.getRadius() + " blocks").withStyle(ChatFormatting.YELLOW));
        return InteractionResult.SUCCESS;
    }
}
