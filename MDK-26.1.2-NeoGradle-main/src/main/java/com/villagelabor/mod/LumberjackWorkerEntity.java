package com.villagelabor.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import net.minecraft.tags.BlockTags;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;

import java.util.*;

public class LumberjackWorkerEntity extends BaseWorkerEntity {

    // ── Tree claim registry (server-side, cleared on JVM restart) ─────────
    // Maps the BFS-root log position to the UUID of the lumberjack heading to that tree.
    private static final Map<BlockPos, UUID> TREE_CLAIMS = new HashMap<>();

    // ── Constants ─────────────────────────────────────────────────────────
    private static final int MAX_TREE_LOGS       = 64;
    private static final int STUCK_THRESHOLD     = 12; // 12×5 ticks = 3s per stuck cycle
    private static final int MAX_STUCK_CYCLES    = 3;
    private static final int LEAF_CLEAR_RADIUS   = 3;
    private static final int MIN_COLLECT_WAIT    = 2;  // 2×5 ticks = 0.5s — drop stays visible before pickup (mirrors Miner)
    private static final int MAX_COLLECT_WAIT    = 8;  // 8×5 ticks = 2s
    private static final int MAX_CHASE_WAIT      = 12; // 12×5 ticks = 3s

    // ── Inventory ─────────────────────────────────────────────────────────
    private ItemStack heldAxe = ItemStack.EMPTY;

    // How many items the current tracked drop is expected to hold (loot tables can
    // drop stacks larger than 1). Used so player items merging into our drop are
    // not collected along with it. Persisted for mid-COLLECTING_DROP reloads.
    private int trackedDropExpected = 1;

    // All log positions in the tree this lumberjack has claimed.
    // Storing every log (not just the BFS root) prevents a second lumberjack from
    // entering the same connected tree via a different starting log.
    private final Set<BlockPos> claimedTreeLogs = new HashSet<>();

    // Suppresses repeated "No zone assigned" log spam; reset when a zone is assigned.
    private boolean noZoneWarningLogged  = false;
    // Suppresses repeated "No log found" log spam; reset when a log is found.
    private boolean noLogFoundLogged     = false;
    // Suppresses repeated "no deposit chest" log spam; reset when a chest is found.
    private boolean noDepositChestLogged = false;

    // ── Job state ─────────────────────────────────────────────────────────
    private BlockPos targetLog   = null;
    private BlockPos targetChest = null;
    private final List<ItemStack> carriedItems    = new ArrayList<>();
    private final List<BlockPos>  treeLogQueue    = new ArrayList<>();
    private final Set<BlockPos>   blacklistedLogs = new HashSet<>();

    // Stuck detection
    private BlockPos lastPositionCheck = null;
    private int      stuckTickCount    = 0;
    private int      totalStuckCycles  = 0;

    // Chest-walk stuck detection (deposit chest)
    private BlockPos chestWalkLastPos    = null;
    private int      chestWalkStuckTicks  = 0;
    private int      chestWalkStuckCycles = 0;

    // Tool-fetch stuck detection (walking to WorkerChest to pick up replacement axe)
    private BlockPos toolFetchLastPos     = null;
    private int      toolFetchStuckTicks  = 0;
    private int      toolFetchStuckCycles = 0;

    // Collection phases
    private int collectingWaitTicks = 0;
    private int chaseWaitTicks      = 0;

