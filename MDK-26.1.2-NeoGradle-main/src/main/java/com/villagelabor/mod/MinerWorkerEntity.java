package com.villagelabor.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class MinerWorkerEntity extends BaseWorkerEntity {

    // ── Node claim registry (server-side, cleared on JVM restart) ─────────
    // Maps BlockPos of a ResourceNode to the UUID of the miner currently heading to it.
    // Prevents two miners from targeting the same node simultaneously.
    private static final Map<BlockPos, UUID> NODE_CLAIMS = new HashMap<>();

    // ── Constants ─────────────────────────────────────────────────────────
    // Mine duration is now per-resource — see ResourceType.getMineTickDuration()
    private static final int ITEMS_PER_MINE      = 1;    // raw items yielded per mine action
    // Carry capacity before depositing is config-driven — see Config.MINER_CARRY_CAPACITY
    private static final int STUCK_THRESHOLD     = 12;   // ticks before stuck action
    private static final int MAX_STUCK_CYCLES    = 3;    // cycles before skipping node
    private static final int MIN_COLLECT_WAIT    = 2;    // ticks before scanning for the drop (player sees it first)
    private static final int MAX_COLLECT_WAIT    = 3;    // ticks before giving up (item should settle by tick 2; tick 3 = timeout)

    // ── Tool ──────────────────────────────────────────────────────────────
    private ItemStack heldPickaxe = ItemStack.EMPTY;

    // ── Job state ─────────────────────────────────────────────────────────
    private BlockPos         targetNode           = null;
    private ResourceType     currentResourceType  = null;
    private final List<ItemStack> carriedItems    = new ArrayList<>();
    private int              mineTicksElapsed     = 0;
    private int              collectWaitTicks     = 0;

    // Stuck detection for walking to node
    private BlockPos lastPositionCheck   = null;
    private int      stuckTickCount      = 0;
    private int      totalStuckCycles    = 0;

    // Stuck detection for walking to deposit chest
    private BlockPos chestWalkLastPos     = null;
    private int      chestWalkStuckTicks  = 0;
    private int      chestWalkStuckCycles = 0;

    // Tool-fetch stuck detection (walking to WorkerChest to pick up replacement pickaxe)
    private BlockPos toolFetchLastPos     = null;
    private int      toolFetchStuckTicks  = 0;
    private int      toolFetchStuckCycles = 0;

    // Log-spam guards
    private boolean noZoneWarningLogged  = false;
    private boolean noNodeFoundLogged    = false;
    private boolean noChestFoundLogged   = false;

    public MinerWorkerEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
    }

    // ── Identity & tool hooks ─────────────────────────────────────────────

    @Override protected String   getWorkerTypeName()   { return "Miner"; }
    @Override public    ZoneType getAcceptedZoneType() { return ZoneType.MINING; }

    private static final int CHEST_ZONE_MARGIN = 20;

    @Override
    protected AABB getChestSearchAABB() {
        if (assignedZone == null) return null;
        return new AABB(
            assignedZone.minX() - CHEST_ZONE_MARGIN, assignedZone.minY() - CHEST_ZONE_MARGIN, assignedZone.minZ() - CHEST_ZONE_MARGIN,
            assignedZone.maxX() + CHEST_ZONE_MARGIN, assignedZone.maxY() + CHEST_ZONE_MARGIN, assignedZone.maxZ() + CHEST_ZONE_MARGIN
        );
    }

    @Override
    protected boolean hasRequiredTool() {
        return !heldPickaxe.isEmpty();
    }

    @Override
    protected void onToolMissing() {
        if (WorkerNeedsHelper.hasPickaxe(level(), workerChestPos)) {
            VillageLabor.LOGGER.info(tag() + "No pickaxe in hand — heading to WorkerChest to fetch one.");
            state = WorkerState.FETCHING_PICKAXE;
        } else {
            VillageLabor.LOGGER.info(tag() + "No pickaxe in hand and none in chest — RESTING_NEEDS_TOOL.");
            state = WorkerState.RESTING_NEEDS_TOOL;
        }
    }

    @Override
    protected boolean canResumeAfterToolMissing() {
        return !heldPickaxe.isEmpty() || WorkerNeedsHelper.hasPickaxe(level(), workerChestPos);
    }

    @Override
    protected void onNeedsSatisfied() {
        state = WorkerState.FINDING_RESOURCE_NODE;
    }

    @Override
    protected ItemStack getDisplayTool() {
        return heldPickaxe;
    }

    // Stop walking immediately the moment a target node disappears — runs every tick, not just every TICK_RATE.
    @Override
    protected void perTickLogic() {
        if (state == WorkerState.WALKING_TO_NODE && targetNode != null
                && !(level().getBlockState(targetNode).getBlock() instanceof ResourceNodeBlock)) {
            BlockPos lostNode = targetNode;
            releaseNodeClaim();
            targetNode = null;
            resetStuck();
            getNavigation().stop();
            if (!carriedItems.isEmpty()) {
                VillageLabor.LOGGER.info(tag() + "Target node at {} removed — depositing carried items first.", lostNode);
                state = WorkerState.WALKING_TO_CHEST;
            } else {
                VillageLabor.LOGGER.info(tag() + "Target node at {} removed — stopping immediately.", lostNode);
                state = WorkerState.FINDING_RESOURCE_NODE;
            }
        }
    }

    // ── Right-click status ────────────────────────────────────────────────

    @Override
    protected void appendWorkerStatus(Player player) {
        String pickText = heldPickaxe.isEmpty() ? "None"
                : heldPickaxe.getHoverName().getString()
                  + " (" + (heldPickaxe.getMaxDamage() - heldPickaxe.getDamageValue())
                  + "/" + heldPickaxe.getMaxDamage() + " durability)";
        player.sendSystemMessage(Component.literal("Tool: ")
                .withStyle(ChatFormatting.YELLOW)
                .append(Component.literal(pickText).withStyle(ChatFormatting.WHITE)));

        if (carriedItems.isEmpty()) {
            player.sendSystemMessage(Component.literal("Carrying: ")
                    .withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal("Nothing").withStyle(ChatFormatting.WHITE)));
        } else {
            player.sendSystemMessage(Component.literal("Carrying:")
                    .withStyle(ChatFormatting.YELLOW));
            Map<Item, Integer> grouped = new LinkedHashMap<>();
            for (ItemStack s : carriedItems) {
                grouped.merge(s.getItem(), s.getCount(), Integer::sum);
            }
            for (Map.Entry<Item, Integer> entry : grouped.entrySet()) {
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
            case FETCHING_PICKAXE       -> handleFetchingPickaxe();
            case FINDING_RESOURCE_NODE  -> handleFindingResourceNode();
            case WALKING_TO_NODE        -> handleWalkingToNode();
            case MINING_NODE            -> handleMiningNode();
            case COLLECTING_DROP        -> handleCollectingDrop();
            case WALKING_TO_CHEST       -> handleWalkingToChest();
            case DEPOSITING             -> handleDepositing();
            case RESTING_FULL_CHEST     -> handleRestingFullChest();
            case WAITING_FOR_DEPOSIT_CHEST -> handleWaitingForDepositChest();
            default -> state = WorkerState.IDLE;
        }
    }

    // ── FETCHING_PICKAXE ──────────────────────────────────────────────────

    private void handleFetchingPickaxe() {
        if (workerChestPos == null) {
            state = WorkerState.RESTING_NEEDS_TOOL;
            return;
        }
        double distSq = this.distanceToSqr(workerChestPos.getX(), workerChestPos.getY(), workerChestPos.getZ());
        if (distSq < 9) {
            toolFetchLastPos     = null;
            toolFetchStuckTicks  = 0;
            toolFetchStuckCycles = 0;
            heldPickaxe = WorkerNeedsHelper.takePickaxeFromChest(level(), workerChestPos);
            if (!heldPickaxe.isEmpty()) {
                playChestSound(workerChestPos);
                VillageLabor.LOGGER.info(tag() + "Picked up {} ({}/{} durability).",
                        heldPickaxe.getHoverName().getString(),
                        heldPickaxe.getMaxDamage() - heldPickaxe.getDamageValue(),
                        heldPickaxe.getMaxDamage());
                state = WorkerState.IDLE; // re-run needs check
            } else {
                VillageLabor.LOGGER.info(tag() + "Chest empty of pickaxes — RESTING_NEEDS_TOOL.");
                state = WorkerState.RESTING_NEEDS_TOOL;
            }
            return;
        }

        // Stuck detection
        BlockPos currentPos = this.blockPosition();
        if (currentPos.equals(toolFetchLastPos)) {
            if (++toolFetchStuckTicks >= 12) {
                toolFetchStuckCycles++;
                toolFetchStuckTicks = 0;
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
                    VillageLabor.LOGGER.warn(tag() + "Stuck walking to WorkerChest at {} — retrying.", workerChestPos);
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

    // ── FINDING_RESOURCE_NODE ─────────────────────────────────────────────

    private void handleFindingResourceNode() {
        // Release any previous claim before looking for a new node
        releaseNodeClaim();
        targetNode = null;

        if (assignedZone == null) {
            if (!noZoneWarningLogged) {
                VillageLabor.LOGGER.info(tag() + "No zone assigned — going IDLE.");
                noZoneWarningLogged = true;
            }
            state = WorkerState.IDLE;
            return;
        }
        noZoneWarningLogged = false;

        int minX = assignedZone.minX();
        int maxX = assignedZone.maxX();
        int minY = assignedZone.minY();
        int maxY = assignedZone.maxY();
        int minZ = assignedZone.minZ();
        int maxZ = assignedZone.maxZ();

        BlockPos nearest    = null;
        double   nearestDsq = Double.MAX_VALUE;

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (level().getBlockState(pos).getBlock() instanceof ResourceNodeBlock) {
                        // Skip nodes claimed by a different miner
                        UUID claim = NODE_CLAIMS.get(pos);
                        if (claim != null && !claim.equals(this.getUUID())) continue;
                        double dsq = this.distanceToSqr(x, y, z);
                        if (dsq < nearestDsq) {
                            nearestDsq = dsq;
                            nearest    = pos;
                        }
                    }
                }
            }
        }

        if (nearest == null) {
            if (!noNodeFoundLogged) {
                VillageLabor.LOGGER.info(tag() + "No ResourceNode in zone — going IDLE.");
                noNodeFoundLogged = true;
            }
            state = WorkerState.IDLE;
            return;
        }

        noNodeFoundLogged = false;
        // Claim this node before walking to it
        if (!tryClaimNode(nearest)) {
            // Rare race: another miner just claimed it between our scan and now — re-search next tick
            state = WorkerState.IDLE;
            return;
        }
        targetNode          = nearest;
        currentResourceType = level().getBlockState(nearest).getValue(ResourceNodeBlock.RESOURCE_TYPE);
        resetStuck();
        VillageLabor.LOGGER.info(tag() + "Found ResourceNode ({}) at {} — claimed.",
                currentResourceType.getDisplayName(), nearest);
        state = WorkerState.WALKING_TO_NODE;
    }

    // ── WALKING_TO_NODE ───────────────────────────────────────────────────

    private void handleWalkingToNode() {
        if (targetNode == null) { state = WorkerState.FINDING_RESOURCE_NODE; return; }

        if (this.distanceToSqr(targetNode.getX(), targetNode.getY(), targetNode.getZ()) < 9) {
            resetStuck();
            mineTicksElapsed = 0;
            state = WorkerState.MINING_NODE;
            return;
        }

        // Stuck detection
        BlockPos currentPos = this.blockPosition();
        if (currentPos.equals(lastPositionCheck)) {
            stuckTickCount++;
            if (stuckTickCount >= STUCK_THRESHOLD) {
                stuckTickCount = 0;
                totalStuckCycles++;
                if (totalStuckCycles >= MAX_STUCK_CYCLES) {
                    VillageLabor.LOGGER.info(tag() + "Cannot reach node at {} after {} attempts — skipping.",
                            targetNode, MAX_STUCK_CYCLES);
                    releaseNodeClaim();
                    targetNode = null;
                    resetStuck();
                    state = WorkerState.FINDING_RESOURCE_NODE;
                    return;
                }
                VillageLabor.LOGGER.info(tag() + "Stuck walking to node (attempt {}/{}) — retrying navigation.",
                        totalStuckCycles, MAX_STUCK_CYCLES);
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

        if (getNavigation().isDone()) {
            this.getNavigation().moveTo(targetNode.getX() + 0.5, targetNode.getY(), targetNode.getZ() + 0.5, 1.0);
        }
    }

    // ── MINING_NODE ───────────────────────────────────────────────────────

    private void handleMiningNode() {
        if (targetNode == null) { state = WorkerState.FINDING_RESOURCE_NODE; return; }
        if (currentResourceType == null) { state = WorkerState.FINDING_RESOURCE_NODE; return; }

        BlockState nodeState = level().getBlockState(targetNode);
        if (!(nodeState.getBlock() instanceof ResourceNodeBlock)) {
            BlockPos lostNode = targetNode;
            releaseNodeClaim();
            targetNode = null;
            if (!carriedItems.isEmpty()) {
                VillageLabor.LOGGER.info(tag() + "Node at {} disappeared mid-mine — depositing carried items first.", lostNode);
                state = WorkerState.WALKING_TO_CHEST;
            } else {
                VillageLabor.LOGGER.info(tag() + "Node at {} disappeared mid-mine — re-searching.", lostNode);
                state = WorkerState.FINDING_RESOURCE_NODE;
            }
            return;
        }

        // If knocked or pushed too far away, navigate back to the node before continuing
        if (this.distanceToSqr(targetNode.getX(), targetNode.getY(), targetNode.getZ()) > 25) { // 5 blocks
            mineTicksElapsed = 0;
            resetStuck();
            state = WorkerState.WALKING_TO_NODE;
            return;
        }

        mineTicksElapsed++;
        if (mineTicksElapsed < currentResourceType.getMineTickDuration()) {
            // Pickaxe-tap sound while mining is in progress (vanilla block-hit volume/pitch formula)
            var soundType = nodeState.getSoundType(level(), targetNode, this);
            level().playSound(null, targetNode, soundType.getHitSound(), SoundSource.BLOCKS,
                    (soundType.getVolume() + 1.0F) / 8.0F, soundType.getPitch() * 0.5F);
            return;
        }

        // --- Mining action fires ---
        mineTicksElapsed  = 0;
        collectWaitTicks  = 0;
        currentResourceType = nodeState.getValue(ResourceNodeBlock.RESOURCE_TYPE);

        // Break the block: plays particles + sound, drops nothing from loot table
        level().destroyBlock(targetNode, false);
        // Immediately respawn the node in the same state (one-block mine effect)
        level().setBlockAndUpdate(targetNode, nodeState);

        // Spawn the resource item near the top of the block so it pops out visually,
        // tracked by UUID so only this exact entity is collected later
        spawnTrackedDrop(
                targetNode.getX() + 0.5,
                targetNode.getY() + 0.7,
                targetNode.getZ() + 0.5,
                new ItemStack(currentResourceType.getDrop(), ITEMS_PER_MINE)
        );

        // Damage pickaxe
        damageHeldPickaxe();

        VillageLabor.LOGGER.info(tag() + "Broke {} node — dropped 1x {}, collecting.",
                currentResourceType.getDisplayName(),
                new ItemStack(currentResourceType.getDrop()).getHoverName().getString());

        state = WorkerState.COLLECTING_DROP;
    }

    // ── COLLECTING_DROP ───────────────────────────────────────────────────

    private void handleCollectingDrop() {
        if (targetNode == null || currentResourceType == null) {
            clearTrackedDrop();
            state = WorkerState.FINDING_RESOURCE_NODE;
            return;
        }

        collectWaitTicks++;

        // Minimum delay so the player sees the item exist before it is collected
        if (collectWaitTicks < MIN_COLLECT_WAIT) return;

        // Look for the exact drop this miner spawned (by UUID) — player-dropped
        // items of the same type are ignored
        AABB collectBox = new AABB(
                targetNode.getX() - 3, targetNode.getY() - 1, targetNode.getZ() - 3,
                targetNode.getX() + 4, targetNode.getY() + 4, targetNode.getZ() + 4
        );

        boolean collected = false;
        ItemEntity drop = findTrackedDrop(collectBox);
        if (drop != null) {
            ItemStack stack = drop.getItem();
            // Take exactly ITEMS_PER_MINE — stack may be larger if player's items merged in
            int toTake = Math.min(ITEMS_PER_MINE, stack.getCount());
            carriedItems.add(new ItemStack(stack.getItem(), toTake));
            stack.shrink(toTake);
            if (stack.isEmpty()) {
                drop.discard();
            } else {
                drop.setItem(stack);
            }
            collected = true;
        }

        if (!collected && collectWaitTicks < MAX_COLLECT_WAIT) return; // keep waiting briefly

        clearTrackedDrop();

        // Done — log whether the item was actually collected or missed
        int totalCarried = carriedItems.stream().mapToInt(ItemStack::getCount).sum();
        if (collected) {
            VillageLabor.LOGGER.info(tag() + "Collected {}. Carrying: {}.",
                    new ItemStack(currentResourceType.getDrop()).getHoverName().getString(), totalCarried);
        } else {
            VillageLabor.LOGGER.info(tag() + "Item not collected (picked up or missed). Carrying: {}.", totalCarried);
        }

        if (heldPickaxe.isEmpty()) {
            VillageLabor.LOGGER.info(tag() + "Pickaxe broke — {}.",
                    totalCarried > 0 ? "depositing first" : "fetching replacement");
            releaseNodeClaim(); // done with this node — free it for other miners
            state = totalCarried > 0 ? WorkerState.WALKING_TO_CHEST : WorkerState.IDLE;
            if (totalCarried == 0) onToolMissing();
            return;
        }

        if (totalCarried >= Config.MINER_CARRY_CAPACITY.get()) {
            VillageLabor.LOGGER.info(tag() + "Carrying {} items — heading to deposit chest.", totalCarried);
            releaseNodeClaim(); // going to deposit — free this node for other miners
            state = WorkerState.WALKING_TO_CHEST;
        } else {
            state = WorkerState.MINING_NODE; // continue mining same node (claim kept)
        }
    }

    private void damageHeldPickaxe() {
        if (heldPickaxe.isEmpty()) return;
        int newDamage = heldPickaxe.getDamageValue() + 1;
        if (newDamage >= heldPickaxe.getMaxDamage()) {
            heldPickaxe = ItemStack.EMPTY;
        } else {
            heldPickaxe.setDamageValue(newDamage);
        }
    }

    // ── WALKING_TO_CHEST ──────────────────────────────────────────────────

    private void handleWalkingToChest() {
        // No chest (or it was destroyed mid-walk) — wait in a food-paused state like the Lumberjack.
        if (depositChestPos == null) {
            VillageLabor.LOGGER.warn(tag() + "No deposit chest — WAITING_FOR_DEPOSIT_CHEST.");
            this.getNavigation().stop();
            state = WorkerState.WAITING_FOR_DEPOSIT_CHEST;
            return;
        }
        double distSq = this.distanceToSqr(depositChestPos.getX(), depositChestPos.getY(), depositChestPos.getZ());
        if (distSq < 9) {
            chestWalkLastPos     = null;
            chestWalkStuckTicks  = 0;
            chestWalkStuckCycles = 0;
            state = WorkerState.DEPOSITING;
            return;
        }

        BlockPos currentPos = this.blockPosition();
        if (currentPos.equals(chestWalkLastPos)) {
            if (++chestWalkStuckTicks >= 12) {
                chestWalkStuckCycles++;
                chestWalkStuckTicks = 0;
                this.getNavigation().stop();
                if (chestWalkStuckCycles == 1 && tryHopOffObstacle(currentPos)) {
                    VillageLabor.LOGGER.info(tag() + "Wedged on an obstacle at {} — hopping off.", currentPos);
                }

                if (chestWalkStuckCycles >= 10) {
                    // Completely inaccessible — reset cycle counter and log; stay in WALKING_TO_CHEST.
                    VillageLabor.LOGGER.warn(tag() + "Severely stuck walking to deposit chest at {} — resetting.", depositChestPos);
                    chestWalkStuckCycles = 0;
                } else if (chestWalkStuckCycles >= 2) {
                    int[][] approaches = {{1,0,0},{-1,0,0},{0,0,1},{0,0,-1}};
                    int[] off = approaches[(chestWalkStuckCycles - 2) % approaches.length];
                    BlockPos alt = depositChestPos.offset(off[0], 0, off[2]);
                    VillageLabor.LOGGER.warn(tag() + "Stuck walking to deposit chest at {} (attempt {}) — trying approach from {}.",
                            depositChestPos, chestWalkStuckCycles, alt);
                    this.getNavigation().moveTo(alt.getX() + 0.5, alt.getY(), alt.getZ() + 0.5, 1.0);
                } else {
                    VillageLabor.LOGGER.warn(tag() + "Stuck walking to deposit chest at {} — retrying.", depositChestPos);
                }
            }
        } else {
            chestWalkStuckTicks  = 0;
            chestWalkStuckCycles = 0;
        }
        chestWalkLastPos = currentPos;

        if (getNavigation().isDone()) {
            this.getNavigation().moveTo(depositChestPos.getX() + 0.5, depositChestPos.getY(), depositChestPos.getZ() + 0.5, 1.0);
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
                VillageLabor.LOGGER.warn(tag() + "Deposit chest full — RESTING_FULL_CHEST.");
                state = WorkerState.RESTING_FULL_CHEST;
                return;
            }
        }

        VillageLabor.LOGGER.info(tag() + "All items deposited — returning to mine.");

        // After deposit: if pickaxe broke mid-trip, go get one; else find next node
        if (heldPickaxe.isEmpty()) {
            onToolMissing();
        } else {
            state = WorkerState.FINDING_RESOURCE_NODE;
        }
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
        state = distSq < 9 ? WorkerState.DEPOSITING : WorkerState.WALKING_TO_CHEST;
    }

    // ── WAITING_FOR_DEPOSIT_CHEST ─────────────────────────────────────────

    private void handleWaitingForDepositChest() {
        if (!noChestFoundLogged) {
            VillageLabor.LOGGER.info(tag() + "Waiting — carrying {} item(s), no deposit chest.",
                    carriedItems.stream().mapToInt(ItemStack::getCount).sum());
            noChestFoundLogged = true;
        }
        if (depositChestPos != null) {
            noChestFoundLogged = false;
            state = WorkerState.WALKING_TO_CHEST;
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    /** Clears all node claims — call on server start to prevent stale entries across world loads. */
    public static void clearNodeClaims() { NODE_CLAIMS.clear(); }

    /** Claim a node for this miner. Returns false if already claimed by a different miner. */
    private boolean tryClaimNode(BlockPos pos) {
        UUID existing = NODE_CLAIMS.get(pos);
        if (existing != null && !existing.equals(this.getUUID())) return false;
        NODE_CLAIMS.put(pos, this.getUUID());
        return true;
    }

    /** Release this miner's claim on targetNode, if it owns one. */
    private void releaseNodeClaim() {
        if (targetNode != null) {
            NODE_CLAIMS.remove(targetNode, this.getUUID()); // only removes if WE own it
        }
    }

    @Override
    protected void onZoneChanged() {
        super.onZoneChanged();
        releaseNodeClaim();
        targetNode          = null;
        currentResourceType = null;
        mineTicksElapsed    = 0;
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
            VillageLabor.LOGGER.info(tag() + "Zone changed — released node claim and reset to IDLE.");
        }
    }

    private void resetStuck() {
        stuckTickCount    = 0;
        totalStuckCycles  = 0;
        lastPositionCheck = null;
    }

    // ── Death drops ───────────────────────────────────────────────────────

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean droppedByPlayer) {
        super.dropCustomDeathLoot(level, source, droppedByPlayer);
        releaseNodeClaim();
        if (!heldPickaxe.isEmpty()) {
            spawnAtLocation(level, heldPickaxe);
        }
        for (ItemStack stack : carriedItems) {
            level.addFreshEntity(new ItemEntity(level, getX(), getY(), getZ(), stack.copy()));
        }
    }

    // ── NBT ───────────────────────────────────────────────────────────────

    @Override
    public void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        saveBlockPos(output, "TargetNode", targetNode);
        if (currentResourceType != null) {
            output.putString("ResourceType", currentResourceType.getSerializedName());
        }
        ValueOutput carried = output.child("CarriedItems");
        carried.putInt("Count", carriedItems.size());
        for (int i = 0; i < carriedItems.size(); i++) {
            ItemStack stack = carriedItems.get(i);
            ValueOutput itemOut = carried.child("I" + i);
            itemOut.putString("id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            itemOut.putInt("n",   stack.getCount());
            itemOut.putInt("dmg", stack.getDamageValue());
        }
        if (!heldPickaxe.isEmpty()) {
            ValueOutput pickData = output.child("HeldPickaxe");
            pickData.putString("id",     BuiltInRegistries.ITEM.getKey(heldPickaxe.getItem()).toString());
            pickData.putInt("Damage", heldPickaxe.getDamageValue());
        }
    }

    @Override
    public void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        targetNode = loadBlockPos(input, "TargetNode");

        String resTypeStr = input.getStringOr("ResourceType", "");
        if (!resTypeStr.isEmpty()) {
            for (ResourceType rt : ResourceType.values()) {
                if (rt.getSerializedName().equals(resTypeStr)) { currentResourceType = rt; break; }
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

        ValueInput pickData = input.childOrEmpty("HeldPickaxe");
        String pickId = pickData.getStringOr("id", "");
        if (!pickId.isEmpty()) {
            Identifier loc = Identifier.tryParse(pickId);
            if (loc != null) {
                var item = BuiltInRegistries.ITEM.getValue(loc);
                if (WorkerNeedsHelper.isPickaxe(new ItemStack(item))) {
                    heldPickaxe = new ItemStack(item);
                    heldPickaxe.setDamageValue(pickData.getIntOr("Damage", 0));
                }
            }
        }

        // Deposit states require items
        if (carriedItems.isEmpty()) {
            switch (state) {
                case WALKING_TO_CHEST, DEPOSITING, RESTING_FULL_CHEST,
                     WAITING_FOR_DEPOSIT_CHEST -> state = WorkerState.IDLE;
                default -> {}
            }
        }
        // If resource type could not be restored, any node-related state is unsafe
        if (currentResourceType == null) {
            switch (state) {
                case MINING_NODE, WALKING_TO_NODE, FINDING_RESOURCE_NODE -> state = WorkerState.IDLE;
                default -> {}
            }
        }

        // Re-register the node claim so no other miner can steal it while this one is mid-mine.
        // NODE_CLAIMS is cleared on server start (before entities load), so the claim from the
        // previous session is gone. We restore it here during deserialization.
        if (targetNode != null && currentResourceType != null
                && (state == WorkerState.MINING_NODE || state == WorkerState.WALKING_TO_NODE
                    || state == WorkerState.COLLECTING_DROP)) {
            NODE_CLAIMS.put(targetNode, this.getUUID());
        }
    }
}
