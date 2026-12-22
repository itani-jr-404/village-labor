package com.villagelabor.mod;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.List;

public class TravellerWaypointData extends SavedData {

    public static final String KEY = "traveller_waypoints";

    public final List<NamedWaypoint> customWaypoints = new ArrayList<>();
    public final List<RegisteredTraveller> travellers = new ArrayList<>();

    public record NamedWaypoint(String name, BlockPos pos, String dimension) {
        public static final Codec<NamedWaypoint> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("name").forGetter(NamedWaypoint::name),
                BlockPos.CODEC.fieldOf("pos").forGetter(NamedWaypoint::pos),
                Codec.STRING.fieldOf("dim").forGetter(NamedWaypoint::dimension)
        ).apply(i, NamedWaypoint::new));
    }

    // uuid and isDead are optional for backwards compat with old saves
    public record RegisteredTraveller(String label, java.util.UUID uuid, BlockPos pos, boolean isDead) {
        static final java.util.UUID NIL_UUID = new java.util.UUID(0, 0);
        public static final Codec<RegisteredTraveller> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("label").forGetter(RegisteredTraveller::label),
                Codec.STRING.xmap(java.util.UUID::fromString, java.util.UUID::toString)
                        .optionalFieldOf("uuid", NIL_UUID)
                        .forGetter(RegisteredTraveller::uuid),
                BlockPos.CODEC.fieldOf("pos").forGetter(RegisteredTraveller::pos),
                Codec.BOOL.optionalFieldOf("dead", false).forGetter(RegisteredTraveller::isDead)
        ).apply(i, RegisteredTraveller::new));
    }

    // MC 26.x serialization: Codec-based approach via SavedDataType
    public static final Codec<TravellerWaypointData> CODEC = RecordCodecBuilder.create(i -> i.group(
            NamedWaypoint.CODEC.listOf().fieldOf("waypoints").forGetter(d -> d.customWaypoints),
            RegisteredTraveller.CODEC.listOf().fieldOf("travellers").forGetter(d -> d.travellers)
    ).apply(i, (waypoints, travellerList) -> {
        TravellerWaypointData data = new TravellerWaypointData();
        data.customWaypoints.addAll(waypoints);
        data.travellers.addAll(travellerList);
        return data;
    }));

    public static final SavedDataType<TravellerWaypointData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(VillageLabor.MODID, KEY),
            TravellerWaypointData::new,
            CODEC
    );

    public static TravellerWaypointData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }
}