    public LumberjackWorkerEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
    }

    // ── Identity & tool hooks ─────────────────────────────────────────────

    @Override protected String getWorkerTypeName()  { return "Lumberjack"; }
    @Override public    ZoneType getAcceptedZoneType() { return ZoneType.LUMBER; }

    private static final int CHEST_ZONE_MARGIN = 20;

    @Override
    protected AABB getChestSearchAABB() {
        if (assignedZone == null) return null;
        return new AABB(
            assignedZone.minX() - CHEST_ZONE_MARGIN, assignedZone.minY() - CHEST_ZONE_MARGIN, assignedZone.minZ() - CHEST_ZONE_MARGIN,
            assignedZone.maxX() + CHEST_ZONE_MARGIN, assignedZone.maxY() + CHEST_ZONE_MARGIN, assignedZone.maxZ() + CHEST_ZONE_MARGIN
        );
    }

    /** Worker is ready to chop only when holding an axe. */
    @Override
    protected boolean hasRequiredTool() {
        return !heldAxe.isEmpty();
    }

    /**
     * No axe in hand — check chest:
     *   chest has axe → FETCHING_AXE (go physically pick it up)
     *   chest empty   → RESTING_NEEDS_TOOL
     */
    @Override
    protected void onToolMissing() {
        if (WorkerNeedsHelper.hasAxe(level(), workerChestPos)) {
            VillageLabor.LOGGER.info(tag() + "No axe in hand — heading to WorkerChest to fetch one.");
            state = WorkerState.FETCHING_AXE;
        } else {
            VillageLabor.LOGGER.info(tag() + "No axe in hand and none in chest — RESTING_NEEDS_TOOL.");
            state = WorkerState.RESTING_NEEDS_TOOL;
        }
    }

    /** Resume from rest when chest gets an axe (even if worker still doesn't have one in hand). */
    @Override
    protected boolean canResumeAfterToolMissing() {
        return !heldAxe.isEmpty() || WorkerNeedsHelper.hasAxe(level(), workerChestPos);
    }

    @Override
    protected void onNeedsSatisfied() {
        state = WorkerState.FINDING_LOG;
    }

    @Override
    protected ItemStack getDisplayTool() {
        return heldAxe;
    }

    // Stop walking immediately the tick a target log disappears — runs every tick, not just every TICK_RATE.
    @Override
    protected void perTickLogic() {
        if (state == WorkerState.WALKING_TO_LOG && targetLog != null
                && !level().getBlockState(targetLog).is(BlockTags.LOGS)) {
            getNavigation().stop();
        }
    }

    // ── Right-click status ────────────────────────────────────────────────

    @Override
    protected void appendWorkerStatus(Player player) {
        String axeText = heldAxe.isEmpty() ? "None"
                : heldAxe.getHoverName().getString()
                  + " (" + (heldAxe.getMaxDamage() - heldAxe.getDamageValue())
                  + "/" + heldAxe.getMaxDamage() + " durability)";
        player.sendSystemMessage(Component.literal("Tool: ")
                .withStyle(ChatFormatting.YELLOW)
                .append(Component.literal(axeText).withStyle(ChatFormatting.WHITE)));

        if (carriedItems.isEmpty()) {
            player.sendSystemMessage(Component.literal("Carrying: ")
                    .withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal("Nothing").withStyle(ChatFormatting.WHITE)));
        } else {
            player.sendSystemMessage(Component.literal("Carrying:")
                    .withStyle(ChatFormatting.YELLOW));
            Map<net.minecraft.world.item.Item, Integer> grouped = new LinkedHashMap<>();
            for (ItemStack s : carriedItems) {
                grouped.merge(s.getItem(), s.getCount(), Integer::sum);
            }
            for (Map.Entry<net.minecraft.world.item.Item, Integer> entry : grouped.entrySet()) {
                String line = "  " + entry.getValue() + "x "
                        + new ItemStack(entry.getKey()).getHoverName().getString();
                player.sendSystemMessage(Component.literal(line).withStyle(ChatFormatting.WHITE));
            }
        }
    }

    // ── State dispatcher ──────────────────────────────────────────────────

    @Override
    protected void handleJobTick(WorkerState currentState) {
        switch (currentState) {
            case FETCHING_AXE              -> handleFetchingAxe();
            case FINDING_LOG               -> handleFindingLog();
            case WALKING_TO_LOG            -> handleWalkingToLog();
            case BREAKING_LOG              -> handleBreakingLog();
            case COLLECTING_DROP           -> handleCollectingDrop();
            case WALKING_TO_CHEST          -> handleWalkingToChest();
            case DEPOSITING                -> handleDepositing();
            case RESTING_FULL_CHEST        -> handleRestingFullChest();
            case WAITING_FOR_DEPOSIT_CHEST -> handleWaitingForDepositChest();
            default -> state = WorkerState.IDLE;
        }
    }

    // ── FETCHING_AXE ──────────────────────────────────────────────────────

    private void handleFetchingAxe() {
        if (workerChestPos == null) {
            state = WorkerState.RESTING_NEEDS_TOOL;
            return;
        }
        double distSq = this.distanceToSqr(workerChestPos.getX(), workerChestPos.getY(), workerChestPos.getZ());
        if (distSq < 9) {
            toolFetchLastPos     = null;
            toolFetchStuckTicks  = 0;
            toolFetchStuckCycles = 0;
            if (takeAxeFromChest()) {
                playChestSound(workerChestPos);
                VillageLabor.LOGGER.info(tag() + "Picked up {} ({}/{} durability).",
                        heldAxe.getHoverName().getString(),
                        heldAxe.getMaxDamage() - heldAxe.getDamageValue(),
                        heldAxe.getMaxDamage());
                state = WorkerState.IDLE; // re-run needs check before working
            } else {
                VillageLabor.LOGGER.info(tag() + "Chest empty of axes — RESTING_NEEDS_TOOL.");
                state = WorkerState.RESTING_NEEDS_TOOL;
            }
            return;
        }

        // Stuck detection — same pattern as deposit chest walk
        BlockPos currentPos = this.blockPosition();
        if (currentPos.equals(toolFetchLastPos)) {
            if (++toolFetchStuckTicks >= 12) {
                toolFetchStuckCycles++;
                toolFetchStuckTicks = 0;
                clearNearbyLeaves(currentPos);
                this.getNavigation().stop();
                if (toolFetchStuckCycles == 1 && tryHopOffObstacle(currentPos)) {
                    VillageLabor.LOGGER.info(tag() + "Wedged on an obstacle at {} — hopping off.", currentPos);
                }

                if (toolFetchStuckCycles >= 10) {
                    VillageLabor.LOGGER.warn(tag() + "Cannot reach WorkerChest at {} — RESTING_NEEDS_TOOL.", workerChestPos);
                    toolFetchStuckCycles = 0;
                    state = WorkerState.RESTING_NEEDS_TOOL;
                    return;
                } else if (toolFetchStuckCycles >= 2) {
                    int[][] approaches = {{1,0,0},{-1,0,0},{0,0,1},{0,0,-1}};
                    int[] off = approaches[(toolFetchStuckCycles - 2) % approaches.length];
                    BlockPos alt = workerChestPos.offset(off[0], 0, off[2]);
                    VillageLabor.LOGGER.warn(tag() + "Stuck walking to WorkerChest at {} (attempt {}) — trying approach from {}.",
                            workerChestPos, toolFetchStuckCycles, alt);
                    this.getNavigation().moveTo(alt.getX() + 0.5, alt.getY(), alt.getZ() + 0.5, 1.0);
                } else {
                    VillageLabor.LOGGER.warn(tag() + "Stuck walking to WorkerChest at {} — clearing leaves and retrying.", workerChestPos);
                }
            }
        } else {
            toolFetchStuckTicks  = 0;
            toolFetchStuckCycles = 0;
        }
        toolFetchLastPos = currentPos;

        if (getNavigation().isDone()) {
            this.getNavigation().moveTo(workerChestPos.getX() + 0.5, workerChestPos.getY(), workerChestPos.getZ() + 0.5, 1.0);
        }
    }

    private boolean takeAxeFromChest() {
        var be = level().getBlockEntity(workerChestPos);
        if (!(be instanceof WorkerChestBlockEntity chest)) return false;
        for (int i = 0; i < chest.getContainerSize(); i++) {
            ItemStack stack = chest.getItem(i);
            if (WorkerNeedsHelper.isAxe(stack)) {
                heldAxe = stack.copy();
                chest.setItem(i, ItemStack.EMPTY);
                chest.setChanged();
                return true;
            }
        }
        return false;
    }

    // ── FINDING_LOG ───────────────────────────────────────────────────────

    private void handleFindingLog() {
        // Release any previous tree claim before searching for a new one
        releaseTreeClaim();

        if (assignedZone == null) {
            if (!noZoneWarningLogged) {
                VillageLabor.LOGGER.info(tag() + "No zone assigned — going IDLE.");
                noZoneWarningLogged = true;
            }
            state = WorkerState.IDLE;
            return;
        }
        noZoneWarningLogged = false; // zone is assigned; allow re-logging if it's cleared later

        int minX = assignedZone.minX();
        int maxX = assignedZone.maxX();
        int minY = assignedZone.minY();
        int maxY = assignedZone.maxY();
        int minZ = assignedZone.minZ();
        int maxZ = assignedZone.maxZ();

        BlockPos foundLog = null;
        outer:
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (level().getBlockState(pos).is(BlockTags.LOGS) && !blacklistedLogs.contains(pos)) {
                        // Skip if this log's tree is already claimed by a different lumberjack
                        UUID claim = TREE_CLAIMS.get(pos);
                        if (claim != null && !claim.equals(this.getUUID())) continue;
                        foundLog = pos;
                        break outer;
                    }
                }
            }
        }

        if (foundLog == null) {
            if (!noLogFoundLogged) {
                VillageLabor.LOGGER.info(tag() + "No log found in zone — going IDLE.");
                noLogFoundLogged = true;
            }
            state = WorkerState.IDLE;
            return;
        }

        noLogFoundLogged = false; // a log was found; allow re-logging if zone empties again

        List<BlockPos> tree = bfsCollectLogs(foundLog);

        // Claim EVERY log in the tree, not just the BFS root.
        // This prevents a second lumberjack from scanning past the root and entering
        // the same connected tree via a different starting log.
        claimedTreeLogs.clear();
        for (BlockPos log : tree) {
            TREE_CLAIMS.put(log, this.getUUID());
            claimedTreeLogs.add(log);
        }

        VillageLabor.LOGGER.info(tag() + "Found tree: {} log(s) starting at {} — claimed.", tree.size(), foundLog);

        treeLogQueue.clear();
        treeLogQueue.addAll(tree);
        advanceToNextLogOrDeposit();
    }

    private List<BlockPos> bfsCollectLogs(BlockPos startLog) {
        List<BlockPos> result  = new ArrayList<>();
        Set<BlockPos>  visited = new HashSet<>();
        Queue<BlockPos> queue  = new ArrayDeque<>();
        queue.add(startLog);
        visited.add(startLog);
        while (!queue.isEmpty() && result.size() < MAX_TREE_LOGS) {
            BlockPos current = queue.poll();
            result.add(current);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos neighbor = current.offset(dx, dy, dz);
                        if (!visited.contains(neighbor)
                                && !blacklistedLogs.contains(neighbor)
                                && level().getBlockState(neighbor).is(BlockTags.LOGS)
                                && (assignedZone == null || assignedZone.contains(neighbor))) {
                            visited.add(neighbor);
                            queue.add(neighbor);
                        }
                    }
                }
            }
        }
        return result;
    }

    // ── WALKING_TO_LOG ────────────────────────────────────────────────────

    private void handleWalkingToLog() {
        if (targetLog == null) { advanceToNextLogOrDeposit(); return; }
        if (!level().getBlockState(targetLog).is(BlockTags.LOGS)) {
            VillageLabor.LOGGER.info(tag() + "Target log at {} already gone — advancing.", targetLog);
            getNavigation().stop();
            advanceToNextLogOrDeposit();
            return;
        }

        if (isWithinBreakingReach(targetLog)) {
            stuckTickCount    = 0;
            lastPositionCheck = null;
            totalStuckCycles  = 0;
            state = WorkerState.BREAKING_LOG;
            return;
        }

        BlockPos currentPos = this.blockPosition();
        if (currentPos.equals(lastPositionCheck)) {
            stuckTickCount++;
            if (stuckTickCount >= STUCK_THRESHOLD) {
                stuckTickCount = 0;
                totalStuckCycles++;
                if (totalStuckCycles >= MAX_STUCK_CYCLES) {
                    VillageLabor.LOGGER.info(tag() + "Cannot reach {} — blacklisting.", targetLog);
                    blacklistedLogs.add(targetLog);
                    totalStuckCycles = 0;
                    advanceToNextLogOrDeposit();
                    return;
                }
                VillageLabor.LOGGER.info(tag() + "Stuck at {} (attempt {}/{}) — clearing leaves.",
                        currentPos, totalStuckCycles, MAX_STUCK_CYCLES);
                clearNearbyLeaves(currentPos);
                this.getNavigation().stop();
                if (totalStuckCycles == 1 && tryHopOffObstacle(currentPos)) {
                    VillageLabor.LOGGER.info(tag() + "Wedged on an obstacle at {} — hopping off.", currentPos);
                }
            }
        } else {
            stuckTickCount   = 0;
            totalStuckCycles = 0;
        }
        lastPositionCheck = currentPos;

        int workerY = this.blockPosition().getY();
        int navY    = (targetLog.getY() > workerY) ? workerY : targetLog.getY();
        if (getNavigation().isDone()) {
            this.getNavigation().moveTo(targetLog.getX(), navY, targetLog.getZ(), 1.0);
        }
    }

    private boolean isWithinBreakingReach(BlockPos log) {
        if (this.distanceToSqr(log.getX(), log.getY(), log.getZ()) < 16.0) return true;
        double dx = Math.abs(this.getX() - (log.getX() + 0.5));
        double dz = Math.abs(this.getZ() - (log.getZ() + 0.5));
        double dy = (log.getY() + 0.5) - this.getY();
        if (dx <= 2.5 && dz <= 2.5 && dy >= 0.0  && dy <= 10.0) return true;
        if (dx <= 2.0 && dz <= 2.0 && dy >= -3.0 && dy <  0.0)  return true;
        return false;
    }

    private void clearNearbyLeaves(BlockPos origin) {
        for (int x = -LEAF_CLEAR_RADIUS; x <= LEAF_CLEAR_RADIUS; x++) {
            for (int y = -1; y <= LEAF_CLEAR_RADIUS; y++) {
                for (int z = -LEAF_CLEAR_RADIUS; z <= LEAF_CLEAR_RADIUS; z++) {
                    BlockPos pos = origin.offset(x, y, z);
                    if (level().getBlockState(pos).is(BlockTags.LEAVES)) {
                        level().destroyBlock(pos, false);
                    }
                }
            }
        }
    }

    // ── BREAKING_LOG ──────────────────────────────────────────────────────

    private void handleBreakingLog() {
        if (targetLog == null) { advanceToNextLogOrDeposit(); return; }

        if (heldAxe.isEmpty()) {
            VillageLabor.LOGGER.info(tag() + "No axe in hand — stopping to fetch.");
            onToolMissing();
            return;
        }

        if (level().getBlockState(targetLog).is(BlockTags.LOGS)) {
            // Ask the loot table what this block really drops (identical to asItem() for
            // vanilla logs; correct for modded logs with custom drops), then break without
            // vanilla loot and spawn the primary drop ourselves so it can be tracked by
            // UUID — only this exact entity will be collected (mirrors the Miner).
            var logState = level().getBlockState(targetLog);
            List<ItemStack> drops = Block.getDrops(logState, (ServerLevel) level(), targetLog, null, this, heldAxe);
            level().destroyBlock(targetLog, false);
            damageHeldAxe();

            if (drops.isEmpty()) {
                // Possible with modded loot tables — nothing to collect, move on.
                VillageLabor.LOGGER.info(tag() + "Log at {} dropped nothing (loot table) — advancing.", targetLog);
                advanceToNextLogOrDeposit();
                return;
            }

            ItemStack primary = drops.get(0);
            trackedDropExpected = primary.getCount();
            spawnTrackedDrop(
                    targetLog.getX() + 0.5,
                    targetLog.getY() + 0.7,
                    targetLog.getZ() + 0.5,
                    primary
            );
            // Extra stacks (modded multi-drop logs) go straight into the carry — the worker
            // is standing at the block, so no second visible drop/chase cycle is needed.
            for (int i = 1; i < drops.size(); i++) {
                carriedItems.add(drops.get(i).copy());
                VillageLabor.LOGGER.info(tag() + "Extra drop {}x {} added to carry (modded loot).",
                        drops.get(i).getCount(), drops.get(i).getHoverName().getString());
            }

            if (heldAxe.isEmpty()) {
                // Axe broke on this exact chop — collect the drop, then go fetch
                VillageLabor.LOGGER.info(tag() + "Broke log at {} — axe broke! Collecting drop then fetching new axe.", targetLog);
            } else {
                VillageLabor.LOGGER.info(tag() + "Broke log at {} — {} in tree | Axe: {}/{}.",
                        targetLog, treeLogQueue.size(),
                        heldAxe.getMaxDamage() - heldAxe.getDamageValue(),
                        heldAxe.getMaxDamage());
            }
            collectingWaitTicks = 0;
            chaseWaitTicks      = 0;
            state = WorkerState.COLLECTING_DROP;
        } else {
            advanceToNextLogOrDeposit();
        }
    }

    private void damageHeldAxe() {
        if (heldAxe.isEmpty()) return;
        int newDamage = heldAxe.getDamageValue() + 1;
        if (newDamage >= heldAxe.getMaxDamage()) {
            heldAxe = ItemStack.EMPTY;
        } else {
            heldAxe.setDamageValue(newDamage);
        }
    }

    // ── COLLECTING_DROP ───────────────────────────────────────────────────

    private void handleCollectingDrop() {
        // Minimum delay so the player sees the drop exist before it is collected (mirrors the Miner)
        if (collectingWaitTicks < MIN_COLLECT_WAIT) {
            collectingWaitTicks++;
            return;
        }

        AABB closeBox = new AABB(
                this.getX() - 5, this.getY() - 12, this.getZ() - 5,
                this.getX() + 5, this.getY() + 12, this.getZ() + 5
        );
        if (collectNearby(closeBox)) {
            collectingWaitTicks = 0;
            chaseWaitTicks      = 0;
            afterCollecting();
            return;
        }

        if (chaseWaitTicks > 0) {
            chaseWaitTicks++;
            if (chaseWaitTicks > MAX_CHASE_WAIT) {
                VillageLabor.LOGGER.info(tag() + "Item not collected (chase timed out). Carrying: {}.",
                        carriedItems.stream().mapToInt(ItemStack::getCount).sum());
                chaseWaitTicks = 0;
                afterCollecting();
                return;
            }
            ItemEntity target = findTrackedLogDrop(20, 20);
            if (target != null) {
                this.getNavigation().moveTo(target.getX(), target.getY(), target.getZ(), 1.2);
            }
            return;
        }

        // Wait silently for the item to settle — only the final outcome is logged (mirrors the Miner)
        collectingWaitTicks++;
        if (collectingWaitTicks < MAX_COLLECT_WAIT) return;

        collectingWaitTicks = 0;
        ItemEntity drifted = findTrackedLogDrop(20, 20);
        if (drifted == null) {
            VillageLabor.LOGGER.info(tag() + "Item not collected (picked up or missed). Carrying: {}.",
                    carriedItems.stream().mapToInt(ItemStack::getCount).sum());
            afterCollecting();
            return;
        }
        double dropDepth = this.getY() - drifted.getY();
        if (dropDepth > 3.0) {
            VillageLabor.LOGGER.info(tag() + "Item fell {} block(s) down — cannot safely retrieve, advancing.",
                    (int) dropDepth);
            afterCollecting();
            return;
        }
        VillageLabor.LOGGER.info(tag() + "Item drifted — chasing (up to {} s).", MAX_CHASE_WAIT);
        chaseWaitTicks = 1;
        this.getNavigation().moveTo(drifted.getX(), drifted.getY(), drifted.getZ(), 1.2);
    }

    /**
     * After collecting (or giving up), decide whether to advance to next log,
     * deposit, or fetch a replacement axe first.
     */
    private void afterCollecting() {
        clearTrackedDrop();
        if (heldAxe.isEmpty()) {
            // Axe broke this cycle — deposit if carrying, then go get replacement
            if (!carriedItems.isEmpty()) {
                VillageLabor.LOGGER.info(tag() + "Axe broke — depositing carried items first.");
                treeLogQueue.clear(); // abandon remaining tree; re-detect next cycle
                state = WorkerState.WALKING_TO_CHEST;
            } else {
                VillageLabor.LOGGER.info(tag() + "Axe broke — fetching replacement.");
                treeLogQueue.clear();
                onToolMissing();
            }
        } else {
            advanceToNextLogOrDeposit();
        }
    }

    private boolean collectNearby(AABB box) {
        ItemEntity drop = findTrackedDrop(box);
        if (drop == null) return false;

        ItemStack stack = drop.getItem();
        // Take exactly what we spawned — player items of the same type may have merged into our drop
        int toTake = Math.min(trackedDropExpected, stack.getCount());
        ItemStack taken = stack.copyWithCount(toTake);
        carriedItems.add(taken);
        stack.shrink(toTake);
        if (stack.isEmpty()) {
            drop.discard();
        } else {
            drop.setItem(stack);
        }
        VillageLabor.LOGGER.info(tag() + "Picked up {}x {}.", toTake, taken.getHoverName().getString());
        return true;
    }

    private ItemEntity findTrackedLogDrop(int hRadius, int vRadius) {
        AABB box = new AABB(
                this.getX() - hRadius, this.getY() - vRadius, this.getZ() - hRadius,
                this.getX() + hRadius, this.getY() + vRadius, this.getZ() + hRadius
        );
        return findTrackedDrop(box);
    }

    private void advanceToNextLogOrDeposit() {
        stuckTickCount    = 0;
        totalStuckCycles  = 0;
        lastPositionCheck = null;

        while (!treeLogQueue.isEmpty() && blacklistedLogs.contains(treeLogQueue.get(0))) {
            VillageLabor.LOGGER.info(tag() + "Skipping blacklisted log at {}.", treeLogQueue.get(0));
            treeLogQueue.remove(0);
        }

        if (!treeLogQueue.isEmpty()) {
            targetLog = treeLogQueue.remove(0);
            VillageLabor.LOGGER.info(tag() + "{} log(s) left — walking to next.", treeLogQueue.size() + 1);
            state = WorkerState.WALKING_TO_LOG;
        } else if (!carriedItems.isEmpty()) {
            VillageLabor.LOGGER.info(tag() + "Tree done — heading to deposit chest.");
            targetLog = null;
            state = WorkerState.WALKING_TO_CHEST;
        } else {
            VillageLabor.LOGGER.info(tag() + "Tree done, nothing collected — going IDLE.");
            targetLog = null;
            state = WorkerState.IDLE;
        }
    }

    // ── WALKING_TO_CHEST ──────────────────────────────────────────────────

    private void handleWalkingToChest() {
        if (targetChest == null) targetChest = depositChestPos;
        if (targetChest == null) {
            VillageLabor.LOGGER.warn(tag() + "No deposit chest — WAITING_FOR_DEPOSIT_CHEST.");
            state = WorkerState.WAITING_FOR_DEPOSIT_CHEST;
            return;
        }
        // Chest was destroyed while walking to it — stop and wait for a new one
        if (depositChestPos == null) {
            VillageLabor.LOGGER.warn(tag() + "Deposit chest removed mid-walk — WAITING_FOR_DEPOSIT_CHEST.");
            this.getNavigation().stop();
            targetChest = null;
            state = WorkerState.WAITING_FOR_DEPOSIT_CHEST;
            return;
        }
        double distSq = this.distanceToSqr(targetChest.getX(), targetChest.getY(), targetChest.getZ());
        if (distSq < 9) {
            chestWalkLastPos     = null;
            chestWalkStuckTicks  = 0;
            chestWalkStuckCycles = 0;
            state = WorkerState.DEPOSITING;
            return;
        }

        BlockPos currentPos = this.blockPosition();
        if (currentPos.equals(chestWalkLastPos)) {
            if (++chestWalkStuckTicks >= 12) { // 12×5 ticks = 3s per cycle
                chestWalkStuckCycles++;
                chestWalkStuckTicks = 0;
                clearNearbyLeaves(currentPos);
                this.getNavigation().stop();
                if (chestWalkStuckCycles == 1 && tryHopOffObstacle(currentPos)) {
                    VillageLabor.LOGGER.info(tag() + "Wedged on an obstacle at {} — hopping off.", currentPos);
                }

                if (chestWalkStuckCycles >= 10) {
                    // Completely inaccessible — give up and wait for the player to fix the path.
                    VillageLabor.LOGGER.warn(tag() + "Cannot reach deposit chest at {} after {} attempts — waiting.", targetChest, chestWalkStuckCycles);
                    targetChest = null;
                    chestWalkStuckCycles = 0;
                    state = WorkerState.WAITING_FOR_DEPOSIT_CHEST;
                    return;
                } else if (chestWalkStuckCycles >= 2) {
                    // Cycle through approach angles so the worker doesn't hammer the same blocked path.
                    int[][] approaches = {{1,0,0},{-1,0,0},{0,0,1},{0,0,-1}};
                    int[] off = approaches[(chestWalkStuckCycles - 2) % approaches.length];
                    BlockPos alt = targetChest.offset(off[0], 0, off[2]);
                    VillageLabor.LOGGER.warn(tag() + "Stuck walking to deposit chest at {} (attempt {}) — trying approach from {}.",
                            targetChest, chestWalkStuckCycles, alt);
                    this.getNavigation().moveTo(alt.getX() + 0.5, alt.getY(), alt.getZ() + 0.5, 1.0);
                } else {
                    VillageLabor.LOGGER.warn(tag() + "Stuck walking to deposit chest at {} — clearing leaves and retrying.", targetChest);
                }
            }
        } else {
            chestWalkStuckTicks  = 0;
            chestWalkStuckCycles = 0;
        }
        chestWalkLastPos = currentPos;

        // Only start a new path when the pathfinder is idle — re-issuing moveTo every tick resets
        // the active path and prevents the pathfinder from computing longer routes around obstacles.
        if (getNavigation().isDone()) {
            this.getNavigation().moveTo(targetChest.getX() + 0.5, targetChest.getY(), targetChest.getZ() + 0.5, 1.0);
        }
    }

    // ── DEPOSITING ────────────────────────────────────────────────────────

    private void handleDepositing() {
        if (depositChestPos == null) { state = WorkerState.WAITING_FOR_DEPOSIT_CHEST; return; }
        var be = level().getBlockEntity(depositChestPos);
        if (!(be instanceof DepositChestBlockEntity chest)) { state = WorkerState.WAITING_FOR_DEPOSIT_CHEST; return; }

        if (!carriedItems.isEmpty()) playChestSound(depositChestPos);

        Iterator<ItemStack> it = carriedItems.iterator();
        while (it.hasNext()) {
            ItemStack stack = it.next();
            if (tryDeposit(chest, stack)) {
                it.remove();
            } else {
                VillageLabor.LOGGER.warn(tag() + "Chest full — RESTING_FULL_CHEST.");
                state = WorkerState.RESTING_FULL_CHEST;
                return;
            }
        }
        VillageLabor.LOGGER.info(tag() + "All items deposited — going IDLE.");
        targetChest = null;
        state = WorkerState.IDLE;
    }

    private boolean tryDeposit(DepositChestBlockEntity chest, ItemStack stack) {
        for (int i = 0; i < chest.getContainerSize(); i++) {
            ItemStack existing = chest.getItem(i);
            if (!existing.isEmpty() && existing.getItem() == stack.getItem()
                    && existing.getCount() < existing.getMaxStackSize()) {
                existing.grow(Math.min(existing.getMaxStackSize() - existing.getCount(), stack.getCount()));
                chest.setItem(i, existing);
                chest.setChanged();
                return true;
            }
        }
        for (int i = 0; i < chest.getContainerSize(); i++) {
            if (chest.getItem(i).isEmpty()) {
                chest.setItem(i, stack.copy());
                chest.setChanged();
                return true;
            }
        }
        return false;
    }

    // ── RESTING_FULL_CHEST ────────────────────────────────────────────────

    private void handleRestingFullChest() {
        if (depositChestPos == null) return;
        var be = level().getBlockEntity(depositChestPos);
        if (!(be instanceof DepositChestBlockEntity chest)) return;

        boolean hasSpace = false;
        outer:
        for (int i = 0; i < chest.getContainerSize(); i++) {
            ItemStack slot = chest.getItem(i);
            if (slot.isEmpty()) { hasSpace = true; break; }
            for (ItemStack carried : carriedItems) {
                if (ItemStack.isSameItem(slot, carried) && slot.getCount() < slot.getMaxStackSize()) {
                    hasSpace = true; break outer;
                }
            }
        }
        if (!hasSpace) return;

        double distSq = this.distanceToSqr(depositChestPos.getX(), depositChestPos.getY(), depositChestPos.getZ());
        if (distSq < 9) {
            state = WorkerState.DEPOSITING;
        } else {
            targetChest = depositChestPos;
            state = WorkerState.WALKING_TO_CHEST;
        }
    }

    // ── WAITING_FOR_DEPOSIT_CHEST ─────────────────────────────────────────

    private void handleWaitingForDepositChest() {
        if (!noDepositChestLogged) {
            VillageLabor.LOGGER.info(tag() + "Waiting — carrying {} item(s), no deposit chest.",
                    carriedItems.stream().mapToInt(ItemStack::getCount).sum());
            noDepositChestLogged = true;
        }
        if (depositChestPos != null) {
            noDepositChestLogged = false;
            targetChest = depositChestPos;
            state = WorkerState.WALKING_TO_CHEST;
        }
    }

    // ── Tree claim helpers ────────────────────────────────────────────────

    /** Clears all tree claims — call on server start to prevent stale entries across world loads. */
    public static void clearTreeClaims() { TREE_CLAIMS.clear(); }

    /** Release this lumberjack's claim on every log in the current tree. */
    private void releaseTreeClaim() {
        for (BlockPos log : claimedTreeLogs) {
            TREE_CLAIMS.remove(log, this.getUUID()); // only removes if WE own it
        }
        claimedTreeLogs.clear();
    }

    @Override
    protected void onZoneChanged() {
        super.onZoneChanged();
        releaseTreeClaim();
        targetLog  = null;
        targetChest = null;
        treeLogQueue.clear();
        blacklistedLogs.clear();
        chestWalkLastPos     = null;
        chestWalkStuckTicks  = 0;
        chestWalkStuckCycles = 0;
        toolFetchLastPos     = null;
        toolFetchStuckTicks  = 0;
        toolFetchStuckCycles = 0;
        getNavigation().stop();
        if (!carriedItems.isEmpty()) {
            int total = carriedItems.stream().mapToInt(ItemStack::getCount).sum();
            state = WorkerState.WALKING_TO_CHEST;
            VillageLabor.LOGGER.info(tag() + "Zone changed — depositing {} carried item(s) before switching zones.", total);
        } else {
            state = WorkerState.IDLE;
            VillageLabor.LOGGER.info(tag() + "Zone changed — released tree claim and reset to IDLE.");
        }
    }

    // ── Death drops ───────────────────────────────────────────────────────

    /**
     * Always drops the held axe on death (100% chance).
     * We keep the axe only in the heldAxe field — NOT in the equipment slot —
     * so vanilla's random equipment-drop system (8.5% default) never touches it.
     * Phase 11 will re-add setItemInHand() alongside a proper HumanoidModel renderer.
     */
    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean droppedByPlayer) {
        super.dropCustomDeathLoot(level, source, droppedByPlayer);
        releaseTreeClaim();
        if (!heldAxe.isEmpty()) {
            spawnAtLocation(level, heldAxe);
        }
        for (ItemStack stack : carriedItems) {
            if (!stack.isEmpty()) spawnAtLocation(level, stack);
        }
        carriedItems.clear();
    }

    // ── NBT ───────────────────────────────────────────────────────────────

    @Override
    public void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        saveBlockPos(output, "TargetLog",   targetLog);
        saveBlockPos(output, "TargetChest", targetChest);
        ValueOutput carried = output.child("CarriedItems");
        carried.putInt("Count", carriedItems.size());
        for (int i = 0; i < carriedItems.size(); i++) {
            ItemStack stack = carriedItems.get(i);
            ValueOutput itemOut = carried.child("I" + i);
            itemOut.putString("id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            itemOut.putInt("n",   stack.getCount());
            itemOut.putInt("dmg", stack.getDamageValue());
        }
        ValueOutput queue = output.child("TreeLogQueue");
        queue.putInt("Count", treeLogQueue.size());
        for (int i = 0; i < treeLogQueue.size(); i++) {
            saveBlockPos(queue, "P" + i, treeLogQueue.get(i));
        }
        if (!heldAxe.isEmpty()) {
            ValueOutput axeData = output.child("HeldAxe");
            axeData.putString("id",     BuiltInRegistries.ITEM.getKey(heldAxe.getItem()).toString());
            axeData.putInt("Damage", heldAxe.getDamageValue());
        }
        output.putInt("TrackedDropCount", trackedDropExpected);
    }

    @Override
    public void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        targetLog   = loadBlockPos(input, "TargetLog");
        targetChest = loadBlockPos(input, "TargetChest");
        trackedDropExpected = input.getIntOr("TrackedDropCount", 1);

        ValueInput axeData = input.childOrEmpty("HeldAxe");
        String axeId = axeData.getStringOr("id", "");
        if (!axeId.isEmpty()) {
            Identifier loc = Identifier.tryParse(axeId);
            if (loc != null) {
                var item = BuiltInRegistries.ITEM.getValue(loc);
                if (WorkerNeedsHelper.isAxe(new ItemStack(item))) {
                    heldAxe = new ItemStack(item);
                    heldAxe.setDamageValue(axeData.getIntOr("Damage", 0));
                }
            }
        }

        carriedItems.clear();
        ValueInput carried = input.childOrEmpty("CarriedItems");
        int cCnt = carried.getIntOr("Count", 0);
        for (int i = 0; i < cCnt; i++) {
            ValueInput itemIn = carried.childOrEmpty("I" + i);
            String id = itemIn.getStringOr("id", "");
            if (!id.isEmpty()) {
                Identifier loc = Identifier.tryParse(id);
                if (loc != null) {
                    var item = BuiltInRegistries.ITEM.getValue(loc);
                    ItemStack stack = new ItemStack(item, itemIn.getIntOr("n", 1));
                    stack.setDamageValue(itemIn.getIntOr("dmg", 0));
                    if (!stack.isEmpty()) carriedItems.add(stack);
                }
            }
        }

        treeLogQueue.clear();
        ValueInput queue = input.childOrEmpty("TreeLogQueue");
        int qCnt = queue.getIntOr("Count", 0);
        for (int i = 0; i < qCnt; i++) {
            BlockPos pos = loadBlockPos(queue, "P" + i);
            if (pos != null) treeLogQueue.add(pos);
        }

        // Deposit states require items to be meaningful
        if (carriedItems.isEmpty()) {
            switch (state) {
                case WALKING_TO_CHEST, DEPOSITING, RESTING_FULL_CHEST,
                     WAITING_FOR_DEPOSIT_CHEST -> state = WorkerState.IDLE;
                default -> {}
            }
        }

        // Re-register tree claims: TREE_CLAIMS is cleared on server start, so we restore it from
        // the persisted treeLogQueue and targetLog to prevent another lumberjack from stealing this tree.
        if (state == WorkerState.WALKING_TO_LOG || state == WorkerState.BREAKING_LOG
                || state == WorkerState.COLLECTING_DROP) {
            claimedTreeLogs.clear();
            if (targetLog != null) {
                TREE_CLAIMS.put(targetLog, this.getUUID());
                claimedTreeLogs.add(targetLog);
            }
            for (BlockPos log : treeLogQueue) {
                TREE_CLAIMS.put(log, this.getUUID());
                claimedTreeLogs.add(log);
            }
        }
    }
}
