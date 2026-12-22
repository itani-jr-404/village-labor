package com.villagelabor.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class TravellerActionHandler {

    // --- Pending teleport scheduling ------------------------------------------------

    record PendingTeleport(UUID playerId, ServerLevel level, BlockPos safePos,
                           long executeAtTick, int cost) {}

    private static final List<PendingTeleport> PENDING = new ArrayList<>();

    /**
     * Called every server tick from TravellerSpawnHandler. Executes any scheduled
     * teleports whose delay has elapsed.
     */
    static void processPendingTeleports(ServerLevel level) {
        PENDING.removeIf(p -> {
            if (!p.level().equals(level)) return false;
            if (p.executeAtTick() > level.getGameTime()) return false;

            ServerPlayer player = level.getServer().getPlayerList().getPlayer(p.playerId());
            if (player != null && player.isAlive()) {
                player.stopRiding(); // eject from Camel (or any vehicle) right before moving
                player.teleportTo(p.safePos().getX() + 0.5, p.safePos().getY(), p.safePos().getZ() + 0.5);
                player.sendSystemMessage(Component.literal(
                        "§6The Traveller found you and took you to your destination. §7(§f"
                                + p.cost() + (p.cost() == 1 ? " emerald" : " emeralds") + "§7)"));
                OpenTravellerGuiPayload.sendToClient(player, OpenTravellerGuiPayload.Mode.FADE_IN);
            }
            return true;
        });
    }

    // --- Cooldown tracking ----------------------------------------------------------

    private static final Map<UUID, Long> COOLDOWNS = new HashMap<>();
    private static final long COOLDOWN_TICKS = 100L; // 5 seconds at 20 TPS

    // --- Packet handler -------------------------------------------------------------

    public static void handle(TravellerActionPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer player = (ServerPlayer) ctx.player();
            ServerLevel level = (ServerLevel) player.level();
            TravellerWaypointData data = TravellerWaypointData.get(level);

            switch (payload.actionType()) {
                case ADD_WAYPOINT -> {
                    String name = payload.name().trim();
                    if (name.isEmpty()) {
                        player.sendSystemMessage(Component.literal("§cPlease enter a name."));
                        return;
                    }
                    data.customWaypoints.add(new TravellerWaypointData.NamedWaypoint(
                            name, payload.pos(),
                            level.dimension().identifier().toString()));
                    data.setDirty();
                    player.sendSystemMessage(Component.literal("§aWaypoint '§f" + name + "§a' saved."));
                }
                case REMOVE_WAYPOINT -> {
                    int idx = payload.index();
                    if (idx < data.travellers.size()) {
                        String removed = data.travellers.get(idx).label();
                        data.travellers.remove(idx);
                        data.setDirty();
                        player.sendSystemMessage(Component.literal("§7Removed Traveller '§f" + removed + "§7'."));
                    } else {
                        int wpIdx = idx - data.travellers.size();
                        if (wpIdx >= 0 && wpIdx < data.customWaypoints.size()) {
                            String removed = data.customWaypoints.get(wpIdx).name();
                            data.customWaypoints.remove(wpIdx);
                            data.setDirty();
                            player.sendSystemMessage(Component.literal("§7Removed waypoint '§f" + removed + "§7'."));
                        }
                    }
                }
                case TELEPORT -> {
                    BlockPos dest = payload.pos();
                    String dimensionId = payload.name(); // waypoint dimension (empty = skip check)
                    performTeleport(player, level, data, dest, dimensionId);
                }
                case TELEPORT_TO_TRAVELLER -> {
                    UUID travellerUuid;
                    try { travellerUuid = UUID.fromString(payload.name()); }
                    catch (IllegalArgumentException e) {
                        player.sendSystemMessage(Component.literal("§cInvalid Traveller reference."));
                        return;
                    }
                    BlockPos dest = null;
                    Entity entity = level.getEntity(travellerUuid);
                    if (entity != null) {
                        dest = entity.blockPosition();
                    } else {
                        for (TravellerWaypointData.RegisteredTraveller rt : data.travellers) {
                            if (rt.uuid().equals(travellerUuid)) {
                                dest = rt.pos();
                                break;
                            }
                        }
                    }
                    if (dest == null) {
                        player.sendSystemMessage(Component.literal("§cCould not find that Traveller."));
                        return;
                    }
                    performTeleport(player, level, data, dest, "");
                }
                case REGISTER_TRAVELLER -> {
                    BlockPos npcPos = payload.pos();
                    UUID uuid = TravellerWaypointData.RegisteredTraveller.NIL_UUID;
                    try { uuid = UUID.fromString(payload.name()); }
                    catch (IllegalArgumentException ignored) {}

                    final UUID finalUuid = uuid;
                    if (!uuid.equals(TravellerWaypointData.RegisteredTraveller.NIL_UUID)) {
                        if (data.travellers.stream().anyMatch(t -> t.uuid().equals(finalUuid))) {
                            player.sendSystemMessage(Component.literal("§7This Traveller is already registered."));
                            return;
                        }
                    } else {
                        if (data.travellers.stream().anyMatch(t -> t.pos().equals(npcPos))) {
                            player.sendSystemMessage(Component.literal("§7This Traveller is already registered."));
                            return;
                        }
                    }

                    String entityName = "Traveller";
                    if (!uuid.equals(TravellerWaypointData.RegisteredTraveller.NIL_UUID)) {
                        Entity entityRef = level.getEntity(uuid);
                        if (entityRef != null) {
                            entityName = entityRef.getDisplayName().getString();
                        }
                    }
                    String label = entityName + " (at " + npcPos.getX() + ", " + npcPos.getZ() + ")";
                    data.travellers.add(new TravellerWaypointData.RegisteredTraveller(label, uuid, npcPos, false));
                    data.setDirty();
                    player.sendSystemMessage(Component.literal("§aTraveller '§f" + label + "§a' registered."));
                }
                case BUY_TOKEN -> {
                    for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                        if (player.getInventory().getItem(i).getItem() instanceof TravellerTokenItem) {
                            player.sendSystemMessage(Component.literal("§7You already have a Traveller's Token."));
                            return;
                        }
                    }
                    int cost = Config.TOKEN_COST_EMERALDS.get();
                    if (countEmeralds(player) < cost) {
                        player.sendSystemMessage(Component.literal("§cYou need §f" + cost + " emerald(s)§c to buy a Token."));
                        return;
                    }
                    removeEmeralds(player, cost);
                    player.getInventory().add(new ItemStack(VillageLabor.TRAVELLER_TOKEN.get()));
                    player.sendSystemMessage(Component.literal("§aThe Traveller hands you a Token."));
                }
                case CLOSE_GUI -> {
                    try {
                        UUID travellerUuid = UUID.fromString(payload.name());
                        Entity entity = level.getEntity(travellerUuid);
                        if (entity instanceof TravellerEntity traveller) {
                            traveller.resetInteractionCooldown();
                        }
                    } catch (IllegalArgumentException ignored) {}
                }
            }
        });
    }

    private static void performTeleport(ServerPlayer player, ServerLevel level,
                                        TravellerWaypointData data, BlockPos dest, String dimensionId) {
        // 0. Dimension check — reject cross-dimension teleports (mod is single-player only)
        if (!dimensionId.isEmpty()) {
            String playerDim = level.dimension().identifier().toString();
            if (!playerDim.equals(dimensionId)) {
                player.sendSystemMessage(Component.literal(
                        "§cThat waypoint is in another dimension (§f" + dimensionId + "§c). Travel there first."));
                return;
            }
        }

        // 1. Cooldown check
        long now = level.getGameTime();
        long lastTeleport = COOLDOWNS.getOrDefault(player.getUUID(), -1L);
        if (lastTeleport >= 0 && now - lastTeleport < COOLDOWN_TICKS) {
            long remaining = COOLDOWN_TICKS - (now - lastTeleport);
            int remainingSecs = (int) Math.ceil(remaining / 20.0);
            player.sendSystemMessage(Component.literal(
                    "§cTeleport on cooldown — §f" + remainingSecs + "s§c remaining."));
            return;
        }

        // 2. Distance-scaled cost: base±1 emerald by range (< 500 / 500–2000 / > 2000 blocks)
        int baseCost = Config.TELEPORT_COST_EMERALDS.get();
        double dist = Math.sqrt(player.blockPosition().distSqr(dest));
        int cost;
        if (dist < 500) {
            cost = Math.max(1, baseCost - 1);
        } else if (dist < 2000) {
            cost = baseCost;
        } else {
            cost = baseCost + 1;
        }

        // 3. Emerald check with distance-accurate cost
        int emeraldCount = countEmeralds(player);
        if (emeraldCount < cost) {
            player.sendSystemMessage(Component.literal(
                    "§cNot enough emeralds (need §f" + cost + "§c for this distance, have §f"
                            + emeraldCount + "§c)."));
            return;
        }

        // 4. Safety scan — BEFORE charging (same as before)
        BlockPos safePos = dest;
        boolean found = false;
        for (int i = 0; i < 12; i++) {
            if (!level.getBlockState(safePos).isSolid() && !level.getBlockState(safePos.above()).isSolid()) {
                found = true;
                break;
            }
            safePos = safePos.above();
        }
        if (!found || level.getFluidState(safePos).is(FluidTags.LAVA)) {
            player.sendSystemMessage(Component.literal("§cInvalid/Unsafe position for teleport."));
            return;
        }

        // 5. All checks passed — charge, record cooldown, send ANIMATE, schedule deferred teleport
        removeEmeralds(player, cost);
        COOLDOWNS.put(player.getUUID(), now);
        OpenTravellerGuiPayload.sendToClient(player, OpenTravellerGuiPayload.Mode.ANIMATE);
        // Actual teleportTo + FADE_IN fires after 20 ticks (one fade-to-black duration)
        PENDING.add(new PendingTeleport(player.getUUID(), level, safePos, now + 20, cost));
    }

    // --- Utilities ------------------------------------------------------------------

    private static int countEmeralds(ServerPlayer player) {
        int count = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (!s.isEmpty() && s.is(Items.EMERALD)) count += s.getCount();
        }
        return count;
    }

    private static void removeEmeralds(ServerPlayer player, int amount) {
        int remaining = amount;
        for (int i = 0; i < player.getInventory().getContainerSize() && remaining > 0; i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (!s.isEmpty() && s.is(Items.EMERALD)) {
                int take = Math.min(s.getCount(), remaining);
                s.shrink(take);
                remaining -= take;
            }
        }
    }
}
