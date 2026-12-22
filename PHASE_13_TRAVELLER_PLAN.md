# Phase 13: Traveller NPC — Implementation Plan

> **For a fresh Claude Code session:** Read `CLAUDE.md`, `PATCHES.md`, and `documentation/` first, then implement this plan top-to-bottom. Each section builds on the previous.

---

## 1. What We Are Building

The **Traveller** is a permanent village-dwelling NPC entity with a camel companion. It is not a laborer. It wanders its home village, sells a **Traveller's Token** item for 1 emerald, and provides a named-position teleportation service to the player.

**Core behavior:**
- One Traveller spawns per village. If a village has no Traveller, one spawns the next night cycle.
- Right-click Traveller (no token) → pay 1 emerald → receive Token.
- Right-click Traveller (with token) OR right-click the Token anywhere → open waypoint GUI.
- Waypoints are **world-shared** (`SavedData`) — all players see the same list.
- Teleporting costs **2 emeralds** per trip (configurable).
- Animation: 60-tick client fade-to-black + ender particles → server teleport → fade back in.
- Flavor text on teleport: `"§6The Traveller found you and took you to your destination."`

**What NOT to do:**
- Do NOT give the Traveller food/salary/tool needs — suppress the needs system entirely.
- Do NOT assign the Traveller a zone — it wanders by radius from its spawn point.
- Do NOT implement KI-2 stuck detection for the Traveller (low-speed wander, not task navigation).

---

## 2. Existing Patterns (copy these exactly)

### Entity registration — `ModEntities.java`
```java
public static final Supplier<EntityType<TravellerEntity>> TRAVELLER =
    ENTITY_TYPES.registerEntityType("traveller",
        TravellerEntity::new, MobCategory.MISC);
```

### Item registration — `VillageLabor.java`
```java
// Token item (non-stackable)
public static final DeferredItem<TravellerTokenItem> TRAVELLER_TOKEN =
    ITEMS.registerItem("traveller_token",
        properties -> new TravellerTokenItem(properties.stacksTo(1)));

// Spawn egg
public static final DeferredItem<SpawnEggItem> TRAVELLER_SPAWN_EGG =
    ITEMS.registerItem("traveller_spawn_egg",
        properties -> new SpawnEggItem(properties.spawnEgg(ModEntities.TRAVELLER.get())));
```

### Attribute registration — in `registerAttributes` event handler in `VillageLabor.java`
```java
event.put(ModEntities.TRAVELLER.get(), TravellerEntity.createAttributes().build());
```

### Creative tab insertion — in `addCreative` event handler in `VillageLabor.java`
```java
// TOOLS_AND_UTILITIES tab — add after ZoneAssignmentTool
event.insertAfter(ModBlocks.ZONE_ASSIGNMENT_TOOL.asItem(),
    VillageLabor.TRAVELLER_TOKEN.get(), ..., CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);

// SPAWN_EGGS tab — add after Forester egg
event.insertAfter(VillageLabor.FORESTER_SPAWN_EGG.get(),
    VillageLabor.TRAVELLER_SPAWN_EGG.get(), ..., CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
```

### Renderer registration — `VillageLaborClient.java`
```java
event.registerEntityRenderer(ModEntities.TRAVELLER.get(),
    context -> new WorkerRenderer<>(context,
        new VillagerModel<>(context.bakeLayer(ModelLayers.VILLAGER)), "traveller"));
```

### Config addition — `Config.java` (inside the `ModConfigSpec.Builder` chain)
```java
BUILDER.push("traveller");
TELEPORT_COST_EMERALDS = BUILDER.comment("Emerald cost per teleport")
    .defineInRange("teleportCostEmeralds", 2, 1, 64);
SPAWN_CHECK_INTERVAL_TICKS = BUILDER.comment("Ticks between village spawn checks (24000 = 1 day)")
    .defineInRange("spawnCheckIntervalTicks", 24000, 1200, 96000);
WANDER_RADIUS = BUILDER.comment("Radius in blocks the Traveller wanders from its spawn point")
    .defineInRange("wanderRadius", 80, 16, 256);
BUILDER.pop();
```
Add public static fields near the others: `public static ModConfigSpec.IntValue TELEPORT_COST_EMERALDS, SPAWN_CHECK_INTERVAL_TICKS, WANDER_RADIUS;`

---

## 3. New Files

