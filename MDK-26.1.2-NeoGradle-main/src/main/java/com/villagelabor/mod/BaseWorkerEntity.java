package com.villagelabor.mod;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.illager.Evoker;
import net.minecraft.world.entity.monster.illager.Illusioner;
import net.minecraft.world.entity.monster.illager.Pillager;
import net.minecraft.world.entity.monster.illager.Vindicator;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.monster.Zoglin;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public abstract class BaseWorkerEntity extends PathfinderMob {

    // Activity line shown UNDER the name tag (synced to the client, rendered by
    // WorkerRenderer at reduced scale). Empty component = hidden.
    private static final EntityDataAccessor<Component> DATA_STATUS_TEXT =
            SynchedEntityData.defineId(BaseWorkerEntity.class, EntityDataSerializers.COMPONENT);

    // Zone visualization — synced to client so ZoneBoundsRenderer can draw the bounding walls.
    private static final EntityDataAccessor<Boolean>            DATA_SHOW_ZONE    =
            SynchedEntityData.defineId(BaseWorkerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Optional<BlockPos>> DATA_ZONE_CORNER1 =
            SynchedEntityData.defineId(BaseWorkerEntity.class, EntityDataSerializers.OPTIONAL_BLOCK_POS);
    private static final EntityDataAccessor<Optional<BlockPos>> DATA_ZONE_CORNER2 =
            SynchedEntityData.defineId(BaseWorkerEntity.class, EntityDataSerializers.OPTIONAL_BLOCK_POS);

    // ── Worker numbering registry ─────────────────────────────────────────
    // Tracks which numbers are in use per job type so each worker gets a unique ID.
    private static final Map<String, Set<Integer>> WORKER_NUMBERS = new HashMap<>();

    protected int workerNumber = -1; // -1 = not yet assigned

    protected static final int TICK_RATE = 5; // state machine evaluates every 0.25s (4x/second)
    // Salary/food intervals are config-driven — see Config.SALARY_INTERVAL_TICKS / Config.FOOD_INTERVAL_TICKS
    // Proactive needs presence check — fires every N state ticks regardless of FSM path (catches workers
    // whose loop bypasses IDLE → CHECKING_NEEDS, e.g. Forester companion mode).
    private static final int PERIODIC_NEEDS_CHECK_INTERVAL = 40; // 40 × 5 game ticks ≈ 10 s

    protected WorkerState state = WorkerState.IDLE;

    protected BlockPos workerChestPos = null;
    protected BlockPos salaryChestPos = null;
    protected BlockPos depositChestPos = null;

    protected WorkerZone assignedZone = null;

    private int tickCounter = 0;
    protected int ticksSinceLastSalaryPay = 0;
    protected int ticksSinceLastFood = 0;
    private int periodicNeedsCheckTicks = 0;

    // Prevents "All needs met" from logging every cycle; resets when worker enters a resting state.
    private boolean needsMetLogged = false;

    protected WorkerState stateBeforeInterrupt = null;

    // Sleep/flee interrupts are tracked separately from stateBeforeInterrupt (food)
    // so they can nest: a worker can flee while sleeping and still wake correctly.
    protected WorkerState stateBeforeSleep = null;
    protected WorkerState stateBeforeFlee  = null;
    private int fleeSafeChecks = 0;

    // ── Stuck-navigation detection (KI-2) ─────────────────────────────────
    // Session-only counters; deliberately not persisted (a reloaded worker re-paths anyway).
    private BlockPos stuckCheckPos  = null;
    private int      stuckNavTicks  = 0;
    private int      stuckRetries   = 0;
    private boolean  stuckHopTried  = false; // one hop-off-obstacle attempt per stuck spot
    private static final int STUCK_THRESHOLD   = 40; // 40 state ticks × 5 game ticks = 10 s
    private static final int STUCK_MAX_RETRIES = 2;  // reroute attempts before aborting

    protected BaseWorkerEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        setPersistenceRequired(); // workers never despawn regardless of player distance
        setDropChance(EquipmentSlot.MAINHAND, 0.0F);
    }

    // Structural despawn guard: vanilla NBT loading overwrites persistenceRequired from the
    // tag (false when absent, e.g. /summon), so the constructor flag alone can be cleared.
    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_STATUS_TEXT, Component.empty());
        builder.define(DATA_SHOW_ZONE,    false);
        builder.define(DATA_ZONE_CORNER1, Optional.empty());
        builder.define(DATA_ZONE_CORNER2, Optional.empty());
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.FOLLOW_RANGE, 32.0);
    }

    @Override
    public final void tick() {
        super.tick();
        if (level().isClientSide()) return;

        // Assign a unique numbered name on the first server tick (only if alive — don't re-assign during death animation)
        if (workerNumber == -1 && isAlive()) {
            assignWorkerNumber();
        }

        tickCounter++;
        ticksSinceLastSalaryPay++;
        if (isInActiveWorkState()) {
            ticksSinceLastFood++;
        }

        scanForChests();
        perTickLogic();
        if (tickCounter % TICK_RATE != 0) return;

        updateFloatingStatus();
        updateDisplayedTool();

        // Danger overrides everything — needs bookkeeping and sleep wait until safe.
        if (state == WorkerState.FLEEING_FROM_DANGER || maybeStartFleeing()) {
            handleFleeing();
            return;
        }

        // Night sleep overrides normal work — salary/food checks are deferred until
        // morning (the timers keep accruing and fire right after waking).
        if (state == WorkerState.SLEEPING || maybeStartSleeping()) {
            handleSleeping();
            return;
        }

        if (ticksSinceLastSalaryPay >= Config.SALARY_INTERVAL_TICKS.get()) {
            ticksSinceLastSalaryPay = 0;
            if (!WorkerNeedsHelper.consumeSalary(level(), salaryChestPos)) {
                VillageLabor.LOGGER.info("[{}] Salary due but no emeralds — RESTING_NEEDS_SALARY", getJobName());
                needsMetLogged = false;
                playVoice(SoundEvents.VILLAGER_NO);
                state = WorkerState.RESTING_NEEDS_SALARY;
                return;
            }
            VillageLabor.LOGGER.info("[{}] Paid salary.", getJobName());
            playVoice(SoundEvents.VILLAGER_YES);
        }

        if (ticksSinceLastFood >= Config.FOOD_INTERVAL_TICKS.get()) {
            ticksSinceLastFood = 0;
            if (!WorkerNeedsHelper.consumeFood(level(), workerChestPos)) {
                VillageLabor.LOGGER.info("[{}] Hungry but no food — RESTING_NEEDS_FOOD", getJobName());
                needsMetLogged = false;
                playVoice(SoundEvents.VILLAGER_NO);
                stateBeforeInterrupt = state;
                state = WorkerState.RESTING_NEEDS_FOOD;
                return;
            }
            VillageLabor.LOGGER.info("[{}] Ate food.", getJobName());
        }

        // Periodic proactive needs presence check — fires every ~10 s during job execution.
        // Catches salary-chest removal / food depletion in workers whose FSM loop bypasses
        // IDLE → CHECKING_NEEDS (e.g. Forester companion mode cycling between scan/plant states).
        if (isInJobState()) {
            periodicNeedsCheckTicks++;
            if (periodicNeedsCheckTicks >= PERIODIC_NEEDS_CHECK_INTERVAL) {
                periodicNeedsCheckTicks = 0;
                if (!WorkerNeedsHelper.hasSalary(level(), salaryChestPos)) {
                    VillageLabor.LOGGER.info("[{}] No salary — RESTING_NEEDS_SALARY", getJobName());
                    needsMetLogged = false;
                    playVoice(SoundEvents.VILLAGER_NO);
                    state = WorkerState.RESTING_NEEDS_SALARY;
                    return;
                }
                if (!WorkerNeedsHelper.hasFood(level(), workerChestPos)) {
                    VillageLabor.LOGGER.info("[{}] No food — RESTING_NEEDS_FOOD", getJobName());
                    needsMetLogged = false;
                    playVoice(SoundEvents.VILLAGER_NO);
                    stateBeforeInterrupt = state;
                    state = WorkerState.RESTING_NEEDS_FOOD;
                    return;
                }
            }
        } else {
            periodicNeedsCheckTicks = 0;
        }

        switch (state) {
            case IDLE -> { if (isReadyToStart()) state = WorkerState.CHECKING_NEEDS; }
            case CHECKING_NEEDS -> handleCheckingNeeds();
            case RESTING_NEEDS_FOOD -> {
                if (WorkerNeedsHelper.hasFood(level(), workerChestPos)) {
                    VillageLabor.LOGGER.info("[{}] Food found — resuming.", getJobName());
                    state = (stateBeforeInterrupt != null && stateBeforeInterrupt != WorkerState.RESTING_NEEDS_FOOD)
                            ? stateBeforeInterrupt : WorkerState.CHECKING_NEEDS;
                    stateBeforeInterrupt = null;
                }
            }
            case RESTING_NEEDS_TOOL -> {
                if (canResumeAfterToolMissing()) {
                    VillageLabor.LOGGER.info("[{}] Tool available — resuming.", getJobName());
                    state = WorkerState.CHECKING_NEEDS;
                }
            }
            case RESTING_NEEDS_SALARY -> {
                if (WorkerNeedsHelper.hasSalary(level(), salaryChestPos)) {
                    VillageLabor.LOGGER.info("[{}] Salary found — resuming.", getJobName());
                    state = WorkerState.CHECKING_NEEDS;
                }
            }
            default -> handleJobTick(state);
        }
    }

    private void handleCheckingNeeds() {
        if (!WorkerNeedsHelper.hasSalary(level(), salaryChestPos)) {
            VillageLabor.LOGGER.info("[{}] No salary — RESTING_NEEDS_SALARY", getJobName());
            needsMetLogged = false;
            playVoice(SoundEvents.VILLAGER_NO);
            state = WorkerState.RESTING_NEEDS_SALARY;
            return;
        }
        if (!WorkerNeedsHelper.hasFood(level(), workerChestPos)) {
            VillageLabor.LOGGER.info("[{}] No food — RESTING_NEEDS_FOOD", getJobName());
            needsMetLogged = false;
            playVoice(SoundEvents.VILLAGER_NO);
            stateBeforeInterrupt = state;
            state = WorkerState.RESTING_NEEDS_FOOD;
            return;
        }
        if (!hasRequiredTool()) {
            needsMetLogged = false;
            onToolMissing();
            return;
        }
        if (!needsMetLogged) {
            VillageLabor.LOGGER.info("[{}] All needs met — starting work.", getJobName());
            needsMetLogged = true;
        }
        onNeedsSatisfied();
    }

    /** Called every game tick, before the TICK_RATE gate. Override in subclasses for time-critical checks (e.g. node removal). */
    protected void perTickLogic() {}

    /** Called when all needs are satisfied — subclass sets the first job state. */
    protected abstract void onNeedsSatisfied();

    /** Returns the ZoneType this worker accepts. Used as the primary/display type. */
    public abstract ZoneType getAcceptedZoneType();

    /**
     * Returns all zone types this worker accepts. Default wraps getAcceptedZoneType().
     * Override in workers that accept multiple zone types (e.g. Forester accepts LUMBER and FORESTRY).
     */
    public java.util.Set<ZoneType> getAcceptedZoneTypes() {
        return java.util.Set.of(getAcceptedZoneType());
    }

    /** Subclass dispatches its job-specific states here. Also handles RESTING_FULL_CHEST and similar job states. */
    protected abstract void handleJobTick(WorkerState currentState);

    /**
     * Returns true if the worker currently has their required tool ready to work.
     * Default: always true (workers with no tool requirement). Override in subclasses.
     */
    protected abstract boolean hasRequiredTool();

    /**
     * Called when hasRequiredTool() returns false during CHECKING_NEEDS.
     * Default: go to RESTING_NEEDS_TOOL. Override to implement fetch-from-chest behaviour.
     */
    protected void onToolMissing() {
        VillageLabor.LOGGER.info("[{}] No tool — RESTING_NEEDS_TOOL", getJobName());
        playVoice(SoundEvents.VILLAGER_NO);
        state = WorkerState.RESTING_NEEDS_TOOL;
    }

    /**
     * Returns true when RESTING_NEEDS_TOOL should transition back to CHECKING_NEEDS.
     * Default: same as hasRequiredTool(). Override when the tool can also be fetched from a chest.
     */
    protected boolean canResumeAfterToolMissing() {
        return hasRequiredTool();
    }

    /** Pure worker type name — "Miner", "Lumberjack", etc. Subclasses implement this. */
    protected abstract String getWorkerTypeName();

    /** Display name including number — "Miner 1", "Lumberjack 2", etc. Used in all logs and UI. */
    protected final String getJobName() {
        return workerNumber > 0 ? getWorkerTypeName() + " " + workerNumber : getWorkerTypeName();
    }

    /** Bracketed display name for log prefixes — "[Miner 1] ", "[Lumberjack 2] ", etc. (trailing space included) */
    protected final String tag() { return "[" + getJobName() + "] "; }

    // ── Worker numbering ──────────────────────────────────────────────────

    /** Called on server start to reset all number registrations so entities reload cleanly from NBT. */
    public static void resetWorkerNumbers() {
        WORKER_NUMBERS.clear();
    }

    private void assignWorkerNumber() {
        String type = getWorkerTypeName();
        Set<Integer> used = WORKER_NUMBERS.computeIfAbsent(type, k -> new HashSet<>());
        int num = 1;
        while (used.contains(num)) num++;
        used.add(num);
        workerNumber = num;
        VillageLabor.LOGGER.info("{}Assigned worker number {}.", tag(), num);
    }

    private void releaseWorkerNumber() {
        if (workerNumber > 0) {
            Set<Integer> used = WORKER_NUMBERS.get(getWorkerTypeName());
            if (used != null) used.remove(workerNumber);
            workerNumber = -1;
        }
    }

    // ── Death ─────────────────────────────────────────────────────────────

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (!level().isClientSide()) {
            String name = getJobName();
            String cause = source.getMsgId();
            if (source.getEntity() != null) {
                cause += " — killed by " + source.getEntity().getName().getString();
            }
            VillageLabor.LOGGER.info("{} has died ({}).", name, cause);
            final String chatCause = cause;
            level().players().forEach(p -> p.sendSystemMessage(
                    Component.literal(name + " has died (" + chatCause + ").")
                            .withStyle(ChatFormatting.RED)));
            releaseWorkerNumber();
        }
    }

    // ── Zone assignment ───────────────────────────────────────────────────

    public void assignZone(WorkerZone zone) {
        boolean zoneChanged = assignedZone == null || !zone.sameAs(assignedZone);
        this.assignedZone = zone;
        VillageLabor.LOGGER.info("[{}] Zone assigned: ({},{},{}) to ({},{},{}) [{}]",
                getJobName(),
                zone.corner1.getX(), zone.corner1.getY(), zone.corner1.getZ(),
                zone.corner2.getX(), zone.corner2.getY(), zone.corner2.getZ(),
                zone.type);
        if (zoneChanged) {
            onZoneChanged();
        }
        // Sync new corners AFTER onZoneChanged() so subclass resets don't race the data.
        entityData.set(DATA_ZONE_CORNER1, Optional.of(zone.corner1));
        entityData.set(DATA_ZONE_CORNER2, Optional.of(zone.corner2));
    }

    /** Called when a zone that differs from the current zone is assigned. Subclasses override to release claims and reset active work. */
    protected void onZoneChanged() {
        resetStuckDetection();
        entityData.set(DATA_ZONE_CORNER1, Optional.empty());
        entityData.set(DATA_ZONE_CORNER2, Optional.empty());
        entityData.set(DATA_SHOW_ZONE, false);
    }

    public WorkerZone getAssignedZone() { return assignedZone; }

    public void toggleZoneVisualization()         { entityData.set(DATA_SHOW_ZONE, !entityData.get(DATA_SHOW_ZONE)); }
    public void setZoneVisualization(boolean show) { entityData.set(DATA_SHOW_ZONE, show); }
    public boolean isShowingZone()         { return entityData.get(DATA_SHOW_ZONE); }
    public Optional<BlockPos> getZoneCorner1() { return entityData.get(DATA_ZONE_CORNER1); }
    public Optional<BlockPos> getZoneCorner2() { return entityData.get(DATA_ZONE_CORNER2); }

    // ── Right-click inspection ────────────────────────────────────────────

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (level().isClientSide() || hand != InteractionHand.MAIN_HAND) {
            return super.mobInteract(player, hand);
        }

        var held = player.getItemInHand(hand);
        if (held.getItem() instanceof ZoneAssignmentTool) {
            if (player.isShiftKeyDown()) {
                resetAssignment(player);
                return InteractionResult.SUCCESS;
            }
            ZoneAssignmentTool.tryAssignZone(player, this);
            return InteractionResult.SUCCESS;
        }

        if (held.isEmpty()) {
            sendStatusToPlayer(player);
            return InteractionResult.SUCCESS;
        }

        return super.mobInteract(player, hand);
    }

    protected void resetAssignment(Player player) {
        if (assignedZone == null) {
            player.sendSystemMessage(Component.literal(getJobName() + " has no zone assigned.")
                    .withStyle(ChatFormatting.YELLOW));
            return;
        }
        onZoneChanged();
        assignedZone = null;
        VillageLabor.LOGGER.info(tag() + "Zone reset by {}.", player.getName().getString());
        player.sendSystemMessage(Component.literal(getJobName() + "'s zone has been reset.")
                .withStyle(ChatFormatting.YELLOW));
    }

    private void sendStatusToPlayer(Player player) {
        player.sendSystemMessage(Component.literal("── " + getJobName() + " ──")
                .withStyle(ChatFormatting.GOLD));
        player.sendSystemMessage(Component.literal("State: ")
                .withStyle(ChatFormatting.YELLOW)
                .append(Component.literal(displayState()).withStyle(ChatFormatting.WHITE)));
        if (showZoneStatus()) {
            if (assignedZone != null) {
                String zoneInfo = "[" + assignedZone.type + "] ("
                        + assignedZone.minX() + "," + assignedZone.minY() + "," + assignedZone.minZ()
                        + ") to ("
                        + assignedZone.maxX() + "," + assignedZone.maxY() + "," + assignedZone.maxZ() + ")";
                player.sendSystemMessage(Component.literal("Zone: ")
                        .withStyle(ChatFormatting.YELLOW)
                        .append(Component.literal(zoneInfo).withStyle(ChatFormatting.WHITE)));
            } else {
                player.sendSystemMessage(Component.literal("Zone: ")
                        .withStyle(ChatFormatting.YELLOW)
                        .append(Component.literal("None (idle until assigned)").withStyle(ChatFormatting.RED)));
            }
        }
        appendWorkerStatus(player);
    }

    /** Subclasses override to append job-specific lines to the right-click status message. */
    protected void appendWorkerStatus(Player player) { }

    /**
     * Returns true if the "Zone:" line should appear in the right-click status display.
     * Sorter overrides to return false (it uses a SorterStation, not a zone).
     */
    protected boolean showZoneStatus() { return true; }

    protected boolean isReadyToStart() { return assignedZone != null; }

    protected String displayState() {
        if (state == WorkerState.WAITING_FOR_DEPOSIT_CHEST) return "Carrying items — waiting for deposit chest";
        if (state == WorkerState.SLEEPING) {
            // Match the floating display: the walk home is part of the SLEEPING state.
            return isAwayFromHome() ? "SLEEPING (heading home)" : "SLEEPING (Zzz)";
        }
        return state.name();
    }

    /** True while the worker is more than 3 blocks from its WorkerChest; false when it has no chest. */
    private boolean isAwayFromHome() {
        return workerChestPos != null
                && distanceToSqr(workerChestPos.getX(), workerChestPos.getY(), workerChestPos.getZ()) > 9;
    }

    /**
     * Returns true when the worker is actively doing job work (not idle, resting, or sleeping).
     * The food timer only advances in this state — it pauses when the worker is idle.
     * Searching/polling states (FINDING_LOG, FINDING_RESOURCE_NODE, POLLING_DEPOSIT) count as
     * inactive: looking for work isn't labor. All physical-work states (walking, breaking,
     * mining, collecting, fetching, hauling, depositing) fall through to active.
     */
    private boolean isInActiveWorkState() {
        return switch (state) {
            case IDLE, CHECKING_NEEDS,
                 RESTING_NEEDS_FOOD, RESTING_NEEDS_TOOL, RESTING_NEEDS_SALARY,
                 RESTING_FULL_CHEST, SLEEPING, FLEEING_FROM_DANGER,
                 WAITING_FOR_DEPOSIT_CHEST,
                 FINDING_LOG, FINDING_RESOURCE_NODE, POLLING_DEPOSIT,
                 SCANNING_FOR_SAPLING_DROPS, SCANNING_FOR_BYPRODUCTS, FINDING_PLANT_SPOT -> false;
            default -> true;
        };
    }

    /** True for any job-execution state — includes scanning/finding states but excludes idle, checking,
     *  all resting states, sleeping, and fleeing. Used by the periodic needs check so it fires even
     *  while the worker is scanning rather than actively walking/breaking. */
    private boolean isInJobState() {
        return switch (state) {
            case IDLE, CHECKING_NEEDS,
                 RESTING_NEEDS_FOOD, RESTING_NEEDS_TOOL, RESTING_NEEDS_SALARY,
                 RESTING_FULL_CHEST, SLEEPING, FLEEING_FROM_DANGER -> false;
            default -> true;
        };
    }

    // ── Stuck-navigation detection (KI-2) ─────────────────────────────────

    /**
     * Call every state-machine tick while in any navigation/walking state.
     * Returns true if the worker is confirmed stuck after max retries — caller should abort the current task.
     *
     * Mechanism: if blockPosition() hasn't changed for STUCK_THRESHOLD consecutive state ticks,
     * we stop the current path and issue a new one to a ±2-block random offset of the same
     * destination. After STUCK_MAX_RETRIES failed reroutes we return true (give up).
     *
     * Deliberately does NOT gate on getNavigation().isInProgress(): an unreachable target makes
     * the pathfinder complete a partial path to the nearest reachable point and go idle between
     * re-issues, so a nav-active gate would never fire in exactly the case this exists for.
     * In a walking state, a static position IS the stuck signal (arrival would have transitioned).
     */
    protected boolean tickStuckDetection(BlockPos targetPos) {
        BlockPos here = blockPosition();
        if (stuckCheckPos == null || !stuckCheckPos.equals(here)) {
            stuckCheckPos = here;
            stuckNavTicks = 0;
            stuckHopTried = false;
            return false;
        }
        stuckNavTicks++;
        if (stuckNavTicks < STUCK_THRESHOLD) return false;

        // Stuck threshold reached.
        stuckNavTicks = 0;

        // Wedged on a partial-height block (chest, fence, wall): the pathfinder can't build a
        // valid START node there, so every moveTo fails no matter the target. Physically hop
        // toward open air first — a visible jump, not a teleport. One try per stuck spot; the
        // hop gets a full threshold window before a reroute is burned.
        if (!stuckHopTried && tryHopOffObstacle(here)) {
            stuckHopTried = true;
            return false;
        }

        stuckRetries++;
        if (stuckRetries > STUCK_MAX_RETRIES) {
            VillageLabor.LOGGER.info("{}Stuck after {} reroutes — aborting task.", tag(), STUCK_MAX_RETRIES);
            stuckRetries = 0;
            stuckCheckPos = null;
            stuckHopTried = false;
            getNavigation().stop();
            return true; // caller should handle abort (go to IDLE or back to scanning)
        }

        getNavigation().stop();
        if (stuckRetries == 1) {
            // Attempt 1: assume the ROUTE is partially blocked — re-path to a nearby offset of the destination.
            BlockPos offsetTarget = targetPos.offset(random.nextInt(5) - 2, 0, random.nextInt(5) - 2);
            VillageLabor.LOGGER.info("{}Stuck at {} — rerouting attempt 1 to target offset {}.", tag(), here, offsetTarget);
            getNavigation().moveTo(offsetTarget.getX() + 0.5, offsetTarget.getY(), offsetTarget.getZ() + 0.5, 1.0);
        } else {
            // Attempt 2+: assume the wedge is at OUR end — escape-move 2–4 blocks away from here.
            // Once the escape path ends, the caller's normal isDone() re-path resumes the original walk.
            int dx = (2 + random.nextInt(3)) * (random.nextBoolean() ? 1 : -1);
            int dz = (2 + random.nextInt(3)) * (random.nextBoolean() ? 1 : -1);
            BlockPos escape = here.offset(dx, 0, dz);
            VillageLabor.LOGGER.info("{}Still stuck at {} — escape-move attempt {} toward {}.", tag(), here, stuckRetries, escape);
            getNavigation().moveTo(escape.getX() + 0.5, escape.getY(), escape.getZ() + 0.5, 1.0);
        }
        return false;
    }

    /**
     * Physical escape from chest-geometry wedges (the pathfinder can't build a path START node
     * on/against partial-height blocks like chests, fences, walls). Two passes:
     *
     * Pass 1 — standing ON a partial block: hop off toward the first adjacent tile with open
     * feet+head room. NOTE: a mob standing on a chest has the chest in its OWN feet block
     * (feet rest at y+0.875, inside the chest's block space), so both the feet block and the
     * block below are checked.
     *
     * Pass 2 — boxed in at ground level BY partial blocks: hop up ONTO an adjacent one with
     * open air above it; the next stuck cycle's pass 1 then hops down the far side — a
     * two-stage climb over a chest wall.
     *
     * Returns true if a hop was issued. Physics only (velocity impulse) — never a teleport.
     */
    protected boolean tryHopOffObstacle(BlockPos feet) {
        BlockPos standingOn = isPartialHeightBlock(feet) ? feet
                            : isPartialHeightBlock(feet.below()) ? feet.below() : null;

        Direction[] dirs = Direction.Plane.HORIZONTAL.stream().toArray(Direction[]::new);
        int start = random.nextInt(dirs.length);

        // Pass 1 — on a partial block: hop off toward open ground.
        if (standingOn != null) {
            for (int i = 0; i < dirs.length; i++) {
                Direction dir = dirs[(start + i) % dirs.length];
                BlockPos side = feet.relative(dir);
                if (isOpenTile(side) && isOpenTile(side.above())) {
                    VillageLabor.LOGGER.info("{}Stuck standing on {} at {} — hopping off toward {}.",
                            tag(), level().getBlockState(standingOn).getBlock().getName().getString(), standingOn, dir);
                    getNavigation().stop();
                    setDeltaMovement(dir.getStepX() * 0.45, 0.42, dir.getStepZ() * 0.45);
                    return true;
                }
            }
        }

        // Pass 2 — walled in by partial blocks: climb up onto one (open air above required).
        for (int i = 0; i < dirs.length; i++) {
            Direction dir = dirs[(start + i) % dirs.length];
            BlockPos side = feet.relative(dir);
            if (isPartialHeightBlock(side) && isOpenTile(side.above()) && isOpenTile(side.above(2))) {
                VillageLabor.LOGGER.info("{}Stuck against {} at {} — hopping up onto it.",
                        tag(), level().getBlockState(side).getBlock().getName().getString(), side);
                getNavigation().stop();
                setDeltaMovement(dir.getStepX() * 0.35, 0.5, dir.getStepZ() * 0.35);
                return true;
            }
        }
        return false;
    }

    /** Collision shape present but shorter than a full block — chest, fence, wall, etc. */
    private boolean isPartialHeightBlock(BlockPos pos) {
        VoxelShape shape = level().getBlockState(pos).getCollisionShape(level(), pos);
        return !shape.isEmpty() && shape.max(Direction.Axis.Y) < 1.0;
    }

    /** No collision at all — air, grass, saplings. */
    private boolean isOpenTile(BlockPos pos) {
        return level().getBlockState(pos).getCollisionShape(level(), pos).isEmpty();
    }

    /** Call this when leaving a navigation state (arriving, aborting, zone change, sleep, flee). */
    protected void resetStuckDetection() {
        stuckCheckPos = null;
        stuckNavTicks = 0;
        stuckRetries  = 0;
        stuckHopTried = false;
    }

    // ── Sleep (night) ─────────────────────────────────────────────────────

    /** Enters SLEEPING when night falls. COLLECTING_DROP finishes first so the in-flight drop isn't lost overnight. */
    private boolean maybeStartSleeping() {
        if (!Config.SLEEP_ENABLED.get()) return false;
        if (!level().isDarkOutside()) return false;
        if (state == WorkerState.COLLECTING_DROP) return false;
        stateBeforeSleep = state;
        sleepArrivalLogged = false;
        resetStuckDetection();
        getNavigation().stop();
        state = WorkerState.SLEEPING;
        VillageLabor.LOGGER.info("{}Night has fallen — going to sleep{}.", tag(),
                sleepHomePos() != null ? " near the " + sleepHomeName() : "");
        return true;
    }

    /**
     * Where this worker walks to spend the night. Workers head to their WorkerChest;
     * village NPCs (Traveller, Agent) override this to stand beside the nearest bed.
     */
    protected BlockPos sleepHomePos() { return workerChestPos; }

    /** Display name of the sleep destination, used in log lines. */
    protected String sleepHomeName() { return "WorkerChest"; }

    /**
     * Navigation speed for the walk to the sleep spot. Village NPCs (Traveller, Agent)
     * override with a lower multiplier — their base MOVEMENT_SPEED is 0.5 vs the workers'
     * 0.3, so the workers' 1.0 makes them visibly sprint.
     */
    protected double sleepWalkSpeed() { return 1.0; }

    // One "walking back" / "arrived" log per night, so test logs show whether the
    // worker actually relocated to the WorkerChest before dozing off.
    private boolean sleepArrivalLogged = false;

    private void handleSleeping() {
        // Wake on morning — or immediately if sleep was disabled in the config mid-night.
        if (!level().isDarkOutside() || !Config.SLEEP_ENABLED.get()) {
            WorkerState resume = (stateBeforeSleep != null && stateBeforeSleep != WorkerState.SLEEPING)
                    ? stateBeforeSleep : WorkerState.CHECKING_NEEDS;
            stateBeforeSleep = null;
            state = resume;
            VillageLabor.LOGGER.info("{}Morning — waking up, resuming {}.", tag(), resume);
            return;
        }
        // Walk to the sleep home (WorkerChest for workers, a bed for village NPCs),
        // then stand still until morning.
        BlockPos home = sleepHomePos();
        if (home != null) {
            double distSq = distanceToSqr(home.getX(), home.getY(), home.getZ());
            if (distSq > 9) {
                if (!sleepArrivalLogged) {
                    VillageLabor.LOGGER.info("{}Walking back to the {} to sleep ({} block(s) away).",
                            tag(), sleepHomeName(), Math.round(Math.sqrt(distSq)));
                    sleepArrivalLogged = true;
                }
                // Only re-path when the current path ended (failed/finished) — restarting
                // the path every evaluation can stall the walk entirely.
                if (getNavigation().isDone()) {
                    getNavigation().moveTo(home.getX(), home.getY(), home.getZ(), sleepWalkSpeed());
                }
                return;
            }
            if (sleepArrivalLogged) {
                VillageLabor.LOGGER.info("{}Reached the {} — sleeping until morning.", tag(), sleepHomeName());
                sleepArrivalLogged = false;
            }
        }
        getNavigation().stop();
    }

    /**
     * Finds a spot to stand beside the nearest bed (cosmetic sleep for village NPCs).
     * Searches bed POIs ({@code PoiTypes.HOME}) within {@code radius} of {@code center},
     * ignoring occupancy claims — the NPC never lies in or claims the bed, so villagers
     * keep full use of it. Prefers an adjacent air-over-solid tile; returns the bed
     * position itself if no adjacent tile qualifies, or null if there is no bed at all.
     */
    protected static BlockPos findBedStandSpot(ServerLevel level, BlockPos center, int radius) {
        BlockPos bed = level.getPoiManager()
                .getInRange(holder -> holder.is(net.minecraft.world.entity.ai.village.poi.PoiTypes.HOME),
                        center, radius, net.minecraft.world.entity.ai.village.poi.PoiManager.Occupancy.ANY)
                .map(r -> r.getPos())
                .min(java.util.Comparator.comparingDouble(p -> p.distSqr(center)))
                .orElse(null);
        if (bed == null) return null;
        for (BlockPos side : new BlockPos[]{bed.north(), bed.south(), bed.east(), bed.west()}) {
            if (level.getBlockState(side).isAir() && level.getBlockState(side.below()).isSolid()) {
                return side;
            }
        }
        return bed;
    }

    // ── Flee (hostile mobs) ───────────────────────────────────────────────

    protected boolean shouldFlee() { return true; }

    /** Navigation speed multiplier used while fleeing. Override in subclasses with a higher base MOVEMENT_SPEED. */
    protected double fleeNavigationSpeed() { return 1.4; }

    private boolean maybeStartFleeing() {
        if (!Config.FLEE_ENABLED.get()) return false;
        if (!shouldFlee()) return false;
        Monster threat = findNearbyHostile(Config.FLEE_RADIUS.get());
        if (threat == null) return false;
        stateBeforeFlee = state;
        fleeSafeChecks = 0;
        resetStuckDetection();
        getNavigation().stop();
        state = WorkerState.FLEEING_FROM_DANGER;
        VillageLabor.LOGGER.info("{}{} nearby — fleeing!", tag(), threat.getName().getString());
        return true;
    }

    private void handleFleeing() {
        // +2 block hysteresis so the worker doesn't flip-flop at the radius edge.
        // If fleeing was disabled mid-flee, treat as safe so the state can't get stuck.
        Monster threat = Config.FLEE_ENABLED.get()
                ? findNearbyHostile(Config.FLEE_RADIUS.get() + 2) : null;
        if (threat == null) {
            if (++fleeSafeChecks < 2) return; // ~0.5s of confirmed calm before resuming
            WorkerState resume = (stateBeforeFlee != null && stateBeforeFlee != WorkerState.FLEEING_FROM_DANGER)
                    ? stateBeforeFlee : WorkerState.CHECKING_NEEDS;
            stateBeforeFlee = null;
            getNavigation().stop();
            state = resume;
            VillageLabor.LOGGER.info("{}Danger passed — resuming {}.", tag(), resume);
            return;
        }
        fleeSafeChecks = 0;
        Vec3 away = position().subtract(threat.position());
        away = away.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : new Vec3(away.x, 0, away.z).normalize();
        getNavigation().moveTo(getX() + away.x * 8, getY(), getZ() + away.z * 8, fleeNavigationSpeed());
    }

    private Monster findNearbyHostile(double radius) {
        Monster nearest = null;
        double best = Double.MAX_VALUE;
        for (Monster m : level().getEntitiesOfClass(Monster.class, getBoundingBox().inflate(radius))) {
            if (!m.isAlive() || !isVillagerFleeMob(m)) continue;
            double d = distanceToSqr(m);
            if (d < best) { best = d; nearest = m; }
        }
        return nearest;
    }

    private static boolean isVillagerFleeMob(Monster m) {
        return m instanceof Zombie      // covers Husk, Drowned, ZombieVillager, etc.
            || m instanceof Evoker
            || m instanceof Vindicator
            || m instanceof Pillager
            || m instanceof Illusioner
            || m instanceof Ravager
            || m instanceof Vex
            || m instanceof Zoglin;
    }

    // ── Floating status display ───────────────────────────────────────────

    /**
     * Two-line floating display: the worker's name (gold) as the name tag, and the
     * current activity directly UNDER it as a colored sub-line (synced via
     * DATA_STATUS_TEXT, rendered smaller by WorkerRenderer). The sub-line is only
     * visible within 10 blocks (vanilla belowNameDisplay rule).
     */
    private void updateFloatingStatus() {
        if (!Config.FLOATING_STATUS_ENABLED.get()) {
            if (getCustomName() != null) {
                setCustomName(null);
                setCustomNameVisible(false);
            }
            entityData.set(DATA_STATUS_TEXT, Component.empty());
            return;
        }
        setCustomName(Component.literal(getJobName()).withStyle(ChatFormatting.GOLD));
        setCustomNameVisible(true);
        entityData.set(DATA_STATUS_TEXT, floatingStatusText());
    }

    /** The vanilla under-the-name line — workers show their activity here. */
    @Override
    public Component belowNameDisplay() {
        Component status = entityData.get(DATA_STATUS_TEXT);
        return status.getString().isEmpty() ? null : status;
    }

    /** Subclasses can return a non-null Component to override the default state text on the floating status line. */
    protected Component floatingStatusOverride() { return null; }

    private Component floatingStatusText() {
        Component override = floatingStatusOverride();
        if (override != null) return override;
        if (state == WorkerState.SLEEPING) {
            // Zzz only once settled at the chest — while still walking home, say so.
            if (isAwayFromHome()) {
                return Component.literal("Heading home").withStyle(ChatFormatting.AQUA);
            }
            String zzz = switch ((tickCounter / 20) % 3) {
                case 0 -> "Z";
                case 1 -> "Zz";
                default -> "Zzz";
            };
            return Component.literal(zzz).withStyle(ChatFormatting.AQUA);
        }
        return Component.literal(humanize(displayState())).withStyle(statusColor());
    }

    /** Hypixel-style status coloring: green = working, gray = looking/idle, red = blocked, aqua = asleep. */
    private ChatFormatting statusColor() {
        return switch (state) {
            case IDLE, CHECKING_NEEDS,
                 FINDING_LOG, FINDING_RESOURCE_NODE, POLLING_DEPOSIT,
                 SCANNING_FOR_SAPLING_DROPS, SCANNING_FOR_BYPRODUCTS, FINDING_PLANT_SPOT -> ChatFormatting.GRAY;
            case RESTING_NEEDS_FOOD, RESTING_NEEDS_TOOL, RESTING_NEEDS_SALARY,
                 FLEEING_FROM_DANGER -> ChatFormatting.RED;
            case RESTING_FULL_CHEST, WAITING_FOR_DEPOSIT_CHEST -> ChatFormatting.YELLOW;
            default -> ChatFormatting.GREEN;
        };
    }

    /** "BREAKING_LOG" → "Breaking log". Already-readable strings pass through with the same casing rule. */
    private static String humanize(String stateText) {
        String lower = stateText.replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    // ── Held tool display ─────────────────────────────────────────────────

    /**
     * Mirrors the worker's tool field into the main-hand equipment slot so the client
     * renders it (CrossedArmsItemLayer). Display-only: the authoritative stack stays in
     * the subclass field, and the slot's drop chance is zeroed in the constructor.
     */
    // Evaluations (4/s) the worker must spend in a non-display state before the tool
    // is hidden. Brief IDLE→CHECKING_NEEDS→FINDING_* transitions between jobs cycle
    // in under a second, so without this the tool flickers on and off constantly.
    private static final int TOOL_HIDE_DELAY_CHECKS = 8; // 2 seconds
    private int toolHideChecks = 0;

    private void updateDisplayedTool() {
        boolean show = shouldDisplayTool();
        if (show) {
            toolHideChecks = 0;
        } else if (getMainHandItem().isEmpty()) {
            toolHideChecks = 0; // nothing displayed — nothing to debounce
        } else if (++toolHideChecks < TOOL_HIDE_DELAY_CHECKS) {
            show = true; // keep the tool visible through brief between-job states
        }
        ItemStack desired = show ? getDisplayTool() : ItemStack.EMPTY;
        if (!ItemStack.matches(getMainHandItem(), desired)) {
            setItemInHand(InteractionHand.MAIN_HAND, desired.copy());
        }
    }

    /** The tool to render while working — Lumberjack returns its axe, Miner its pickaxe. */
    protected ItemStack getDisplayTool() { return ItemStack.EMPTY; }

    /**
     * Tool is visible whenever the worker is on the job (including travel and fleeing) —
     * hidden when idle, resting, searching, or sleeping. Searching states must count as
     * idle here: a worker with no work cycles IDLE→CHECKING_NEEDS→FINDING_* forever, and
     * if FINDING_* showed the tool, that loop would reset the hide debounce every cycle
     * and the tool would never disappear.
     */
    private boolean shouldDisplayTool() {
        return switch (state) {
            case IDLE, CHECKING_NEEDS,
                 RESTING_NEEDS_FOOD, RESTING_NEEDS_TOOL, RESTING_NEEDS_SALARY,
                 RESTING_FULL_CHEST, WAITING_FOR_DEPOSIT_CHEST, SLEEPING,
                 FINDING_LOG, FINDING_RESOURCE_NODE, POLLING_DEPOSIT,
                 SCANNING_FOR_SAPLING_DROPS, FINDING_PLANT_SPOT -> false;
            default -> true;
        };
    }

    // ── Sounds ────────────────────────────────────────────────────────────

    /** Chest-open sound for any chest interaction (deposit, take). */
    protected void playChestSound(BlockPos chestPos) {
        if (chestPos == null) return;
        level().playSound(null, chestPos, SoundEvents.CHEST_OPEN, SoundSource.BLOCKS,
                0.5F, getRandom().nextFloat() * 0.1F + 0.9F);
    }

    /** Villager voice cue at the worker's position (yes/no grunts on salary/needs events). */
    protected void playVoice(SoundEvent sound) {
        level().playSound(null, blockPosition(), sound, SoundSource.NEUTRAL, 1.0F, getVoicePitch());
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return state == WorkerState.SLEEPING ? null : SoundEvents.VILLAGER_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.VILLAGER_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.VILLAGER_DEATH;
    }

    protected void scanForChests() {
        // Invalidate any positions whose block entity is gone.
        if (workerChestPos  != null && !(level().getBlockEntity(workerChestPos)  instanceof WorkerChestBlockEntity))
            workerChestPos  = null;
        if (salaryChestPos  != null && !(level().getBlockEntity(salaryChestPos)  instanceof SalaryChestBlockEntity))
            salaryChestPos  = null;
        if (depositChestPos != null && !(level().getBlockEntity(depositChestPos) instanceof DepositChestBlockEntity))
            depositChestPos = null;

        if (workerChestPos != null && salaryChestPos != null && depositChestPos != null) return;

        AABB searchAABB = getChestSearchAABB();
        if (searchAABB == null) return; // no zone assigned → no scan

        int chunkMinX = SectionPos.blockToSectionCoord((int) searchAABB.minX);
        int chunkMaxX = SectionPos.blockToSectionCoord((int) searchAABB.maxX);
        int chunkMinZ = SectionPos.blockToSectionCoord((int) searchAABB.minZ);
        int chunkMaxZ = SectionPos.blockToSectionCoord((int) searchAABB.maxZ);

        ServerLevel serverLevel = (ServerLevel) level();
        outer:
        for (int cx = chunkMinX; cx <= chunkMaxX; cx++) {
            for (int cz = chunkMinZ; cz <= chunkMaxZ; cz++) {
                LevelChunk chunk = serverLevel.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (var entry : chunk.getBlockEntities().entrySet()) {
                    BlockPos pos = entry.getKey();
                    if (!searchAABB.contains(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) continue;
                    BlockEntity be = entry.getValue();
                    if (workerChestPos  == null && be instanceof WorkerChestBlockEntity) {
                        workerChestPos  = pos;
                        VillageLabor.LOGGER.info("[{}] Found WorkerChest at {}",  getJobName(), pos);
                    }
                    if (salaryChestPos  == null && be instanceof SalaryChestBlockEntity) {
                        salaryChestPos  = pos;
                        VillageLabor.LOGGER.info("[{}] Found SalaryChest at {}",  getJobName(), pos);
                    }
                    if (depositChestPos == null && be instanceof DepositChestBlockEntity) {
                        depositChestPos = pos;
                        VillageLabor.LOGGER.info("[{}] Found DepositChest at {}", getJobName(), pos);
                    }
                    if (workerChestPos != null && salaryChestPos != null && depositChestPos != null) break outer;
                }
            }
        }
    }

    /**
     * Returns the AABB to search for chests, or null to skip scanning entirely.
     * Default: null (workers with no zone can't find chests). Override in subclasses.
     */
    protected AABB getChestSearchAABB() {
        return null;
    }

    // ── Tracked drop collection (shared by gatherer workers) ─────────────
    // Gatherers spawn their own drop ItemEntity and remember its UUID so they
    // only ever collect that exact entity — player-dropped items of the same
    // type are ignored. Persisted in NBT (entity UUIDs survive reload), so a
    // worker saved mid-COLLECTING_DROP still finds its drop after loading.

    private UUID trackedDropId = null;

    /** Spawns an item entity at the given position and tracks it as this worker's expected drop. */
    protected ItemEntity spawnTrackedDrop(double x, double y, double z, ItemStack stack) {
        ItemEntity drop = new ItemEntity(level(), x, y, z, stack);
        level().addFreshEntity(drop);
        trackedDropId = drop.getUUID();
        return drop;
    }

    /**
     * Returns this worker's tracked drop if it still exists inside the search box, else null.
     * A null result also covers the drop having merged into another item entity —
     * the merged stack belongs to nobody, so the worker treats it as lost.
     */
    protected ItemEntity findTrackedDrop(AABB searchBox) {
        if (trackedDropId == null) return null;
        for (ItemEntity ie : level().getEntitiesOfClass(ItemEntity.class, searchBox)) {
            if (trackedDropId.equals(ie.getUUID())) return ie;
        }
        return null;
    }

    /** Forgets the current tracked drop. Call when it is collected or given up on. */
    protected void clearTrackedDrop() {
        trackedDropId = null;
    }

    // ── NBT helpers (used by base and subclasses) ─────────────────────────

    protected static void saveBlockPos(ValueOutput output, String key, BlockPos pos) {
        if (pos == null) return;
        ValueOutput child = output.child(key);
        child.putInt("x", pos.getX());
        child.putInt("y", pos.getY());
        child.putInt("z", pos.getZ());
    }

    protected static BlockPos loadBlockPos(ValueInput input, String key) {
        ValueInput child = input.childOrEmpty(key);
        int x = child.getIntOr("x", Integer.MIN_VALUE);
        if (x == Integer.MIN_VALUE) return null;
        return new BlockPos(x, child.getIntOr("y", 0), child.getIntOr("z", 0));
    }

    @Override
    public void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        output.putString("WorkerState", state.name());
        output.putInt("SalaryTimer", ticksSinceLastSalaryPay);
        output.putInt("FoodTimer", ticksSinceLastFood);
        output.putInt("WorkerNumber", workerNumber);
        if (stateBeforeInterrupt != null) {
            output.putString("StateBeforeInterrupt", stateBeforeInterrupt.name());
        }
        if (stateBeforeSleep != null) {
            output.putString("StateBeforeSleep", stateBeforeSleep.name());
        }
        if (stateBeforeFlee != null) {
            output.putString("StateBeforeFlee", stateBeforeFlee.name());
        }
        saveBlockPos(output, "WorkerChest", workerChestPos);
        saveBlockPos(output, "SalaryChest", salaryChestPos);
        saveBlockPos(output, "DepositChest", depositChestPos);
        if (assignedZone != null) assignedZone.save(output.child("Zone"));
        output.putBoolean("ShowZone", isShowingZone());
        if (trackedDropId != null) output.putString("TrackedDrop", trackedDropId.toString());
    }

    @Override
    public void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        try {
            state = WorkerState.valueOf(input.getStringOr("WorkerState", "IDLE"));
        } catch (IllegalArgumentException e) {
            state = WorkerState.IDLE;
        }
        ticksSinceLastSalaryPay = input.getIntOr("SalaryTimer", 0);
        ticksSinceLastFood      = input.getIntOr("FoodTimer", 0);
        stateBeforeInterrupt = null;
        String sbi = input.getStringOr("StateBeforeInterrupt", "");
        if (!sbi.isEmpty()) {
            try { stateBeforeInterrupt = WorkerState.valueOf(sbi); }
            catch (IllegalArgumentException ignored) {}
        }
        stateBeforeSleep = null;
        String sbs = input.getStringOr("StateBeforeSleep", "");
        if (!sbs.isEmpty()) {
            try { stateBeforeSleep = WorkerState.valueOf(sbs); }
            catch (IllegalArgumentException ignored) {}
        }
        stateBeforeFlee = null;
        String sbf = input.getStringOr("StateBeforeFlee", "");
        if (!sbf.isEmpty()) {
            try { stateBeforeFlee = WorkerState.valueOf(sbf); }
            catch (IllegalArgumentException ignored) {}
        }
        workerChestPos  = loadBlockPos(input, "WorkerChest");
        salaryChestPos  = loadBlockPos(input, "SalaryChest");
        depositChestPos = loadBlockPos(input, "DepositChest");
        assignedZone    = WorkerZone.load(input.childOrEmpty("Zone"));
        if (assignedZone != null) {
            entityData.set(DATA_ZONE_CORNER1, Optional.of(assignedZone.corner1));
            entityData.set(DATA_ZONE_CORNER2, Optional.of(assignedZone.corner2));
        }
        entityData.set(DATA_SHOW_ZONE, input.getBooleanOr("ShowZone", false));
        trackedDropId = null;
        String trackedDrop = input.getStringOr("TrackedDrop", "");
        if (!trackedDrop.isEmpty()) {
            try { trackedDropId = UUID.fromString(trackedDrop); }
            catch (IllegalArgumentException ignored) {}
        }
        // Restore worker number and re-register it in the static map
        int savedNum = input.getIntOr("WorkerNumber", -1);
        if (savedNum > 0) {
            workerNumber = savedNum;
            WORKER_NUMBERS.computeIfAbsent(getWorkerTypeName(), k -> new HashSet<>()).add(savedNum);
        }
    }
}
