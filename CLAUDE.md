# CLAUDE.md — Autonomous Worker System
> Durable project memory for Claude Code sessions. Read this before touching any code.

**Full developer documentation lives in [`documentation/`](documentation/README.md).** Check there first for accurate class details, state diagrams, API notes, and per-worker FSM walkthroughs before writing or reviewing code. Also read `PATCHES.md` at the start of every session to understand what has already been built, fixed, and changed.

---

## 1. Project Identity

| Field | Value                                                        |
|---|--------------------------------------------------------------|
| **Mod name** | Autonomous Worker System (working title)                     |
| **Mod ID** | `village_labor`                                              |
| **Package** | `com.villagelabor.mod`                                       |
| **Target platform** | NeoForge — one branch per MC version (see below)             |
| **Minecraft version** | 26.1.2 on `master`; 26.2 on `MC-26.2-Port`                  |
| **Language** | Java 25                                                      |
| **IDE** | IntelliJ IDEA                                                |

> ⚠️ **Do not suggest Forge, Fabric, or Quilt.** NeoForge only. Always check NeoForge API compatibility before writing code.

**Dual-version branch layout (since 2026-07-13):**

| Branch | MC | NeoForge | NeoGradle | Jar |
|---|---|---|---|---|
| `master` | 26.1.2 | 26.1.2.71 (official) | 7.1.36 | `village_labor-1.0.0.jar` |
| `MC-26.2-Port` | 26.2 | 26.2.0.11-beta | 7.1.38 | `village_labor-1.0.0+26.2.jar` |

Do NOT merge `MC-26.2-Port` into `master` — one branch per MC version is the standard modder practice; each MC version needs its own compiled jar. The port procedure for future MC versions is documented in `Test Logs/PORT-26.2-PLAN.md` (§ Future versions policy) and the 26.2 API changes in `documentation/development/api-notes.md`.

---

## 2. What This Project Is

A **NeoForge Minecraft mod** that adds autonomous worker villagers forming a survival-friendly village labor economy. Workers gather, sort, and consume materials while the player focuses on building and designing their world.

**Professional framing (CV/portfolio):** *Autonomous Multi-Agent Resource Management System* — not "a Minecraft worker mod."

Core economic loop:
```
Gatherer Workers → Shared Deposit Chest → Sorter Worker → Destination Chests
```

---

## 3. What This Project Is NOT

- **Not a MineColonies clone.** No colony simulation, no public-facing colony management, no complex citizen happiness trees.
- **Not a cheat tool.** Workers do not generate infinite free resources. All workers require tools, food, and emerald salary.
- **Not cross-platform.** NeoForge only, at least initially.
- **Not a blueprint mod.** No player-made schematics, no schematica-style imports. Builder worker is deferred to future expansion.
- **Not a massive quarry system.** Miner scope is intentionally limited.
- **Not a public polished release.** Personal use + portfolio project.

---

## 4. Core Design Constraints (Never Violate)

1. **Workers cost resources.** Tools degrade, food is consumed, emerald salary is required. If any need is unmet, the worker rests — never silently continues.
2. **Workers stay in zones.** No worker acts outside its assigned zone. This prevents terrain grief and keeps gameplay controllable.
3. **World feels alive, not magic.** Workers must physically walk, interact with blocks/chests, and be visible in the world. No teleporting, no instant actions.
4. **Survival balance over convenience.** Workers are slower than a player. They stop when storage is full. They can be killed by mobs. They sleep at night.
5. **Modular, not monolithic.** New worker types extend `BaseWorkerEntity`. No hardcoding job-specific logic into the base.
6. **Persistence is non-negotiable.** All worker state (linked chests, zone, job type, carry state) survives world reload by Phase 9.
7. **Step-by-step development.** Never implement multiple systems in one pass. Build → test → fix → next feature.

---

## 5. Architecture

