# Architecture Overview

## Core Economic Loop

```
Player supplies:
  WorkerChest  ← food + tools (axe, etc.)
  SalaryChest  ← emeralds

Worker lifecycle each cycle:
  IDLE → CHECKING_NEEDS → [work states] → DEPOSITING → IDLE

Gatherer worker (Lumberjack):
  Finds log in zone → chops → collects drops → walks to DepositChest → deposits → IDLE

Current flow (Phases 7–11, complete):
  Gatherer → SharedDepositChest → Sorter → DestinationChests
```

## Design Principles

| Principle | Implementation |
|---|---|
| Workers cost resources | Food consumed every 30s, emerald every 2 MC days, axe degrades per chop |
| Workers stay in zones | `WorkerZone.contains()` bounds log search; no acting outside zone |
| World feels alive | Workers physically walk, interact with blocks, are visible; no teleporting |
| Survival balance | Workers are slower than a player, stop when chest is full, can be killed |
| Modular, not monolithic | New workers extend `BaseWorkerEntity`; no job logic in base class |
| Persistence | Worker state, chest positions, zone, and axe survive world reload |
| Step-by-step development | One system per phase; build → test → fix → next |

## System Map

```
┌──────────────────────────────────────────────────────────────┐
│  VillageLabor.java  (mod entrypoint, registry wiring)        │
│  VillageLaborClient.java  (client-side renderer registration) │
└────────────────────┬─────────────────────────────────────────┘
                     │ registers
        ┌────────────┼────────────────────┐
        ▼            ▼                    ▼
  ModEntities    ModBlocks          ModBlockEntities
  (entity types) (block + BlockItem) (block entity types)
        │            │                    │
        ▼            ▼                    ▼
  Workers        Chest blocks        Chest block entities
  ─────────────  ────────────────    ──────────────────────
  BaseWorkerEntity  AbstractWorkerChestBlock  WorkerChestBlockEntity
  └── LumberjackWorkerEntity  ├── WorkerChestBlock    SalaryChestBlockEntity
  └── PocWorkerEntity         ├── SalaryChestBlock    DepositChestBlockEntity
                              └── DepositChestBlock

  Shared utilities:
  WorkerNeedsHelper  (static food/tool/salary checks)
  WorkerZone         (bounding-box containment)
  WorkerState        (enum — canonical FSM states)
```

## Tick Architecture

Workers run server-side only. The `tick()` method in `BaseWorkerEntity`:

1. Increments tick counters every game tick
2. Runs `scanForChests()` every tick (lightweight position validation)
3. Evaluates the state machine every **5 ticks (0.25 seconds)**
4. Checks and consumes salary every **48,000 ticks (2 Minecraft days)**
5. Checks and consumes food every **600 ticks (30 seconds)**

Client-side: `if (level().isClientSide()) return;` guards all logic — no double-execution.

## Key Numbers

| Constant | Value | Meaning |
|---|---|---|
| `TICK_RATE` | 5 | State machine frequency (every 0.25s) |
| `SALARY_INTERVAL_TICKS` | 48,000 | 1 emerald per 2 Minecraft days |
| `FOOD_INTERVAL_TICKS` | 600 | 1 food item per 30 seconds |
| Chest scan range | ±20 blocks XZ, ±4 blocks Y | Auto-discovery radius |
| Max health | 20.0 | Same as player |
| Movement speed | 0.3 | Slightly slower than player (0.35) |
| Follow range | 32.0 | Pathfinding awareness radius |

## Config File (Phase 10)

`Config.java` reads from `config/village_labor-common.toml` (generated on first launch). These settings override the hardcoded defaults at startup:

| Setting | Default | What it controls |
|---|---|---|
| `salaryIntervalTicks` | 48,000 | Emerald consumption rate |
| `foodIntervalTicks` | 600 | Food consumption rate |
| `minerCarryCapacity` | 16 | Items miner carries before depositing |
| `maxZoneSide` | 64 | Maximum zone length on any axis |
| `sleepEnabled` | true | Toggle night-time sleep behavior |
| `fleeEnabled` | true | Toggle hostile-mob flee behavior |
| `fleeRadius` | 8.0 | Flee detection radius in blocks |
| `display.floatingStatus` | true | Toggle floating status name tag |
