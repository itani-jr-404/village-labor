package com.villagelabor.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * Phase 14 — Agent NPC. Permanent village merchant (one per village, spawned at dawn
 * by {@link AgentSpawnHandler}). Right-click opens the vanilla villager trade screen
 * selling this mod's items for emeralds — with one client-side twist: the left offer
 * list is grouped into collapsible categories (see {@link AgentTradeScreen}, swapped
 * in via {@link AgentTradeMarkerPayload} + ScreenEvent.Opening). All purchase logic
 * (slots, arrow, emerald deduction, sounds) is untouched vanilla {@code MerchantMenu}.
 *
 * Prices come from the agent.price.* config section; every trade has infinite stock
 * and grants no XP. Needs system is fully suppressed (Traveller pattern): no food,
 * salary, tool, or zone. Wanders its home village by day within agent.wanderRadius;
 * stands beside the nearest bed at night (cosmetic, never occupies it); flees
 * hostiles except while a customer is trading (vanilla merchants stand their ground).
 */
public class AgentEntity extends BaseWorkerEntity implements Merchant {

    // ── Trade catalog ─────────────────────────────────────────────────────────
    public enum Category {
        SPAWN_EGGS("Spawn Eggs"),
        BLOCKS("Blocks"),
        TOOLS("Tools");

        private final String label;
        Category(String label) { this.label = label; }
        public String label() { return label; }
    }

    public record CatalogEntry(ItemLike item, ModConfigSpec.IntValue price, Category category) {}

    /** What the Agent sells, at what config-driven price. Order = offer order in the GUI. */
    static List<CatalogEntry> catalog() {
        List<CatalogEntry> c = new ArrayList<>();
        c.add(new CatalogEntry(VillageLabor.LUMBERJACK_SPAWN_EGG.get(), Config.PRICE_LUMBERJACK_SPAWN_EGG, Category.SPAWN_EGGS));
        c.add(new CatalogEntry(VillageLabor.MINER_SPAWN_EGG.get(),      Config.PRICE_MINER_SPAWN_EGG,      Category.SPAWN_EGGS));
        c.add(new CatalogEntry(VillageLabor.SORTER_SPAWN_EGG.get(),     Config.PRICE_SORTER_SPAWN_EGG,     Category.SPAWN_EGGS));
        c.add(new CatalogEntry(VillageLabor.FORESTER_SPAWN_EGG.get(),   Config.PRICE_FORESTER_SPAWN_EGG,   Category.SPAWN_EGGS));
        c.add(new CatalogEntry(VillageLabor.TRAVELLER_SPAWN_EGG.get(),  Config.PRICE_TRAVELLER_SPAWN_EGG,  Category.SPAWN_EGGS));
        c.add(new CatalogEntry(ModBlocks.WORKER_CHEST_ITEM.get(),       Config.PRICE_WORKER_CHEST,         Category.BLOCKS));
        c.add(new CatalogEntry(ModBlocks.SALARY_CHEST_ITEM.get(),       Config.PRICE_SALARY_CHEST,         Category.BLOCKS));
        c.add(new CatalogEntry(ModBlocks.DEPOSIT_CHEST_ITEM.get(),      Config.PRICE_DEPOSIT_CHEST,        Category.BLOCKS));
        c.add(new CatalogEntry(ModBlocks.DESTINATION_CHEST_ITEM.get(),  Config.PRICE_DESTINATION_CHEST,    Category.BLOCKS));
        c.add(new CatalogEntry(ModBlocks.ZONE_MARKER_ITEM.get(),        Config.PRICE_ZONE_MARKER,          Category.BLOCKS));
        c.add(new CatalogEntry(ModBlocks.RESOURCE_NODE_ITEM.get(),      Config.PRICE_RESOURCE_NODE,        Category.BLOCKS));
        c.add(new CatalogEntry(ModBlocks.SORTER_STATION_ITEM.get(),     Config.PRICE_SORTER_STATION,       Category.BLOCKS));
        c.add(new CatalogEntry(ModBlocks.ZONE_ASSIGNMENT_TOOL.get(),    Config.PRICE_ZONE_ASSIGNMENT_TOOL, Category.TOOLS));
        return c;
    }

