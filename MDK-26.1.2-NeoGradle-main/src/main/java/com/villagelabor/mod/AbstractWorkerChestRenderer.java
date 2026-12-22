package com.villagelabor.mod;

import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.ChestRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.blockentity.state.ChestRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

public abstract class AbstractWorkerChestRenderer<T extends AbstractWorkerChestBlockEntity>
        extends ChestRenderer<T> {

    protected AbstractWorkerChestRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void extractRenderState(T blockEntity, ChestRenderState state, float partialTicks,
                                   Vec3 cameraPosition, ModelFeatureRenderer.@Nullable CrumblingOverlay breakProgress) {
        BlockEntityRenderState.extractBase(blockEntity, state, breakProgress);
        state.type = ChestType.SINGLE;
        state.facing = blockEntity.getBlockState().getValue(AbstractWorkerChestBlock.FACING);
        state.material = ChestRenderState.ChestMaterialType.REGULAR;
        state.open = blockEntity.getOpenNess(partialTicks);
        state.customSprite = getChestSprite();
    }

    protected abstract SpriteId getChestSprite();
}