### 5.1 Class Hierarchy
```
BaseWorkerEntity
├── LumberjackWorkerEntity
├── MinerWorkerEntity
├── SorterWorkerEntity
├── ForesterWorkerEntity
├── TravellerEntity          (Phase 13 — needs system suppressed; ambient wanderer + service NPC)
└── AgentEntity              (Phase 14 — implements Merchant; village shop NPC, needs suppressed)

WorkerState (enum)   — canonical state machine states
WorkerNeedsHelper    — food, tool, salary validation utilities
WorkerZone           — bounding-box zone definition
TravellerWaypointData (SavedData) — world-level waypoint + registered Traveller storage
AgentSavedData (SavedData)        — world-level Agent registry (uuid, pos, isDead) for one-per-village spawning
```

### 5.2 Canonical Worker States (as implemented in `WorkerState.java`)

**Base states (all workers):**
```
IDLE
CHECKING_NEEDS
RESTING_NEEDS_FOOD
RESTING_NEEDS_TOOL
RESTING_NEEDS_SALARY
RESTING_FULL_CHEST
SLEEPING
FLEEING_FROM_DANGER
```

**Shared gatherer states (Lumberjack + Miner):**
```
WALKING_TO_CHEST
DEPOSITING
COLLECTING_DROP
WAITING_FOR_DEPOSIT_CHEST
```

**Lumberjack-specific:**
```
FETCHING_AXE
FINDING_LOG
WALKING_TO_LOG
BREAKING_LOG
```

**Miner-specific:**
```
FETCHING_PICKAXE
FINDING_RESOURCE_NODE
WALKING_TO_NODE
MINING_NODE
```

**Sorter-specific:**
```
POLLING_DEPOSIT
WALKING_TO_DEPOSIT
TAKING_FROM_DEPOSIT
WALKING_TO_DESTINATION
DEPOSITING_SORTED
```

**Forester-specific:**
```
SCANNING_FOR_SAPLING_DROPS  (companion mode only: scan zone for dropped sapling item entities)
COLLECTING_SAPLING_DROP     (companion mode only: walk to and collect a sapling item entity)
SCANNING_FOR_BYPRODUCTS     (companion mode only: scan zone for dropped stick/apple item entities)
COLLECTING_BYPRODUCT_DROP   (companion mode only: walk to and collect a stick/apple item entity)
FETCHING_FORESTER_SUPPLIES  (walk to WorkerChest, take saplings + bonemeal)
FINDING_PLANT_SPOT          (scan zone for empty ground with clearance and spacing)
WALKING_TO_PLANT_SPOT       (navigate to chosen planting spot)
PLANTING_SAPLING            (place sapling block at spot)
APPLYING_BONEMEAL           (apply bonemeal up to N times or until tree grows)
DEPOSITING_BYPRODUCTS       (walk to SharedDepositChest to deposit collected sticks and apples)
```

> The original design-spec states (`MOVING_TO_WORKER_CHEST`, `TAKING_SUPPLIES`, `NOTIFYING_SORTER`, etc.) were never implemented. Trust `WorkerState.java` for the authoritative list.

### 5.3 Blocks
| Block | Purpose |
|---|---|
| `WorkerChest` | Holds food and replacement tools for workers |
| `SalaryChest` | Holds emeralds consumed as salary |
| `SharedDepositChest` | All gatherers deposit here |
| `DestinationChest` | Sorter routes items here by category |
| `ZoneMarker` | Two-corner zone definition block |
| `ResourceNode` | Simulated mining target; holds `RESOURCE_TYPE` blockstate; never destroyed by the Miner |
| `SorterStation` | Defines the Sorter's discovery sphere; stores radius (10–100, step 10) and showSphere toggle |

### 5.4 Items
**Implemented:**
- `ZoneAssignmentTool` — non-stackable item (blaze rod appearance). Right-click two ZoneMarkers of the same type to record corners, then right-click a worker to assign the zone.
- `TravellerTokenItem` (Phase 13) — non-stackable item sold by the Traveller NPC for 1 emerald. Right-click opens the waypoint GUI (view/add/remove named positions; teleport costs 2 emeralds by default).

