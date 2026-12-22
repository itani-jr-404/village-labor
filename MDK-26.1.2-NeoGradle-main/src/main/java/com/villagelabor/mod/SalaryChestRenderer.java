package com.villagelabor.mod;

import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.resources.Identifier;
public class SalaryChestRenderer extends AbstractWorkerChestRenderer<SalaryChestBlockEntity> {

    private static final SpriteId SPRITE = new SpriteId(
        Identifier.withDefaultNamespace("textures/atlas/chest.png"),
        Identifier.fromNamespaceAndPath(VillageLabor.MODID, "entity/chest/salary_chest")
    );

    public SalaryChestRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    protected SpriteId getChestSprite() {
        return SPRITE;
    }
}
