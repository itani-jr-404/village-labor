package com.villagelabor.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;

public class ZoneMarkerBlock extends Block {

    public static final EnumProperty<ZoneType> ZONE_TYPE =
            EnumProperty.create("zone_type", ZoneType.class);

    public ZoneMarkerBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(this.stateDefinition.any().setValue(ZONE_TYPE, ZoneType.LUMBER));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ZONE_TYPE);
    }

    /** Empty-hand right-click cycles through zone types. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (!level.isClientSide()) {
            ZoneType next = state.getValue(ZONE_TYPE).next();
            level.setBlockAndUpdate(pos, state.setValue(ZONE_TYPE, next));
            player.sendSystemMessage(Component.literal("Zone type: " + next.getSerializedName().toUpperCase())
                    .withStyle(ChatFormatting.AQUA));
        }
        return InteractionResult.SUCCESS;
    }
}
