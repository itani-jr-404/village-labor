package com.villagelabor.mod;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.npc.VillagerModel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.CrossedArmsItemLayer;
import net.minecraft.client.renderer.entity.state.HoldingEntityRenderState;
import net.minecraft.client.renderer.entity.state.VillagerRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

@EventBusSubscriber(modid = VillageLabor.MODID, value = Dist.CLIENT)
public class VillageLaborClient {

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.LUMBERJACK.get(), LumberjackRenderer::new);
        event.registerEntityRenderer(ModEntities.SORTER.get(),     SorterRenderer::new);
        event.registerEntityRenderer(ModEntities.MINER.get(),      MinerRenderer::new);
        event.registerEntityRenderer(ModEntities.FORESTER.get(),   ForesterRenderer::new);
        event.registerEntityRenderer(ModEntities.TRAVELLER.get(),  TravellerRenderer::new);
        event.registerEntityRenderer(ModEntities.AGENT.get(),      AgentRenderer::new);

        event.registerBlockEntityRenderer(ModBlockEntities.WORKER_CHEST_BE.get(),     WorkerChestRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.SALARY_CHEST_BE.get(),     SalaryChestRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.DEPOSIT_CHEST_BE.get(),    DepositChestRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.DESTINATION_CHEST_BE.get(), DestinationChestRenderer::new);
    }

    /**
     * Shared renderer for all workers: villager model + the vanilla crossed-arms
     * held-item layer (tool rendering), plus a custom two-line floating display —
     * the name tag at normal size with the activity line (belowNameDisplay) rendered
     * directly under it at reduced scale.
     */
    public static abstract class WorkerRenderer<T extends BaseWorkerEntity>
            extends MobRenderer<T, VillagerRenderState, VillagerModel> {

        // Scale of the activity line relative to the name tag.
        private static final float STATUS_SCALE = 0.65F;
        // Vanilla name-tag line height in world units (9px glyph * 1.15 spacing * 0.025 scale).
        private static final float LINE_HEIGHT = 9.0F * 1.15F * 0.025F;

        private final Identifier texture;

        protected WorkerRenderer(EntityRendererProvider.Context context, Identifier texture) {
            super(context,
                    new VillagerModel(context.bakeLayer(ModelLayers.VILLAGER)),
                    0.5f);
            this.texture = texture;
            // Renders the main-hand item in front of the crossed arms (same layer vanilla villagers use)
            this.addLayer(new CrossedArmsItemLayer<>(this));
        }

        @Override
        public VillagerRenderState createRenderState() {
            return new VillagerRenderState();
        }

        @Override
        public void extractRenderState(T entity, VillagerRenderState state, float partialTicks) {
            super.extractRenderState(entity, state, partialTicks);
            HoldingEntityRenderState.extractHoldingEntityRenderState(entity, state, this.itemModelResolver);
            // Vanilla shows name within 64 blocks (4096 sq); cap to 20 blocks (400 sq).
            // scoreText (status line) stays at vanilla 10-block limit — no change needed.
            if (state.distanceToCameraSq >= 400.0) {
                state.nameTag = null;
            }
        }

        @Override
        public Identifier getTextureLocation(VillagerRenderState state) {
            return texture;
        }

        /**
         * Hypixel-NPC layout: the name renders at the normal vanilla name-tag position
         * (normal margin above the head), and the activity line renders ABOVE the name
         * at {@link #STATUS_SCALE}.
         */
        @Override
        protected void submitNameDisplay(VillagerRenderState state, PoseStack poseStack,
                                         SubmitNodeCollector collector, CameraRenderState camera) {
            poseStack.pushPose();
            if (state.nameTag != null) {
                collector.submitNameTag(poseStack, state.nameTagAttachment, 0, state.nameTag,
                        !state.isDiscrete, state.lightCoords, state.distanceToCameraSq, camera);
            }
            if (state.scoreText != null && state.nameTagAttachment != null) {
                float s = STATUS_SCALE;
                // A bit under one name-line up — tuned to a tight Hypixel-like gap.
                poseStack.translate(0.0F, LINE_HEIGHT * 0.9F, 0.0F);
                // The collector translates by (attachment + 0.5 up) AFTER our scale, so
                // pre-shift by that full anchor * (1-s) to keep the line where intended —
                // missing the +0.5 here is what made the two lines overlap.
                poseStack.translate(state.nameTagAttachment.x * (1 - s),
                                    (state.nameTagAttachment.y + 0.5) * (1 - s),
                                    state.nameTagAttachment.z * (1 - s));
                poseStack.scale(s, s, s);
                collector.submitNameTag(poseStack, state.nameTagAttachment, 0, state.scoreText,
                        !state.isDiscrete, state.lightCoords, state.distanceToCameraSq, camera);
            }
            poseStack.popPose();
        }
    }

    public static class LumberjackRenderer extends WorkerRenderer<LumberjackWorkerEntity> {

        private static final Identifier LUMBERJACK_TEXTURE =
                Identifier.fromNamespaceAndPath(VillageLabor.MODID, "textures/entity/lumberjack.png");

        public LumberjackRenderer(EntityRendererProvider.Context context) {
            super(context, LUMBERJACK_TEXTURE);
        }
    }

    public static class SorterRenderer extends WorkerRenderer<SorterWorkerEntity> {

        private static final Identifier SORTER_TEXTURE =
                Identifier.fromNamespaceAndPath(VillageLabor.MODID, "textures/entity/sorter.png");

        public SorterRenderer(EntityRendererProvider.Context context) {
            super(context, SORTER_TEXTURE);
        }
    }

    public static class MinerRenderer extends WorkerRenderer<MinerWorkerEntity> {

        private static final Identifier MINER_TEXTURE =
                Identifier.fromNamespaceAndPath(VillageLabor.MODID, "textures/entity/miner.png");

        public MinerRenderer(EntityRendererProvider.Context context) {
            super(context, MINER_TEXTURE);
        }
    }

    public static class ForesterRenderer extends WorkerRenderer<ForesterWorkerEntity> {

        private static final Identifier FORESTER_TEXTURE =
                Identifier.fromNamespaceAndPath(VillageLabor.MODID, "textures/entity/forester.png");

        public ForesterRenderer(EntityRendererProvider.Context context) {
            super(context, FORESTER_TEXTURE);
        }
    }

    public static class TravellerRenderer extends WorkerRenderer<TravellerEntity> {

        private static final Identifier TRAVELLER_TEXTURE =
                Identifier.fromNamespaceAndPath(VillageLabor.MODID, "textures/entity/traveller.png");

        public TravellerRenderer(EntityRendererProvider.Context context) {
            super(context, TRAVELLER_TEXTURE);
        }
    }

    public static class AgentRenderer extends WorkerRenderer<AgentEntity> {

        private static final Identifier AGENT_TEXTURE =
                Identifier.fromNamespaceAndPath(VillageLabor.MODID, "textures/entity/agent.png");

        public AgentRenderer(EntityRendererProvider.Context context) {
            super(context, AGENT_TEXTURE);
        }
    }

    // Set when AgentTradeMarkerPayload arrives; consumed by the very next merchant screen
    // opening (the open-screen packet follows the marker on the same ordered connection).
    private static boolean pendingAgentTrade = false;

    public static void handleAgentTradeMarker(AgentTradeMarkerPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> pendingAgentTrade = true);
    }

    @SubscribeEvent
    public static void onScreenOpening(net.neoforged.neoforge.client.event.ScreenEvent.Opening event) {
        if (!pendingAgentTrade) return;
        if (event.getNewScreen() instanceof net.minecraft.client.gui.screens.inventory.MerchantScreen merchantScreen) {
            pendingAgentTrade = false;
            Minecraft mc = Minecraft.getInstance();
            event.setNewScreen(new AgentTradeScreen(
                    merchantScreen.getMenu(), mc.player.getInventory(), merchantScreen.getTitle()));
        }
    }

    public static void handleOpenTravellerGui(OpenTravellerGuiPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            Minecraft mc = Minecraft.getInstance();
            switch (payload.mode()) {
                case NPC -> mc.setScreen(new TravellerScreen(
                        payload.mode(), payload.npcPos(), payload.travellerUuid(),
                        payload.playerHasToken(), payload.waypoints(), payload.travellers(),
                        payload.liveTravellers()));
                case ANIMATE -> {
                    if (mc.screen instanceof TravellerScreen) mc.setScreen(null);
                    // Begin fade to black; teleport fires server-side ~1 s later
                    TravellerFadeOverlay.startFadeOut();
                    mc.getSoundManager().play(SimpleSoundInstance.forUI(
                            SoundEvents.CAMEL_STAND, 0.8f, 1.0f));
                }
                case FADE_IN -> {
                    TravellerFadeOverlay.startFadeIn();
                }
            }
        });
    }

}
