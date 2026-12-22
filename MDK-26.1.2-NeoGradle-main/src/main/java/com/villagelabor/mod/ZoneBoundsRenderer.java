package com.villagelabor.mod;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;

import java.util.Optional;

@EventBusSubscriber(modid = VillageLabor.MODID, value = Dist.CLIENT)
public class ZoneBoundsRenderer {

    // ARGB: alpha ~18% (0x2E), warm tomato red — matches the sorter sphere
    private static final int ZONE_COLOR = 0x2EFF4422;

    @SubscribeEvent
    public static void onSubmitCustomGeometry(SubmitCustomGeometryEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        CameraRenderState camState = event.getLevelRenderState().cameraRenderState;
        if (!camState.initialized) return;

        Vec3 camPos = camState.pos;
        PoseStack stack = event.getPoseStack();

        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof BaseWorkerEntity worker)) continue;
            if (!worker.isShowingZone()) continue;

            Optional<BlockPos> c1Opt = worker.getZoneCorner1();
            Optional<BlockPos> c2Opt = worker.getZoneCorner2();
            if (c1Opt.isEmpty() || c2Opt.isEmpty()) continue;

            BlockPos c1 = c1Opt.get(), c2 = c2Opt.get();

            // Cosmetic gate: the barrier requires at least one of its two corner ZoneMarker
            // blocks to still exist. Breaking both hides it; placing a marker back at either
            // corner restores it (the toggle and the zone itself are unaffected).
            if (!(mc.level.getBlockState(c1).getBlock() instanceof ZoneMarkerBlock)
                    && !(mc.level.getBlockState(c2).getBlock() instanceof ZoneMarkerBlock)) continue;

            double x0 = Math.min(c1.getX(), c2.getX())     - camPos.x();
            double y0 = Math.min(c1.getY(), c2.getY())     - camPos.y();
            double z0 = Math.min(c1.getZ(), c2.getZ())     - camPos.z();
            double x1 = Math.max(c1.getX(), c2.getX()) + 1 - camPos.x();
            double y1 = Math.max(c1.getY(), c2.getY()) + 1 - camPos.y();
            double z1 = Math.max(c1.getZ(), c2.getZ()) + 1 - camPos.z();

            stack.pushPose();
            event.getSubmitNodeCollector().submitCustomGeometry(stack, RenderTypes.debugQuads(),
                    (pose, buf) -> drawZoneWalls(buf, pose, x0, y0, z0, x1, y1, z1));
            stack.popPose();
        }
    }

    private static void drawZoneWalls(VertexConsumer buf, PoseStack.Pose pose,
                                       double x0, double y0, double z0,
                                       double x1, double y1, double z1) {
        // North face (z0)
        buf.addVertex(pose, (float) x0, (float) y0, (float) z0).setColor(ZONE_COLOR);
        buf.addVertex(pose, (float) x1, (float) y0, (float) z0).setColor(ZONE_COLOR);
        buf.addVertex(pose, (float) x1, (float) y1, (float) z0).setColor(ZONE_COLOR);
        buf.addVertex(pose, (float) x0, (float) y1, (float) z0).setColor(ZONE_COLOR);
        // South face (z1)
        buf.addVertex(pose, (float) x0, (float) y0, (float) z1).setColor(ZONE_COLOR);
        buf.addVertex(pose, (float) x0, (float) y1, (float) z1).setColor(ZONE_COLOR);
        buf.addVertex(pose, (float) x1, (float) y1, (float) z1).setColor(ZONE_COLOR);
        buf.addVertex(pose, (float) x1, (float) y0, (float) z1).setColor(ZONE_COLOR);
        // West face (x0)
        buf.addVertex(pose, (float) x0, (float) y0, (float) z0).setColor(ZONE_COLOR);
        buf.addVertex(pose, (float) x0, (float) y1, (float) z0).setColor(ZONE_COLOR);
        buf.addVertex(pose, (float) x0, (float) y1, (float) z1).setColor(ZONE_COLOR);
        buf.addVertex(pose, (float) x0, (float) y0, (float) z1).setColor(ZONE_COLOR);
        // East face (x1)
        buf.addVertex(pose, (float) x1, (float) y0, (float) z0).setColor(ZONE_COLOR);
        buf.addVertex(pose, (float) x1, (float) y0, (float) z1).setColor(ZONE_COLOR);
        buf.addVertex(pose, (float) x1, (float) y1, (float) z1).setColor(ZONE_COLOR);
        buf.addVertex(pose, (float) x1, (float) y1, (float) z0).setColor(ZONE_COLOR);
    }
}
