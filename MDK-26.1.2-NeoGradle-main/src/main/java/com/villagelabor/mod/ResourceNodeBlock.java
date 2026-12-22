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

/**
 * A simulated mining target placed by the player inside a MINING zone.
 * The miner walks to this block, mines it repeatedly, and collects the
 * configured resource type. The block never breaks — it is a persistent target.
 *
 * Sneak + right-click cycles RESOURCE_TYPE (IRON → COAL → COPPER → GOLD → STONE).
 */
public class ResourceNodeBlock extends Block {

    public static final EnumProperty<ResourceType> RESOURCE_TYPE =
            EnumProperty.create("resource_type", ResourceType.class);

    public ResourceNodeBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(this.stateDefinition.any().setValue(RESOURCE_TYPE, ResourceType.IRON));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(RESOURCE_TYPE);
    }

    /** Sneak + right-click cycles the resource type. Plain right-click shows current type. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level.isClientSide()) return InteractionResult.SUCCESS;

        ResourceType current = state.getValue(RESOURCE_TYPE);
        if (player.isShiftKeyDown()) {
            ResourceType next = current.next();
            level.setBlockAndUpdate(pos, state.setValue(RESOURCE_TYPE, next));
            player.sendSystemMessage(Component.literal("Resource Node: " + next.getDisplayName())
                    .withStyle(ChatFormatting.GOLD));
        } else {
            player.sendSystemMessage(Component.literal("Resource Node: " + current.getDisplayName()
                    + " — sneak+right-click to change").withStyle(ChatFormatting.GRAY));
        }
        return InteractionResult.SUCCESS;
    }
}
