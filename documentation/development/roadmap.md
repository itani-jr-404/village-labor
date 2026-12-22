# Development Roadmap

## Phase Status

| Phase | Goal | Status |
|---|---|---|
| 0 | Environment setup (Java 25, IntelliJ, MDK, IDE launch) | ✅ Complete |
| 1 | Mod identity — replace examplemod, package, loads in mods list | ✅ Complete |
| 2 | POC — 3-state entity: find log → walk → break → deposit | ✅ Complete |
| 3 | Custom blocks: WorkerChest, SalaryChest, SharedDepositChest | ✅ Complete |
| 4 | Worker needs system: food, salary, tool, rest states | ✅ Complete |
| 5 | Lumberjack Worker (full state machine, zone-aware, axe durability) | ✅ Complete |
| 6 | Zone system: ZoneMarker block, ZoneAssignmentTool | ✅ Complete |
| 7 | Sorter Worker (multi-agent coordination milestone) | ✅ Complete |
| 8 | Miner Worker (ResourceNode V1, real zone mining V2) | ✅ Complete |
| 9 | Persistence: all data survives world reload | ✅ Complete |
| 10 | Polish: status display, sleep, flee, sounds, config file | ✅ Complete |
| 11 | Portfolio & CV: README polish, CV bullets, architecture writeup | ✅ Complete |
| 12 | Forester Worker — plants saplings + bonemeals in Lumberjack zone | ✅ Complete |
| 13 | Traveller — permanent village NPC with Camel companion; Traveller's Token; waypoint GUI (add/remove/teleport); village auto-spawn; world-shared SavedData; NeoForge CustomPacketPayload networking | ✅ Complete |
| 14 | Agent NPC — one merchant per village; sells all mod items via the vanilla trade menu with categorized offers | ✅ Complete |
| 15 | KI-2 stuck-navigation fix; scope discussion concluded; mod declared feature-complete | ✅ Complete |

**Project status: FEATURE-COMPLETE.** No further phases are planned. Remaining work is portfolio/CV presentation only.

---

## MVP Definition

**Phases 2–9 complete** = MVP ✅:
- Mod loads ✅
- Lumberjack gathers wood ✅
- Economy constraints enforced (food, salary, tool) ✅
- Sorter routes wood to destination chests ✅
- Miner works ResourceNodes; concurrent Lumberjack+Sorter+Miner verified ✅
- Full persistence ✅ (all worker state including carry state, task queues, and in-flight tracked drops survives reload)

---

## Phase 6: Zone System

**Goal:** Workers respect assigned work zones. No worker acts outside its zone.

Deliverables:
- `ZoneMarker` block — player places two of these to mark corners
- `ZoneAssignmentTool` item — right-click worker to assign zone between two markers
- Zone types: Lumber, Mining, Forestry (enum) — Excavation/Build/Storage were defined but never used, and were removed in Phase 14
- Zone stored in `assignedZone` field (already exists in `BaseWorkerEntity`)
- After Phase 6: FINDING_LOG **requires** a zone; zone-free fallback disabled

Note: `WorkerZone` data structure is already implemented and persisted. Phase 6 only needs the in-world placement and assignment UI.

---

## Phase 7: Sorter Worker

**Goal:** First multi-agent coordination milestone. Sorter polls DepositChest and routes items to destination chests.

Deliverables:
- `SorterWorkerEntity` extending `BaseWorkerEntity`
- New block: `DestinationChest` (or use existing DepositChest with tags)
- V1 classification rules:
  - Logs/planks → wood chest
  - Stone/cobble → stone chest
  - Ore/raw metal → ores chest
  - Everything else → misc chest
- States: `IDLE → CHECKING_DEPOSIT → TAKING_ITEMS → WALKING_TO_DESTINATION → DEPOSITING → IDLE`
- Sorter polls on a timer (V1); Lumberjack adds `NOTIFYING_SORTER` state in V2

**CV significance:** Demonstrates multi-agent coordination and shared-storage logistics.

---

## Phase 8: Miner Worker ✅ Complete

