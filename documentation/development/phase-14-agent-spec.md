# Phase 14 — Agent NPC: Implementation Spec

> **Purpose of this document:** complete, self-contained implementation plan for Phase 14.
> If a session runs out of context mid-phase, a fresh session reads this file and resumes
> from the **Progress Checklist** below. Every design decision here was confirmed with the
> user on 2026-07-12 — do not re-ask.

---

## Progress Checklist (update as you go)

- [x] 1. `Config.java` — add `agent` section (2 behaviour keys + 13 price keys)
- [x] 2. `AgentSavedData.java` — new SavedData for one-per-village tracking
- [x] 3. `AgentEntity.java` — new entity (BaseWorkerEntity + Merchant)
- [x] 4. `AgentSpawnHandler.java` — dawn spawn, reuse Traveller village detection
- [x] 5. `TravellerSpawnHandler.java` — extracted `findVillageCentres()` + `findSurface()` static helpers (shared with AgentSpawnHandler)
- [x] 6. `ModEntities.java` — register `AGENT`
- [x] 7. `VillageLabor.java` — attributes, `agent_spawn_egg`, creative tab
- [x] 8. `VillageLaborClient.java` — `AgentRenderer` (miner texture placeholder)
- [x] 9. Resources — `items/agent_spawn_egg.json`, `models/item/agent_spawn_egg.json`, lang entries
- [x] 10. Build passes (`gradlew compileJava` or `build`)
- [x] 11. `PATCHES.md` — Phase 14 bullets
- [ ] 12. Test steps written for user; **user confirms in-game tests pass**

### Session 2 additions (2026-07-12, after first in-game trial)

- [x] S2-1. Bug fix: Agent frozen 30–39 s after trading (timed cooldown removed; `isTrading()` + `MerchantMenu.removed()` release — **superseded by S2-3**, which restores the cooldown with a CLOSE_GUI reset)
- [x] S2-2. Bed-adjacent night idling (Traveller + Agent): base `sleepHomePos()`/`sleepHomeName()` hooks in `BaseWorkerEntity` (default = WorkerChest, so workers unchanged); NPCs lazily find the nearest bed POI (`PoiTypes.HOME`, `Occupancy.ANY`) within 48 blocks of `spawnPos` at dusk via new `BaseWorkerEntity.findBedStandSpot()` (stand on an adjacent air-over-solid tile — never occupy the bed), cached per night, cleared at dawn. No bed → stand in place (previous behaviour).
- [x] S2-3. **Categorized offer list inside the vanilla trade screen** (final approach — an earlier fully-custom panel GUI was built and then discarded at the user's request; the categories must live INSIDE the vanilla screen's left offer list). Server side is plain vanilla: `AgentEntity implements Merchant`, `buildOffers()` from the config-driven catalog, `openTradingScreen`; `MerchantMenu` handles purchases, and its `playTradeSound()` plays the Agent's `getNotifyTradeSound()` (`VILLAGER_YES` — the requested "happy trade" sound) automatically. Client side: `AgentTradeScreen extends AbstractContainerScreen<MerchantMenu>`, adapted from vanilla `MerchantScreen` (same villager.png, slot/arrow/scrollbar geometry; progress bar / out-of-stock / discount rendering omitted), with a row model mixing collapsible category headers (▶/▼, derived from result item type: SpawnEggItem/BlockItem/other) and offer rows that select trades vanilla-style (`setSelectionHint` + `tryMoveItems` + `ServerboundSelectTradePacket` with the TRUE offers index, so collapsing never breaks purchases). Swap-in mechanism: `AgentTradeMarkerPayload` (S→C, empty, sent immediately before `openTradingScreen`) sets a client flag consumed by a `ScreenEvent.Opening` listener in `VillageLaborClient` that replaces the opening `MerchantScreen` with `AgentTradeScreen` (same menu instance). Vanilla villagers unaffected. Freeze fix retained via `isTrading()` + `MerchantMenu.removed()` + the TradeWithPlayerGoal-style safety net; `shouldFlee()` = `!isTrading()`.
- [x] S2-4. Build passes; PATCHES.md updated — awaiting user retest
- [ ] 13. On confirmation: update `CLAUDE.md`, `README.md`, `documentation/` (new `workers/agent.md`, registry-reference, docs README index), `portfolio/cv-framing.md`

---