**Possible future expansion (not planned — see §14):**
- `WorkerContract` — idea: replacement for emerald salary; more realistic hire/fire contract system
- `ChestLinkerTool` — idea: tool for manually linking Sorter to specific chests, replacing auto-discovery

---

## 6. Worker Economy Rules

### Food
- Acceptable: bread, carrot, potato, beef, porkchop, pumpkin pie
- Missing food → `RESTING_NEEDS_FOOD`
- Food timer advances only during physical-work states; it pauses in idle/resting/searching states (`FINDING_LOG`, `FINDING_RESOURCE_NODE`, `POLLING_DEPOSIT` included) — looking for work isn't labor

### Tools
- Lumberjack: axe. Miner: pickaxe. Excavator (future): shovel.
- Tools lose durability normally.
- Broken tool → worker fetches replacement from WorkerChest → if none, `RESTING_NEEDS_TOOL`

### Salary
- Currency: emeralds in SalaryChest
- Rate: 1 emerald = 2 Minecraft days (configurable via `salaryIntervalTicks` in TOML config)
- Depleted → `RESTING_NEEDS_SALARY`

### Sleep & Danger
- Workers sleep at night
- Workers flee hostile mobs
- Workers can be killed — village defense is meaningful

---

## 7. Worker Descriptions

### Lumberjack
Finds logs inside assigned zone → chops → collects drops → deposits into SharedDepositChest → notifies sorter.
- V1: Simple tree detection (connected log blocks, max size limit, zone-only)
- Sapling replanting is the Forester's responsibility (Phase 12), not the Lumberjack's

### Forester
Closes the lumber regeneration loop. Two modes based on assigned zone type:
- **Companion mode** (LUMBER zone): scans zone for sapling drops → collects them → scans zone for byproduct drops (sticks/apples) → collects them → fetches remaining saplings + bonemeal from WorkerChest → plants saplings in valid empty ground (10-block air clearance, 3-block horizontal spacing) → applies bonemeal (optional, up to 6 times) → when no planting spots remain: deposits sticks/apples into SharedDepositChest → repeats.
- **Solo Planter mode** (FORESTRY zone): fetches saplings + bonemeal from WorkerChest → plants systematically → idles once zone is fully planted. No drop scanning in solo mode.
- **Byproduct deposit**: sticks and apples capped at 64 each. If deposit chest is full/missing, logs once per 16-item threshold and continues working. At cap, floating status shows red "Byproducts full — needs deposit" warning.
- No tool required. Food + salary only. Accepts any sapling type (`ItemTags.SAPLINGS`). Bonemeal is optional.
- `getAcceptedZoneTypes()` returns both LUMBER and FORESTRY; mode is derived from the assigned zone type.
- Zone unassign with byproducts: deposits byproducts first (consistent with Lumberjack depositing carried logs).

### Miner
- **V1 (Phase 8):** Interacts with ResourceNode block → consumes pickaxe durability → produces items → deposits
- **V2+:** Real zone mining for player-selected target block types (stone, ores, etc.) — add pathfinding safety checks

### Traveller
Permanent village NPC. Wanders its home village with a leashed Camel companion (like the Wandering Trader). Does not despawn. One per village — if a village has no Traveller, one spawns at dawn (detected via `PoiTypes.HOME` bed clustering: ≥3 beds within 128 blocks = village).
- Right-click always opens the GUI. Token purchase is a button inside the MAIN view (1 emerald, one-time).
- Right-click with Token in inventory (or right-click Token item anywhere): opens the waypoint GUI directly.
- **GUI views:** MAIN, WAYPOINTS (Traveller Locations + My Waypoints), ADD, REMOVE, LOCATE (5 views total).
- **Teleport cost:** distance-scaled (baseCost−1 / baseCost / baseCost+1 for <500 / 500–2000 / >2000 blocks). Animation: 20-tick `TravellerFadeOverlay` fade-to-black (CAMEL_STAND sound) → server teleport → fade-from-black (ENDERMAN_TELEPORT sound + portal particles). 5-second cooldown. Same-dimension only.
- **Flavor text:** "§6The Traveller found you and took you to your destination. §7(§fN emerald(s)§7)"
- All waypoints are **world-shared** (`TravellerWaypointData extends SavedData`). No food, salary, or tool needs.
- `getAcceptedZoneType()` returns a placeholder (never used); `checkNeeds()` always returns true; `hasValidZone()` always returns true.
- First use of `CustomPacketPayload` (NeoForge network) in this mod: `OpenTravellerGuiPayload` (S→C, Mode: NPC/ANIMATE/FADE_IN) + `TravellerActionPayload` (C→S, ActionType: ADD_WAYPOINT/REMOVE_WAYPOINT/TELEPORT/TELEPORT_TO_TRAVELLER/REGISTER_TRAVELLER/BUY_TOKEN/CLOSE_GUI).
- Config keys: `teleportCostEmeralds` (default 2), `spawnCheckIntervalTicks` (default 24000), `wanderRadius` (default 20).