    // ── State ─────────────────────────────────────────────────────────────────
    BlockPos spawnPos = BlockPos.ZERO; // package-private: set by AgentSpawnHandler on programmatic spawn
    private int agentTick = 0;
    private BlockPos bedSpot = null;      // nightly cache: spot beside the nearest bed (cosmetic sleep)
    private boolean bedSearchDone = false; // one POI search per night, even when no bed exists

    private Player tradingPlayer = null;
    private MerchantOffers offers = null; // transient — rebuilt from config, never saved

    public AgentEntity(EntityType<? extends AgentEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired(); // permanent village NPC — never despawn naturally
    }

    // ── Suppress all needs ────────────────────────────────────────────────────
    @Override
    protected void perTickLogic() {
        ticksSinceLastSalaryPay = 0;
        ticksSinceLastFood = 0;
        agentTick++;

        if (level().isClientSide()) return; // all logic below is server-only

        // Initialize spawnPos from current position if not set (e.g. spawned via spawn egg)
        if (spawnPos.equals(BlockPos.ZERO)) {
            spawnPos = blockPosition();
        }

        // Safety net, mirroring vanilla TradeWithPlayerGoal: if the trading player died,
        // disconnected, or walked >4 blocks away, release the trade lock. (The normal
        // release path is MerchantMenu.removed() → setTradingPlayer(null) on GUI close.)
        if (isTrading() && (!tradingPlayer.isAlive() || tradingPlayer.isRemoved()
                || distanceToSqr(tradingPlayer) > 16.0)) {
            setTradingPlayer(null);
        }

        // Reset the nightly bed cache at dawn so the next night searches fresh
        if (!level().isDarkOutside() && (bedSpot != null || bedSearchDone)) {
            bedSpot = null;
            bedSearchDone = false;
        }

        // Wander every ~9 seconds when idle and daytime, but not while a player is trading.
        // Vanilla parity: the menu closing releases isTrading() immediately, so the Agent
        // resumes wandering within at most one wander pulse — no long post-GUI freeze.
        if (state == WorkerState.IDLE && !level().isDarkOutside()
                && getNavigation().isDone() && agentTick % 180 == 0
                && !isTrading()) {
            wander();
        }
    }

    private void wander() {
        // Steps of up to 10 blocks from current position, clamped to wanderRadius around spawnPos.
        int dx = random.nextInt(21) - 10; // −10 to +10
        int dz = random.nextInt(21) - 10;
        int rawX = getBlockX() + dx;
        int rawZ = getBlockZ() + dz;

        int r = Config.AGENT_WANDER_RADIUS.get();
        int tx = Math.max(spawnPos.getX() - r, Math.min(spawnPos.getX() + r, rawX));
        int tz = Math.max(spawnPos.getZ() - r, Math.min(spawnPos.getZ() + r, rawZ));

        ServerLevel sl = (ServerLevel) level();
        BlockPos surface = sl.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, new BlockPos(tx, 0, tz));
        getNavigation().moveTo(surface.getX() + 0.5, (double) surface.getY(), surface.getZ() + 0.5, 0.6);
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

    // ── Death — mark as dead in SavedData ────────────────────────────────────
    @Override
    public void die(DamageSource cause) {
        super.die(cause);
        setTradingPlayer(null);
        if (level().isClientSide()) return;
        AgentSavedData.get((ServerLevel) level()).markDead(getUUID(), blockPosition());
    }

    // ── Match flee visual speed to other workers (higher base MOVEMENT_SPEED needs lower multiplier) ──
    @Override
    protected double fleeNavigationSpeed() { return 0.84; }

    // 0.5 base × 0.6 = the workers' 0.3 walking pace — a calm evening stroll to the bed.
    @Override
    protected double sleepWalkSpeed() { return 0.6; }

    // Vanilla parity: TradeWithPlayerGoal holds the MOVE flag, so vanilla merchants stand
    // their ground (and keep the menu open) while trading even if a hostile approaches.
    @Override
    protected boolean shouldFlee() { return !isTrading(); }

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
    protected String getWorkerTypeName() { return "Agent"; }