## 1. Locked Design Decisions (confirmed with user — do not re-ask)

| Decision | Value |
|---|---|
| What it is | Village-roaming merchant NPC. Right-click → **vanilla villager trade screen** selling only this mod's items for emeralds. |
| Catalog | 5 spawn eggs (Lumberjack, Miner, Sorter, Forester, Traveller) @ 2 💚, 7 blocks @ 3 💚, Zone Assignment Tool @ 1 💚. **Traveller's Token is NOT sold** (Traveller-exclusive). |
| Trade direction | **Sell only** (emeralds → items). No buy-back. |
| Stock | **Infinite** (`maxUses = Integer.MAX_VALUE`), no restock mechanic, 0 trade XP. |
| Prices | **Per-item** TOML config keys under `agent.price.*`. Currency hardcoded emerald for now (diamond/netherite later). |
| Lifecycle | **Mirrors Traveller**: one per village (≥3 beds in 128 blocks), spawns at dawn, killable, respawns next dawn, flees hostiles, idles at night, never despawns. No camel. |
| Visuals | Reuses **miner** entity texture (`textures/entity/miner.png`) and **miner spawn-egg** item texture as placeholders. User will supply custom UV + egg art later. |
| Architecture | `AgentEntity extends BaseWorkerEntity implements Merchant`. No custom GUI, no custom packets — vanilla trading handles menu + sync. |

---

## 2. Verified API Surface (NeoForge 26.1.2, from decompiled `sources.jar`)

Extracted from `build/neoform/neoFormJoined26.1.2-1/sources.jar`, package `net.minecraft.world.item.trading`:

```java
public interface Merchant {
    void setTradingPlayer(@Nullable Player player);
    @Nullable Player getTradingPlayer();
    MerchantOffers getOffers();
    void overrideOffers(MerchantOffers offers);
    void notifyTrade(MerchantOffer offer);
    void notifyTradeUpdated(ItemStack itemStack);
    int getVillagerXp();
    void overrideXp(int xp);
    boolean showProgressBar();
    SoundEvent getNotifyTradeSound();
    default boolean canRestock() { return false; }
    default void openTradingScreen(Player player, Component title, int level) { /* opens MerchantMenu + sends offers */ }
    boolean isClientSide();
    boolean stillValid(Player player);
}
```

- `MerchantOffers` is an `ArrayList<MerchantOffer>` subtype with a no-arg constructor.
- Offer constructor to use: `new MerchantOffer(ItemCost buy, ItemStack result, int maxUses, int xp, float priceMultiplier)`.
- Cost constructor: `new ItemCost(ItemLike item, int count)` — e.g. `new ItemCost(Items.EMERALD, 3)`.
- `openTradingScreen(player, getDisplayName(), 1)` is a **default method** — call it from `mobInteract`, done. It opens `MerchantMenu` via `SimpleMenuProvider` and sends offers itself. With `showProgressBar() == false` the level/XP bar is hidden (WanderingTrader pattern).
- `MerchantMenu.removed()` calls `merchant.setTradingPlayer(null)` automatically on GUI close — no close packet needed.
- `stillValid(Player)`: use the AbstractVillager pattern — trading player identity + alive + within interaction range (verify exact vanilla expression, likely `player.canInteractWithEntity(this, 4)`).

**Existing machinery to mirror (from TravellerEntity/TravellerSpawnHandler):**
- Needs suppression: zero `ticksSinceLastSalaryPay`/`ticksSinceLastFood` in `perTickLogic()`; `isReadyToStart()` → false; `hasRequiredTool()` → true; empty job hooks. Copy Traveller's exact set of overrides.
- Manual wander: in `perTickLogic()` when `state == IDLE`, daytime, nav done, every 180 ticks, no interaction cooldown → random ±10 step clamped to `wanderRadius` around `spawnPos`, surface-snapped via `Heightmap.MOTION_BLOCKING_NO_LEAVES`, speed 0.6.
- Attributes: `BaseWorkerEntity.createAttributes()` + `MOVEMENT_SPEED 0.5`; `fleeNavigationSpeed()` override 0.84.
- Goals: `FloatGoal`, `LookAtPlayerGoal(Player.class, 8f)`, `RandomLookAroundGoal` (priorities 0/1/2).
- Village detection: `PoiTypes.HOME`, `poi.getInRange(..., playerPos, 128, Occupancy.ANY)`, ≥3 beds = village, centre = bed centroid, dedup by 64-block grid key. (`PoiTypes.MEETING` is NOT registered in 26.1.2 — do not use bells.)
- NBT: `ValueOutput`/`ValueInput` API (`getIntOr` etc.), **not** CompoundTag. See `documentation/development/api-notes.md`.
- Entity registration: `ModEntities.ENTITY_TYPES.registerEntityType("agent", AgentEntity::new, MobCategory.MISC)`; attributes via `EntityAttributeCreationEvent` in `VillageLabor.registerAttributes()`.
- Spawn egg: `VillageLabor.ITEMS.registerItem("agent_spawn_egg", props -> new SpawnEggItem(props.spawnEgg(ModEntities.AGENT.get())))` + `CreativeModeTabs.SPAWN_EGGS` insert in `addCreative()`.

