# Autonomous Worker System
### A NeoForge Minecraft Mod

> Autonomous worker villagers that gather resources, sort materials, and route items — turning your survival world into a living village economy.

---

## Overview

The Autonomous Worker System adds custom worker entities to Minecraft that form a self-sustaining resource pipeline. Instead of using `/give` for common materials, you build an in-world labor economy: hire workers, assign them zones, stock their chests, and watch your village come alive.

Workers are not magic machines. They walk, use tools, eat food, sleep at night, and flee from danger. They stop when resources run out and wait for the player to resupply — keeping the system survival-balanced rather than overpowered.

**Platform:** NeoForge 26.2.0.11-beta · **Minecraft:** 26.2 · **Language:** Java 25

> **Single-player only.** This mod is a personal portfolio project, not designed or tested for server / multiplayer use. Use in single-player survival only.

---

## Core Features

### Worker Types
| Worker | Role |
|---|---|
| **Lumberjack** | Finds and chops trees in assigned lumber zone, collects drops, deposits logs into the shared chest |
| **Miner** | Mines assigned ResourceNode blocks in zone, produces raw resources (iron, coal, copper, gold, stone), deposits into shared chest |
| **Sorter** | Polls the shared deposit chest, classifies items into WOOD / STONE / ORES / MISC, and routes each batch to the matching destination chest |
| **Forester** | Plants saplings and bonemeals them in the lumber zone (Companion mode) or a standalone FORESTRY zone (Solo Planter mode). Collects sapling drops before fetching from the WorkerChest. Closes the resource regeneration loop. |
| **Traveller** *(Phase 13)* | Permanent village NPC with a leashed Camel companion. Wanders the village, sells a Traveller's Token (1 emerald). The Token opens a waypoint GUI: save named positions anywhere in the world, teleport to them for 2 emeralds. All waypoints are world-shared. Spawns automatically in every village. |
| **Agent** *(Phase 14)* | Permanent village merchant — every mod item (spawn eggs, chests, markers, tools) is purchasable for emeralds in survival, no creative mode needed. Uses the real vanilla trade menu with a collapsible categorized offer list (Spawn Eggs / Blocks / Tools). One per village, spawns at dawn, respawns if killed, wanders near its spawn by day and stands beside a bed at night. |

### Worker Economy
- **Tools** — Workers use and degrade real tools. No replacement tool in the chest = work stops.
- **Food** — Workers consume bread, vegetables, and meat from their Worker Chest. Hunger only builds while physically working — idle or searching workers eat nothing.
- **Salary** — Workers are paid in emeralds (1 emerald = 2 Minecraft days of work).
- **Safety** — Workers sleep at night and flee hostile mobs. An undefended village means idle workers.

### Storage System
```
WorkerChest         — tools and food for workers
SalaryChest         — emerald salary pool
SharedDepositChest  — all gatherers deposit here; Sorter pulls from this
DestinationChest    — one per category: WOOD / STONE / ORES / MISC
                      category set by sneak+right-click; auto-detected by Sorter
```

### Zone System
Workers only act inside player-defined rectangular zones, preventing accidental terrain destruction. Place two Zone Markers, assign the zone with the Zone Tool, link it to a worker.

### Multi-Agent Coordination
The resource pipeline connects independent agents:
```
Lumberjack / Miner → SharedDepositChest → Sorter → DestinationChests
```
Each agent operates independently but shares storage infrastructure.

### Modded-Block Compatibility
The Lumberjack resolves drops through the block's **loot table** (`Block.getDrops()`) instead of assuming every log drops itself. For vanilla logs the result is identical, but logs added by other mods drop whatever their loot table defines — including custom drops (e.g. resin + log) and multi-stack drops. The primary drop is spawned in-world and collected physically; any extra stacks from modded loot tables go straight into the worker's carry so nothing is left behind. Tree detection itself is tag-driven (`BlockTags.LOGS`), so modded trees are recognized automatically as long as they tag their logs the standard way.

---

## Technical Architecture

```
BaseWorkerEntity
├── LumberjackWorkerEntity
├── MinerWorkerEntity
├── SorterWorkerEntity
├── ForesterWorkerEntity
└── TravellerEntity          (Phase 13 — needs suppressed; ambient NPC + waypoint service)

Supporting systems:
  WorkerState (enum)       — explicit state machine per worker
  WorkerZone               — bounding-box zone definition
  WorkerNeedsHelper        — food, tool, salary validation utilities
```

