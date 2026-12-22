# Autonomous Worker System — Developer Documentation

**Mod ID:** `village_labor`
**Platform:** NeoForge 26.1.2.71 (official) / Minecraft 26.1.2
**Language:** Java 25
**Package:** `com.villagelabor.mod`

Workers are autonomous agents with explicit state-machine behavior, shared storage coordination, and a survival-balanced economy of food, tools, and emerald salary.

---

## Table of Contents

### Architecture
| Doc | What's inside |
|---|---|
| [overview.md](architecture/overview.md) | Economic loop, design principles, high-level system diagram |
| [class-hierarchy.md](architecture/class-hierarchy.md) | Full class tree with responsibilities |
| [state-machine.md](architecture/state-machine.md) | All 35 `WorkerState` values, transition diagram, timing; Traveller special-usage note |
| [worker-coordination.md](architecture/worker-coordination.md) | How agents share storage (V1→V3 coordination tiers) |

### Workers
| Doc | What's inside |
|---|---|
| [lumberjack.md](workers/lumberjack.md) | Full FSM walkthrough, BFS tree detection, stuck handling, axe lifecycle |
| [miner.md](workers/miner.md) | Full FSM walkthrough, ResourceNode mining, pickaxe lifecycle, node claiming |
| [forester.md](workers/forester.md) | FSM walkthrough, companion vs. solo modes, planting spot validation, bonemeal application |
| [traveller.md](workers/traveller.md) | Traveller NPC — camel companion, waypoint GUI, teleport system, village spawning logic |
| [agent.md](workers/agent.md) | Agent NPC — village merchant, vanilla trade menu with categorized offers, config-driven prices, one-per-village spawning |
| [poc-worker.md](workers/poc-worker.md) | POC entity — historical context, differences from production workers |

### Blocks
| Doc | What's inside |
|---|---|
| [worker-chest.md](blocks/worker-chest.md) | Worker supply chest — food and tools |
| [salary-chest.md](blocks/salary-chest.md) | Emerald salary chest — rate, depletion behavior |
| [deposit-chest.md](blocks/deposit-chest.md) | Shared deposit chest — overflow handling, multi-worker use |
| [sorter-station.md](blocks/sorter-station.md) | SorterStation — sphere radius, showSphere toggle, ZAT assignment flow |
| [resource-node.md](blocks/resource-node.md) | ResourceNode — resource types, mine durations, respawn mechanic |

### Systems
| Doc | What's inside |
|---|---|
| [needs-system.md](systems/needs-system.md) | Food, tool, salary validation — accepted items, state transitions |
| [zone-system.md](systems/zone-system.md) | `WorkerZone` — two-corner bounding box, containment, NBT |
| [persistence.md](systems/persistence.md) | What survives world reload, what doesn't, state safety table, entity data sync |

### Registry
| Doc | What's inside |
|---|---|
| [registry-reference.md](registry/registry-reference.md) | Every registered block, entity, block-entity, item ID |

### Development
| Doc | What's inside |
|---|---|
| [roadmap.md](development/roadmap.md) | Phase 0–15 plan, current status, MVP definition |
| [build-and-run.md](development/build-and-run.md) | Java 25, IntelliJ setup, Gradle run configurations |
| [adding-a-worker.md](development/adding-a-worker.md) | Step-by-step guide to implementing a new worker type |
| [api-notes.md](development/api-notes.md) | NeoForge 26.1.2-specific gotchas and API decisions |

---

## Quick Start

1. **Build:** `./gradlew build` (requires Java 25)
2. **Run client:** `./gradlew runClient` in IntelliJ or terminal
3. **Spawn a worker:** creative inventory → Spawn Eggs → Lumberjack Spawn Egg
4. **Required setup:** place a Worker Chest (food + axe), Salary Chest (emeralds), and Deposit Chest within 20 blocks of the worker

See [build-and-run.md](development/build-and-run.md) for full setup instructions.