### 3.1 `TravellerEntity.java`
**Location:** `src/main/java/com/villagelabor/mod/TravellerEntity.java`
**Extends:** `BaseWorkerEntity`

```java
public class TravellerEntity extends BaseWorkerEntity {

    private BlockPos spawnPos = BlockPos.ZERO;
    private UUID camelUUID = null;

    public TravellerEntity(EntityType<? extends TravellerEntity> type, Level level) {
        super(type, level);
    }

    // --- Suppress all needs ---
    @Override
    protected boolean checkNeeds(ServerLevel level) { return true; }

    @Override
    public boolean hasValidZone() { return true; }

    @Override
    protected boolean checkChestsLinked() { return true; }

    // --- FSM: IDLE only wanders, no job states ---
    @Override
    protected void handleIdle() {
        if (level().isClientSide) return;
        // Pick a random target within wander radius of spawnPos
        int radius = Config.WANDER_RADIUS.get();
        int dx = random.nextInt(radius * 2) - radius;
        int dz = random.nextInt(radius * 2) - radius;
        BlockPos target = spawnPos.offset(dx, 0, dz);
        BlockPos surface = ((ServerLevel) level()).getHeightmapPos(
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, target);
        getNavigation().moveTo(surface.getX() + 0.5, surface.getY(), surface.getZ() + 0.5, 0.6);
    }

    // --- Camel companion ---
    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
                                        MobSpawnType spawnType, @Nullable SpawnGroupData spawnData) {
        spawnPos = blockPosition();
        if (!level.isClientSide()) {
            ServerLevel serverLevel = (ServerLevel) level.getLevel(); // cast if needed
            Camel camel = EntityType.CAMEL.create(serverLevel);
            if (camel != null) {
                camel.moveTo(getX(), getY(), getZ());
                serverLevel.addFreshEntity(camel);
                camel.setLeashedTo(this, true);
                camelUUID = camel.getUUID();
            }
        }
        return super.finalizeSpawn(level, difficulty, spawnType, spawnData);
    }

    // --- NBT persistence ---
    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putLong("SpawnPos", spawnPos.asLong());
        if (camelUUID != null) tag.putUUID("CamelUUID", camelUUID);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("SpawnPos")) spawnPos = BlockPos.of(tag.getLong("SpawnPos"));
        if (tag.hasUUID("CamelUUID")) camelUUID = tag.getUUID("CamelUUID");
    }

    @Override
    protected void registerGoals() {
        // Minimal goal set: wander + look at player + float in water
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new WaterAvoidingRandomStrollGoal(this, 0.6));
        this.goalSelector.addGoal(2, new LookAtPlayerGoal(this, Player.class, 8.0f));
        this.goalSelector.addGoal(3, new RandomLookAroundGoal(this));
    }

    // --- Right-click interaction ---
    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (level().isClientSide) return InteractionResult.SUCCESS;
        ServerPlayer serverPlayer = (ServerPlayer) player;

        boolean hasToken = player.getInventory().hasAnyMatching(
            stack -> stack.getItem() instanceof TravellerTokenItem);

        if (!hasToken) {
            // Check for emerald
            int emeraldSlot = player.getInventory().findSlotMatchingItem(new ItemStack(Items.EMERALD));
            if (emeraldSlot < 0) {
                player.sendSystemMessage(Component.literal(
                    "§7The Traveller needs §61 emerald§7 for a Token."));
            } else {
                player.getInventory().removeItemNoUpdate(emeraldSlot);
                player.getInventory().add(new ItemStack(VillageLabor.TRAVELLER_TOKEN.get()));
                player.sendSystemMessage(Component.literal("§aThe Traveller hands you a Token."));
            }
        } else {
            // Open waypoint GUI in NPC mode (includes "Register This Traveller" button)
            TravellerWaypointData data = TravellerWaypointData.get((ServerLevel) level());
            OpenTravellerGuiPayload.sendToClient(serverPlayer,
                OpenTravellerGuiPayload.Mode.NPC, blockPosition(),
                data.customWaypoints, data.travellers);
        }
        return InteractionResult.CONSUME;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return BaseWorkerEntity.createAttributes()
            .add(Attributes.MAX_HEALTH, 20.0)
            .add(Attributes.MOVEMENT_SPEED, 0.25);
    }
}
```

> **Note on `registerGoals()`:** `BaseWorkerEntity` likely defines `registerGoals()` with worker-specific goals. Override it completely in `TravellerEntity` to use only the four minimal goals listed above. Do not call `super.registerGoals()`.