### Agent
Permanent village merchant (Phase 14). Sells every mod item for emeralds — spawn eggs (Lumberjack/Miner/Sorter/Forester/Traveller), all 7 blocks, and the Zone Assignment Tool — making the whole mod survival-acquirable. Traveller's Token is deliberately excluded (only sold by the Traveller).
- **Trade GUI:** untouched vanilla `MerchantMenu` (payment, slots, arrow, shift-click, trade sound all vanilla) with the left offer list grouped into three collapsible categories (▶/▼ Spawn Eggs / Blocks / Tools). Client-side only: `AgentTradeScreen` is swapped in via `ScreenEvent.Opening` when `AgentTradeMarkerPayload` (S→C) flags the next merchant screen. Vanilla villagers unaffected.
- **Trades:** sell-only, infinite stock, zero XP, rebuilt from config on every GUI open. Prices in `agent.price.*` (defaults: spawn eggs 3, blocks 2, ZAT 1).
- **Spawning:** one per village (≥3 beds within 128 blocks, same detection as Traveller), dawn spawn checks, respawns next dawn if killed. `AgentSavedData` (world `SavedData`) keeps the one-per-village invariant across unloaded chunks.
- **Behavior:** needs system fully suppressed (Traveller pattern). Wanders near spawn by day (`agent.wanderRadius`, default 30), stands beside the nearest bed at night (cosmetic, never occupies it — same as Traveller), flees hostiles except mid-trade (vanilla merchants stand their ground), one customer at a time, killable, never despawns.
- Config keys: `agent.spawnCheckIntervalTicks` (default 24000), `agent.wanderRadius` (default 30), `agent.price.*`.

### Sorter
Polls SharedDepositChest → classifies items by category → walks to matching DestinationChest → deposits. No tool or zone required for V1.

**V1 classification (implemented in `SorterWorkerEntity.classify()`):**
- `WOOD` — `ItemTags.LOGS`, `ItemTags.PLANKS`, `ItemTags.SAPLINGS` (covers all log/stem types)
- `STONE` — cobblestone, stone, gravel, dirt, sand, sandstone, deepslate variants, etc.
- `ORES` — ore block tags, raw metals, ingots, gems, netherite scrap
- `MISC` — catch-all for everything else (tools, food, armor, etc.)

**Key V1 behaviors:**
- Only walks to deposit if ≥1 item matches a known destination (`depositHasRoutableItems()`)
- Takes all classifiable stacks in one deposit visit; builds per-category batches; delivers sequentially
- Carried items (toDeliver) are preserved across deposit visits — a batch with no destination waits indefinitely until that destination is placed
- Destination chests auto-discovered within the SorterStation sphere radius; category changes and removals detected every game tick
- Worker/Salary chests also discovered inside the sphere — picked nearest to the DepositChest when one is known (supply-hub pattern), otherwise nearest to the station, so needs work independently of the deposit chest
- All chest removals (including radius shrink) are logged
- Navigation stops immediately when destination disappears mid-walk
- V2: Chest Linker Tool + item filter GUI
- **CV significance:** Demonstrates multi-agent coordination, item classification, and resilient logistics under dynamic world state.