Workers operate through explicit state machines. Shared base states: `IDLE`, `CHECKING_NEEDS`, `RESTING_NEEDS_FOOD/TOOL/SALARY`, `RESTING_FULL_CHEST`, `SLEEPING`, `FLEEING_FROM_DANGER`. Gatherer-shared states: `WALKING_TO_CHEST`, `DEPOSITING`, `COLLECTING_DROP`, `WAITING_FOR_DEPOSIT_CHEST`. Worker-specific states extend the base — the Lumberjack adds `FETCHING_AXE → FINDING_LOG → WALKING_TO_LOG → BREAKING_LOG`; the Miner adds `FETCHING_PICKAXE → FINDING_RESOURCE_NODE → WALKING_TO_NODE → MINING_NODE`; the Sorter adds `POLLING_DEPOSIT → WALKING_TO_DEPOSIT → TAKING_FROM_DEPOSIT → WALKING_TO_DESTINATION → DEPOSITING_SORTED`; the Forester adds `SCANNING_FOR_SAPLING_DROPS → COLLECTING_SAPLING_DROP → SCANNING_FOR_BYPRODUCTS → COLLECTING_BYPRODUCT_DROP → FETCHING_FORESTER_SUPPLIES → FINDING_PLANT_SPOT → WALKING_TO_PLANT_SPOT → PLANTING_SAPLING → APPLYING_BONEMEAL → DEPOSITING_BYPRODUCTS`.

Chest positions and zone assignments persist across world reloads via NeoForge NBT. Full carry-state persistence was completed in Phase 9; Phase 10 added floating status display, sleep, flee, sounds, TOML config, and zone visualizers.

---

## Roadmap

| Phase | Milestone                                                                                            | Status    |
|---|------------------------------------------------------------------------------------------------------|-----------|
| 0 | Environment setup                                                                                    | ✅ Done    |
| 1 | Mod identity & project scaffold                                                                      | ✅ Done    |
| 2 | POC — basic 3-state entity                                                                           | ✅ Done    |
| 3 | Core storage blocks                                                                                  | ✅ Done    |
| 4 | Worker needs system (food, salary, tools)                                                            | ✅ Done    |
| 5 | Lumberjack Worker                                                                                    | ✅ Done    |
| 6 | Zone system                                                                                          | ✅ Done    |
| 7 | Sorter Worker                                                                                        | ✅ Done    |
| 8 | Miner Worker                                                                                         | ✅ Done    |
| 9 | Full persistence                                                                                     | ✅ Done    |
| 10 | Polish (status display, sleep, flee, sounds, config, zone visualizer)                                | ✅ Done    |
| 11 | Portfolio & CV (README polish, CV bullets, architecture writeup)                                     | ✅ Done    |
| 12 | Forester Worker (sapling planting + bonemeal; closes the resource regeneration loop)                 | ✅ Done    |
| 13 | Traveller (permanent village NPC; camel companion; waypoint GUI; world-shared SavedData; NeoForge networking) | ✅ Done    |
| 14 | Agent NPC (village merchant; sells all mod items via the vanilla trade menu with categorized offers)  | ✅ Done    |
| 15 | KI-2 stuck-navigation fix; scope discussion concluded; mod declared feature-complete                | ✅ Done    |

**Completed:** Phases 2–14 ✅ — Lumberjack gathers wood, Forester replants saplings and bonemeals them, Miner works ResourceNodes, Sorter classifies and routes items, economy constraints (food/salary/tools) enforced, full persistence across world reloads, Phase 10 polish (floating status display, sleep/flee, sounds, TOML config, zone visualizer, animated chests, spawn eggs), Phase 11 portfolio & CV writeup, Phase 13 Traveller NPC (camel companion, waypoint GUI, village auto-spawn, NeoForge CustomPacketPayload networking), and Phase 14 Agent NPC (vanilla `Merchant` trade integration, categorized custom trade screen, config-driven prices, one-per-village SavedData spawning). Phase 15 closed the last tracked issue (KI-2 universal stuck-navigation detection) and concluded the future-scope discussion.