---

### 3.2 `TravellerTokenItem.java`
**Location:** `src/main/java/com/villagelabor/mod/TravellerTokenItem.java`

```java
public class TravellerTokenItem extends Item {

    public TravellerTokenItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            TravellerWaypointData data = TravellerWaypointData.get((ServerLevel) level);
            OpenTravellerGuiPayload.sendToClient(serverPlayer,
                OpenTravellerGuiPayload.Mode.TOKEN, BlockPos.ZERO,
                data.customWaypoints, data.travellers);
        }
        return InteractionResultHolder.success(player.getItemInHand(hand));
    }
}
```

---

### 3.3 `TravellerWaypointData.java`
**Location:** `src/main/java/com/villagelabor/mod/TravellerWaypointData.java`

```java
public class TravellerWaypointData extends SavedData {

    public static final String KEY = "traveller_waypoints";

    public final List<NamedWaypoint> customWaypoints = new ArrayList<>();
    public final List<RegisteredTraveller> travellers  = new ArrayList<>();

    // --- Inner records ---
    public record NamedWaypoint(String name, BlockPos pos, String dimension) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("name", name);
            t.putLong("pos", pos.asLong());
            t.putString("dim", dimension);
            return t;
        }
        public static NamedWaypoint load(CompoundTag t) {
            return new NamedWaypoint(t.getString("name"),
                BlockPos.of(t.getLong("pos")), t.getString("dim"));
        }
    }

    public record RegisteredTraveller(String label, BlockPos pos) {
        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("label", label);
            t.putLong("pos", pos.asLong());
            return t;
        }
        public static RegisteredTraveller load(CompoundTag t) {
            return new RegisteredTraveller(t.getString("label"),
                BlockPos.of(t.getLong("pos")));
        }
    }

    // --- SavedData API ---
    public static TravellerWaypointData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(TravellerWaypointData::new, TravellerWaypointData::load, null),
            KEY);
    }

    private static TravellerWaypointData load(CompoundTag tag, HolderLookup.Provider provider) {
        TravellerWaypointData data = new TravellerWaypointData();
        ListTag wps = tag.getList("waypoints", Tag.TAG_COMPOUND);
        for (int i = 0; i < wps.size(); i++)
            data.customWaypoints.add(NamedWaypoint.load(wps.getCompound(i)));
        ListTag tvs = tag.getList("travellers", Tag.TAG_COMPOUND);
        for (int i = 0; i < tvs.size(); i++)
            data.travellers.add(RegisteredTraveller.load(tvs.getCompound(i)));
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        ListTag wps = new ListTag();
        customWaypoints.forEach(w -> wps.add(w.save()));
        tag.put("waypoints", wps);
        ListTag tvs = new ListTag();
        travellers.forEach(t -> tvs.add(t.save()));
        tag.put("travellers", tvs);
        return tag;
    }
}
```

---

### 3.4 Network Packets

NeoForge 26.1.x uses `CustomPacketPayload`. Register both in a `RegisterPayloadHandlersEvent` listener inside `VillageLabor.java`.

**`OpenTravellerGuiPayload.java`** (S→C — opens the GUI on the client):
```java
public record OpenTravellerGuiPayload(
    Mode mode,
    BlockPos npcPos,
    List<TravellerWaypointData.NamedWaypoint> waypoints,
    List<TravellerWaypointData.RegisteredTraveller> travellers
) implements CustomPacketPayload {

    public enum Mode { TOKEN, NPC, ANIMATE, FADE_IN }

    public static final Type<OpenTravellerGuiPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("village_labor", "open_traveller_gui"));

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    // encode/decode with RegistryFriendlyByteBuf — write mode ordinal, npcPos long,
    // then lists: write size as int, then each element's fields as string/long.

    public static void sendToClient(ServerPlayer player, Mode mode, BlockPos npcPos,
                                     List<TravellerWaypointData.NamedWaypoint> waypoints,
                                     List<TravellerWaypointData.RegisteredTraveller> travellers) {
        PacketDistributor.sendToPlayer(player,
            new OpenTravellerGuiPayload(mode, npcPos, waypoints, travellers));
    }

    // Convenience overload for ANIMATE / FADE_IN (no data needed)
    public static void sendToClient(ServerPlayer player, Mode mode) {
        sendToClient(player, mode, BlockPos.ZERO, List.of(), List.of());
    }
}
```