---

## 8. Zone System

- Place two `ZoneMarker` blocks → use `ZoneAssignmentTool` to define a rectangular zone → right-click worker to assign
- Workers only act within their zone
- Zone types: Lumber, Mining, Forestry (Excavation/Build/Storage were removed in Phase 14 — never used)
- Future: workers claim tasks to prevent two workers targeting the same tree/block

---

## 9. Agent Coordination Tiers

V1 is implemented and final. V2/V3 are possible-future-expansion ideas only (see §14) — not planned work.

| Version | Behavior |
|---|---|
| V1 (implemented) | Sorter polls SharedDepositChest on a timer |
| V2 (idea only) | Gatherer emits sort request after depositing; sorter prioritizes pending requests |
| V3 (idea only) | Workers claim tasks; multiple sorters divide load; duplicate-target prevention |

---

## 10. Development Roadmap

| Phase | Goal                                                                                                                                                                                                                | Status |
|---|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|-------|
| 0 | Environment setup (Java 25, IntelliJ, MDK, IDE launch)                                                                                                                                                              | ✅     |
| 1 | Mod identity — replace examplemod, package, loads in mods list                                                                                                                                                      | ✅     |
| 2 | **POC** — 3-state entity: find log → walk → break → deposit in chest                                                                                                                                                | ✅     |
| 3 | Custom blocks: WorkerChest, SalaryChest, SharedDepositChest                                                                                                                                                         | ✅     |
| 4 | Worker needs system: food, salary, tool, rest states                                                                                                                                                                | ✅     |
| 5 | Lumberjack Worker (full state machine, zone-aware, axe durability)                                                                                                                                                  | ✅     |
| 6 | Zone system: ZoneMarker block, ZoneAssignmentTool                                                                                                                                                                   | ✅     |
| 7 | Sorter Worker (multi-agent coordination milestone)                                                                                                                                                                  | ✅     |
| 8 | Miner Worker (ResourceNode V1, real zone mining V2)                                                                                                                                                                 | ✅     |
| 9 | Persistence: all data survives world reload                                                                                                                                                                         | ✅     |
| 10 | Polish: status display, sleep, flee, sounds, config file (Note: For phase10, discuss if you need Line-Of-Sight block breaking/detection. If it caused no issues throughout the phases, better not to implement it.) | ✅     |
| 11 | **Portfolio & CV** — GitHub README polish, CV bullets, architecture writeup; CV updated each subsequent phase                                                                                                        | ✅     |
| 12 | **Forester Worker** — plants saplings and bonemeals them in the Lumberjack's zone; closes the resource regeneration loop                                                                                            | ✅     |
| 13 | **Traveller** — permanent village NPC with camel companion; sells Traveller's Token (1 emerald); Token opens waypoint GUI (5 views: MAIN/WAYPOINTS/ADD/REMOVE/LOCATE); distance-scaled teleport cost + 5s cooldown; village spawn via PoiTypes.HOME bed clustering; world-shared SavedData; first use of CustomPacketPayload networking | ✅     |
| 14 | **Agent NPC** — one merchant per village selling all mod items for emeralds (survival-acquirable, no creative needed); vanilla `MerchantMenu` trade flow with a categorized custom screen (`AgentTradeMarkerPayload` + `ScreenEvent.Opening` swap); config-driven prices (`agent.price.*`); dawn spawn / kill-respawn via `AgentSavedData`; custom skin + spawn egg art | ✅     |
| 15 | **KI-2 fix & completion** — universal stuck-navigation detection implemented (base-class helper + Forester wiring); scope discussion concluded; all remaining ideas moved to §14 Possible Future Expansion; mod declared feature-complete | ✅     |

**MVP definition (Phase 2–9 complete ✅):** Mod loads, Lumberjack gathers wood autonomously in a zone, Sorter classifies and routes it to destination chests, economy constraints (food/salary/tools) enforced, concurrent Lumberjack+Sorter+Miner operation verified, full persistence across reloads (all worker state including carry state and task queues).