**The mod is feature-complete.** No further features are planned; ideas that were considered and set aside are recorded under Possible Future Expansion below.

---

## Portfolio / CV Framing

This project is designed to demonstrate meaningful CS skills beyond a simple game mod:

- **Java & OOP** — abstract base class with template method pattern, immutable value objects, stateless utility classes
- **State machines** — 35-state explicit enum FSM per worker, with interrupt-resume, graceful degradation, and safe reload classification
- **Autonomous agents** — workers with goals, needs, memory, and independent decision-making; goals and interruptions handled without player involvement
- **Multi-agent coordination** — shared deposit chest with overflow handling and resource claiming; gatherers and classifier agent operate independently
- **Algorithm design** — BFS tree traversal, stuck detection, UUID-tracked in-world item collection
- **Pathfinding** — zone-bounded `PathfinderMob` navigation, obstacle avoidance, stuck detection with blacklisting
- **Persistence** — full FSM + inventory + task queue persistence via NeoForge NBT API; sentinel value pattern; entity UUID tracking across reloads
- **Client-server architecture** — `EntityDataAccessor` for real-time FSM status sync; server-authoritative state; client-only spatial visualizers via geometry events
- **Event-driven programming** — NeoForge event bus, deferred registries, tick-driven simulation, TOML config system
- **Vanilla-system integration** — implemented Minecraft's `Merchant` interface against the untouched vanilla trade menu (payment, slots, shift-click all vanilla), with a custom categorized offer screen swapped in client-side via a marker packet + screen-opening event

**CV one-liner:**
> Designed and built a Java-based autonomous multi-agent system — custom worker entities with explicit state machines, zone-bounded pathfinding, shared storage coordination, survival economy constraints, and full world-reload persistence.

---

## Setup & Build

**Prerequisites:**
- Java 25
- IntelliJ Idea

**Supported Minecraft versions** (one branch per MC version — check out the branch matching your game):

| Branch | Minecraft | NeoForge | Jar |
|---|---|---|---|
| `master` | 26.1.2 | 26.1.2.71 | `village_labor-1.0.0.jar` |
| `MC-26.2-Port` | 26.2 | 26.2.0.11-beta | `village_labor-1.0.0+26.2.jar` |

**Run in development:**
```bash
git clone -b MC-26.2-Port https://github.com/itani-jr-404/village-labor.git
cd village-labor/MDK-26.1.2-NeoGradle-main
./gradlew runClient
```

**Build the jar:** run `./gradlew build` in the same folder. The jar is written to `build/libs/`.

**Install:** install the matching NeoForge version from the table above, then put the jar for your Minecraft version in your `mods` folder.

**Report a bug:** [open an issue](https://github.com/itani-jr-404/village-labor/issues).

---

## License

Released under the [MIT License](LICENSE).

---

## Design Principles

- Workers are survival-balanced, not overpowered — they require ongoing player investment
- Workers must be physically visible in the world — no teleporting, no instant actions
- The system replaces boring repetition, not meaningful gameplay
- Start simple; expand modularly — the Miner starts with ResourceNodes, the Forester expands the lumber loop

---

## What This Is Not

- Not a MineColonies clone
- Not a player-blueprint builder (no schematics in V1)
- Not a creative-mode cheat tool
- Not a cross-platform mod (NeoForge only)

---

## Known Issues

None. The last tracked issue (KI-2, universal stuck-navigation detection) was fixed in Phase 15: `BaseWorkerEntity` now detects a worker whose position hasn't changed for ~10 seconds in a walking state, reroutes twice to nearby offsets of the target, and cleanly aborts the task if still stuck — so no worker can hold a walking state forever against blocked geometry.

---

## Possible Future Expansion

The mod is feature-complete; nothing below is planned. These ideas were evaluated during the Phase 15 scope discussion and preserved as a record in case the mod is ever expanded:

- Additional workers: Farmer, Fisher, Excavator, Courier, Builder
- Task claiming via a shared job board (V2/V3 multi-agent coordination, multi-sorter load balancing)
- DestinationChest filter GUI and manual chest-linking tool
- Worker leveling system
- Animated zone / sorter-sphere visualizer

---

*Personal survival mod and CS portfolio project. Not affiliated with MineColonies or any other Minecraft mod project.*
