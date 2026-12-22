package com.villagelabor.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockItemTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class ForesterWorkerEntity extends BaseWorkerEntity {

    // ── Constants ─────────────────────────────────────────────────────────

    private static final int CHEST_ZONE_MARGIN       = 20;
    private static final int COLLECT_STUCK_TIMEOUT   = 12; // ~3 seconds (12 state ticks × 5 game ticks / 20 = 3s)
    // Extra Y above the zone top to catch drops from tall trees outside the zone ceiling.
    private static final int DROP_SCAN_Y_MARGIN      = 16;
    private static final int BONEMEAL_DELAY_TICKS    = 3;
    private static final double CHEST_REACH_SQ       = 3.5 * 3.5;
    private static final double PLANT_REACH_SQ       = 4.0 * 4.0;
    private static final double PICKUP_REACH_SQ      = 2.5 * 2.5;
    // Sticks and apples cap at 64 each; worker continues working but shows a warning.
    private static final int MAX_BYPRODUCT_STACK     = 64;

    // ── Worker state — saplings ───────────────────────────────────────────

    private List<ItemStack> carriedSaplings = new ArrayList<>();
    private int carriedBonemeal = 0;

    private BlockPos targetSpot   = null; // soil block we intend to plant at
    private UUID     targetDropId = null; // UUID of the sapling item entity we're collecting

    private int bonemealCount = 0; // applications used on the current sapling
    private int bonemealDelay = 0; // inter-application delay counter

    // ── Worker state — byproducts ─────────────────────────────────────────

    private int  byproductSticks              = 0;
    private int  byproductApples              = 0;
    private UUID byproductDropId              = null;
    private int  collectByproductStuckTicks   = 0;
    // Tracks the last (sticks+apples)/16 band we logged a deposit-failure for.
    // Reset to 0 after a successful deposit so the log fires again on next overflow.
    private int  lastByproductLogBand         = 0;
    // True when the current DEPOSITING_BYPRODUCTS was triggered by a zone change.
    // Only in this case should depositChestPos be nulled after deposit (to force rediscovery
    // in the new zone AABB); normal cycle deposits keep it to avoid per-cycle discovery spam.
    private boolean isZoneChangeDeposit = false;

    // ── Log-spam guards ───────────────────────────────────────────────────

    private boolean noSaplingsLogged = false;
    private boolean noSpotLogged     = false;
    private boolean noChestLogged    = false;

    // Stuck-on-sapling-drop counter — ticks nav has been done without reaching the target.
    private int collectStuckTicks = 0;
    // UUIDs of sapling drops that timed out this cycle (e.g. stuck on undecayed leaves).
    // Cleared when the worker visits the WorkerChest, so they are retried next cycle.
    private final Set<UUID> unreachableSaplingDrops  = new HashSet<>();
    // UUIDs of byproduct drops (sticks/apples) that timed out this cycle.
    // Cleared on WorkerChest visit so they are retried next cycle.
    private final Set<UUID> unreachableByproductDrops = new HashSet<>();

    // ── Constructor ───────────────────────────────────────────────────────

    public ForesterWorkerEntity(EntityType<? extends ForesterWorkerEntity> type, Level level) {
        super(type, level);
    }

    // ── BaseWorkerEntity abstract methods ─────────────────────────────────

    @Override protected String getWorkerTypeName()  { return "Forester"; }

    @Override
    public ZoneType getAcceptedZoneType() { return ZoneType.FORESTRY; }

    @Override
    public Set<ZoneType> getAcceptedZoneTypes() { return Set.of(ZoneType.LUMBER, ZoneType.FORESTRY); }

    @Override
    protected boolean hasRequiredTool() { return true; } // no tool required

    @Override
    protected void onNeedsSatisfied() {
        if (noSpotLogged && !isCompanionMode()) {
            // Solo mode: zone was found full last cycle — re-verify a spot opened before fetching.
            // Prevents the deposit→fetch→no-spots→deposit infinite loop.
            state = WorkerState.FINDING_PLANT_SPOT;
        } else {
            state = isCompanionMode()
                    ? WorkerState.SCANNING_FOR_SAPLING_DROPS
                    : WorkerState.FETCHING_FORESTER_SUPPLIES;
        }
    }

    @Override
    protected AABB getChestSearchAABB() {
        if (assignedZone == null) return null;
        return new AABB(
            assignedZone.minX() - CHEST_ZONE_MARGIN, assignedZone.minY() - CHEST_ZONE_MARGIN, assignedZone.minZ() - CHEST_ZONE_MARGIN,
            assignedZone.maxX() + CHEST_ZONE_MARGIN, assignedZone.maxY() + CHEST_ZONE_MARGIN, assignedZone.maxZ() + CHEST_ZONE_MARGIN
        );
    }

    @Override
    protected void onZoneChanged() {
        super.onZoneChanged();
        workerChestPos  = null;     // force rediscovery with the new zone's AABB
        salaryChestPos  = null;
        targetSpot      = null;
        targetDropId    = null;
        byproductDropId = null;
        noSaplingsLogged = false;
        noSpotLogged     = false;
        noChestLogged    = false;
        collectStuckTicks          = 0;
        collectByproductStuckTicks = 0;
        getNavigation().stop();

        // Deposit byproducts before switching zone, same pattern as Lumberjack deposits carried items.
        if (byproductSticks > 0 || byproductApples > 0) {
            int total = byproductSticks + byproductApples;
            VillageLabor.LOGGER.info("{}Zone changed — depositing {} byproduct(s) first.", tag(), total);
            isZoneChangeDeposit = true;
            state = WorkerState.DEPOSITING_BYPRODUCTS;
            // depositChestPos preserved so handleDepositingByproducts can navigate there.
        } else {
            depositChestPos = null;
            isZoneChangeDeposit = false;
            state = WorkerState.IDLE;
        }
        // carriedSaplings and carriedBonemeal are intentionally preserved across zone reassignments.
    }

    // ── Floating status override ──────────────────────────────────────────

    /** Show a red warning when either byproduct cap is reached. */
    @Override
    protected Component floatingStatusOverride() {
        if (byproductSticks >= MAX_BYPRODUCT_STACK || byproductApples >= MAX_BYPRODUCT_STACK) {
            return Component.literal("Byproducts full — needs deposit").withStyle(ChatFormatting.RED);
        }
        return null;
    }

    // ── Mode detection ────────────────────────────────────────────────────

    /** True when assigned to a LUMBER zone — works alongside the Lumberjack. */
    private boolean isCompanionMode() {
        return assignedZone != null && assignedZone.type == ZoneType.LUMBER;
    }

    // ── State machine dispatch ────────────────────────────────────────────

    @Override
    protected void handleJobTick(WorkerState currentState) {
        switch (currentState) {
            case SCANNING_FOR_SAPLING_DROPS -> handleScanningForDrops();
            case COLLECTING_SAPLING_DROP    -> handleCollectingDrop();
            case SCANNING_FOR_BYPRODUCTS    -> handleScanningForByproducts();
            case COLLECTING_BYPRODUCT_DROP  -> handleCollectingByproductDrop();
            case FETCHING_FORESTER_SUPPLIES -> handleFetchingSupplies();
            case FINDING_PLANT_SPOT         -> handleFindingSpot();
            case WALKING_TO_PLANT_SPOT      -> handleWalkingToSpot();
            case PLANTING_SAPLING           -> handlePlanting();
            case APPLYING_BONEMEAL          -> handleApplyingBonemeal();
            case DEPOSITING_BYPRODUCTS      -> handleDepositingByproducts();
            default -> { }
        }
    }

    // ── State handlers ────────────────────────────────────────────────────

    private void handleScanningForDrops() {
        if (assignedZone == null) { state = WorkerState.IDLE; return; }

        // If already carrying enough saplings AND zone still has spots, skip straight to planting.
        // When noSpotLogged=true the zone is full — suppress the shortcut so we still scan for drops
        // (saplings for when a spot re-opens, byproducts for collection) instead of spinning on FINDING_PLANT_SPOT.
        if (!noSpotLogged && getTotalCarriedSaplings() >= Config.FORESTER_CARRY_CAPACITY.get()) {
            state = WorkerState.FINDING_PLANT_SPOT;
            return;
        }

        // Scan the zone AABB (plus extra Y above) for sapling item entities.
        AABB scanBox = new AABB(
            assignedZone.minX(), assignedZone.minY() - 2,  assignedZone.minZ(),
            assignedZone.maxX() + 1, assignedZone.maxY() + DROP_SCAN_Y_MARGIN, assignedZone.maxZ() + 1
        );
        List<ItemEntity> drops = level().getEntitiesOfClass(ItemEntity.class, scanBox,
                e -> e.isAlive() && e.getItem().is(ItemTags.SAPLINGS)
                        && !unreachableSaplingDrops.contains(e.getUUID()));

        if (!drops.isEmpty()) {
            ItemEntity nearest = null;
            double bestDist = Double.MAX_VALUE;
            for (ItemEntity e : drops) {
                double d = distanceToSqr(e);
                if (d < bestDist) { bestDist = d; nearest = e; }
            }
            if (nearest != null) {
                targetDropId = nearest.getUUID();
                getNavigation().moveTo(nearest, 1.0);
                state = WorkerState.COLLECTING_SAPLING_DROP;
                VillageLabor.LOGGER.info("{}Found sapling drop — going to collect.", tag());
                return;
            }
        }

        // No sapling drops — check for sticks/apples before fetching from chest.
        state = WorkerState.SCANNING_FOR_BYPRODUCTS;
    }

    private void handleCollectingDrop() {
        if (targetDropId == null) { state = WorkerState.SCANNING_FOR_SAPLING_DROPS; return; }

        // Locate the entity by UUID within a generous search box.
        ItemEntity target = null;
        AABB searchBox = getBoundingBox().inflate(24);
        for (ItemEntity e : level().getEntitiesOfClass(ItemEntity.class, searchBox)) {
            if (targetDropId.equals(e.getUUID()) && e.isAlive()) { target = e; break; }
        }

        if (target == null) {
            VillageLabor.LOGGER.info("{}Sapling drop despawned — rescanning.", tag());
            targetDropId = null;
            state = WorkerState.SCANNING_FOR_SAPLING_DROPS;
            return;
        }

        // Re-path when stalled; abandon the drop if stuck too long (e.g. on undecayed leaves).
        if (getNavigation().isDone()) {
            if (++collectStuckTicks >= COLLECT_STUCK_TIMEOUT) {
                VillageLabor.LOGGER.info("{}Cannot reach sapling drop — skipping until next cycle.", tag());
                unreachableSaplingDrops.add(targetDropId);
                targetDropId     = null;
                collectStuckTicks = 0;
                state = WorkerState.SCANNING_FOR_SAPLING_DROPS;
                return;
            }
            getNavigation().moveTo(target, 1.0);
        } else {
            collectStuckTicks = 0;
            // Mid-path wedge (nav active but body not moving) isn't caught by the isDone timeout.
            if (tickStuckDetection(target.blockPosition())) {
                VillageLabor.LOGGER.info("{}Cannot reach sapling drop (wedged) — skipping until next cycle.", tag());
                unreachableSaplingDrops.add(targetDropId);
                targetDropId = null;
                state = WorkerState.SCANNING_FOR_SAPLING_DROPS;
                return;
            }
        }

        // Collect once close enough.
        if (distanceToSqr(target) <= PICKUP_REACH_SQ) {
            ItemStack collected = target.getItem().copy();
            carriedSaplings.add(collected);
            target.discard();
            targetDropId      = null;
            collectStuckTicks = 0;
            resetStuckDetection();
            VillageLabor.LOGGER.info("{}Collected {}x {}. Carrying: {}.",
                    tag(), collected.getCount(), collected.getHoverName().getString(), carriedSaplingBreakdown());

            if (getTotalCarriedSaplings() >= Config.FORESTER_CARRY_CAPACITY.get()) {
                state = WorkerState.FINDING_PLANT_SPOT;
            } else {
                state = WorkerState.SCANNING_FOR_SAPLING_DROPS; // look for more drops
            }
        }
    }

    private void handleScanningForByproducts() {
        if (assignedZone == null) { state = WorkerState.FETCHING_FORESTER_SUPPLIES; return; }

        // If both caps are full, deposit before the next work cycle.
        if (byproductSticks >= MAX_BYPRODUCT_STACK && byproductApples >= MAX_BYPRODUCT_STACK) {
            state = WorkerState.DEPOSITING_BYPRODUCTS;
            return;
        }

        AABB scanBox = new AABB(
            assignedZone.minX(), assignedZone.minY() - 2,  assignedZone.minZ(),
            assignedZone.maxX() + 1, assignedZone.maxY() + DROP_SCAN_Y_MARGIN, assignedZone.maxZ() + 1
        );

        ItemEntity nearest = null;
        double bestDist = Double.MAX_VALUE;
        for (ItemEntity e : level().getEntitiesOfClass(ItemEntity.class, scanBox)) {
            if (!e.isAlive()) continue;
            if (unreachableByproductDrops.contains(e.getUUID())) continue;
            Item item = e.getItem().getItem();
            if (item == Items.STICK  && byproductSticks  < MAX_BYPRODUCT_STACK) { /* collect */ }
            else if (item == Items.APPLE && byproductApples < MAX_BYPRODUCT_STACK) { /* collect */ }
            else continue;
            double d = distanceToSqr(e);
            if (d < bestDist) { bestDist = d; nearest = e; }
        }

        if (nearest != null) {
            byproductDropId = nearest.getUUID();
            getNavigation().moveTo(nearest, 1.0);
            state = WorkerState.COLLECTING_BYPRODUCT_DROP;
            VillageLabor.LOGGER.info("{}Found byproduct drop ({}) — going to collect.",
                    tag(), nearest.getItem().getHoverName().getString());
            return;
        }

        // No byproduct drops found.
        // If we already have saplings AND the zone has open spots, go plant directly — no chest
        // visit needed. If the zone is full (noSpotLogged) we idle and wait for spots to open
        // rather than spamming the chest open/close on every cycle.
        if (getTotalCarriedSaplings() > 0) {
            state = noSpotLogged ? WorkerState.IDLE : WorkerState.FINDING_PLANT_SPOT;
        } else {
            state = WorkerState.FETCHING_FORESTER_SUPPLIES;
        }
    }

    private void handleCollectingByproductDrop() {
        if (byproductDropId == null) { state = WorkerState.SCANNING_FOR_BYPRODUCTS; return; }

        ItemEntity target = null;
        AABB searchBox = getBoundingBox().inflate(24);
        for (ItemEntity e : level().getEntitiesOfClass(ItemEntity.class, searchBox)) {
            if (byproductDropId.equals(e.getUUID()) && e.isAlive()) { target = e; break; }
        }

        if (target == null) {
            VillageLabor.LOGGER.info("{}Byproduct drop despawned — rescanning.", tag());
            byproductDropId = null;
            state = WorkerState.SCANNING_FOR_BYPRODUCTS;
            return;
        }

        if (getNavigation().isDone()) {
            if (++collectByproductStuckTicks >= COLLECT_STUCK_TIMEOUT) {
                VillageLabor.LOGGER.info("{}Cannot reach byproduct drop — skipping until next cycle.", tag());
                unreachableByproductDrops.add(byproductDropId);
                byproductDropId            = null;
                collectByproductStuckTicks = 0;
                state = WorkerState.SCANNING_FOR_BYPRODUCTS;
                return;
            }
            getNavigation().moveTo(target, 1.0);
        } else {
            collectByproductStuckTicks = 0;
            // Mid-path wedge (nav active but body not moving) isn't caught by the isDone timeout.
            if (tickStuckDetection(target.blockPosition())) {
                VillageLabor.LOGGER.info("{}Cannot reach byproduct drop (wedged) — skipping until next cycle.", tag());
                unreachableByproductDrops.add(byproductDropId);
                byproductDropId = null;
                state = WorkerState.SCANNING_FOR_BYPRODUCTS;
                return;
            }
        }

        if (distanceToSqr(target) <= PICKUP_REACH_SQ) {
            Item item      = target.getItem().getItem();
            int  available = target.getItem().getCount();
            int  collected = 0;

            if (item == Items.STICK && byproductSticks < MAX_BYPRODUCT_STACK) {
                collected       = Math.min(available, MAX_BYPRODUCT_STACK - byproductSticks);
                byproductSticks += collected;
                VillageLabor.LOGGER.info("{}Collected {}x Stick. Byproducts: {} sticks, {} apples.",
                        tag(), collected, byproductSticks, byproductApples);
            } else if (item == Items.APPLE && byproductApples < MAX_BYPRODUCT_STACK) {
                collected       = Math.min(available, MAX_BYPRODUCT_STACK - byproductApples);
                byproductApples += collected;
                VillageLabor.LOGGER.info("{}Collected {}x Apple. Byproducts: {} sticks, {} apples.",
                        tag(), collected, byproductSticks, byproductApples);
            }

            if (collected >= available) {
                target.discard();
            } else if (collected > 0) {
                target.getItem().shrink(collected);
            }

            byproductDropId            = null;
            collectByproductStuckTicks = 0;
            resetStuckDetection();
            state = WorkerState.SCANNING_FOR_BYPRODUCTS; // look for more
        }
    }

    private void handleFetchingSupplies() {
        // New chest visit = new cycle: previously unreachable drops may have fallen by now.
        unreachableSaplingDrops.clear();
        unreachableByproductDrops.clear();
        if (workerChestPos == null) {
            if (!noChestLogged) {
                VillageLabor.LOGGER.info("{}No WorkerChest — idling.", tag());
                noChestLogged = true;
            }
            state = WorkerState.IDLE;
            return;
        }
        noChestLogged = false;

        if (distanceToSqr(Vec3.atCenterOf(workerChestPos)) > CHEST_REACH_SQ) {
            if (tickStuckDetection(workerChestPos)) {
                // Can't reach chest — go to IDLE so player can reposition it.
                VillageLabor.LOGGER.info("{}Cannot reach WorkerChest — going IDLE.", tag());
                state = WorkerState.IDLE;
                return;
            }
            if (getNavigation().isDone()) {
                getNavigation().moveTo(workerChestPos.getX() + 0.5, workerChestPos.getY(),
                        workerChestPos.getZ() + 0.5, 1.0);
            }
            return;
        }

        // At the chest.
        resetStuckDetection();
        int capacity = Config.FORESTER_CARRY_CAPACITY.get();

        // Zone is full and inventory is at capacity — deposit carried saplings to WorkerChest so
        // new drops that appear while waiting for trees to grow can be picked up without waste.
        // Return immediately to SCANNING_FOR_SAPLING_DROPS rather than continuing into the take
        // block below — otherwise takeSaplingsFromChest pulls the saplings straight back out of
        // the chest we just put them into, creating an infinite deposit→take loop every ~1.5 s.
        if (noSpotLogged && getTotalCarriedSaplings() >= capacity
                && level().getBlockEntity(workerChestPos) instanceof WorkerChestBlockEntity wc) {
            depositCarriedSaplingsToWorkerChest(wc);
            // Companion mode: keep scanning for drops (Lumberjack may still be cutting).
            // Solo mode: zone full — idle silently; don't re-fetch the saplings we just deposited.
            state = isCompanionMode()
                    ? WorkerState.SCANNING_FOR_SAPLING_DROPS
                    : WorkerState.IDLE;
            return;
        }

        int taken     = WorkerNeedsHelper.takeSaplingsFromChest(level(), workerChestPos, carriedSaplings, capacity);
        int boneTaken = WorkerNeedsHelper.takeBonemealFromChest(level(), workerChestPos,
                Math.max(0, Config.FORESTER_MAX_BONEMEAL.get() - carriedBonemeal));
        carriedBonemeal += boneTaken;

        if (getTotalCarriedSaplings() == 0) {
            if (!noSaplingsLogged) {
                String nextAction = isCompanionMode() ? "rescanning zone" : "idling";
                VillageLabor.LOGGER.info("{}No saplings in WorkerChest — {}.", tag(), nextAction);
                noSaplingsLogged = true;
            }
            // Deposit any accumulated byproducts before going idle/rescanning.
            if (byproductSticks > 0 || byproductApples > 0) {
                state = WorkerState.DEPOSITING_BYPRODUCTS;
            } else {
                state = isCompanionMode() ? WorkerState.SCANNING_FOR_SAPLING_DROPS : WorkerState.IDLE;
            }
            return;
        }

        noSaplingsLogged = false;
        if (taken > 0 || boneTaken > 0) {
            VillageLabor.LOGGER.info("{}Fetched {} sapling(s) and {} bonemeal. Carrying: {}.",
                    tag(), taken, boneTaken, carriedSaplingBreakdown());
        }
        playChestSound(workerChestPos);
        // If arrived mid-bonemeal (ran out, targetSpot set, sapling still alive, now have bonemeal), resume.
        if (targetSpot != null && level().getBlockState(targetSpot.above()).is(BlockItemTags.SAPLINGS.block()) && carriedBonemeal > 0) {
            state = WorkerState.APPLYING_BONEMEAL;
        } else {
            targetSpot = null;
            state = WorkerState.FINDING_PLANT_SPOT;
        }
    }

    private void handleFindingSpot() {
        if (assignedZone == null) { state = WorkerState.IDLE; return; }

        if (getTotalCarriedSaplings() == 0) {
            // Mid-cycle out of saplings — deposit byproducts before fetching more.
            if (byproductSticks > 0 || byproductApples > 0) {
                state = WorkerState.DEPOSITING_BYPRODUCTS;
            } else {
                state = isCompanionMode() ? WorkerState.SCANNING_FOR_SAPLING_DROPS : WorkerState.FETCHING_FORESTER_SUPPLIES;
            }
            return;
        }

        BlockPos spot = findValidPlantingSpot();
        if (spot == null) {
            if (!noSpotLogged) {
                VillageLabor.LOGGER.info("{}No valid planting spots in zone — idling.", tag());
                noSpotLogged = true;
                // First pass with no spots: companion mode does one drop-collection pass before resting
                // (collects dropped saplings for when a spot reopens, and byproducts).
                if (isCompanionMode()) {
                    state = WorkerState.SCANNING_FOR_SAPLING_DROPS;
                    return;
                }
            }
            // noSpotLogged=true (second pass after scan, or solo mode): deposit then IDLE.
            if (byproductSticks > 0 || byproductApples > 0) {
                state = WorkerState.DEPOSITING_BYPRODUCTS;
            } else {
                state = WorkerState.IDLE;
            }
            return;
        }

        noSpotLogged = false;
        targetSpot = spot;
        getNavigation().moveTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 1.0);
        state = WorkerState.WALKING_TO_PLANT_SPOT;
    }

    private void handleWalkingToSpot() {
        if (targetSpot == null) { state = WorkerState.FINDING_PLANT_SPOT; return; }

        // Re-validate the spot — another entity or the Lumberjack might have changed it.
        if (!isValidSoil(targetSpot) || !level().getBlockState(targetSpot.above()).isAir()) {
            VillageLabor.LOGGER.info("{}Target spot became invalid — finding new one.", tag());
            targetSpot = null;
            state = WorkerState.FINDING_PLANT_SPOT;
            return;
        }

        if (distanceToSqr(Vec3.atCenterOf(targetSpot)) <= PLANT_REACH_SQ) {
            resetStuckDetection();
            state = WorkerState.PLANTING_SAPLING;
            getNavigation().stop();
            return;
        }

        if (tickStuckDetection(targetSpot)) {
            targetSpot = null;
            state = WorkerState.FINDING_PLANT_SPOT;
            return;
        }

        if (getNavigation().isDone()) {
            getNavigation().moveTo(targetSpot.getX() + 0.5, targetSpot.getY(),
                    targetSpot.getZ() + 0.5, 1.0);
        }
    }

    private void handlePlanting() {
        if (targetSpot == null || getTotalCarriedSaplings() == 0) {
            targetSpot = null;
            state = WorkerState.FINDING_PLANT_SPOT;
            return;
        }

        BlockPos plantPos = targetSpot.above();

        if (!isValidSoil(targetSpot) || !level().getBlockState(plantPos).isAir()) {
            targetSpot = null;
            state = WorkerState.FINDING_PLANT_SPOT;
            return;
        }

        ItemStack saplingStack = pollFirstSapling();
        if (saplingStack.isEmpty() || !(saplingStack.getItem() instanceof BlockItem blockItem)) {
            state = WorkerState.FINDING_PLANT_SPOT;
            return;
        }

        BlockState saplingState = blockItem.getBlock().defaultBlockState();
        level().setBlock(plantPos, saplingState, Block.UPDATE_ALL);

        var soundType = saplingState.getSoundType();
        level().playSound(null, plantPos, soundType.getPlaceSound(), SoundSource.BLOCKS,
                soundType.getVolume(), soundType.getPitch());

        VillageLabor.LOGGER.info("{}Planted {} at {}. Carrying: {}.",
                tag(), saplingStack.getHoverName().getString(), plantPos, carriedSaplingBreakdown());
        bonemealCount = 0;
        bonemealDelay = 0;

        if (carriedBonemeal > 0) {
            state = WorkerState.APPLYING_BONEMEAL;
            // Back away from the sapling so the growing tree can't trap us.
            Vec3 away = position().subtract(Vec3.atCenterOf(plantPos));
            if (away.lengthSqr() < 1e-4) away = new Vec3(1, 0, 0);
            else away = new Vec3(away.x, 0, away.z).normalize();
            getNavigation().moveTo(getX() + away.x * 5, getY(), getZ() + away.z * 5, 1.0);
        } else {
            // No bonemeal — move on without bonemealing (bonemeal is optional; only fetch mid-apply).
            targetSpot = null;
            state = WorkerState.FINDING_PLANT_SPOT;
        }
    }

    private void handleApplyingBonemeal() {
        if (targetSpot == null) {
            state = WorkerState.FINDING_PLANT_SPOT;
            return;
        }
        if (carriedBonemeal <= 0) {
            // Ran out mid-application — fetch more before continuing.
            state = WorkerState.FETCHING_FORESTER_SUPPLIES;
            return;
        }

        BlockPos plantPos = targetSpot.above();
        BlockState current = level().getBlockState(plantPos);

        // Sapling grew — success, move on.
        if (!current.is(BlockItemTags.SAPLINGS.block())) {
            VillageLabor.LOGGER.info("{}Sapling at {} grew into a tree!", tag(), plantPos);
            targetSpot = null;
            state = WorkerState.FINDING_PLANT_SPOT;
            return;
        }

        if (bonemealCount >= Config.FORESTER_BONEMEAL_APPLICATIONS.get()) {
            VillageLabor.LOGGER.info("{}Max bonemeal used at {} — moving on.", tag(), plantPos);
            targetSpot = null;
            state = WorkerState.FINDING_PLANT_SPOT;
            return;
        }

        // Stay at least 3 blocks from the sapling to avoid being trapped by a growing tree.
        if (distanceToSqr(Vec3.atCenterOf(plantPos)) < 9.0) {
            if (getNavigation().isDone()) {
                Vec3 away = position().subtract(Vec3.atCenterOf(plantPos));
                if (away.lengthSqr() < 1e-4) away = new Vec3(1, 0, 0);
                else away = new Vec3(away.x, 0, away.z).normalize();
                getNavigation().moveTo(getX() + away.x * 5, getY(), getZ() + away.z * 5, 1.0);
            }
            return;
        }

        if (++bonemealDelay < BONEMEAL_DELAY_TICKS) return;
        bonemealDelay = 0;

        if (current.getBlock() instanceof BonemealableBlock boneable
                && boneable.isValidBonemealTarget(level(), plantPos, current)) {
            boneable.performBonemeal((ServerLevel) level(), getRandom(), plantPos, current);
            carriedBonemeal--;
            bonemealCount++;
            VillageLabor.LOGGER.info("{}Applied bonemeal {}/{} at {}.", tag(), bonemealCount,
                    Config.FORESTER_BONEMEAL_APPLICATIONS.get(), plantPos);
        } else {
            targetSpot = null;
            state = WorkerState.FINDING_PLANT_SPOT;
        }
    }

    private void handleDepositingByproducts() {
        if (byproductSticks == 0 && byproductApples == 0) {
            resumeAfterDeposit();
            return;
        }

        if (depositChestPos == null) {
            logByproductIssue("no deposit chest");
            resumeAfterDeposit();
            return;
        }

        // Check if chest was removed while we were on our way.
        if (!(level().getBlockEntity(depositChestPos) instanceof DepositChestBlockEntity)) {
            VillageLabor.LOGGER.info("{}Deposit chest removed — skipping byproduct deposit.", tag());
            depositChestPos = null;
            resumeAfterDeposit();
            return;
        }

        // Walk to deposit chest.
        if (distanceToSqr(Vec3.atCenterOf(depositChestPos)) > CHEST_REACH_SQ) {
            if (tickStuckDetection(depositChestPos)) {
                // Can't reach the chest — keep the byproducts and resume the cycle
                // (same continue-working behavior as a full deposit chest).
                logByproductIssue("deposit chest unreachable");
                resumeAfterDeposit();
                return;
            }
            if (getNavigation().isDone()) {
                getNavigation().moveTo(depositChestPos.getX() + 0.5, depositChestPos.getY(),
                        depositChestPos.getZ() + 0.5, 1.0);
            }
            return;
        }

        // At the chest — deposit.
        resetStuckDetection();
        DepositChestBlockEntity chest = (DepositChestBlockEntity) level().getBlockEntity(depositChestPos);

        int sticksDeposited = 0;
        int applesDeposited = 0;

        if (byproductSticks > 0) {
            int deposited    = depositByproductToChest(chest, Items.STICK, byproductSticks);
            sticksDeposited  = deposited;
            byproductSticks -= deposited;
        }
        if (byproductApples > 0) {
            int deposited    = depositByproductToChest(chest, Items.APPLE, byproductApples);
            applesDeposited  = deposited;
            byproductApples -= deposited;
        }

        if (sticksDeposited > 0 || applesDeposited > 0) {
            VillageLabor.LOGGER.info("{}Deposited {}x Stick, {}x Apple. Remaining: {} sticks, {} apples.",
                    tag(), sticksDeposited, applesDeposited, byproductSticks, byproductApples);
            playChestSound(depositChestPos);
            lastByproductLogBand = 0; // reset threshold so we log again on the next overflow
        }

        if (byproductSticks > 0 || byproductApples > 0) {
            logByproductIssue("deposit chest full");
        }

        resumeAfterDeposit();
    }

    /** After a deposit attempt (success or fail), resume the main cycle. */
    private void resumeAfterDeposit() {
        // Only null depositChestPos on a zone-change deposit — keeps the cached pos for normal cycle
        // deposits to avoid per-cycle "Found DepositChest" rediscovery spam.
        if (isZoneChangeDeposit) {
            depositChestPos = null;
            isZoneChangeDeposit = false;
        }
        if (assignedZone == null) {
            state = WorkerState.IDLE;
        } else if (isCompanionMode()) {
            state = WorkerState.SCANNING_FOR_SAPLING_DROPS;
        } else {
            state = WorkerState.FETCHING_FORESTER_SUPPLIES;
        }
    }

    /** Logs a deposit-failure message once per 16-item threshold band to avoid spam. */
    private void logByproductIssue(String reason) {
        int total = byproductSticks + byproductApples;
        int band  = Math.max(1, total / 16);
        if (band > lastByproductLogBand) {
            lastByproductLogBand = band;
            VillageLabor.LOGGER.info("{}Cannot deposit byproducts ({}) — {} sticks, {} apples. Continuing work.",
                    tag(), reason, byproductSticks, byproductApples);
        }
    }

    /**
     * Inserts {@code amount} of {@code item} into the chest, filling partial stacks first then
     * empty slots. Returns the actual amount deposited (may be less than {@code amount} if full).
     */
    private int depositByproductToChest(DepositChestBlockEntity chest, Item item, int amount) {
        int remaining = amount;
        // Pass 1: top up existing stacks of the same item.
        for (int i = 0; i < chest.getContainerSize() && remaining > 0; i++) {
            ItemStack slot = chest.getItem(i);
            if (!slot.isEmpty() && slot.getItem() == item && slot.getCount() < slot.getMaxStackSize()) {
                int canAdd = Math.min(slot.getMaxStackSize() - slot.getCount(), remaining);
                slot.grow(canAdd);
                chest.setItem(i, slot);
                remaining -= canAdd;
            }
        }
        // Pass 2: fill empty slots.
        for (int i = 0; i < chest.getContainerSize() && remaining > 0; i++) {
            if (chest.getItem(i).isEmpty()) {
                int batch = Math.min(remaining, 64);
                chest.setItem(i, new ItemStack(item, batch));
                remaining -= batch;
            }
        }
        if (remaining < amount) chest.setChanged();
        return amount - remaining;
    }

    /**
     * Deposits all carried saplings into the WorkerChest, filling partial stacks first then
     * empty slots. Any saplings that don't fit are simply discarded (chest full = acceptable loss).
     */
    private void depositCarriedSaplingsToWorkerChest(WorkerChestBlockEntity chest) {
        int totalDeposited = 0;
        for (ItemStack stack : carriedSaplings) {
            if (stack.isEmpty()) continue;
            int remaining = stack.getCount();
            // Pass 1: top up existing stacks of the same sapling type.
            for (int i = 0; i < chest.getContainerSize() && remaining > 0; i++) {
                ItemStack slot = chest.getItem(i);
                if (!slot.isEmpty() && ItemStack.isSameItem(slot, stack) && slot.getCount() < slot.getMaxStackSize()) {
                    int canAdd = Math.min(slot.getMaxStackSize() - slot.getCount(), remaining);
                    slot.grow(canAdd);
                    chest.setItem(i, slot);
                    remaining -= canAdd;
                }
            }
            // Pass 2: fill empty slots.
            for (int i = 0; i < chest.getContainerSize() && remaining > 0; i++) {
                if (chest.getItem(i).isEmpty()) {
                    int batch = Math.min(remaining, stack.getMaxStackSize());
                    chest.setItem(i, stack.copyWithCount(batch));
                    remaining -= batch;
                }
            }
            totalDeposited += stack.getCount() - remaining;
            stack.setCount(remaining);
        }
        carriedSaplings.removeIf(ItemStack::isEmpty);
        if (totalDeposited > 0) {
            chest.setChanged();
            VillageLabor.LOGGER.info("{}Zone full — deposited {}x sapling(s) to WorkerChest to free inventory for new drops.",
                    tag(), totalDeposited);
            playChestSound(workerChestPos);
        }
    }

    // ── Death drops ───────────────────────────────────────────────────────

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean droppedByPlayer) {
        super.dropCustomDeathLoot(level, source, droppedByPlayer);
        for (ItemStack stack : carriedSaplings) {
            if (!stack.isEmpty()) spawnAtLocation(level, stack);
        }
        carriedSaplings.clear();
        if (carriedBonemeal > 0) {
            spawnAtLocation(level, new ItemStack(Items.BONE_MEAL, carriedBonemeal));
            carriedBonemeal = 0;
        }
        if (byproductSticks > 0) {
            spawnAtLocation(level, new ItemStack(Items.STICK, byproductSticks));
            byproductSticks = 0;
        }
        if (byproductApples > 0) {
            spawnAtLocation(level, new ItemStack(Items.APPLE, byproductApples));
            byproductApples = 0;
        }
    }

    // ── Zone scanning helpers ─────────────────────────────────────────────

    private BlockPos findValidPlantingSpot() {
        int spacing   = Config.FORESTER_MIN_SPACING.get();
        int clearance = Config.FORESTER_MIN_CLEARANCE.get();
        int minX = assignedZone.minX(), maxX = assignedZone.maxX();
        int minY = assignedZone.minY(), maxY = assignedZone.maxY();
        int minZ = assignedZone.minZ(), maxZ = assignedZone.maxZ();

        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = minY; y <= maxY; y++) {
                    BlockPos soil = new BlockPos(x, y, z);
                    if (!isValidSoil(soil)) continue;
                    BlockPos plantPos = soil.above();
                    // Planting slot (soil+1) must be AIR; clearance overhead (soil+2 onward) also accepts leaves.
                    if (!level().getBlockState(plantPos).isAir()) continue;
                    if (!isAirColumn(plantPos.above(), clearance - 1)) continue;
                    if (hasNearbyTreeOrSapling(soil, spacing)) continue;
                    return soil;
                }
            }
        }
        return null;
    }

    private boolean isValidSoil(BlockPos pos) {
        Block b = level().getBlockState(pos).getBlock();
        return b == Blocks.GRASS_BLOCK
            || b == Blocks.DIRT
            || b == Blocks.PODZOL
            || b == Blocks.ROOTED_DIRT
            || b == Blocks.MYCELIUM
            || b == Blocks.COARSE_DIRT;
    }

    /** Returns true if all {@code height} blocks above {@code start} are air or leaves (leaves are passable for tree growth). */
    private boolean isAirColumn(BlockPos start, int height) {
        for (int i = 0; i < height; i++) {
            BlockState bs = level().getBlockState(start.above(i));
            if (!bs.isAir() && !bs.is(BlockTags.LEAVES)) return false;
        }
        return true;
    }

    /** Returns true if any sapling or log block is within {@code radius} blocks horizontally at or above the soil. */
    private boolean hasNearbyTreeOrSapling(BlockPos soil, int radius) {
        BlockPos above = soil.above();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                BlockPos check = above.offset(dx, 0, dz);
                BlockState bs = level().getBlockState(check);
                if (bs.is(BlockItemTags.SAPLINGS.block()) || bs.is(BlockTags.LOGS)) return true;
            }
        }
        return false;
    }

    // ── Carried sapling helpers ───────────────────────────────────────────

    private int getTotalCarriedSaplings() {
        int total = 0;
        for (ItemStack s : carriedSaplings) total += s.getCount();
        return total;
    }

    /** Removes and returns one sapling from the carried list (consuming one from the first stack). */
    private ItemStack pollFirstSapling() {
        for (int i = 0; i < carriedSaplings.size(); i++) {
            ItemStack s = carriedSaplings.get(i);
            if (s.isEmpty()) { carriedSaplings.remove(i); i--; continue; }
            ItemStack one = s.copyWithCount(1);
            s.shrink(1);
            if (s.isEmpty()) carriedSaplings.remove(i);
            return one;
        }
        return ItemStack.EMPTY;
    }

    // ── Inventory breakdown helper ────────────────────────────────────────

    /** Returns a human-readable summary of carried saplings by type, e.g. "4x Oak Sapling, 2x Spruce Sapling". */
    private String carriedSaplingBreakdown() {
        if (carriedSaplings.isEmpty()) return "none";
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ItemStack s : carriedSaplings) {
            counts.merge(s.getHoverName().getString(), s.getCount(), Integer::sum);
        }
        StringBuilder sb = new StringBuilder();
        counts.forEach((name, count) -> {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(count).append("x ").append(name);
        });
        return sb.toString();
    }

    // ── Right-click status ────────────────────────────────────────────────

    @Override
    protected void appendWorkerStatus(Player player) {
        String mode = isCompanionMode() ? "Companion (LUMBER zone)" : "Solo Planter (FORESTRY zone)";
        player.sendSystemMessage(Component.literal("Mode: " + mode).withStyle(ChatFormatting.YELLOW));
        player.sendSystemMessage(Component.literal(
                "Carrying: " + carriedSaplingBreakdown() + " | " + carriedBonemeal + " bonemeal")
                .withStyle(ChatFormatting.YELLOW));
        if (byproductSticks > 0 || byproductApples > 0) {
            boolean atCap = byproductSticks >= MAX_BYPRODUCT_STACK || byproductApples >= MAX_BYPRODUCT_STACK;
            player.sendSystemMessage(Component.literal(
                    "Byproducts: " + byproductSticks + "x Stick, " + byproductApples + "x Apple"
                    + (atCap ? " [FULL]" : ""))
                    .withStyle(atCap ? ChatFormatting.RED : ChatFormatting.GRAY));
        }
    }

    // ── NBT persistence ───────────────────────────────────────────────────

    @Override
    public void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        saveBlockPos(output, "TargetSpot", targetSpot);
        if (targetDropId != null) output.putString("TargetDropId", targetDropId.toString());
        output.putInt("CarriedBonemeal",  carriedBonemeal);
        output.putInt("ByproductSticks",  byproductSticks);
        output.putInt("ByproductApples",  byproductApples);
        ValueOutput sapOut = output.child("CarriedSaplings");
        sapOut.putInt("Count", carriedSaplings.size());
        for (int i = 0; i < carriedSaplings.size(); i++) {
            ItemStack s = carriedSaplings.get(i);
            ValueOutput entry = sapOut.child("S" + i);
            entry.putString("id", BuiltInRegistries.ITEM.getKey(s.getItem()).toString());
            entry.putInt("n", s.getCount());
        }
    }

    @Override
    public void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        targetSpot = loadBlockPos(input, "TargetSpot");

        targetDropId = null;
        String dropIdStr = input.getStringOr("TargetDropId", "");
        if (!dropIdStr.isEmpty()) {
            try { targetDropId = UUID.fromString(dropIdStr); } catch (IllegalArgumentException ignored) {}
        }

        carriedBonemeal = input.getIntOr("CarriedBonemeal", 0);
        byproductSticks = input.getIntOr("ByproductSticks", 0);
        byproductApples = input.getIntOr("ByproductApples", 0);

        carriedSaplings.clear();
        ValueInput sapIn = input.childOrEmpty("CarriedSaplings");
        int count = sapIn.getIntOr("Count", 0);
        for (int i = 0; i < count; i++) {
            ValueInput entry = sapIn.childOrEmpty("S" + i);
            String id = entry.getStringOr("id", "");
            int n = entry.getIntOr("n", 0);
            if (!id.isEmpty() && n > 0) {
                try {
                    Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
                    if (item != null && item != net.minecraft.world.item.Items.AIR) {
                        carriedSaplings.add(new ItemStack(item, n));
                    }
                } catch (Exception ignored) {}
            }
        }

        // Safe state restoration — reset mid-task states to safe entry points.
        switch (state) {
            case WALKING_TO_PLANT_SPOT, PLANTING_SAPLING, APPLYING_BONEMEAL ->
                    state = (targetSpot != null) ? WorkerState.FINDING_PLANT_SPOT : WorkerState.IDLE;
            case COLLECTING_SAPLING_DROP ->
                    state = WorkerState.SCANNING_FOR_SAPLING_DROPS;
            case SCANNING_FOR_BYPRODUCTS, COLLECTING_BYPRODUCT_DROP ->
                    state = WorkerState.SCANNING_FOR_BYPRODUCTS;
            case DEPOSITING_BYPRODUCTS -> { } // safe to resume — depositChestPos is persisted by base class
            case FETCHING_FORESTER_SUPPLIES ->
                    state = WorkerState.IDLE;
            default -> { }
        }
    }
}