**Project status: FEATURE-COMPLETE as of Phase 15 (2026-07-12).** No further features are planned. Remaining work is portfolio/CV presentation only. Ideas for possible future expansion are preserved in §14 — they are records, not to-dos.

---

## 11. Preferred Development Workflow

1. **Confirm the NeoForge API surface** for the relevant feature before writing code. APIs change between versions.
2. **One feature per session.** Never scaffold multiple systems simultaneously.
3. **Sequence within a feature:** design class structure → implement → explain test steps → fix errors → move on.
4. **Per file, always state:** what the file is, where it lives, what it does, how to test it.
5. **On API errors:** use logs first. Do not guess. Check NeoForge changelog or MDK examples.
6. **Do not regenerate working code** to make cosmetic changes. Patch minimally.
7. **Code style:** clean OOP, no hardcoded job logic in base classes, prefer enums over magic strings for states.
8. **After every change, update `PATCHES.md`** — every new feature, bug fix, behaviour change, refactor, or addition gets a bullet in the correct phase section (`### New Features`, `### Bug Fixes`, or `### Changes` as appropriate). If a section doesn't exist yet, add it. Format: `- **Short title** — one-sentence description of what was done and why.` Never batch changes silently; every change gets its own bullet.

9. **When a phase is confirmed complete (all tests pass, logs reviewed), update all five docs:**
   - **`PATCHES.md`** — already kept current throughout; confirm nothing was missed.
   - **`CLAUDE.md`** — update the roadmap table (mark ✅), update the MVP line if applicable, update section 5.2 if new `WorkerState` values were added, update section 5.3/5.4 if new blocks or items were implemented, and update section 7 if a worker's actual V1 behaviour now differs from its spec blurb.
   - **`README.md`** — update the Roadmap table (mark ✅ Done), update the Worker Types table if a new worker is live, update the Storage System section if new blocks or categories exist, update the Technical Architecture state list if the FSM grew.
   - **`documentation/`** — update any `.md` files whose content no longer matches the implemented behaviour: FSM walkthroughs, state lists, block/item tables, API notes, worker descriptions, and the roadmap doc. If a new worker, block, item, or system was added, add or create the relevant doc file and register it in `documentation/README.md`.
   - **`documentation/portfolio/cv-framing.md`** — update the Numbers section (state count, worker count, block count), add any new technical talking points introduced by the phase, and revise the one-line description if the project scope expanded.

10. **When the user reports anything observed during a test run — bug, unexpected behaviour, oddity, or question about why something happened — read the most recent log file in `Test Logs/` before diagnosing or responding.** The log is the ground truth; never guess from code alone when runtime evidence is available.

---

## 12. Persistence Requirements

Saved per-worker (survives reload):
- Job type
- Linked chest positions (WorkerChest, SalaryChest, SharedDepositChest)
- Assigned zone (two corner block positions)
- Current worker state (where safe to resume)
- Held tool (axe/pickaxe) with durability
- `carriedItems` list (Lumberjack + Miner)
- `treeLogQueue` list (Lumberjack)
- Miner: `targetNode`, `currentResourceType`, node claim re-registered on load
- Sorter: `sorterStationPos`, `destChests` per-category map

**Implemented as of Phase 9.** All worker state survives world reload. `COLLECTING_DROP` resumes on reload: the gatherer's in-flight drop is UUID-tracked (`TrackedDrop` NBT key on `BaseWorkerEntity`) and item entities persist, so the worker re-finds its exact drop. The only intentionally volatile data is `blacklistedLogs` (session-only optimisation).

---

## 13. Balance Parameters

Configurable via `config/village_labor-common.toml` (generated on first launch):

| Parameter | Config key | Default |
|---|---|---|
| Salary interval | `salaryIntervalTicks` | 2 Minecraft days |
| Food interval | `foodIntervalTicks` | ~30 seconds of work |
| Miner carry capacity | `minerCarryCapacity` | 6 stacks |
| Max zone side length | `maxZoneSide` | 64 blocks |
| Sleep enabled | `sleep.enabled` | true |
| Flee enabled | `flee.enabled` | true |
| Flee detection radius | `flee.radius` | 8 blocks |
| Floating status display | `display.floatingStatus` | true |