**`TravellerActionPayload.java`** (C→S — player actions in the GUI):
```java
public record TravellerActionPayload(
    ActionType type,
    String name,
    BlockPos pos,
    int index
) implements CustomPacketPayload {

    public enum ActionType { ADD_WAYPOINT, REMOVE_WAYPOINT, TELEPORT, REGISTER_TRAVELLER }

    public static final Type<TravellerActionPayload> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath("village_labor", "traveller_action"));

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    // encode/decode with RegistryFriendlyByteBuf
}
```

**Registering payloads** (in `VillageLabor.java`, add a new `@SubscribeEvent` on the mod bus):
```java
@SubscribeEvent
public static void registerPayloads(RegisterPayloadHandlersEvent event) {
    PayloadRegistrar registrar = event.registrar("1");
    registrar.playToClient(OpenTravellerGuiPayload.TYPE,
        OpenTravellerGuiPayload.STREAM_CODEC, VillageLaborClient::handleOpenTravellerGui);
    registrar.playToServer(TravellerActionPayload.TYPE,
        TravellerActionPayload.STREAM_CODEC, TravellerActionHandler::handle);
}
```

**Server-side action handler** — `TravellerActionHandler.java` (or inline in `VillageLabor`):
```java
public class TravellerActionHandler {
    public static void handle(TravellerActionPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            ServerPlayer player = (ServerPlayer) ctx.player();
            ServerLevel level = (ServerLevel) player.level();
            TravellerWaypointData data = TravellerWaypointData.get(level);

            switch (payload.type()) {
                case ADD_WAYPOINT -> {
                    data.customWaypoints.add(new TravellerWaypointData.NamedWaypoint(
                        payload.name(), payload.pos(),
                        level.dimension().location().toString()));
                    data.setDirty();
                    player.sendSystemMessage(Component.literal("§aWaypoint '" + payload.name() + "' saved."));
                }
                case REMOVE_WAYPOINT -> {
                    int idx = payload.index();
                    // index 0..travellers.size()-1 → travellers list
                    // index travellers.size()..end  → customWaypoints list
                    if (idx < data.travellers.size()) {
                        data.travellers.remove(idx);
                    } else {
                        int wpIdx = idx - data.travellers.size();
                        if (wpIdx < data.customWaypoints.size())
                            data.customWaypoints.remove(wpIdx);
                    }
                    data.setDirty();
                }
                case TELEPORT -> {
                    int cost = Config.TELEPORT_COST_EMERALDS.get();
                    ItemStack emerald = new ItemStack(Items.EMERALD);
                    if (!player.getInventory().contains(emerald)) {
                        player.sendSystemMessage(Component.literal(
                            "§cNot enough emeralds (need " + cost + ")."));
                        return;
                    }
                    // Deduct cost
                    for (int i = 0; i < cost; i++)
                        player.getInventory().removeItem(Items.EMERALD, 1, player.getInventory(), false);
                    // Schedule teleport after 60 ticks for animation
                    BlockPos dest = payload.pos();
                    level.getServer().tell(new TickTask(
                        level.getServer().getTickCount() + 60, () -> {
                            player.teleportTo(dest.getX() + 0.5, dest.getY(), dest.getZ() + 0.5);
                            player.sendSystemMessage(Component.literal(
                                "§6The Traveller found you and took you to your destination."));
                            OpenTravellerGuiPayload.sendToClient(player,
                                OpenTravellerGuiPayload.Mode.FADE_IN);
                        }));
                    // Trigger client fade-out animation
                    OpenTravellerGuiPayload.sendToClient(player, OpenTravellerGuiPayload.Mode.ANIMATE);
                }
                case REGISTER_TRAVELLER -> {
                    data.travellers.add(new TravellerWaypointData.RegisteredTraveller(
                        payload.name(), payload.pos()));
                    data.setDirty();
                    player.sendSystemMessage(Component.literal(
                        "§aTraveller location '" + payload.name() + "' registered."));
                }
            }
        });
    }
}
```

---

### 3.5 `TravellerScreen.java` (client-side only)
**Location:** `src/main/java/com/villagelabor/mod/client/TravellerScreen.java`
**Extends:** `Screen`