**V1 (ResourceNode approach) — implemented:**
- `ResourceNodeBlock` — persistent simulated mining target; holds `RESOURCE_TYPE` blockstate (IRON, COAL, COPPER, GOLD, STONE). Never destroyed by the miner — it respawns after each mine action. Right-click shows type; sneak+right-click cycles type.
- `ResourceType` enum — each type holds its drop item and per-resource mine duration (Stone 0.75s → Gold 5s).
- `MinerWorkerEntity` — full FSM: `FETCHING_PICKAXE → FINDING_RESOURCE_NODE → WALKING_TO_NODE → MINING_NODE → COLLECTING_DROP → WALKING_TO_CHEST → DEPOSITING`. Pickaxe physically carried; durability consumed per mine action; death drops pickaxe + carry.
- Static `NODE_CLAIMS` map prevents two miners targeting the same node simultaneously.
- `SorterStationBlock` + `SorterStationBlockEntity` — sphere-based chest discovery for the Sorter. Radius 10–100 (step 10, default 30); semi-transparent red sphere visualisation client-side via `SorterSphereRenderer`.
- Zone-expanded chest detection (`BaseWorkerEntity`) — chunk-based block entity iteration over zone AABB instead of triple-loop scan.
- Worker numbering system, death messages, per-tick navigation stop (`perTickLogic()` hook).

**V2+ (Real zone mining) — deferred:**
- Player configures target block types (stone, ore, etc.)
- Real block breaking within assigned zone
- Requires pathfinding safety checks (no digging into air pockets, structural blocks)

---

## Phase 9: Full Persistence ✅ Complete

Complete NBT persistence for all mid-work state:
- `carriedItems` list (LumberjackWorkerEntity, MinerWorkerEntity)
- `treeLogQueue` list (LumberjackWorkerEntity)
- All chest-linked positions (already done for base fields)
- Sorter `toDeliver` batches, station position, destination chest map
- In-flight tracked drop UUID (`TrackedDrop`) — `COLLECTING_DROP` resumes across reload

Verified 2026-06-12 under adversarial testing: drop theft, player-dropped item interference (UUID-tracked collection added), mid-task reloads, station/radius changes, and worker death. See `systems/persistence.md` for the state-safety table.

---

## Phase 10: Polish ✅ Complete

**Delivered:**

- **Floating status display** — two-line Hypixel-style name tag: gold name at normal distance, colored activity line above it (green = working, gray = searching/idle, yellow = waiting, red = blocked/fleeing, aqua = sleeping). Synced via `DATA_STATUS_TEXT` entity-data Component; refreshed 4×/second.
- **Sleep** — workers walk home to WorkerChest at nightfall, stand asleep until morning, then resume exact pre-sleep state (`StateBeforeSleep` persisted). Config: `sleep.enabled`. Sleeping status shows `Z → Zz → Zzz` once settled; shows "Heading home" while walking.
- **Flee from danger** — flee restricted to the eight mob types vanilla villagers flee from (Zombie variants, Evoker, Vindicator, Pillager, Illusioner, Ravager, Vex, Zoglin). Resumes pre-flee state after calm confirmed. Config: `flee.enabled`, `flee.radius`.
- **Work and voice sounds** — villager voice set for ambient/hurt/death; chest-open sound on every chest interaction; Miner plays block hit sounds while mining; workers grunt `villager.no` on failed needs and `villager.yes` when salary paid.
- **TOML config file** — `Config.java` with 8 settings: salary interval, food interval, miner carry capacity, max zone side, sleep toggle, flee toggle + radius, floating status toggle. Generated as `config/village_labor-common.toml` on first launch.
- **Zone Bounds Visualizer** — ZAT + shift + right-click a ZoneMarker toggles semi-transparent zone box (4 wall faces, no top/bottom). Group toggle: any showing → all off, none showing → all on. `DATA_SHOW_ZONE` / `DATA_ZONE_CORNER1/2` entity-data fields; `ZoneBoundsRenderer` client-side event subscriber.
- **Animated 3D chests** — all four custom chests use `BlockEntityRenderer` (extending `ChestRenderer`) with `ChestLidController` so lids animate open/close when players interact. Each chest has a unique texture in the `chests` atlas.
- **Spawn egg textures** — `lumberjack_spawn_egg`, `sorter_spawn_egg`, `miner_spawn_egg` each have a flat hue-shifted texture (green/blue/gray) and item definitions; no longer render as missing textures.
- **Held tool renders on worker model** — axe and pickaxe appear in front of crossed arms via `CrossedArmsItemLayer`; hides after 2s in non-working state to avoid flicker.
- **Loot-table drops for Lumberjack** — `Block.getDrops()` used instead of `asItem()`; correct for modded logs with custom multi-drop loot tables.
- **Zone bounds + sorter sphere color unified** — both use `0x2EFF4422` (warm tomato red, 18% alpha).
- **Line-of-sight block breaking: skipped** — no LOS issues surfaced in Phases 2–9; intentionally not implemented per Phase 10 note.