Not yet configurable: work speed (slower than player), tool durability multiplier (1.0 normal), max worker count per zone.

---

## 14. Possible Future Expansion (ideas only — nothing planned)

The mod is **feature-complete as of Phase 15**. The Phase 15 scope discussion concluded that none of the ideas below justify further development for a personal-use + portfolio project. They are preserved here as a record in case the mod is ever expanded — they are NOT a to-do list.

- **Additional workers:** Farmer (till/plant/harvest crops, would close the food loop like the Forester closed the lumber loop), Fisher, Excavator (real terrain digging — needs safety checks), Courier (multi-hub logistics — prerequisite systems don't exist), Builder (blueprint construction — a project of its own).
- **Coordination upgrades (V2/V3, see §9):** task-claiming via a shared job board so two same-type workers never target the same tree/node/spot (the Miner's existing node-claim logic is the template), multi-sorter load balancing, dynamic tool/food requests, travel-cost-aware task selection.
- **Items:** `WorkerContract` (hire/fire contract replacing emerald salary), `ChestLinkerTool` (manual Sorter chest linking replacing auto-discovery) — see §5.4.
- **UI:** DestinationChest filter GUI (would be the mod's first custom container Menu/Screen), animated zone bounds / sorter sphere visualizer (scrolling shader, end-portal-style; a cheap particle/box-outline version is the pragmatic alternative).
- **Progression:** worker leveling (speed/carry bonuses with experience).

---

## 15. Quick Reference — CV Framing

> "Designed and built a Java-based autonomous multi-agent system — custom worker entities with explicit state machines, zone-bounded pathfinding, shared storage coordination, survival economy constraints, and full world-reload persistence."

Key technical talking points: Java OOP, 35-state FSM, multi-agent coordination, BFS tree traversal, UUID-tracked persistence, client-server entity data sync, NeoForge API.

---

## 16. Known Issues / Deferred Fixes

**None.** All previously tracked issues are resolved.

- **KI-1** (Lumberjack blacklist-based stuck detection) — superseded by KI-2; correctly never implemented independently.
- **KI-2** (universal stuck-navigation detection and reroute) — **fixed in Phase 15.** `BaseWorkerEntity.tickStuckDetection(BlockPos)` tracks the worker's block position each state tick; unchanged for 40 state ticks (~10 s) triggers escalating recovery: first a physical jump impulse (`tryHopOffObstacle`, one per stuck spot, checks the feet block AND the block below — a mob on a chest has the chest in its own feet block): hop OFF a partial-height block toward open air, or if boxed in by partial blocks, climb UP onto an adjacent one (next cycle hops down the far side); then reroute attempt 1 to a ±2-block offset of the *destination*; then attempt 2 escape-moves 2–4 blocks away from the *worker's own position*; after that the caller aborts the task to a safe state. `resetStuckDetection()` fires automatically on sleep start, flee start, and zone change in the base class.

  Two deliberate deviations from the original §16 spec, discovered during implementation:
  1. **Position tracking is NOT gated on `getNavigation().isInProgress()`.** An unreachable target makes the pathfinder complete a *partial* path to the nearest reachable point and go idle between re-issues — the gate would never fire in exactly the observed failure case. Static position while in a walking state is itself the stuck signal.
  2. **Only the Forester was wired up.** Code review showed the Lumberjack, Miner, and Sorter already carry proven local position-tracking stuck detection (12-tick cycles, approach-angle cycling, abort) in every walking state; per workflow rule 6 (patch minimally) those were left untouched. The Forester — the worker in both observed KI-2 incidents — now calls the universal helper in all 5 of its navigation states: `FETCHING_FORESTER_SUPPLIES` (abort → IDLE), `WALKING_TO_PLANT_SPOT` (abort → `FINDING_PLANT_SPOT`), `DEPOSITING_BYPRODUCTS` (abort → keep byproducts, resume cycle), `COLLECTING_SAPLING_DROP` / `COLLECTING_BYPRODUCT_DROP` (mid-path wedge → blacklist drop, rescan).

  Full change log in PATCHES.md Phase 15. Test plan (T-KI2-A: chest in blocked alcove → abort after ~30 s with reroute logs; T-KI2-B: open zone → no false positives) documented there and in `documentation/workers/forester.md`.

---

## 17. Developer Documentation Index

Located at `documentation/` in the project root. All docs are written from the actual source code.

| File | What's inside |
|---|---|
| [`documentation/README.md`](documentation/README.md) | Entry point, table of contents, quick-start |
| [`architecture/overview.md`](documentation/architecture/overview.md) | Economic loop, tick architecture, key constants |
| [`architecture/class-hierarchy.md`](documentation/architecture/class-hierarchy.md) | Full class tree, abstract method contract |
| [`architecture/state-machine.md`](documentation/architecture/state-machine.md) | All 35 `WorkerState` values, ASCII transition diagram, timing table |
| [`architecture/worker-coordination.md`](documentation/architecture/worker-coordination.md) | V1→V3 coordination tiers, overflow, chest auto-discovery |
| [`workers/lumberjack.md`](documentation/workers/lumberjack.md) | Full FSM walkthrough, BFS tree detection, stuck handling, axe lifecycle |
| [`workers/miner.md`](documentation/workers/miner.md) | Full FSM walkthrough, ResourceNode mining, pickaxe lifecycle, node claiming |
| [`workers/forester.md`](documentation/workers/forester.md) | FSM walkthrough, companion vs. solo modes, planting validation, bonemeal |
| [`workers/traveller.md`](documentation/workers/traveller.md) | Traveller NPC — camel, waypoint GUI, teleport system, village spawning |
| [`workers/agent.md`](documentation/workers/agent.md) | Agent NPC — village merchant, vanilla trade menu + categorized offers, config prices |
| [`workers/poc-worker.md`](documentation/workers/poc-worker.md) | POC entity — historical context, diff vs production workers |
| [`blocks/worker-chest.md`](documentation/blocks/worker-chest.md) | Accepted food/tool items, consumption logic |
| [`blocks/salary-chest.md`](documentation/blocks/salary-chest.md) | Emerald rate, timer behavior, stocking guide |
| [`blocks/deposit-chest.md`](documentation/blocks/deposit-chest.md) | Overflow handling, multi-worker sharing |
| [`blocks/sorter-station.md`](documentation/blocks/sorter-station.md) | Sphere radius, showSphere toggle, ZAT assignment flow, chest discovery logic |
| [`blocks/resource-node.md`](documentation/blocks/resource-node.md) | Resource types, mine durations, respawn mechanic, block models |
| [`systems/needs-system.md`](documentation/systems/needs-system.md) | `WorkerNeedsHelper` in full — all accepted items, axe durability table |
| [`systems/zone-system.md`](documentation/systems/zone-system.md) | `WorkerZone` containment, NBT, Phase 6 plan |
| [`systems/persistence.md`](documentation/systems/persistence.md) | What survives reload, what doesn't, state safety table |
| [`registry/registry-reference.md`](documentation/registry/registry-reference.md) | Every block/entity/item ID and language key |
| [`development/roadmap.md`](documentation/development/roadmap.md) | Phase 0–15 with expanded specs for Phases 6–9 |
| [`development/build-and-run.md`](documentation/development/build-and-run.md) | Java 25, Gradle commands, log monitoring, common issues |
| [`development/adding-a-worker.md`](documentation/development/adding-a-worker.md) | Step-by-step guide + skeleton code for new worker types |
| [`development/api-notes.md`](documentation/development/api-notes.md) | NeoForge 26.1.2 gotchas — ValueOutput/Input, equipment slot, tags |

> When the docs and the source code disagree, trust the source code and update the doc.