```
Views (enum): MAIN, WAYPOINTS, ADD, REMOVE

State fields:
  Mode mode              — TOKEN or NPC (drives whether "Register" button appears)
  BlockPos npcPos        — position of the NPC (for REGISTER_TRAVELLER)
  List<NamedWaypoint>   waypoints
  List<RegisteredTraveller> travellers
  View currentView
  EditBox nameInput      — shown only in ADD view
  int scrollOffset       — for WAYPOINTS and REMOVE views

Animation fields:
  float fadeAlpha        — 0.0 (transparent) to 1.0 (black)
  boolean fadingOut      — true during ANIMATE phase
  boolean fadingIn       — true during FADE_IN phase
  public static boolean pendingFadeIn  — set if FADE_IN arrives before screen exists
```

**`init()` — build widgets per view:**
- MAIN: three `Button` widgets centered on screen
- WAYPOINTS: two section headers + scrollable list of `Button` rows; "Register This Traveller" button if `mode == NPC`
- ADD: `EditBox` + `[Save]` button; displays current client position as static text
- REMOVE: combined list with `[Remove]` per row

**`render()` — called each frame:**
```java
@Override
public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    renderBackground(g, mouseX, mouseY, partialTick);
    super.render(g, mouseX, mouseY, partialTick);
    // Draw fade overlay
    if (fadeAlpha > 0f) {
        int alpha = Math.min(255, (int)(fadeAlpha * 255));
        g.fill(0, 0, width, height, (alpha << 24));
    }
    // Advance animation
    if (fadingOut) { fadeAlpha = Math.min(1f, fadeAlpha + 1f/60f); }
    if (fadingIn)  { fadeAlpha = Math.max(0f, fadeAlpha - 1f/30f); if (fadeAlpha <= 0f) fadingIn = false; }
}

public void startFadeOut() { fadingOut = true; fadingIn = false; }
public void startFadeIn()  { fadingOut = false; fadingIn = true; }
```

**Teleport button click:**
```java
// In WAYPOINTS view, clicking [Teleport] on a combined entry (travellers first, then waypoints):
BlockPos dest = isTravellerEntry ? travellers.get(idx).pos() : waypoints.get(idx).pos();
Minecraft.getInstance().player.connection.sendPacket(
    new ServerboundCustomPayloadPacket(new TravellerActionPayload(
        TravellerActionPayload.ActionType.TELEPORT, "", dest, 0)));
// Or use PacketDistributor.sendToServer()
```

**Register button click (NPC mode only):**
```java
String label = "Traveller @ " + npcPos.getX() + "," + npcPos.getZ();
PacketDistributor.sendToServer(new TravellerActionPayload(
    TravellerActionPayload.ActionType.REGISTER_TRAVELLER, label, npcPos, 0));
```

**Client handler** (in `VillageLaborClient.java`):
```java
public static void handleOpenTravellerGui(OpenTravellerGuiPayload payload, IPayloadContext ctx) {
    ctx.enqueueWork(() -> {
        Minecraft mc = Minecraft.getInstance();
        switch (payload.mode()) {
            case TOKEN, NPC -> mc.setScreen(new TravellerScreen(
                payload.mode(), payload.npcPos(), payload.waypoints(), payload.travellers()));
            case ANIMATE -> {
                if (mc.screen instanceof TravellerScreen s) s.startFadeOut();
                // else player has no screen open — effect plays but screen isn't visible
            }
            case FADE_IN -> {
                if (mc.screen instanceof TravellerScreen s) s.startFadeIn();
                else TravellerScreen.pendingFadeIn = true;
            }
        }
    });
}
```

---

### 3.6 `TravellerSpawnHandler.java`
**Location:** `src/main/java/com/villagelabor/mod/TravellerSpawnHandler.java`

Registered on the **game event bus** (`Mod.EventBusSubscriber.Bus.GAME`).

