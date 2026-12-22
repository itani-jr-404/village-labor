package com.villagelabor.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public record OpenTravellerGuiPayload(
        Mode mode,
        BlockPos npcPos,
        UUID travellerUuid,
        boolean playerHasToken,
        List<TravellerWaypointData.NamedWaypoint> waypoints,
        List<TravellerWaypointData.RegisteredTraveller> travellers,
        List<LiveTraveller> liveTravellers
) implements CustomPacketPayload {

    public enum Mode { NPC, ANIMATE, FADE_IN }

    /** Live entity data for all loaded Traveller entities — used by the LOCATE view. */
    public record LiveTraveller(UUID uuid, String name, BlockPos pos) {}

    public static final Type<OpenTravellerGuiPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(VillageLabor.MODID, "open_traveller_gui"));

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static final StreamCodec<RegistryFriendlyByteBuf, OpenTravellerGuiPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeVarInt(p.mode().ordinal());
                        buf.writeLong(p.npcPos().asLong());
                        buf.writeUUID(p.travellerUuid());
                        buf.writeBoolean(p.playerHasToken());
                        buf.writeVarInt(p.waypoints().size());
                        for (var wp : p.waypoints()) {
                            buf.writeUtf(wp.name());
                            buf.writeLong(wp.pos().asLong());
                            buf.writeUtf(wp.dimension());
                        }
                        buf.writeVarInt(p.travellers().size());
                        for (var tv : p.travellers()) {
                            buf.writeUtf(tv.label());
                            buf.writeUUID(tv.uuid());
                            buf.writeLong(tv.pos().asLong());
                            buf.writeBoolean(tv.isDead());
                        }
                        buf.writeVarInt(p.liveTravellers().size());
                        for (var lt : p.liveTravellers()) {
                            buf.writeUUID(lt.uuid());
                            buf.writeUtf(lt.name());
                            buf.writeLong(lt.pos().asLong());
                        }
                    },
                    buf -> {
                        Mode mode = Mode.values()[buf.readVarInt()];
                        BlockPos npcPos = BlockPos.of(buf.readLong());
                        UUID travellerUuid = buf.readUUID();
                        boolean playerHasToken = buf.readBoolean();
                        int wpCount = buf.readVarInt();
                        List<TravellerWaypointData.NamedWaypoint> waypoints = new ArrayList<>();
                        for (int i = 0; i < wpCount; i++) {
                            waypoints.add(new TravellerWaypointData.NamedWaypoint(
                                    buf.readUtf(), BlockPos.of(buf.readLong()), buf.readUtf()));
                        }
                        int tvCount = buf.readVarInt();
                        List<TravellerWaypointData.RegisteredTraveller> travellers = new ArrayList<>();
                        for (int i = 0; i < tvCount; i++) {
                            travellers.add(new TravellerWaypointData.RegisteredTraveller(
                                    buf.readUtf(), buf.readUUID(), BlockPos.of(buf.readLong()), buf.readBoolean()));
                        }
                        int ltCount = buf.readVarInt();
                        List<LiveTraveller> liveTravellers = new ArrayList<>();
                        for (int i = 0; i < ltCount; i++) {
                            liveTravellers.add(new LiveTraveller(
                                    buf.readUUID(), buf.readUtf(), BlockPos.of(buf.readLong())));
                        }
                        return new OpenTravellerGuiPayload(mode, npcPos, travellerUuid, playerHasToken,
                                waypoints, travellers, liveTravellers);
                    }
            );

    public static void sendToClient(ServerPlayer player, Mode mode, BlockPos npcPos,
                                     UUID travellerUuid, boolean playerHasToken,
                                     List<TravellerWaypointData.NamedWaypoint> waypoints,
                                     List<TravellerWaypointData.RegisteredTraveller> travellers,
                                     List<LiveTraveller> liveTravellers) {
        PacketDistributor.sendToPlayer(player,
                new OpenTravellerGuiPayload(mode, npcPos, travellerUuid, playerHasToken,
                        waypoints, travellers, liveTravellers));
    }

    public static void sendToClient(ServerPlayer player, Mode mode) {
        sendToClient(player, mode, BlockPos.ZERO,
                new UUID(0, 0), false, List.of(), List.of(), List.of());
    }
}