---

## 3. New File: `Config.java` additions (step 1)

Inside the existing `static {}` builder block, after the `traveller` section, add:

```
BUILDER.push("agent");
  AGENT_SPAWN_CHECK_INTERVAL_TICKS  defineInRange("spawnCheckIntervalTicks", 24000, 0, Integer.MAX_VALUE)
  AGENT_WANDER_RADIUS               defineInRange("wanderRadius", 20, 4, 64)
  BUILDER.push("price");
    PRICE_LUMBERJACK_SPAWN_EGG      defineInRange("lumberjackSpawnEgg", 2, 1, 64)
    PRICE_MINER_SPAWN_EGG           defineInRange("minerSpawnEgg", 2, 1, 64)
    PRICE_SORTER_SPAWN_EGG          defineInRange("sorterSpawnEgg", 2, 1, 64)
    PRICE_FORESTER_SPAWN_EGG        defineInRange("foresterSpawnEgg", 2, 1, 64)
    PRICE_TRAVELLER_SPAWN_EGG       defineInRange("travellerSpawnEgg", 2, 1, 64)
    PRICE_WORKER_CHEST              defineInRange("workerChest", 3, 1, 64)
    PRICE_SALARY_CHEST              defineInRange("salaryChest", 3, 1, 64)
    PRICE_DEPOSIT_CHEST             defineInRange("depositChest", 3, 1, 64)
    PRICE_DESTINATION_CHEST         defineInRange("destinationChest", 3, 1, 64)
    PRICE_ZONE_MARKER               defineInRange("zoneMarker", 3, 1, 64)
    PRICE_RESOURCE_NODE             defineInRange("resourceNode", 3, 1, 64)
    PRICE_SORTER_STATION            defineInRange("sorterStation", 3, 1, 64)
    PRICE_ZONE_ASSIGNMENT_TOOL      defineInRange("zoneAssignmentTool", 1, 1, 64)
  BUILDER.pop();
BUILDER.pop();
```

All `ModConfigSpec.IntValue`, matching the file's existing style/comments.

---

## 4. New File: `AgentSavedData.java` (step 2)

Mirror `TravellerWaypointData` exactly (Codec-based `SavedData`, NeoForge 26.x `SavedDataType` style):

- Key: `"village_agents"`.
- Holds `List<RegisteredAgent>`; record `RegisteredAgent(UUID uuid, BlockPos pos, boolean isDead)` with codec.
- API: `static AgentSavedData get(ServerLevel)` via `level.getDataStorage().computeIfAbsent(TYPE)`; `registerOrUpdate(uuid, pos)`, `markDead(uuid)`, `List<RegisteredAgent> agents()`. Call `setDirty()` on mutation.
- Purpose: one-per-village check must work when the Agent's chunk is unloaded (same reason TravellerWaypointData tracks RegisteredTravellers).

## 5. New File: `AgentEntity.java` (step 3)

`public class AgentEntity extends BaseWorkerEntity implements Merchant`

**Fields:** `BlockPos spawnPos` (NBT-persisted), `int wanderCooldown`, `int postInteractionCooldown`, `@Nullable Player tradingPlayer`, `@Nullable MerchantOffers offers` (transient — rebuilt from config, never saved).

