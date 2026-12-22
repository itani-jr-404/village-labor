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
import java.util.UUID;

/**
 * World-level registry of spawned Agents. Mirrors the RegisteredTraveller half of
 * {@link TravellerWaypointData}: lets the one-per-village spawn check work even when
 * an Agent's chunk is unloaded, and lets a killed Agent be respawned at the next dawn.
 */
public class AgentSavedData extends SavedData {

    public static final String KEY = "village_agents";

    public final List<RegisteredAgent> agents = new ArrayList<>();

    public record RegisteredAgent(UUID uuid, BlockPos pos, boolean isDead) {
        public static final Codec<RegisteredAgent> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.xmap(UUID::fromString, UUID::toString)
                        .fieldOf("uuid")
                        .forGetter(RegisteredAgent::uuid),
                BlockPos.CODEC.fieldOf("pos").forGetter(RegisteredAgent::pos),
                Codec.BOOL.optionalFieldOf("dead", false).forGetter(RegisteredAgent::isDead)
        ).apply(i, RegisteredAgent::new));
    }

    public static final Codec<AgentSavedData> CODEC = RecordCodecBuilder.create(i -> i.group(
            RegisteredAgent.CODEC.listOf().fieldOf("agents").forGetter(d -> d.agents)
    ).apply(i, agentList -> {
        AgentSavedData data = new AgentSavedData();
        data.agents.addAll(agentList);
        return data;
    }));

    public static final SavedDataType<AgentSavedData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(VillageLabor.MODID, KEY),
            AgentSavedData::new,
            CODEC
    );

    public static AgentSavedData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    /** Update the entry with this UUID, or re-anchor a nearby stale entry (kill+respawn), or add a new one. */
    public void registerOrUpdate(UUID uuid, BlockPos pos) {
        for (int i = 0; i < agents.size(); i++) {
            if (agents.get(i).uuid().equals(uuid)) {
                agents.set(i, new RegisteredAgent(uuid, pos, false));
                setDirty();
                return;
            }
        }
        // No UUID match — re-anchor a registered entry near this position (same village)
        for (int i = 0; i < agents.size(); i++) {
            if (agents.get(i).pos().distSqr(pos) < 128 * 128) {
                agents.set(i, new RegisteredAgent(uuid, pos, false));
                setDirty();
                return;
            }
        }
        agents.add(new RegisteredAgent(uuid, pos, false));
        setDirty();
    }

    public void markDead(UUID uuid, BlockPos deathPos) {
        for (int i = 0; i < agents.size(); i++) {
            if (agents.get(i).uuid().equals(uuid)) {
                agents.set(i, new RegisteredAgent(uuid, deathPos, true));
                setDirty();
                return;
            }
        }
    }
}
