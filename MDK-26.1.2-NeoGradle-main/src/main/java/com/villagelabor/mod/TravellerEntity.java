package com.villagelabor.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.animal.camel.Camel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class TravellerEntity extends BaseWorkerEntity {

    BlockPos spawnPos = BlockPos.ZERO; // package-private: set by TravellerSpawnHandler on programmatic spawn
    private BlockPos bedSpot = null;      // nightly cache: spot beside the nearest bed (cosmetic sleep)
    private boolean bedSearchDone = false; // one POI search per night, even when no bed exists
    private UUID camelUUID = null;
    private int travellerTick = 0;
    private int postInteractionCooldown = 0; // ticks to suppress wandering after player interaction
    private int camelMissingTicks = 0; // counts 60-tick checks where stored camelUUID was not found
    private int releashAttempts = 0;   // automatic re-leashes for the current camel; capped so a far/penned camel doesn't loop the lead-snap sound forever

    public TravellerEntity(EntityType<? extends TravellerEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired(); // permanent village NPC — never despawn naturally
    }

    // ── Suppress all needs ────────────────────────────────────────────────────
    @Override
    protected void perTickLogic() {
        ticksSinceLastSalaryPay = 0;
        ticksSinceLastFood = 0;
        travellerTick++;

        if (level().isClientSide()) return; // all logic below is server-only

        // Initialize spawnPos from current position if not set (e.g. spawned via spawn egg)
        if (spawnPos.equals(BlockPos.ZERO)) {
            spawnPos = blockPosition();
        }

        // Spawn camel companion on first-ever spawn (camelUUID null means never spawned)
        if (camelUUID == null && isAlive()) {
            spawnCamel();
        }

        // Re-leash camel if freed; adopt nearby camel if the stored one is gone
        if (camelUUID != null && travellerTick % 60 == 0) {
            ServerLevel sl = (ServerLevel) level();
            var camelEntity = sl.getEntity(camelUUID);
            if (camelEntity instanceof Camel camel) {
                camelMissingTicks = 0;
                if (!camel.isLeashed()) {
                    // Cap automatic re-leashes: a camel that keeps snapping the lead is too far
                    // away (or penned) — endless retries just loop the vanilla lead-break sound.
                    if (releashAttempts < 3) {
                        releashAttempts++;
                        camel.setLeashedTo(this, false); // no packet broadcast on automatic re-leash
                        if (releashAttempts == 3) {
                            VillageLabor.LOGGER.info("{}Camel keeps breaking the lead — giving up after {} re-leash attempts.",
                                    tag(), releashAttempts);
                        }
                    }
                } else {
                    releashAttempts = 0; // lead is holding — future recoveries allowed again
                }
            } else {
                // Stored camel is dead or unloaded — after 5 misses adopt the nearest willing camel
                camelMissingTicks++;
                if (camelMissingTicks >= 5) {
                    camelMissingTicks = 0;
                    List<Camel> nearby = sl.getEntitiesOfClass(Camel.class,
                            getBoundingBox().inflate(10, 4, 10));
                    for (Camel candidate : nearby) {
                        if (!candidate.isLeashed() && !candidate.isVehicle()) {
                            candidate.setLeashedTo(this, false);
                            camelUUID = candidate.getUUID();
                            releashAttempts = 0; // fresh camel, fresh re-leash budget
                            VillageLabor.LOGGER.info("{}Adopted new Camel companion (UUID={}).", tag(), camelUUID);
                            break;
                        }
                    }
                }
            }
        }

        if (postInteractionCooldown > 0) postInteractionCooldown--;

        // Reset the nightly bed cache at dawn so the next night searches fresh
        if (!level().isDarkOutside() && (bedSpot != null || bedSearchDone)) {
            bedSpot = null;
            bedSearchDone = false;
        }

        // Wander every ~9 seconds when idle and daytime, but not while player has the GUI open
        if (state == WorkerState.IDLE && !level().isDarkOutside()
                && getNavigation().isDone() && travellerTick % 180 == 0
                && postInteractionCooldown == 0) {
            wander();
        }
    }

    // ── Night: stand beside the nearest bed (cosmetic — never occupies it) ────
    @Override
    protected BlockPos sleepHomePos() {
        if (!(level() instanceof ServerLevel sl)) return null;
        if (!bedSearchDone && level().isDarkOutside()) {
            bedSearchDone = true;
            BlockPos centre = spawnPos.equals(BlockPos.ZERO) ? blockPosition() : spawnPos;
            bedSpot = findBedStandSpot(sl, centre, 48);
            VillageLabor.LOGGER.info("{}{}", tag(), bedSpot != null
                    ? "Found a bed to rest beside at " + bedSpot + "."
                    : "No bed within 48 blocks — resting in place.");
        }
        return bedSpot;
    }

    @Override
    protected String sleepHomeName() { return "bed"; }

    private void spawnCamel() {
        ServerLevel sl = (ServerLevel) level();
        Camel camel = (Camel) EntityTypes.CAMEL.create(sl, EntitySpawnReason.MOB_SUMMONED);
        if (camel != null) {
            camel.setPos(getX(), getY(), getZ());
            sl.addFreshEntity(camel);
            camel.setLeashedTo(this, true);
            camelUUID = camel.getUUID();
            releashAttempts = 0; // fresh camel, fresh re-leash budget
            VillageLabor.LOGGER.info("{}Spawned Camel companion (UUID={}).", tag(), camelUUID);
        }
    }

    private void wander() {
        // Steps of up to 10 blocks from current position, clamped to wanderRadius around spawnPos.
        int dx = random.nextInt(21) - 10; // −10 to +10
        int dz = random.nextInt(21) - 10;
        int rawX = getBlockX() + dx;
        int rawZ = getBlockZ() + dz;

        int r = Config.WANDER_RADIUS.get();
        int tx = Math.max(spawnPos.getX() - r, Math.min(spawnPos.getX() + r, rawX));
        int tz = Math.max(spawnPos.getZ() - r, Math.min(spawnPos.getZ() + r, rawZ));

        ServerLevel sl = (ServerLevel) level();
        BlockPos surface = sl.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(tx, 0, tz));
        getNavigation().moveTo(surface.getX() + 0.5, (double) surface.getY(), surface.getZ() + 0.5, 0.6);
    }

    // ── Death — mark as dead in SavedData ────────────────────────────────────
    @Override
    public void die(DamageSource cause) {
        super.die(cause);
        if (level().isClientSide()) return;
        ServerLevel sl = (ServerLevel) level();
        TravellerWaypointData data = TravellerWaypointData.get(sl);
        UUID myUuid = getUUID();
        BlockPos deathPos = blockPosition();
        for (int i = 0; i < data.travellers.size(); i++) {
            if (data.travellers.get(i).uuid().equals(myUuid)) {
                TravellerWaypointData.RegisteredTraveller old = data.travellers.get(i);
                data.travellers.set(i, new TravellerWaypointData.RegisteredTraveller(
                        old.label(), old.uuid(), deathPos, true));
                data.setDirty();
                break;
            }
        }
    }

    // Called by TravellerActionHandler when the player closes the GUI
    void resetInteractionCooldown() { postInteractionCooldown = 0; }

    // ── Match flee visual speed to other workers (higher base MOVEMENT_SPEED needs lower multiplier) ──
    @Override
    protected double fleeNavigationSpeed() { return 0.84; }

    // 0.5 base × 0.6 = the workers' 0.3 walking pace — a calm evening stroll to the bed.
    @Override
    protected double sleepWalkSpeed() { return 0.6; }

    // ── Suppress "Idle" floating status — show sleeping/fleeing, hide idle clutter ──
    @Override
    protected Component floatingStatusOverride() {
        return state == WorkerState.IDLE ? Component.literal("") : null;
    }

    // ── Suppress zone requirement ──────────────────────────────────────────────
    @Override
    protected boolean isReadyToStart() { return false; }

    @Override
    protected boolean showZoneStatus() { return false; }

    // ── Abstract method implementations ───────────────────────────────────────
    @Override
    protected void onNeedsSatisfied() {}

    @Override
    public ZoneType getAcceptedZoneType() { return ZoneType.LUMBER; }

    @Override
    protected void handleJobTick(WorkerState currentState) {}

    @Override
    protected boolean hasRequiredTool() { return true; }

    @Override
    protected String getWorkerTypeName() { return "Traveller"; }

    // ── Goals ─────────────────────────────────────────────────────────────────
    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 8.0f));
        this.goalSelector.addGoal(2, new RandomLookAroundGoal(this));
    }

    // ── Right-click interaction ────────────────────────────────────────────────
    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (level().isClientSide() || hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.SUCCESS;
        }
        ServerPlayer serverPlayer = (ServerPlayer) player;

        // Ignore ZoneAssignmentTool
        if (player.getItemInHand(hand).getItem() instanceof ZoneAssignmentTool) {
            player.sendSystemMessage(Component.literal("§7The Traveller doesn't need a zone."));
            return InteractionResult.SUCCESS;
        }

        ServerLevel sl = (ServerLevel) level();
        TravellerWaypointData data = TravellerWaypointData.get(sl);

        // Refresh last-known position for this traveller if already registered.
        // Phase 1: exact UUID match (normal case — same session or loaded from NBT).
        // Phase 2: proximity match (handles kill+respawn where entity UUID changes).
        UUID myUuid = getUUID();
        boolean refreshedByUuid = false;
        for (int i = 0; i < data.travellers.size(); i++) {
            if (data.travellers.get(i).uuid().equals(myUuid)) {
                TravellerWaypointData.RegisteredTraveller old = data.travellers.get(i);
                data.travellers.set(i, new TravellerWaypointData.RegisteredTraveller(
                        old.label(), old.uuid(), blockPosition(), false));
                data.setDirty();
                refreshedByUuid = true;
                break;
            }
        }
        if (!refreshedByUuid) {
            // No UUID match — look for a registered entry near this Traveller (same village).
            // This re-anchors a stale entry after a kill+respawn UUID change.
            for (int i = 0; i < data.travellers.size(); i++) {
                TravellerWaypointData.RegisteredTraveller rt = data.travellers.get(i);
                if (rt.pos().distSqr(blockPosition()) < 128 * 128) {
                    data.travellers.set(i, new TravellerWaypointData.RegisteredTraveller(
                            rt.label(), myUuid, blockPosition(), false));
                    data.setDirty();
                    break;
                }
            }
        }

        // Check if player has a token
        boolean playerHasToken = false;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (player.getInventory().getItem(i).getItem() instanceof TravellerTokenItem) {
                playerHasToken = true;
                break;
            }
        }

        // Stop walking, turn whole body to face the player
        getNavigation().stop();
        double faceDx = player.getX() - getX();
        double faceDz = player.getZ() - getZ();
        float faceAngle = (float)(Math.toDegrees(Math.atan2(faceDz, faceDx))) - 90.0f;
        setYRot(faceAngle);
        setYHeadRot(faceAngle);
        setYBodyRot(faceAngle);
        postInteractionCooldown = 600; // 30 s — keep Traveller still while player uses the GUI

        // Collect all loaded Traveller entities for the LOCATE view
        List<OpenTravellerGuiPayload.LiveTraveller> liveTravellers = new ArrayList<>();
        AABB searchBox = getBoundingBox().inflate(1024, 256, 1024);
        for (TravellerEntity tv : sl.getEntitiesOfClass(TravellerEntity.class, searchBox)) {
            liveTravellers.add(new OpenTravellerGuiPayload.LiveTraveller(
                    tv.getUUID(), tv.getDisplayName().getString(), tv.blockPosition()));
        }

        OpenTravellerGuiPayload.sendToClient(serverPlayer,
                OpenTravellerGuiPayload.Mode.NPC, blockPosition(),
                myUuid, playerHasToken,
                data.customWaypoints, data.travellers, liveTravellers);

        return InteractionResult.CONSUME;
    }

    // ── Attributes ────────────────────────────────────────────────────────────
    public static AttributeSupplier.Builder createAttributes() {
        return BaseWorkerEntity.createAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.5);
    }

    // ── NBT persistence ───────────────────────────────────────────────────────
    @Override
    public void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        saveBlockPos(output, "SpawnPos", spawnPos);
        if (camelUUID != null) output.putString("CamelUUID", camelUUID.toString());
    }

    @Override
    public void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        BlockPos loaded = loadBlockPos(input, "SpawnPos");
        if (loaded != null) spawnPos = loaded;
        String uuidStr = input.getStringOr("CamelUUID", "");
        if (!uuidStr.isEmpty()) {
            try { camelUUID = UUID.fromString(uuidStr); }
            catch (IllegalArgumentException ignored) {}
        }
    }
}