**Behaviour (copy Traveller's needs-suppression + wander verbatim, minus camel/token/GUI logic):**
- Constructor: `setPersistenceRequired()`.
- `registerGoals()`, `createAttributes()`, `fleeNavigationSpeed()`, `perTickLogic()` wander — per §2.
- `die()`: `AgentSavedData.get(serverLevel).markDead(getUUID())`, then `super.die()`.
- Also stop trading on death: `setTradingPlayer(null)`.

**`mobInteract(Player, InteractionHand)`:**
1. Client side → return `InteractionResult.SUCCESS` early (Traveller pattern).
2. Ignore `ZoneAssignmentTool` in hand.
3. If `tradingPlayer != null` (someone already trading) → return `CONSUME` without opening.
4. Stop navigation, face the player, `postInteractionCooldown = 600`.
5. Refresh `AgentSavedData` registration (uuid + current pos — handles respawn re-anchor).
6. `this.offers = buildOffers();` (rebuild every open so TOML edits apply on relaunch/reload).
7. `setTradingPlayer(player); openTradingScreen(player, getDisplayName(), 1);` return `CONSUME`.

**`buildOffers()`** — insertion order = GUI order (eggs, blocks, tool):

| # | Sold item (registry object) | Price config |
|---|---|---|
| 1 | `lumberjack_spawn_egg` | `PRICE_LUMBERJACK_SPAWN_EGG` |
| 2 | `miner_spawn_egg` | `PRICE_MINER_SPAWN_EGG` |
| 3 | `sorter_spawn_egg` | `PRICE_SORTER_SPAWN_EGG` |
| 4 | `forester_spawn_egg` | `PRICE_FORESTER_SPAWN_EGG` |
| 5 | `traveller_spawn_egg` | `PRICE_TRAVELLER_SPAWN_EGG` |
| 6 | `ModBlocks.WORKER_CHEST` | `PRICE_WORKER_CHEST` |
| 7 | `ModBlocks.SALARY_CHEST` | `PRICE_SALARY_CHEST` |
| 8 | `ModBlocks.DEPOSIT_CHEST` | `PRICE_DEPOSIT_CHEST` |
| 9 | `ModBlocks.DESTINATION_CHEST` | `PRICE_DESTINATION_CHEST` |
| 10 | `ModBlocks.ZONE_MARKER` | `PRICE_ZONE_MARKER` |
| 11 | `ModBlocks.RESOURCE_NODE` | `PRICE_RESOURCE_NODE` |
| 12 | `ModBlocks.SORTER_STATION` | `PRICE_SORTER_STATION` |
| 13 | `zone_assignment_tool` | `PRICE_ZONE_ASSIGNMENT_TOOL` |

Each: `new MerchantOffer(new ItemCost(Items.EMERALD, price.get()), new ItemStack(item), Integer.MAX_VALUE, 0, 0.0f)`.
Note: spawn-egg suppliers live in `VillageLabor.ITEMS`; expose them as accessible `DeferredItem`/`Supplier` fields if not already.

**Merchant implementation:**
- `getOffers()` → build lazily if null, return.
- `overrideOffers`, `notifyTradeUpdated`, `overrideXp` → no-ops.
- `notifyTrade(offer)` → play `SoundEvents.VILLAGER_YES` (ambient feedback only; no XP orbs, no use-counting).
- `getVillagerXp()` → 0; `showProgressBar()` → false; `getNotifyTradeSound()` → `SoundEvents.VILLAGER_YES`.
- `isClientSide()` → `level().isClientSide()`.
- `stillValid(player)` → trading player identity + alive + range (vanilla AbstractVillager expression).
- `setTradingPlayer/getTradingPlayer` → plain field accessors.

**Needs suppression:** identical override set to `TravellerEntity` (`isReadyToStart` false, `hasRequiredTool` true, `checkNeeds` true, `hasValidZone` true, placeholder zone type, empty job hooks, zeroed need timers in `perTickLogic`). Copy from TravellerEntity, don't reinvent.

## 6. New File: `AgentSpawnHandler.java` (step 4) + `TravellerSpawnHandler` tweak (step 5)

- `@EventBusSubscriber`, `LevelTickEvent.Post`, overworld only, fire once on night→day transition (copy the `isDarkOutside` edge-detection pattern).
- Interval guard on `Config.AGENT_SPAWN_CHECK_INTERVAL_TICKS`; **skip the guard when zero Agents are registered alive** (so a killed Agent respawns next dawn) — same logic as Traveller.
- **Reuse** the bed-clustering village finder: change `TravellerSpawnHandler`'s private village-detection method(s) to package-private `static` and call from `AgentSpawnHandler` (no duplication, no behaviour change to Traveller). If the method is entangled with Traveller state, extract a small static helper `findVillageCentres(ServerLevel)` used by both.
- One-per-village: loaded `AgentEntity` within 256 of centre, else non-dead `AgentSavedData` entry within 256.
- Spawn: `ModEntities.AGENT.get().create(level, EntitySpawnReason.MOB_SUMMONED)`, `setPersistenceRequired()`, set `spawnPos`, surface-find (±8 air-over-solid scan — copy `findSurface`), `addFreshEntity`, register in `AgentSavedData`, log spawn.

## 7. Registration + client (steps 6–8)

- `ModEntities`: `public static final Supplier<EntityType<AgentEntity>> AGENT = ENTITY_TYPES.registerEntityType("agent", AgentEntity::new, MobCategory.MISC);` — mirror TRAVELLER exactly (including any sizing builder args TRAVELLER uses).
- `VillageLabor.registerAttributes()`: `event.put(ModEntities.AGENT.get(), AgentEntity.createAttributes().build());`
- `VillageLabor` items: register `agent_spawn_egg` after `traveller_spawn_egg`; add to `CreativeModeTabs.SPAWN_EGGS` in `addCreative()` (insertAfter traveller egg).
- `VillageLaborClient`: `AgentRenderer extends WorkerRenderer<AgentEntity>` with texture `village_labor:textures/entity/miner.png` (**placeholder** — user supplies custom UV later); register in `registerRenderers()`.

## 8. Resources (step 9)

- `assets/village_labor/items/agent_spawn_egg.json` — `{"model": {"type": "minecraft:model", "model": "village_labor:item/agent_spawn_egg"}}`
- `assets/village_labor/models/item/agent_spawn_egg.json` — parent `minecraft:item/generated`, `layer0`: `village_labor:item/miner_spawn_egg` (**placeholder** — reuses miner egg PNG; swap when user provides art).
- `lang/en_us.json`: `"entity.village_labor.agent": "Agent"`, `"item.village_labor.agent_spawn_egg": "Agent Spawn Egg"`.
- No new textures needed this phase.

## 9. Build & verify (step 10)

`cd MDK-26.1.2-NeoGradle-main && ./gradlew compileJava` (full `build` if resources changed need validation). Fix errors against decompiled sources — never guess API (extract more of `sources.jar` to scratchpad as needed, e.g. `net/minecraft/world/entity/npc/AbstractVillager.java`, `WanderingTrader.java` for reference patterns).

## 10. Test plan (step 12 — give to user)

| ID | Test | Expected |
|---|---|---|
| T14-A | Creative: place Agent with `agent_spawn_egg`, right-click | Vanilla trade screen titled "Agent", 13 trades in order (5 eggs, 7 blocks, tool), no XP bar |
| T14-B | Buy several items with emeralds | Emeralds deducted, items received, trades never grey out (infinite stock) |
| T14-C | Village (≥3 beds in 128 blocks), wait through night to dawn | Exactly one Agent spawns (alongside Traveller); no duplicates on later dawns |
| T14-D | Kill the Agent | Respawns next dawn; SavedData `isDead` handling logged |
| T14-E | Edit `agent.price.*` in TOML, relaunch | New prices shown in trade screen |
| T14-F | Observe over a day | Wanders ≤ `wanderRadius` of spawn, idles at night, flees a zombie |
| T14-G | Second player trading (or reopen mid-trade) | Second right-click while trading does nothing; closing GUI releases the Agent |
| T14-H | Reload world | Agent persists with position; still trades; no duplicate spawn at dawn |

## 11. Docs to update after user confirms tests (step 13)

- `PATCHES.md` — Phase 14 section (kept current throughout implementation).
- `CLAUDE.md` — roadmap ✅, §5.1 hierarchy (+AgentEntity, AgentSavedData), §5.4 items (+agent_spawn_egg), §7 Agent description, §13 config table.
- `README.md` — roadmap, worker/NPC tables.
- `documentation/workers/agent.md` (new) + register in `documentation/README.md`; `registry/registry-reference.md` (+entity, +item, +config keys).
- `documentation/portfolio/cv-framing.md` — numbers + "vanilla Merchant API integration" talking point.
