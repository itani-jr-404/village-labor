package com.villagelabor.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import java.util.*;

public class SorterWorkerEntity extends BaseWorkerEntity {

    private static final int POLL_INTERVAL  = 1;   // state-machine ticks between polls (1 × TICK_RATE=5 = 5 game ticks ≈ 0.25 s)
    private static final double ARRIVE_DIST = 9.0; // 3-block radius (same as lumberjack chest walk)

    // ── Sorter Station ────────────────────────────────────────────────────
    private BlockPos sorterStationPos = null;

    // ── Destination chests (discovered by scanning) ───────────────────────
    private final Map<DestinationCategory, BlockPos> destChests = new EnumMap<>(DestinationCategory.class);

    // ── Item carry state ──────────────────────────────────────────────────
    private final Map<DestinationCategory, List<ItemStack>> toDeliver = new EnumMap<>(DestinationCategory.class);
    private DestinationCategory currentCategory = null;

    // ── Log-spam guards ───────────────────────────────────────────────────
    private boolean noDepositLogged  = false;
    private boolean emptyChestLogged = false;
    private boolean noDestLogged     = false;
    private boolean noRoutableLogged = false;
    private boolean took0Logged      = false;
    private boolean fullChestLogged  = false;
    private boolean pendingUnassign  = false;

    private int pollTick = 0;

    // Walk stuck detection — deposit chest
    private BlockPos depositWalkLastPos     = null;
    private int      depositWalkStuckTicks  = 0;
    private int      depositWalkStuckCycles = 0;

    // Walk stuck detection — destination chest
    private BlockPos destWalkLastPos     = null;
    private int      destWalkStuckTicks  = 0;
    private int      destWalkStuckCycles = 0;

