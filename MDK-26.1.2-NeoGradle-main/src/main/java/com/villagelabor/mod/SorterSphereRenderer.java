package com.villagelabor.mod;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.util.List;

@EventBusSubscriber(modid = VillageLabor.MODID, value = Dist.CLIENT)
public class SorterSphereRenderer {

    // ARGB: alpha ≈ 18% (0x2E), warm tomato red — matches the zone bounds visualizer
    private static final int SPHERE_COLOR = 0x2EFF4422;

    @SubscribeEvent
    public static void onSubmitCustomGeometry(SubmitCustomGeometryEvent event) {
        if (SorterStationBlockEntity.VISIBLE_STATIONS.isEmpty()) return;

        CameraRenderState camState = event.getLevelRenderState().cameraRenderState;
        if (!camState.initialized) return;

        Vec3 camPos    = camState.pos;
        PoseStack stack = event.getPoseStack();

        for (SorterStationBlockEntity station : List.copyOf(SorterStationBlockEntity.VISIBLE_STATIONS)) {
            if (station.isRemoved()) continue;

            BlockPos pos    = station.getBlockPos();
            float    radius = (float) station.getRadius();

            stack.pushPose();
            stack.translate(
                pos.getX() + 0.5 - camPos.x(),
                pos.getY() + 0.5 - camPos.y(),
                pos.getZ() + 0.5 - camPos.z()
            );

            // debugQuads: POSITION_COLOR, QUADS mode, back-face culling OFF — both faces rendered.
            event.getSubmitNodeCollector()
                 .submitCustomGeometry(stack, RenderTypes.debugQuads(),
                     (pose, buf) -> drawSphere(buf, pose, radius, 24, 24));

            stack.popPose();
        }
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            SorterStationBlockEntity.VISIBLE_STATIONS.clear();
        }
    }

    private static void drawSphere(VertexConsumer buf, PoseStack.Pose pose,
                                   float radius, int stacks, int slices) {
        for (int i = 0; i < stacks; i++) {
            double lat0 = Math.PI * (-0.5 + (double) i       / stacks);
            double lat1 = Math.PI * (-0.5 + (double) (i + 1) / stacks);
            float  y0   = (float) (Math.sin(lat0) * radius);
            float  y1   = (float) (Math.sin(lat1) * radius);
            float  r0   = (float) (Math.cos(lat0) * radius);
            float  r1   = (float) (Math.cos(lat1) * radius);

            for (int j = 0; j < slices; j++) {
                double lon0 = 2.0 * Math.PI * j       / slices;
                double lon1 = 2.0 * Math.PI * (j + 1) / slices;

                float x00 = (float) Math.cos(lon0) * r0,  z00 = (float) Math.sin(lon0) * r0;
                float x01 = (float) Math.cos(lon1) * r0,  z01 = (float) Math.sin(lon1) * r0;
                float x10 = (float) Math.cos(lon0) * r1,  z10 = (float) Math.sin(lon0) * r1;
                float x11 = (float) Math.cos(lon1) * r1,  z11 = (float) Math.sin(lon1) * r1;

                buf.addVertex(pose, x00, y0, z00).setColor(SPHERE_COLOR);
                buf.addVertex(pose, x01, y0, z01).setColor(SPHERE_COLOR);
                buf.addVertex(pose, x11, y1, z11).setColor(SPHERE_COLOR);
                buf.addVertex(pose, x10, y1, z10).setColor(SPHERE_COLOR);
            }
        }
    }
}