```java
@Mod.EventBusSubscriber(modid = VillageLabor.MOD_ID, bus = Mod.EventBusSubscriber.Bus.GAME)
public class TravellerSpawnHandler {

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!level.dimension().equals(Level.OVERWORLD)) return;
        long interval = Config.SPAWN_CHECK_INTERVAL_TICKS.get();
        if (level.getGameTime() % interval != 0) return;

        // Collect existing Traveller positions
        List<BlockPos> existingTravellers = level
            .getEntitiesOfClass(TravellerEntity.class, new AABB(
                level.getWorldBorder().getMinX(), level.getMinBuildHeight(),
                level.getWorldBorder().getMinZ(),
                level.getWorldBorder().getMaxX(), level.getMaxBuildHeight(),
                level.getWorldBorder().getMaxZ()))
            .stream().map(Entity::blockPosition).toList();

        // Scan for village meeting points (village bells)
        PoiManager poi = level.getPoiManager();
        poi.getInRange(
            holder -> holder.is(PoiTypes.MEETING),
            BlockPos.ZERO,  // search around world center — adjust if needed
            4096,
            PoiManager.Occupancy.ANY
        ).forEach(poiRecord -> {
            BlockPos bellPos = poiRecord.getPos();
            boolean hasTraveller = existingTravellers.stream()
                .anyMatch(p -> p.distSqr(bellPos) < 64 * 64);
            if (!hasTraveller) {
                BlockPos spawnPos = findSurface(level, bellPos);
                if (spawnPos != null) {
                    TravellerEntity traveller = ModEntities.TRAVELLER.get().create(level);
                    if (traveller != null) {
                        traveller.moveTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5);
                        traveller.finalizeSpawn(level, level.getCurrentDifficultyAt(spawnPos),
                            MobSpawnType.EVENT, null);
                        level.addFreshEntity(traveller);
                        VillageLabor.LOGGER.info("[Traveller] Spawned at {} (village bell at {})", spawnPos, bellPos);
                    }
                }
            }
        });
    }

    private static BlockPos findSurface(ServerLevel level, BlockPos center) {
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                BlockPos candidate = level.getHeightmapPos(
                    Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, center.offset(dx, 0, dz));
                BlockPos below = candidate.below();
                if (level.getBlockState(candidate).isAir()
                    && level.getBlockState(below).isSolid()) {
                    return candidate;
                }
            }
        }
        return null;
    }
}
```

---

## 4. Assets Required

### Create these files:

**`src/main/resources/assets/village_labor/textures/entity/traveller.png`**
— 64×64 villager-proportioned skin. Use any placeholder (copy `lumberjack.png`) until final art is ready.

**`src/main/resources/assets/village_labor/textures/item/traveller_token.png`**
— 16×16 item icon.

**`src/main/resources/assets/village_labor/models/item/traveller_token.json`**
```json
{
  "parent": "minecraft:item/generated",
  "textures": { "layer0": "village_labor:item/traveller_token" }
}
```

**`src/main/resources/assets/village_labor/items/traveller_token.json`**
```json
{ "model": { "type": "minecraft:model", "model": "village_labor:item/traveller_token" } }
```

**`src/main/resources/assets/village_labor/models/item/traveller_spawn_egg.json`**
```json
{ "parent": "minecraft:item/template_spawn_egg" }
```

**`src/main/resources/assets/village_labor/items/traveller_spawn_egg.json`**
```json
{ "model": { "type": "minecraft:model", "model": "village_labor:item/traveller_spawn_egg" } }
```

### Add to `src/main/resources/assets/village_labor/lang/en_us.json`:
```json
"entity.village_labor.traveller": "Traveller",
"item.village_labor.traveller_token": "Traveller's Token",
"item.village_labor.traveller_spawn_egg": "Traveller Spawn Egg",
"gui.village_labor.traveller.title": "Traveller's Map",
"gui.village_labor.traveller.existing": "Existing Waypoints",
"gui.village_labor.traveller.add": "Add Current Location",
"gui.village_labor.traveller.remove": "Remove a Waypoint",
"gui.village_labor.traveller.traveller_locations": "Traveller Locations",
"gui.village_labor.traveller.my_waypoints": "My Waypoints",
"gui.village_labor.traveller.register": "Register This Traveller",
"gui.village_labor.traveller.teleport": "Teleport",
"gui.village_labor.traveller.save": "Save",
"gui.village_labor.traveller.name_prompt": "Enter a name...",
"chat.village_labor.traveller.arrived": "The Traveller found you and took you to your destination.",
"chat.village_labor.traveller.not_enough_emeralds": "Not enough emeralds.",
"chat.village_labor.traveller.token_received": "The Traveller hands you a Token.",
"chat.village_labor.traveller.token_cost": "The Traveller needs 1 emerald for a Token."
```

---

## 5. Registration Checklist (do in this order)