**State additions:** none (all Phase 10 features use existing states `SLEEPING` and `FLEEING_FROM_DANGER` defined in Phase 4).

---

## Phase 11: Portfolio & CV ✅ Complete

- `cv-framing.md` fully written: 7 technical talking points, employer skills table, corrected numbers, 5 paste-ready CV bullet points, updated demo scenario
- README.md portfolio section enriched with 9 bullet points
- Phase roadmap restructured to 15 phases
- Stale documentation audited and corrected

---

## Phase 12: Forester Worker ✅ Complete

**Delivered:**

- `ForesterWorkerEntity` — two modes: **Companion** (LUMBER zone, works alongside Lumberjack) and **Solo Planter** (new FORESTRY zone, restores deforested areas independently).
- **Companion mode** — scans zone for sapling drops from leaf decay → collects them → scans for byproduct drops (sticks/apples) → collects those → fetches remaining saplings + bonemeal from WorkerChest → plants with 3-block spacing + 10-block clearance → bonemeals each sapling → deposits accumulated byproducts into SharedDepositChest.
- **Solo Planter mode** — fetches saplings + bonemeal directly from WorkerChest → plants systematically → idles once zone is fully planted.
- 10 new `WorkerState` values — `SCANNING_FOR_SAPLING_DROPS`, `COLLECTING_SAPLING_DROP`, `SCANNING_FOR_BYPRODUCTS`, `COLLECTING_BYPRODUCT_DROP`, `FETCHING_FORESTER_SUPPLIES`, `FINDING_PLANT_SPOT`, `WALKING_TO_PLANT_SPOT`, `PLANTING_SAPLING`, `APPLYING_BONEMEAL`, `DEPOSITING_BYPRODUCTS`.
- `ZoneType.FORESTRY` — new zone type for solo planting.
- 5 config keys under `[forester]`: `carryCapacity` (16), `maxBonemeal` (32), `minTreeSpacingBlocks` (3), `bonemealApplications` (6), `minClearanceBlocks` (10).
- Forester spawn egg registered. Full NBT persistence (saplings, bonemeal, byproduct counts, target spot, drop UUID).
- Proactive periodic needs check (`periodicNeedsCheckTicks`, 10 s) added to `BaseWorkerEntity` so salary/food depletion is detected in all workers during long job-state loops — not just at `CHECKING_NEEDS`.

**CV significance:** Self-sustaining multi-agent pipeline — Lumberjack chops, Forester replants, cycle repeats without player input.

---

## Phase 13: Traveller ✅ Complete

**Delivered:**

- `TravellerEntity extends BaseWorkerEntity` — needs system fully suppressed (no food/salary/tool). Wanders village with a leashed Camel companion. Does not despawn (`setPersistenceRequired()`). Sleeps at night and flees hostile mobs like other workers. Flee speed normalized via `fleeNavigationSpeed()` hook so effective flee speed matches other workers despite a higher base `MOVEMENT_SPEED` (0.5 vs 0.3).
- **Village auto-spawn** — `TravellerSpawnHandler` (dawn-triggered via `isDarkOutside()` state flip) scans for village centroids via bed clustering (≥3 `PoiTypes.HOME` within 128 blocks). If no Traveller found within 256 blocks (checked against loaded entities + `TravellerWaypointData` SavedData fallback), spawns one. Interval-gated at `spawnCheckIntervalTicks` (default 24000).
- **Leashed Camel companion** — spawned on first tick; re-leashed silently every 3 seconds if freed. After 5 consecutive missed checks (camel dead or unloaded), adopts the nearest unleashed non-ridden Camel within 10 blocks. Camel UUID persisted to NBT.
- **Traveller's Token** item (`TravellerTokenItem`, non-stackable) — sold by NPC right-click for 1 emerald (configurable). Right-click the Token anywhere in inventory opens the waypoint GUI.
- **Waypoint GUI** (`TravellerScreen`) — five views: MAIN, WAYPOINTS (sub-sections: registered Travellers + custom waypoints), ADD, REMOVE, LOCATE. Live Traveller coordinates rebuilt from payload on every GUI open. Dead Travellers shown greyed with `[DIED]` marker. 60-tick `FadeInScreen` overlay after teleport.
- **Teleport system** — costs 2 emeralds (configurable). Safety scan: walks up to 12 blocks to find a 2-block-high gap (foot + head both clear); rejects lava destinations via `FluidTags.LAVA`. Emeralds only deducted after position is confirmed safe. Sends `"Invalid/Unsafe position for teleport."` and aborts otherwise.
- **World-shared waypoints** — `TravellerWaypointData extends SavedData` stores `RegisteredTraveller` entries (UUID, label, pos, isDead) and `NamedWaypoint` entries (name, pos, dimension). Traveller position refreshed on every right-click; kill+respawn handled by proximity fallback (128-block re-anchor).
- **NeoForge CustomPacketPayload networking** — first use in this mod: `OpenTravellerGuiPayload` (S→C, carries full waypoint + live Traveller snapshot) and `TravellerActionPayload` (C→S, handles ADD_WAYPOINT / REMOVE_WAYPOINT / TELEPORT / TELEPORT_TO_TRAVELLER / REGISTER_TRAVELLER / BUY_TOKEN / CLOSE_GUI).
- **Config keys added:** `traveller.teleportCostEmeralds` (2), `traveller.tokenCostEmeralds` (1), `traveller.spawnCheckIntervalTicks` (24000), `traveller.wanderRadius` (80).
- **Floating status** — suppressed when IDLE (no clutter); sleeping ZZZ and fleeing warning display normally via `floatingStatusOverride()` returning null for non-idle states.