    public SorterWorkerEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        for (DestinationCategory cat : DestinationCategory.values()) {
            toDeliver.put(cat, new ArrayList<>());
        }
    }

    // ── Identity ──────────────────────────────────────────────────────────

    @Override protected String getWorkerTypeName()    { return "Sorter"; }
    @Override public    ZoneType getAcceptedZoneType() { return ZoneType.LUMBER; } // placeholder — Sorter uses the SorterStation sphere, never a zone
    @Override protected boolean showZoneStatus()       { return false; }
    @Override protected boolean isReadyToStart()       { return sorterStationPos != null; }
    @Override protected String  displayState()         { return state == WorkerState.POLLING_DEPOSIT ? "IDLE" : state.name(); }

    @Override
    protected void resetAssignment(Player player) {
        if (sorterStationPos == null) {
            player.sendSystemMessage(Component.literal(getJobName() + " has no station assigned.")
                    .withStyle(ChatFormatting.YELLOW));
            return;
        }
        boolean hasItems = toDeliver.values().stream().anyMatch(list -> !list.isEmpty());
        boolean isActivelyDelivering = hasItems
                && (state == WorkerState.WALKING_TO_DESTINATION
                    || state == WorkerState.DEPOSITING_SORTED
                    || state == WorkerState.RESTING_FULL_CHEST);
        if (isActivelyDelivering) {
            pendingUnassign = true;
            VillageLabor.LOGGER.info(tag() + "Reset requested — depositing remaining items first.");
            player.sendSystemMessage(Component.literal(getJobName() + " will unassign after delivering remaining items.")
                    .withStyle(ChatFormatting.YELLOW));
        } else {
            unassignStation("reset by player " + player.getName().getString());
            player.sendSystemMessage(Component.literal(getJobName() + "'s station has been reset.")
                    .withStyle(ChatFormatting.YELLOW));
        }
    }

    // ── Tool hooks (sorter needs no tool) ─────────────────────────────────

    @Override protected boolean hasRequiredTool()  { return true; }
    @Override protected void    onNeedsSatisfied() {
        pollTick = POLL_INTERVAL; // trigger an immediate first check instead of waiting a full interval
        state = WorkerState.POLLING_DEPOSIT;
    }

    // Stop walking immediately the tick a chest disappears — runs every tick, not just every TICK_RATE.
    // scanForChests() already nulls depositChestPos and scanForDestinationChests() already prunes destChests
    // every tick before this runs, so both checks are always current.
    @Override
    protected void perTickLogic() {
        if (sorterStationPos != null
                && !(level().getBlockEntity(sorterStationPos) instanceof SorterStationBlockEntity)) {
            unassignStation("station block destroyed");
            return;
        }
        if (state == WorkerState.WALKING_TO_DEPOSIT && depositChestPos == null) {
            getNavigation().stop();
        }
        if (state == WorkerState.WALKING_TO_DESTINATION && currentCategory != null
                && !destChests.containsKey(currentCategory)) {
            getNavigation().stop();
        }
    }

    private void unassignStation(String reason) {
        VillageLabor.LOGGER.info(tag() + "SorterStation unassigned — {}.", reason);
        // toDeliver is intentionally preserved — items are delivered once a new station and destination chests are assigned.
        sorterStationPos       = null;
        workerChestPos         = null;
        salaryChestPos         = null;
        depositChestPos        = null;
        destChests.clear();
        pendingUnassign        = false;
        depositWalkLastPos     = null;
        depositWalkStuckTicks  = 0;
        depositWalkStuckCycles = 0;
        destWalkLastPos        = null;
        destWalkStuckTicks     = 0;
        destWalkStuckCycles    = 0;
        getNavigation().stop();
        state = WorkerState.IDLE;
    }

    // ── Station assignment ────────────────────────────────────────────────

    public void assignSorterStation(BlockPos pos) {
        this.sorterStationPos = pos;
        // Clear all discovered chests — they will be re-found within the new station sphere.
        workerChestPos  = null;
        salaryChestPos  = null;
        depositChestPos = null;
        destChests.clear();
        VillageLabor.LOGGER.info(tag() + "SorterStation assigned at {}", pos);
    }

    // ── Chest scanning (station-sphere based) ─────────────────────────────

    @Override
    protected void scanForChests() {
        // Phase 1: Invalidate stale positions (runs every tick — O(1) per check).
        if (workerChestPos  != null && !(level().getBlockEntity(workerChestPos)  instanceof WorkerChestBlockEntity))
            workerChestPos  = null;
        if (salaryChestPos  != null && !(level().getBlockEntity(salaryChestPos)  instanceof SalaryChestBlockEntity))
            salaryChestPos  = null;
        if (depositChestPos != null && !(level().getBlockEntity(depositChestPos) instanceof DepositChestBlockEntity))
            depositChestPos = null;
        // Radius check: clear chests that are now outside the current station sphere (handles radius changes).
        if (sorterStationPos != null && level().getBlockEntity(sorterStationPos) instanceof SorterStationBlockEntity stationP1) {
            double rSqP1 = (double) stationP1.getRadius() * stationP1.getRadius();
            if (workerChestPos  != null && distSq(sorterStationPos, workerChestPos)  > rSqP1) {
                VillageLabor.LOGGER.info(tag() + "WorkerChest at {} left station sphere — removing.", workerChestPos);
                workerChestPos  = null;
            }
            if (salaryChestPos  != null && distSq(sorterStationPos, salaryChestPos)  > rSqP1) {
                VillageLabor.LOGGER.info(tag() + "SalaryChest at {} left station sphere — removing.", salaryChestPos);
                salaryChestPos  = null;
            }
            if (depositChestPos != null && distSq(sorterStationPos, depositChestPos) > rSqP1) {
                VillageLabor.LOGGER.info(tag() + "DepositChest at {} left station sphere — removing.", depositChestPos);
                depositChestPos = null;
            }
        }

        // Phase 2: Validate destination chests (always runs — catches removals, category changes, and radius shrink).
        destChests.entrySet().removeIf(entry -> {
            BlockPos pos = entry.getValue();
            if (!(level().getBlockEntity(pos) instanceof DestinationChestBlockEntity)) {
                VillageLabor.LOGGER.info(tag() + "{} chest at {} is gone — rescanning.", entry.getKey(), pos);
                return true;
            }
            DestinationCategory currentCat = level().getBlockState(pos).getValue(DestinationChestBlock.CATEGORY);
            if (currentCat != entry.getKey()) {
                VillageLabor.LOGGER.info(tag() + "{} chest at {} changed to {} — rescanning.", entry.getKey(), pos, currentCat);
                return true;
            }
            if (sorterStationPos != null && level().getBlockEntity(sorterStationPos) instanceof SorterStationBlockEntity stationP2) {
                double rSqP2 = (double) stationP2.getRadius() * stationP2.getRadius();
                if (distSq(sorterStationPos, pos) > rSqP2) {
                    VillageLabor.LOGGER.info(tag() + "{} chest at {} left station sphere — removing.", entry.getKey(), pos);
                    return true;
                }
            }
            return false;
        });

        // Phase 3: Scan for missing chests using station sphere.
        boolean needDeposit = depositChestPos == null;
        boolean needWorker  = workerChestPos  == null;
        boolean needSalary  = salaryChestPos  == null;
        boolean needDest    = destChests.size() < DestinationCategory.values().length;
        if (!needDeposit && !needWorker && !needSalary && !needDest) return;
        if (sorterStationPos == null) return;
        if (!(level().getBlockEntity(sorterStationPos) instanceof SorterStationBlockEntity station)) {
            unassignStation("station block destroyed");
            return;
        }

        int    radius   = station.getRadius();
        double radiusSq = (double) radius * radius;

        int chunkMinX = SectionPos.blockToSectionCoord(sorterStationPos.getX() - radius);
        int chunkMaxX = SectionPos.blockToSectionCoord(sorterStationPos.getX() + radius);
        int chunkMinZ = SectionPos.blockToSectionCoord(sorterStationPos.getZ() - radius);
        int chunkMaxZ = SectionPos.blockToSectionCoord(sorterStationPos.getZ() + radius);

        // Collect all worker/salary candidates so we can pick nearest-to-deposit after the pass.
        List<BlockPos> workerCandidates = needWorker ? new ArrayList<>() : null;
        List<BlockPos> salaryCandidates = needSalary ? new ArrayList<>() : null;

        BlockPos bestDeposit    = null;
        double   bestDepositDsq = Double.MAX_VALUE;

        ServerLevel serverLevel = (ServerLevel) level();

        for (int cx = chunkMinX; cx <= chunkMaxX; cx++) {
            for (int cz = chunkMinZ; cz <= chunkMaxZ; cz++) {
                LevelChunk chunk = serverLevel.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (var entry : chunk.getBlockEntities().entrySet()) {
                    BlockPos pos = entry.getKey();
                    double dx = pos.getX() - sorterStationPos.getX();
                    double dy = pos.getY() - sorterStationPos.getY();
                    double dz = pos.getZ() - sorterStationPos.getZ();
                    double dsqStation = dx * dx + dy * dy + dz * dz;
                    if (dsqStation > radiusSq) continue;

                    BlockEntity be = entry.getValue();

                    if (needDeposit && be instanceof DepositChestBlockEntity && dsqStation < bestDepositDsq) {
                        bestDepositDsq = dsqStation;
                        bestDeposit    = pos;
                    }
                    if (needDest && be instanceof DestinationChestBlockEntity) {
                        DestinationCategory cat = level().getBlockState(pos).getValue(DestinationChestBlock.CATEGORY);
                        if (!destChests.containsKey(cat)) {
                            destChests.put(cat, pos);
                            VillageLabor.LOGGER.info(tag() + "Found {} chest at {}", cat, pos);
                            needDest = destChests.size() < DestinationCategory.values().length;
                        }
                    }
                    if (workerCandidates != null && be instanceof WorkerChestBlockEntity) {
                        workerCandidates.add(pos);
                    }
                    if (salaryCandidates != null && be instanceof SalaryChestBlockEntity) {
                        salaryCandidates.add(pos);
                    }
                }
            }
        }

        if (bestDeposit != null) {
            depositChestPos = bestDeposit;
            VillageLabor.LOGGER.info(tag() + "Found DepositChest at {} (nearest to station)", depositChestPos);
        }

        // Pick worker/salary chests nearest to the deposit (shared supply hub pattern).
        // No deposit chest in the sphere → fall back to nearest-to-station, so the
        // Sorter's needs chests are registered independently of the deposit chest.
        BlockPos reference = depositChestPos != null ? depositChestPos : sorterStationPos;
        String   refName   = depositChestPos != null ? "deposit" : "station";
        if (workerCandidates != null && !workerCandidates.isEmpty()) {
            workerChestPos = nearestTo(reference, workerCandidates);
            VillageLabor.LOGGER.info(tag() + "Found WorkerChest at {} (nearest to {})", workerChestPos, refName);
        }
        if (salaryCandidates != null && !salaryCandidates.isEmpty()) {
            salaryChestPos = nearestTo(reference, salaryCandidates);
            VillageLabor.LOGGER.info(tag() + "Found SalaryChest at {} (nearest to {})", salaryChestPos, refName);
        }
    }

    private static BlockPos nearestTo(BlockPos reference, List<BlockPos> candidates) {
        BlockPos best = null;
        double bestDsq = Double.MAX_VALUE;
        for (BlockPos p : candidates) {
            double d = distSq(reference, p);
            if (d < bestDsq) { bestDsq = d; best = p; }
        }
        return best;
    }

    // ── FSM ───────────────────────────────────────────────────────────────

    @Override
    protected void handleJobTick(WorkerState currentState) {
        switch (currentState) {
            case POLLING_DEPOSIT         -> handlePolling();
            case WALKING_TO_DEPOSIT      -> handleWalkToDeposit();
            case TAKING_FROM_DEPOSIT     -> handleTakingFromDeposit();
            case WALKING_TO_DESTINATION  -> handleWalkToDestination();
            case DEPOSITING_SORTED       -> handleDepositingSorted();
            case RESTING_FULL_CHEST      -> handleRestingFullChest();
            default -> VillageLabor.LOGGER.warn(tag() + "Unhandled state: {}", currentState);
        }
    }

    // ── POLLING_DEPOSIT ───────────────────────────────────────────────────

    private void handlePolling() {
        // Resume delivery of items already in hand — happens when destination chest was
        // destroyed mid-carry and has since been replaced, or category was changed and fixed.
        advanceToNextCategory();
        if (currentCategory != null) {
            state = WorkerState.WALKING_TO_DESTINATION;
            return;
        }

        if (pendingUnassign) {
            pendingUnassign = false;
            unassignStation("reset by player — delivery complete");
            return;
        }

        if (depositChestPos == null) {
            if (!noDepositLogged) {
                VillageLabor.LOGGER.info(tag() + "No DepositChest found — waiting.");
                noDepositLogged = true;
            }
            return;
        }
        noDepositLogged = false;

        // Don't bother walking to the deposit chest if we haven't found any destination yet.
        if (destChests.isEmpty()) {
            if (!noDestLogged) {
                VillageLabor.LOGGER.info(tag() + "No destination chests found — waiting.");
                noDestLogged = true;
            }
            return;
        }
        noDestLogged = false;

        pollTick++;
        if (pollTick < POLL_INTERVAL) return;
        pollTick = 0;

        if (!depositHasItems()) {
            if (!emptyChestLogged) {
                VillageLabor.LOGGER.info(tag() + "DepositChest is empty — polling.");
                emptyChestLogged = true;
            }
            noRoutableLogged = false;
        } else if (depositHasRoutableItems()) {
            emptyChestLogged = false;
            noRoutableLogged = false;
            state = WorkerState.WALKING_TO_DEPOSIT;
        } else {
            emptyChestLogged = false;
            if (!noRoutableLogged) {
                VillageLabor.LOGGER.info(tag() + "DepositChest has items but none match known destinations — waiting.");
                noRoutableLogged = true;
            }
        }
    }

    private boolean depositHasItems() {
        if (!(level().getBlockEntity(depositChestPos) instanceof DepositChestBlockEntity be)) return false;
        for (int i = 0; i < be.getContainerSize(); i++) {
            if (!be.getItem(i).isEmpty()) return true;
        }
        return false;
    }

    /** Returns true if the deposit chest contains at least one item that classifies to a known destination. */
    private boolean depositHasRoutableItems() {
        if (!(level().getBlockEntity(depositChestPos) instanceof DepositChestBlockEntity be)) return false;
        for (int i = 0; i < be.getContainerSize(); i++) {
            ItemStack stack = be.getItem(i);
            if (!stack.isEmpty() && destChests.containsKey(classify(stack))) return true;
        }
        return false;
    }

    // ── WALKING_TO_DEPOSIT ────────────────────────────────────────────────

    private void handleWalkToDeposit() {
        if (depositChestPos == null) { state = WorkerState.POLLING_DEPOSIT; return; }

        // Another sorter may have taken everything while we were walking — abort if chest is now empty
        if (!depositHasRoutableItems()) {
            this.getNavigation().stop();
            depositWalkLastPos     = null;
            depositWalkStuckTicks  = 0;
            depositWalkStuckCycles = 0;
            state = WorkerState.POLLING_DEPOSIT;
            return;
        }

        double distSq = this.distanceToSqr(depositChestPos.getX(), depositChestPos.getY(), depositChestPos.getZ());
        if (distSq < ARRIVE_DIST) {
            this.getNavigation().stop();
            depositWalkLastPos     = null;
            depositWalkStuckTicks  = 0;
            depositWalkStuckCycles = 0;
            state = WorkerState.TAKING_FROM_DEPOSIT;
            return;
        }

        // Stuck detection
        BlockPos currentPos = this.blockPosition();
        if (currentPos.equals(depositWalkLastPos)) {
            if (++depositWalkStuckTicks >= 12) {
                depositWalkStuckCycles++;
                depositWalkStuckTicks = 0;
                this.getNavigation().stop();
                if (depositWalkStuckCycles == 1 && tryHopOffObstacle(currentPos)) {
                    VillageLabor.LOGGER.info(tag() + "Wedged on an obstacle at {} — hopping off.", currentPos);
                }

                if (depositWalkStuckCycles >= 10) {
                    VillageLabor.LOGGER.warn(tag() + "Severely stuck walking to deposit chest at {} — resetting.", depositChestPos);
                    depositWalkStuckCycles = 0;
                } else if (depositWalkStuckCycles >= 2) {
                    int[][] approaches = {{1,0,0},{-1,0,0},{0,0,1},{0,0,-1}};
                    int[] off = approaches[(depositWalkStuckCycles - 2) % approaches.length];
                    BlockPos alt = depositChestPos.offset(off[0], 0, off[2]);
                    VillageLabor.LOGGER.warn(tag() + "Stuck walking to deposit chest at {} (attempt {}) — trying approach from {}.",
                            depositChestPos, depositWalkStuckCycles, alt);
                    this.getNavigation().moveTo(alt.getX() + 0.5, alt.getY(), alt.getZ() + 0.5, 1.0);
                } else {
                    VillageLabor.LOGGER.warn(tag() + "Stuck walking to deposit chest at {} — retrying.", depositChestPos);
                }
            }
        } else {
            depositWalkStuckTicks  = 0;
            depositWalkStuckCycles = 0;
        }
        depositWalkLastPos = currentPos;

        if (getNavigation().isDone()) {
            this.getNavigation().moveTo(depositChestPos.getX() + 0.5, depositChestPos.getY(), depositChestPos.getZ() + 0.5, 1.0);
        }
    }

    // ── TAKING_FROM_DEPOSIT ───────────────────────────────────────────────

    private void handleTakingFromDeposit() {
        // Chest can be removed (or leave the station sphere) between state ticks —
        // scanForChests() nulls depositChestPos every game tick.
        if (depositChestPos == null) {
            state = WorkerState.POLLING_DEPOSIT;
            return;
        }
        if (!(level().getBlockEntity(depositChestPos) instanceof DepositChestBlockEntity be)) {
            state = WorkerState.POLLING_DEPOSIT;
            return;
        }

        // Guard: another sorter that ran earlier this same tick (or arrived just before us)
        // may have already emptied the chest. Abort silently instead of logging "Took 0 stacks".
        if (!depositHasRoutableItems()) {
            state = WorkerState.POLLING_DEPOSIT;
            return;
        }

        // Do NOT clear toDeliver here — the sorter may already be holding items from a
        // previous batch whose destination was temporarily unavailable. Clearing would
        // silently discard those items every time the sorter revisits the deposit chest.
        // Instead, merge newly taken items into existing batches.
        int newlyTaken = 0;
        for (int i = 0; i < be.getContainerSize(); i++) {
            ItemStack stack = be.getItem(i);
            if (stack.isEmpty()) continue;

            DestinationCategory cat = classify(stack);
            if (!destChests.containsKey(cat)) continue; // no destination — leave in chest

            toDeliver.get(cat).add(stack.copy());
            be.setItem(i, ItemStack.EMPTY);
            newlyTaken++;
        }
        be.setChanged();

        if (newlyTaken == 0) {
            if (!took0Logged) {
                VillageLabor.LOGGER.info(tag() + "Took 0 stack(s) from DepositChest — no known destination for any item.");
                took0Logged = true;
            }
            state = WorkerState.POLLING_DEPOSIT;
            return;
        }
        took0Logged = false;
        playChestSound(depositChestPos);
        VillageLabor.LOGGER.info(tag() + "Took {} stack(s) from DepositChest.", newlyTaken);
        advanceToNextCategory();
        state = WorkerState.WALKING_TO_DESTINATION; // walk handler starts navigation
    }

    // ── WALKING_TO_DESTINATION ────────────────────────────────────────────

    private void handleWalkToDestination() {
        // If current category is missing or has no destination, pick next
        if (currentCategory == null || !destChests.containsKey(currentCategory)
                || toDeliver.get(currentCategory).isEmpty()) {
            advanceToNextCategory();
            if (currentCategory == null) {
                // No valid destination — stop moving and wait for one to appear.
                // Do NOT return to deposit: handleTakingFromDeposit clears toDeliver,
                // which would silently drop all carried items.
                this.getNavigation().stop();
                state = WorkerState.POLLING_DEPOSIT;
                return;
            }
        }

        BlockPos dest = destChests.get(currentCategory);
        if (dest == null) { state = WorkerState.POLLING_DEPOSIT; return; }

        double distSq = this.distanceToSqr(dest.getX(), dest.getY(), dest.getZ());
        if (distSq < ARRIVE_DIST) {
            this.getNavigation().stop();
            destWalkLastPos     = null;
            destWalkStuckTicks  = 0;
            destWalkStuckCycles = 0;
            state = WorkerState.DEPOSITING_SORTED;
            return;
        }

        // Stuck detection
        BlockPos currentPos = this.blockPosition();
        if (currentPos.equals(destWalkLastPos)) {
            if (++destWalkStuckTicks >= 12) {
                destWalkStuckCycles++;
                destWalkStuckTicks = 0;
                this.getNavigation().stop();
                if (destWalkStuckCycles == 1 && tryHopOffObstacle(currentPos)) {
                    VillageLabor.LOGGER.info(tag() + "Wedged on an obstacle at {} — hopping off.", currentPos);
                }

                if (destWalkStuckCycles >= 10) {
                    VillageLabor.LOGGER.warn(tag() + "Severely stuck walking to {} destination chest at {} — resetting.", currentCategory, dest);
                    destWalkStuckCycles = 0;
                } else if (destWalkStuckCycles >= 2) {
                    int[][] approaches = {{1,0,0},{-1,0,0},{0,0,1},{0,0,-1}};
                    int[] off = approaches[(destWalkStuckCycles - 2) % approaches.length];
                    BlockPos alt = dest.offset(off[0], 0, off[2]);
                    VillageLabor.LOGGER.warn(tag() + "Stuck walking to {} destination chest at {} (attempt {}) — trying approach from {}.",
                            currentCategory, dest, destWalkStuckCycles, alt);
                    this.getNavigation().moveTo(alt.getX() + 0.5, alt.getY(), alt.getZ() + 0.5, 1.0);
                } else {
                    VillageLabor.LOGGER.warn(tag() + "Stuck walking to {} destination chest at {} — retrying.", currentCategory, dest);
                }
            }
        } else {
            destWalkStuckTicks  = 0;
            destWalkStuckCycles = 0;
        }
        destWalkLastPos = currentPos;

        if (getNavigation().isDone()) {
            this.getNavigation().moveTo(dest.getX() + 0.5, dest.getY(), dest.getZ() + 0.5, 1.0);
        }
    }

    // ── DEPOSITING_SORTED ─────────────────────────────────────────────────

    private void handleDepositingSorted() {
        if (currentCategory == null) {
            advanceToNextCategory();
            if (currentCategory == null) { state = WorkerState.POLLING_DEPOSIT; return; }
        }

        BlockPos destPos = destChests.get(currentCategory);
        if (destPos == null) {
            VillageLabor.LOGGER.warn(tag() + "{} chest disappeared — skipping batch.", currentCategory);
            toDeliver.get(currentCategory).clear();
            advanceToNextCategory();
            state = currentCategory != null ? WorkerState.WALKING_TO_DESTINATION : WorkerState.POLLING_DEPOSIT;
            return;
        }

        if (!(level().getBlockEntity(destPos) instanceof DestinationChestBlockEntity destBe)) {
            destChests.remove(currentCategory);
            state = WorkerState.POLLING_DEPOSIT;
            return;
        }

        if (destBe.isFull()) {
            if (!fullChestLogged) {
                VillageLabor.LOGGER.info(tag() + "{} chest is full — RESTING_FULL_CHEST.", currentCategory);
                fullChestLogged = true;
            }
            state = WorkerState.RESTING_FULL_CHEST;
            return;
        }

        List<ItemStack> batch = toDeliver.get(currentCategory);
        if (!batch.isEmpty()) playChestSound(destPos);
        Iterator<ItemStack> it = batch.iterator();
        while (it.hasNext()) {
            ItemStack stack = it.next();
            ItemStack leftover = destBe.insert(stack);
            if (leftover.isEmpty()) {
                it.remove();
            } else {
                stack.setCount(leftover.getCount());
                if (!fullChestLogged) {
                    VillageLabor.LOGGER.info(tag() + "{} chest filled mid-batch — RESTING_FULL_CHEST.", currentCategory);
                    fullChestLogged = true;
                }
                state = WorkerState.RESTING_FULL_CHEST;
                return;
            }
        }

        VillageLabor.LOGGER.info(tag() + "Deposited {} batch.", currentCategory);
        advanceToNextCategory();
        state = currentCategory != null ? WorkerState.WALKING_TO_DESTINATION : WorkerState.POLLING_DEPOSIT;
    }

    // ── RESTING_FULL_CHEST ────────────────────────────────────────────────

    private void handleRestingFullChest() {
        if (currentCategory == null) { state = WorkerState.POLLING_DEPOSIT; return; }
        BlockPos destPos = destChests.get(currentCategory);
        if (destPos == null) { state = WorkerState.POLLING_DEPOSIT; return; }

        if (!(level().getBlockEntity(destPos) instanceof DestinationChestBlockEntity destBe)) {
            destChests.remove(currentCategory);
            state = WorkerState.POLLING_DEPOSIT;
            return;
        }

        List<ItemStack> batch = toDeliver.get(currentCategory);
        if (batch == null || batch.isEmpty()) { state = WorkerState.POLLING_DEPOSIT; return; }
        if (destBe.hasSpaceFor(batch.get(0))) {
            if (fullChestLogged) {
                VillageLabor.LOGGER.info(tag() + "{} chest has space — resuming.", currentCategory);
                fullChestLogged = false;
            }
            state = WorkerState.DEPOSITING_SORTED;
        }
    }

    // ── Death: drop carried items ─────────────────────────────────────────

    @Override
    public void die(DamageSource cause) {
        super.die(cause);
        if (!level().isClientSide()) {
            for (DestinationCategory cat : DestinationCategory.values()) {
                for (ItemStack stack : toDeliver.get(cat)) {
                    if (!stack.isEmpty()) {
                        ItemEntity drop = new ItemEntity(level(), getX(), getY() + 0.5, getZ(), stack.copy());
                        level().addFreshEntity(drop);
                    }
                }
                toDeliver.get(cat).clear();
            }
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    /** Sets currentCategory to the next non-empty deliverable batch that has a known destination. */
    private void advanceToNextCategory() {
        for (DestinationCategory cat : DestinationCategory.values()) {
            if (!toDeliver.get(cat).isEmpty() && destChests.containsKey(cat)) {
                currentCategory = cat;
                return;
            }
        }
        currentCategory = null;
    }

    private static double distSq(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX();
        double dy = a.getY() - b.getY();
        double dz = a.getZ() - b.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    // ── Item classification ───────────────────────────────────────────────

    private static DestinationCategory classify(ItemStack stack) {
        if (stack.isEmpty()) return DestinationCategory.MISC;

        // WOOD — logs, planks, saplings
        if (stack.is(ItemTags.LOGS) || stack.is(ItemTags.PLANKS) || stack.is(ItemTags.SAPLINGS)) {
            return DestinationCategory.WOOD;
        }

        // ORES — ore blocks, raw metals, smelted metals, gems, coal
        var item = stack.getItem();
        if (stack.is(ItemTags.COALS)
                || stack.is(ItemTags.COAL_ORES)   || stack.is(ItemTags.IRON_ORES)
                || stack.is(ItemTags.GOLD_ORES)    || stack.is(ItemTags.DIAMOND_ORES)
                || stack.is(ItemTags.EMERALD_ORES) || stack.is(ItemTags.REDSTONE_ORES)
                || stack.is(ItemTags.LAPIS_ORES)   || stack.is(ItemTags.COPPER_ORES)
                || item == Items.DIAMOND     || item == Items.EMERALD
                || item == Items.REDSTONE    || item == Items.LAPIS_LAZULI
                || item == Items.QUARTZ      || item == Items.AMETHYST_SHARD
                || item == Items.RAW_IRON    || item == Items.RAW_GOLD    || item == Items.RAW_COPPER
                || item == Items.IRON_INGOT  || item == Items.GOLD_INGOT  || item == Items.COPPER_INGOT
                || item == Items.NETHERITE_SCRAP) {
            return DestinationCategory.ORES;
        }

        // STONE — cobblestone, stone, dirt, gravel, sand, deepslate, etc.
        if (item == Items.COBBLESTONE       || item == Items.STONE
                || item == Items.GRAVEL             || item == Items.DIRT
                || item == Items.SAND               || item == Items.RED_SAND
                || item == Items.SANDSTONE          || item == Items.RED_SANDSTONE
                || item == Items.COBBLED_DEEPSLATE  || item == Items.DEEPSLATE
                || item == Items.BLACKSTONE         || item == Items.NETHERRACK
                || item == Items.BASALT             || item == Items.ANDESITE
                || item == Items.DIORITE            || item == Items.GRANITE
                || item == Items.TUFF               || item == Items.CALCITE) {
            return DestinationCategory.STONE;
        }

        return DestinationCategory.MISC;
    }

    // ── Right-click status ────────────────────────────────────────────────

    @Override
    protected void appendWorkerStatus(Player player) {
        player.sendSystemMessage(Component.literal("Station: ")
                .withStyle(ChatFormatting.YELLOW)
                .append(Component.literal(sorterStationPos != null ? sorterStationPos.toShortString() : "None")
                        .withStyle(sorterStationPos != null ? ChatFormatting.WHITE : ChatFormatting.RED)));
        int total = toDeliver.values().stream().mapToInt(List::size).sum();
        if (total == 0) {
            player.sendSystemMessage(Component.literal("Carrying: nothing")
                    .withStyle(ChatFormatting.GRAY));
        } else {
            player.sendSystemMessage(Component.literal("Carrying:")
                    .withStyle(ChatFormatting.YELLOW));
            for (DestinationCategory cat : DestinationCategory.values()) {
                List<ItemStack> batch = toDeliver.get(cat);
                if (batch.isEmpty()) continue;
                player.sendSystemMessage(Component.literal("  [" + cat.getSerializedName().toUpperCase() + "]")
                        .withStyle(ChatFormatting.AQUA));
                for (ItemStack stack : batch) {
                    player.sendSystemMessage(Component.literal("    " + stack.getCount() + "x ")
                            .withStyle(ChatFormatting.WHITE)
                            .append(stack.getHoverName().copy().withStyle(ChatFormatting.YELLOW)));
                }
            }
        }
        String destFound = destChests.isEmpty() ? "none"
                : destChests.keySet().stream()
                        .map(c -> c.getSerializedName().toUpperCase())
                        .reduce((a, b) -> a + ", " + b).orElse("none");
        player.sendSystemMessage(Component.literal("Destinations: ")
                .withStyle(ChatFormatting.YELLOW)
                .append(Component.literal(destFound).withStyle(ChatFormatting.WHITE)));
    }

    // ── Right-click override: try station assignment before zone assignment ──

    @Override
    public net.minecraft.world.InteractionResult mobInteract(net.minecraft.world.entity.player.Player player,
                                                              net.minecraft.world.InteractionHand hand) {
        if (!level().isClientSide() && hand == net.minecraft.world.InteractionHand.MAIN_HAND) {
            var held = player.getItemInHand(hand);
            if (held.getItem() instanceof ZoneAssignmentTool) {
                if (player.isShiftKeyDown()) return super.mobInteract(player, hand);
                if (!ZoneAssignmentTool.tryAssignStation(player, this)) {
                    player.sendSystemMessage(Component.literal(
                            "Sorter uses a SorterStation — ZAT on a SorterStation block first, then right-click me.")
                            .withStyle(ChatFormatting.RED));
                }
                return net.minecraft.world.InteractionResult.SUCCESS;
            }
        }
        return super.mobInteract(player, hand);
    }

    // ── NBT persistence ───────────────────────────────────────────────────

    @Override
    public void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        saveBlockPos(output, "SorterStation", sorterStationPos);
        for (DestinationCategory cat : DestinationCategory.values()) {
            if (destChests.containsKey(cat)) {
                saveBlockPos(output, "DestChest_" + cat.name(), destChests.get(cat));
            }
        }
        for (DestinationCategory cat : DestinationCategory.values()) {
            List<ItemStack> items = toDeliver.get(cat);
            if (!items.isEmpty()) {
                ValueOutput catOut = output.child("ToDeliver_" + cat.name());
                catOut.putInt("Count", items.size());
                for (int i = 0; i < items.size(); i++) {
                    ItemStack stack = items.get(i);
                    ValueOutput itemOut = catOut.child("I" + i);
                    itemOut.putString("id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
                    itemOut.putInt("n",   stack.getCount());
                    itemOut.putInt("dmg", stack.getDamageValue());
                }
            }
        }
    }

    @Override
    public void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        sorterStationPos = loadBlockPos(input, "SorterStation");
        destChests.clear();
        for (DestinationCategory cat : DestinationCategory.values()) {
            BlockPos pos = loadBlockPos(input, "DestChest_" + cat.name());
            if (pos != null) destChests.put(cat, pos);
        }
        for (DestinationCategory cat : DestinationCategory.values()) {
            toDeliver.get(cat).clear();
            ValueInput catIn = input.childOrEmpty("ToDeliver_" + cat.name());
            int cnt = catIn.getIntOr("Count", 0);
            for (int i = 0; i < cnt; i++) {
                ValueInput itemIn = catIn.childOrEmpty("I" + i);
                String id = itemIn.getStringOr("id", "");
                if (!id.isEmpty()) {
                    Identifier loc = Identifier.tryParse(id);
                    if (loc != null) {
                        var item = BuiltInRegistries.ITEM.getValue(loc);
                        ItemStack stack = new ItemStack(item, itemIn.getIntOr("n", 1));
                        stack.setDamageValue(itemIn.getIntOr("dmg", 0));
                        if (!stack.isEmpty()) toDeliver.get(cat).add(stack);
                    }
                }
            }
        }
        // currentCategory is re-discovered by POLLING_DEPOSIT on the first tick
        currentCategory = null;
        if (state == WorkerState.TAKING_FROM_DEPOSIT
                || state == WorkerState.WALKING_TO_DEPOSIT
                || state == WorkerState.WALKING_TO_DESTINATION
                || state == WorkerState.DEPOSITING_SORTED) {
            state = WorkerState.POLLING_DEPOSIT;
        }
    }
}