1. **`ModEntities.java`** — add `TRAVELLER` `Supplier<EntityType<TravellerEntity>>`
2. **`VillageLabor.java`** — add `TRAVELLER_TOKEN` + `TRAVELLER_SPAWN_EGG` items; add attributes in `registerAttributes`; add to creative tabs in `addCreative`; add `RegisterPayloadHandlersEvent` listener
3. **`VillageLaborClient.java`** — register renderer for `TRAVELLER`; add `handleOpenTravellerGui` handler
4. **`Config.java`** — add `[traveller]` config block with 3 fields
5. **`en_us.json`** — add all language keys
6. **Assets** — create all JSON and PNG files listed above

---

## 6. Verification Steps

Run in this order. Fix before moving on.

1. **Gradle build** — confirm no compile errors before testing in-game.
2. **Spawn in creative** — use the Traveller Spawn Egg. Confirm entity appears with a leashed Camel.
3. **Village spawn** — find a vanilla village, wait one night cycle → confirm Traveller spawns near the village bell.
4. **Token purchase** — right-click Traveller with no token, no emerald → chat message. Add emerald → right-click again → 1 emerald deducted, Token in inventory.
5. **NPC GUI** — right-click Traveller with Token → GUI opens, "Register This Traveller" button visible.
6. **Register Traveller** — click Register → close GUI → right-click Token → Existing Waypoints → Traveller Locations → entry present.
7. **Add waypoint** — click Add Current Location → type name → Save → verify in My Waypoints.
8. **Teleport** — click Teleport on any waypoint with 2 emeralds → screen fades → player teleports → chat message → screen fades back in → emeralds deducted.
9. **Insufficient emeralds** — attempt teleport with 0 emeralds → error message, no teleport.
10. **World reload** — quit and reload → verify all waypoints persist; Token still works.
11. **Kill camel** — camel drops leash item; Traveller continues wandering alone.
12. **Second village** — find second village; second Traveller spawns independently; same waypoint list visible.
13. **Log check** — `logs/latest.log` should show spawn messages and no errors.

---

## 7. PATCHES.md Update Format

Add `## Phase 13: Traveller NPC` with `### New Features` and `### Bug Fixes` sub-sections as work progresses:

```markdown
## Phase 13: Traveller NPC

### New Features
- **TravellerEntity** — Permanent village NPC extending BaseWorkerEntity; wanders village with configurable radius; needs system suppressed; spawns with a leashed vanilla Camel companion.
- **TravellerTokenItem** — Non-stackable item sold by the Traveller NPC for 1 emerald; right-click opens the waypoint GUI.
- **TravellerWaypointData** — World-level SavedData storing named waypoints and registered Traveller locations; world-shared across all players; persists across world reloads.
- **TravellerScreen** — Custom NeoForge Screen with three views (waypoints, add, remove); 60-tick fade animation; teleport costs configurable emeralds.
- **TravellerSpawnHandler** — LevelTickEvent-based village scan using PoiManager (MEETING POI); spawns one Traveller per village if none present within 64 blocks.
- **Network packets** — OpenTravellerGuiPayload (S→C) and TravellerActionPayload (C→S); first use of NeoForge CustomPacketPayload in this mod.
- **Config: [traveller]** — teleportCostEmeralds (default 2), spawnCheckIntervalTicks (default 24000), wanderRadius (default 80).
```

---

## 8. Doc Updates at Phase Completion

All five docs per `CLAUDE.md` rule 9:

- **`PATCHES.md`** — already kept current; confirm nothing missed
- **`CLAUDE.md`** — roadmap ✅, section 5.1 (add TravellerEntity), section 5.4 (add TravellerTokenItem), section 7 (add Traveller description), section 15 (update quick-reference counts)
- **`README.md`** — roadmap ✅, Worker Types table (add Traveller row), Technical Architecture (update entity hierarchy and state list)
- **`documentation/workers/traveller.md`** (new file), `documentation/registry/registry-reference.md`, `documentation/architecture/state-machine.md`, register in `documentation/README.md`
- **`documentation/portfolio/cv-framing.md`** — update entity/item counts, add NPC + teleportation + custom packets as talking points

---

## 9. Known Issues / Deferred (do not implement in Phase 13)

- **KI-2** (universal stuck navigation) — tracked in `CLAUDE.md §16`; apply after Phase 13 or in a dedicated session
- Traveller camel respawn on death — deliberately not implemented; losing the camel is a consequence of not defending the village
- Per-player waypoint privacy — all waypoints are world-shared by design; per-player filtering is a V2 consideration