    // ── Goals ─────────────────────────────────────────────────────────────────
    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 8.0f));
        this.goalSelector.addGoal(2, new RandomLookAroundGoal(this));
    }

    // ── Right-click interaction — open the vanilla trade screen ───────────────
    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (level().isClientSide() || hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.SUCCESS;
        }

        // Ignore ZoneAssignmentTool
        if (player.getItemInHand(hand).getItem() instanceof ZoneAssignmentTool) {
            player.sendSystemMessage(Component.literal("§7The Agent doesn't need a zone."));
            return InteractionResult.SUCCESS;
        }

        // One customer at a time — the trade screen closes back to setTradingPlayer(null)
        if (!isAlive() || isTrading()) {
            return InteractionResult.CONSUME;
        }

        // Refresh SavedData registration (uuid + current pos — re-anchors after kill+respawn)
        AgentSavedData.get((ServerLevel) level()).registerOrUpdate(getUUID(), blockPosition());

        // Stop walking, turn whole body to face the player
        getNavigation().stop();
        double faceDx = player.getX() - getX();
        double faceDz = player.getZ() - getZ();
        float faceAngle = (float) (Math.toDegrees(Math.atan2(faceDz, faceDx))) - 90.0f;
        setYRot(faceAngle);
        setYHeadRot(faceAngle);
        setYBodyRot(faceAngle);

        offers = buildOffers(); // rebuild every open so config price edits apply

        // Tell the client the NEXT merchant screen belongs to the Agent, so it swaps in
        // AgentTradeScreen (categorized offer list). Must be sent before openTradingScreen.
        PacketDistributor.sendToPlayer((ServerPlayer) player, new AgentTradeMarkerPayload());
        setTradingPlayer(player);
        openTradingScreen(player, getDisplayName(), 1);
        return InteractionResult.CONSUME;
    }

    // ── Trade offers — catalog order, grouped by category ─────────────────────
    private MerchantOffers buildOffers() {
        MerchantOffers built = new MerchantOffers();
        for (CatalogEntry ce : catalog()) {
            // Infinite stock (maxUses = MAX_VALUE), 0 merchant XP, no demand-based price drift
            built.add(new MerchantOffer(
                    new ItemCost(Items.EMERALD, ce.price().get()),
                    new ItemStack(ce.item()),
                    Integer.MAX_VALUE, 0, 0.0f));
        }
        return built;
    }

    // ── Merchant implementation ───────────────────────────────────────────────
    @Override
    public void setTradingPlayer(Player player) { this.tradingPlayer = player; }

    @Override
    public Player getTradingPlayer() { return tradingPlayer; }

    public boolean isTrading() { return tradingPlayer != null; }

    @Override
    public MerchantOffers getOffers() {
        if (offers == null) offers = buildOffers();
        return offers;
    }

    @Override
    public void overrideOffers(MerchantOffers offers) {} // catalog is config-driven only

    @Override
    public void notifyTrade(MerchantOffer offer) {
        // MerchantMenu.playTradeSound() uses Level.playLocalSound(), a server-side
        // no-op — the sound must be broadcast explicitly from here.
        playVoice(getNotifyTradeSound());
        VillageLabor.LOGGER.info("{}Sold {} for {} emerald(s).", tag(),
                offer.getResult().getHoverName().getString(), offer.getCostA().getCount());
    }

    @Override
    public void notifyTradeUpdated(ItemStack itemStack) {}

    @Override
    public int getVillagerXp() { return 0; }

    @Override
    public void overrideXp(int xp) {}

    @Override
    public boolean showProgressBar() { return false; } // no villager level/XP bar

    @Override
    public SoundEvent getNotifyTradeSound() { return SoundEvents.VILLAGER_YES; }

    @Override
    public boolean isClientSide() { return level().isClientSide(); }

    @Override
    public boolean stillValid(Player player) {
        return getTradingPlayer() == player && isAlive() && player.isWithinEntityInteractionRange(this, 4.0);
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
    }

    @Override
    public void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        BlockPos loaded = loadBlockPos(input, "SpawnPos");
        if (loaded != null) spawnPos = loaded;
    }
}
