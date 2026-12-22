package com.villagelabor.mod;

import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.resources.Identifier;
public class WorkerChestRenderer extends AbstractWorkerChestRenderer<WorkerChestBlockEntity> {

    private static final SpriteId SPRITE = new SpriteId(
        Identifier.withDefaultNamespace("textures/atlas/chest.png"),
        Identifier.fromNamespaceAndPath(VillageLabor.MODID, "entity/chest/worker_chest")
    );

    public WorkerChestRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    protected SpriteId getChestSprite() {
        return SPRITE;
    }
}
