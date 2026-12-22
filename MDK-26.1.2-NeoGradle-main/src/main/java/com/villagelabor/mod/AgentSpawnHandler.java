package com.villagelabor.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.List;

/**
 * Phase 14 — spawns one {@link AgentEntity} per village at dawn, mirroring
 * {@link TravellerSpawnHandler}. Village detection (bed clustering) and surface
 * finding are shared via that handler's static helpers.
 */
@EventBusSubscriber(modid = VillageLabor.MODID)
public class AgentSpawnHandler {

    // Tracks previous night state so we can detect the exact night→day transition tick.
    private static boolean wasNight = false;
    // Prevents re-firing if spawnCheckIntervalTicks hasn't elapsed since the last spawn check.
    private static long lastSpawnCheckTick = -1;

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!level.dimension().equals(Level.OVERWORLD)) return;

        // Fire exactly once at the night→day transition (isDarkOutside goes true → false).
        boolean isNight = level.isDarkOutside();
        boolean justBecameDay = wasNight && !isNight;
        wasNight = isNight;
        if (!justBecameDay) return;

        VillageLabor.LOGGER.info("[AgentSpawn] Dawn transition detected — running spawn check.");

        // Collect existing Agents first — if none exist, skip the interval guard so a
        // killed Agent can respawn at the very next dawn rather than waiting a full day.
        AABB searchBox = new AABB(-8192, -512, -8192, 8192, 512, 8192);
        List<BlockPos> existingAgents = level
                .getEntitiesOfClass(AgentEntity.class, searchBox)
                .stream().map(Entity::blockPosition).toList();
        VillageLabor.LOGGER.info("[AgentSpawn] Existing loaded Agents: {}.", existingAgents.size());

        // Interval guard: only applies when Agents already exist (prevents double-spawning
        // from rapid /time set cycling). Skipped when world has no Agents at all.
        long gameTime = level.getGameTime();
        if (!existingAgents.isEmpty()
                && lastSpawnCheckTick >= 0
                && gameTime - lastSpawnCheckTick < Config.AGENT_SPAWN_CHECK_INTERVAL_TICKS.get()) {
            VillageLabor.LOGGER.info("[AgentSpawn] Skipped — interval not elapsed ({} / {} ticks).",
                    gameTime - lastSpawnCheckTick, Config.AGENT_SPAWN_CHECK_INTERVAL_TICKS.get());
            return;
        }
        lastSpawnCheckTick = gameTime;

        List<BlockPos> villages = TravellerSpawnHandler.findVillageCentres(level);
        for (BlockPos villageCentre : villages) {
            boolean hasAgent = existingAgents.stream()
                    .anyMatch(p -> p.distSqr(villageCentre) < 256 * 256);
            // Fallback: check SavedData registrations — covers Agents that have wandered
            // far from the centroid or are in an unloaded chunk
            if (!hasAgent) {
                AgentSavedData data = AgentSavedData.get(level);
                hasAgent = data.agents.stream()
                        .filter(ra -> !ra.isDead())
                        .anyMatch(ra -> ra.pos().distSqr(villageCentre) < 256 * 256);
            }
            VillageLabor.LOGGER.info("[AgentSpawn] Village at {} — hasAgent={}.", villageCentre, hasAgent);

            if (!hasAgent) {
                BlockPos spawnPos = TravellerSpawnHandler.findSurface(level, villageCentre);
                if (spawnPos != null) {
                    AgentEntity agent = ModEntities.AGENT.get().create(level, EntitySpawnReason.MOB_SUMMONED);
                    if (agent != null) {
                        agent.setPersistenceRequired();
                        agent.spawnPos = spawnPos;
                        var centre = Vec3.atCenterOf(spawnPos);
                        agent.setPos(centre.x, centre.y, centre.z);
                        level.addFreshEntity(agent);
                        AgentSavedData.get(level).registerOrUpdate(agent.getUUID(), spawnPos);
                        VillageLabor.LOGGER.info("[AgentSpawn] Spawned Agent at {} near village centroid {}.", spawnPos, villageCentre);
                    }
                } else {
                    VillageLabor.LOGGER.info("[AgentSpawn] No surface found near centroid {} — skipping.", villageCentre);
                }
            }
        }
        if (villages.isEmpty()) {
            VillageLabor.LOGGER.info("[AgentSpawn] No villages (≥3 beds within 128 blocks) found near any player.");
        }
    }
}