---

## Phase 14: Agent NPC ✅ Complete

- **`AgentEntity extends BaseWorkerEntity implements Merchant`** — permanent village merchant selling every mod item for emeralds (spawn eggs, blocks, Zone Assignment Tool); Traveller's Token deliberately excluded. Needs system suppressed (Traveller pattern); one per village (≥3 beds within 128 blocks), dawn spawn / kill-respawn.
- **Untouched vanilla trade flow** — `MerchantMenu` handles payment, slots, shift-click, and the trade sound (broadcast explicitly in `notifyTrade()`, since vanilla's `playTradeSound()` calls a server-side no-op). Only the offer list is customized: a client-side `AgentTradeScreen` swap (categorized ▶/▼ Spawn Eggs / Blocks / Tools rows) triggered by a new `AgentTradeMarkerPayload` (S→C) + `ScreenEvent.Opening`. Vanilla villagers unaffected.
- **`AgentSavedData`** — second world-level `SavedData` registry (uuid, pos, isDead) enforcing the one-per-village invariant across unloaded chunks; `AgentSpawnHandler` reuses village-detection/surface-finding helpers extracted from `TravellerSpawnHandler`.
- **Shared night behavior (also retrofitted onto the Traveller)** — both village NPCs now walk (not sprint — new `sleepWalkSpeed()` base hook) to a bed-adjacent tile at dusk and stand there cosmetically until morning.
- **Config keys added:** `agent.spawnCheckIntervalTicks` (24000), `agent.wanderRadius` (30), `agent.price.*` (per-item emerald prices).
- **Pre-finalization proofread fixes:** Sorter NPE guard on deposit-chest removal mid-take; Lumberjack/Forester death drops now include carried items/byproducts; structural `removeWhenFarAway() → false` despawn guard (all entities); Miner now uses `WAITING_FOR_DEPOSIT_CHEST` instead of stalling; `SCANNING_FOR_BYPRODUCTS` added to the food-pause list; the four chest blocks gained vanilla `FACING` placement; zone-bounds visualization now hides once both corner ZoneMarkers are destroyed; unused `ZoneType` values (Excavation/Build/Storage) removed.

---

## Phase 15: KI-2 Fix & Mod Completion ✅ Complete

Two outcomes:

**1. KI-2 fixed — universal stuck-navigation detection.** `BaseWorkerEntity.tickStuckDetection(BlockPos)` aborts any walking state whose worker position is static for ~10 s after two offset-reroute attempts. Wired into all 5 Forester navigation states (the worker in both observed incidents); the Lumberjack, Miner, and Sorter kept their pre-existing local stuck detection. Deviations from the original CLAUDE.md §16 spec (no nav-in-progress gate; Forester-only wiring) are documented in PATCHES.md Phase 15.

**2. Scope discussion concluded — mod declared feature-complete.** Every remaining candidate feature was evaluated against the project's actual goals (personal use + portfolio) and set aside. The ideas are preserved as possible future expansion — not planned work:

- Additional workers: Farmer, Fisher, Excavator, Courier, Builder
- V2 task-claiming (shared job board, no duplicate targets)
- V3 load balancing (multiple sorters divide work)
- GUI filter configuration for DestinationChest + ChestLinkerTool
- WorkerContract (hire/fire replacing emerald salary)
- Worker leveling system
- Advanced zone visualizer (animated shader)
