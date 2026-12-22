package com.villagelabor.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@EventBusSubscriber(modid = VillageLabor.MODID)
public class TravellerSpawnHandler {

    // Tracks previous night state so we can detect the exact night→day transition tick.
    private static boolean wasNight = false;
    // Prevents re-firing if spawnCheckIntervalTicks hasn't elapsed since the last spawn check.
    private static long lastSpawnCheckTick = -1;

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!level.dimension().equals(Level.OVERWORLD)) return;

        // Execute any deferred teleports whose wind-up delay has elapsed (runs every tick)
        TravellerActionHandler.processPendingTeleports(level);

        // Fire exactly once at the night→day transition (isDarkOutside goes true → false).
        boolean isNight = level.isDarkOutside();
        if (isNight != wasNight) {
            VillageLabor.LOGGER.info("[TravellerSpawn] isDarkOutside changed: {} → {}", wasNight, isNight);
        }
        boolean justBecameDay = wasNight && !isNight;
        wasNight = isNight;
        if (!justBecameDay) return;

        VillageLabor.LOGGER.info("[TravellerSpawn] Dawn transition detected — running spawn check.");

        // Collect existing Travellers first — if none exist, skip the interval guard so a
        // killed Traveller can respawn at the very next dawn rather than waiting a full day.
        AABB searchBox = new AABB(-8192, -512, -8192, 8192, 512, 8192);
        List<BlockPos> existingTravellers = level
                .getEntitiesOfClass(TravellerEntity.class, searchBox)
                .stream().map(Entity::blockPosition).toList();
        VillageLabor.LOGGER.info("[TravellerSpawn] Existing loaded Travellers: {}.", existingTravellers.size());

        // Interval guard: only applies when Travellers already exist (prevents double-spawning
        // from rapid /time set cycling). Skipped when world has no Travellers at all.
        long gameTime = level.getGameTime();
        if (!existingTravellers.isEmpty()
                && lastSpawnCheckTick >= 0
                && gameTime - lastSpawnCheckTick < Config.SPAWN_CHECK_INTERVAL_TICKS.get()) {
            VillageLabor.LOGGER.info("[TravellerSpawn] Skipped — interval not elapsed ({} / {} ticks).",
                    gameTime - lastSpawnCheckTick, Config.SPAWN_CHECK_INTERVAL_TICKS.get());
            return;
        }
        lastSpawnCheckTick = gameTime;

        List<BlockPos> villages = findVillageCentres(level);
        for (BlockPos villageCentre : villages) {
            boolean hasTraveller = existingTravellers.stream()
                    .anyMatch(p -> p.distSqr(villageCentre) < 256 * 256);
            // Fallback: check SavedData registrations — covers Travellers that have wandered
            // far from the centroid or are in an unloaded chunk
            if (!hasTraveller) {
                TravellerWaypointData data = TravellerWaypointData.get(level);
                hasTraveller = data.travellers.stream()
                        .filter(rt -> !rt.isDead())
                        .anyMatch(rt -> rt.pos().distSqr(villageCentre) < 256 * 256);
            }
            VillageLabor.LOGGER.info("[TravellerSpawn] Village at {} — hasTraveller={}.",
                    villageCentre, hasTraveller);

            if (!hasTraveller) {
                BlockPos spawnPos = findSurface(level, villageCentre);
                if (spawnPos != null) {
                    TravellerEntity traveller = ModEntities.TRAVELLER.get().create(level, EntitySpawnReason.MOB_SUMMONED);
                    if (traveller != null) {
                        traveller.setPersistenceRequired();
                        traveller.spawnPos = spawnPos;
                        var centre = Vec3.atCenterOf(spawnPos);
                        traveller.setPos(centre.x, centre.y, centre.z);
                        level.addFreshEntity(traveller);
                        VillageLabor.LOGGER.info("[TravellerSpawn] Spawned Traveller at {} near village centroid {}.", spawnPos, villageCentre);
                    }
                } else {
                    VillageLabor.LOGGER.info("[TravellerSpawn] No surface found near centroid {} — skipping.", villageCentre);
                }
            }
        }
        if (villages.isEmpty()) {
            VillageLabor.LOGGER.info("[TravellerSpawn] No villages (≥3 beds within 128 blocks) found near any player.");
        }
    }

    /**
     * Bed-clustering village detection, shared with {@link AgentSpawnHandler}.
     * PoiTypes.MEETING (bell) is not registered by the bell block in NeoForge 26.1.2,
     * so we use HOME (bed) clustering instead: ≥3 beds within 128 blocks of a player = one
     * village, centred on the bed centroid, deduped across players via a 64-block grid key.
     */
    static List<BlockPos> findVillageCentres(ServerLevel level) {
        PoiManager poi = level.getPoiManager();
        Set<Long> checkedSections = new HashSet<>(); // dedup villages across multiple players
        List<BlockPos> centres = new java.util.ArrayList<>();
        for (var sp : level.players()) {
            BlockPos playerPos = sp.blockPosition();
            List<BlockPos> beds = poi.getInRange(
                    holder -> holder.is(PoiTypes.HOME),
                    playerPos,
                    128,
                    PoiManager.Occupancy.ANY
            ).map(r -> r.getPos()).toList();

            if (beds.size() < 3) continue; // not enough beds — not a village

            // Village centre = centroid of nearby beds
            int cx = (int) beds.stream().mapToInt(BlockPos::getX).average().orElse(playerPos.getX());
            int cz = (int) beds.stream().mapToInt(BlockPos::getZ).average().orElse(playerPos.getZ());
            BlockPos villageCentre = new BlockPos(cx, playerPos.getY(), cz);

            // Quantize to 64-block grid to avoid double-processing the same village
            long sectionKey = ((long)(cx >> 6) << 32) | ((cz >> 6) & 0xFFFFFFFFL);
            if (!checkedSections.add(sectionKey)) continue;

            VillageLabor.LOGGER.info("[VillageDetect] Village at {} ({} beds).", villageCentre, beds.size());
            centres.add(villageCentre);
        }
        return centres;
    }

    static BlockPos findSurface(ServerLevel level, BlockPos center) {
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                BlockPos candidate = level.getHeightmapPos(
                        Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.offset(dx, 0, dz));
                BlockPos below = candidate.below();
                if (level.getBlockState(candidate).isAir() && level.getBlockState(below).isSolid()) {
                    return candidate;
                }
            }
        }
        return null;
    }
}
