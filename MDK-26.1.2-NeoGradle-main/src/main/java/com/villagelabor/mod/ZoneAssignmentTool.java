package com.villagelabor.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@EventBusSubscriber(modid = VillageLabor.MODID)
public class ZoneAssignmentTool extends Item {

    // Per-player pending corners, stored server-side.
    private static final Map<UUID, BlockPos> pendingCorner1  = new HashMap<>();
    private static final Map<UUID, BlockPos> pendingCorner2  = new HashMap<>();
    private static final Map<UUID, ZoneType> pendingZoneType = new HashMap<>();

    // Per-player pending sorter station for station-assignment flow.
    private static final Map<UUID, BlockPos> pendingStation  = new HashMap<>();

    public ZoneAssignmentTool(Properties properties) {
        super(properties);
    }

    /** Clears all pending selections — call on server start to avoid stale state across world loads. */
    public static void clearPendingSelections() {
        pendingCorner1.clear();
        pendingCorner2.clear();
        pendingZoneType.clear();
        pendingStation.clear();
    }

    /** Right-click in air (no block/entity target) resets any pending corner selection. */
    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getItemStack().getItem() instanceof ZoneAssignmentTool)) return;
        if (event.getLevel().isClientSide()) return;

        Player player = event.getEntity();

        // RightClickItem fires as a fallback when RightClickBlock is canceled.
        // Guard: if the player is actually looking at a block, this is that false-positive — ignore it.
        if (player.pick(5.0, 1.0f, false).getType() == HitResult.Type.BLOCK) return;
        UUID uuid = player.getUUID();

        // Nothing pending — return silently. This also swallows the false-positive
        // RightClickItem that NeoForge fires after entity interactions are handled.
        if (!pendingCorner1.containsKey(uuid)) return;

        pendingCorner1.remove(uuid);
        pendingCorner2.remove(uuid);
        pendingZoneType.remove(uuid);
        player.sendSystemMessage(Component.literal("Zone selection reset. Pick a new Corner 1.")
                .withStyle(ChatFormatting.YELLOW));
        VillageLabor.LOGGER.info("[ZoneAssignmentTool] Player {} reset zone selection.", player.getName().getString());
    }

    /**
     * Fires before block interaction on both sides, guaranteeing this intercepts
     * the right-click before ZoneMarkerBlock.useWithoutItem() can run.
     */
    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getItemStack().getItem() instanceof ZoneAssignmentTool)) return;

        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        BlockState blockState = level.getBlockState(pos);

        // ── SorterStation interaction ──────────────────────────────────────
        // ZAT always cancels on SorterStation to prevent accidental radius changes.
        // Non-sneak: toggle sphere visibility. Sneak: select station for assignment.
        if (blockState.getBlock() instanceof SorterStationBlock) {
            event.setCanceled(true);
            if (level.isClientSide()) return;

            Player player = event.getEntity();
            if (player.isShiftKeyDown()) {
                if (!(level.getBlockEntity(pos) instanceof SorterStationBlockEntity be)) return;
                be.toggleSphere();
                player.sendSystemMessage(Component.literal(
                        "Sorter Station sphere: " + (be.isShowSphere() ? "ON" : "OFF"))
                        .withStyle(ChatFormatting.AQUA));
                return;
            }

            pendingStation.put(player.getUUID(), pos);
            player.sendSystemMessage(Component.literal(
                    "SorterStation selected at " + pos.toShortString() + " — right-click a Sorter to assign.")
                    .withStyle(ChatFormatting.GREEN));
            return;
        }

        if (!(blockState.getBlock() instanceof ZoneMarkerBlock)) return;

        // Cancel on both sides so the block's own use method never fires.
        event.setCanceled(true);
        if (level.isClientSide()) return;

        Player player = event.getEntity();
        UUID uuid = player.getUUID();
        ZoneType type = blockState.getValue(ZoneMarkerBlock.ZONE_TYPE);

        if (player.isShiftKeyDown()) {
            List<BaseWorkerEntity> workers = level.getEntitiesOfClass(
                    BaseWorkerEntity.class, new AABB(pos).inflate(30_000));
            // Pass 1: collect all workers whose zone uses this corner; check if any is showing.
            List<BaseWorkerEntity> matched = new java.util.ArrayList<>();
            boolean anyShowing = false;
            for (BaseWorkerEntity w : workers) {
                WorkerZone zone = w.getAssignedZone();
                if (zone == null) continue;
                if (!zone.corner1.equals(pos) && !zone.corner2.equals(pos)) continue;
                matched.add(w);
                if (w.isShowingZone()) anyShowing = true;
            }
            // Pass 2: set all matched workers to the same target state.
            boolean target = !anyShowing;
            for (BaseWorkerEntity w : matched) {
                w.setZoneVisualization(target);
            }
            if (!matched.isEmpty()) {
                player.sendSystemMessage(Component.literal(
                        "Zone bounds: " + (target ? "ON" : "OFF"))
                        .withStyle(ChatFormatting.AQUA));
            } else {
                player.sendSystemMessage(Component.literal(
                        "No worker zone uses this marker yet.")
                        .withStyle(ChatFormatting.RED));
            }
            return;
        }

        if (!pendingCorner1.containsKey(uuid)) {
            pendingCorner1.put(uuid, pos);
            pendingZoneType.put(uuid, type);
            player.sendSystemMessage(Component.literal(
                    "Corner 1 set at " + pos.toShortString() + " [" + type.getSerializedName().toUpperCase() + "]")
                    .withStyle(ChatFormatting.GREEN));
        } else if (!pendingCorner2.containsKey(uuid)) {
            ZoneType corner1Type = pendingZoneType.get(uuid);
            if (type != corner1Type) {
                String msg = "ERROR: Corner 1 is " + corner1Type.getSerializedName().toUpperCase()
                        + " but Corner 2 is " + type.getSerializedName().toUpperCase()
                        + ". Both corners must be the same zone type.";
                player.sendSystemMessage(Component.literal(msg).withStyle(ChatFormatting.RED));
                VillageLabor.LOGGER.warn("[ZoneAssignmentTool] {}", msg);
                return;
            }
            pendingCorner2.put(uuid, pos);
            player.sendSystemMessage(Component.literal(
                    "Corner 2 set at " + pos.toShortString() + " — right-click a worker to assign!")
                    .withStyle(ChatFormatting.GREEN));
        } else {
            // Both already set — reset corner 1 to this marker.
            pendingCorner1.put(uuid, pos);
            pendingCorner2.remove(uuid);
            pendingZoneType.put(uuid, type);
            player.sendSystemMessage(Component.literal(
                    "Zone reset — Corner 1 set at " + pos.toShortString() + " [" + type.getSerializedName().toUpperCase() + "]")
                    .withStyle(ChatFormatting.YELLOW));
        }
    }

    /**
     * Called from BaseWorkerEntity.mobInteract() when a worker is right-clicked
     * while holding this tool.
     */
    public static boolean tryAssignZone(Player player, BaseWorkerEntity worker) {
        UUID uuid = player.getUUID();
        if (!pendingCorner1.containsKey(uuid) || !pendingCorner2.containsKey(uuid)) {
            player.sendSystemMessage(Component.literal("Set 2 zone corners first!")
                    .withStyle(ChatFormatting.RED));
            return false;
        }

        BlockPos c1   = pendingCorner1.get(uuid);
        BlockPos c2   = pendingCorner2.get(uuid);
        ZoneType type = pendingZoneType.getOrDefault(uuid, ZoneType.LUMBER);

        if (!worker.getAcceptedZoneTypes().contains(type)) {
            String accepted = worker.getAcceptedZoneTypes().stream()
                    .map(t -> t.getSerializedName().toUpperCase())
                    .sorted()
                    .collect(Collectors.joining(" or "));
            String msg = "ERROR: Zone is " + type.getSerializedName().toUpperCase()
                    + " but worker accepts " + accepted + ". Zone type must match.";
            player.sendSystemMessage(Component.literal(msg).withStyle(ChatFormatting.RED));
            VillageLabor.LOGGER.warn("[ZoneAssignmentTool] {}", msg);
            return false;
        }

        int maxSide = Config.MAX_ZONE_SIDE.get();
        int sideX = Math.abs(c1.getX() - c2.getX()) + 1;
        int sideY = Math.abs(c1.getY() - c2.getY()) + 1;
        int sideZ = Math.abs(c1.getZ() - c2.getZ()) + 1;
        if (sideX > maxSide || sideY > maxSide || sideZ > maxSide) {
            String msg = "ERROR: Zone too large — " + sideX + "×" + sideY + "×" + sideZ
                    + " exceeds the maximum side length of " + maxSide
                    + " blocks (config: work.maxZoneSide).";
            player.sendSystemMessage(Component.literal(msg).withStyle(ChatFormatting.RED));
            VillageLabor.LOGGER.warn("[ZoneAssignmentTool] {}", msg);
            return false;
        }

        WorkerZone zone = new WorkerZone(c1, c2, type);
        worker.assignZone(zone);

        pendingCorner1.remove(uuid);
        pendingCorner2.remove(uuid);
        pendingZoneType.remove(uuid);

        player.sendSystemMessage(Component.literal(
                worker.getJobName() + ": Zone assigned! ["
                + type.getSerializedName().toUpperCase() + "] "
                + c1.toShortString() + " ↔ " + c2.toShortString())
                .withStyle(ChatFormatting.GOLD));
        return true;
    }

    /**
     * Called from SorterWorkerEntity.mobInteract() when a Sorter is right-clicked while holding this tool.
     * Assigns the pending SorterStation to the given sorter. Returns true if assignment succeeded.
     */
    public static boolean tryAssignStation(Player player, SorterWorkerEntity sorter) {
        UUID uuid = player.getUUID();
        BlockPos stationPos = pendingStation.get(uuid);
        if (stationPos == null) return false;

        pendingStation.remove(uuid);
        sorter.assignSorterStation(stationPos);

        player.sendSystemMessage(Component.literal(
                sorter.getJobName() + ": SorterStation assigned at " + stationPos.toShortString())
                .withStyle(ChatFormatting.GOLD));
        VillageLabor.LOGGER.info("[ZoneAssignmentTool] Assigned SorterStation {} to {}.", stationPos, sorter.getJobName());
        return true;
    }
}
