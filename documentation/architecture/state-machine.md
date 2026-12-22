# Worker State Machine

All states are defined in `WorkerState.java` as a single enum shared across all worker types. Total: 35 states (8 base + 4 gatherer-shared + 4 lumberjack + 4 miner + 5 sorter + 10 forester).

## State List

### Base States (all workers)

| State | Worker halts? | Description |
|---|---|---|
| `IDLE` | No — transitions immediately | Entry point each cycle; goes to `CHECKING_NEEDS` |
| `CHECKING_NEEDS` | No — transitions immediately | Validates salary, food, and tool in sequence |
| `RESTING_NEEDS_FOOD` | Yes | No food in WorkerChest; polls until food appears |
| `RESTING_NEEDS_TOOL` | Yes | No tool in hand or chest; polls until tool available |
| `RESTING_NEEDS_SALARY` | Yes | No emeralds in SalaryChest; polls until emeralds appear |
| `RESTING_FULL_CHEST` | Yes | DepositChest is full; polls until space opens |
| `SLEEPING` | Yes | Night-time rest; worker walks home to WorkerChest at nightfall, stands asleep until morning, then resumes pre-sleep state (`StateBeforeSleep` persisted). Status shows `Z → Zz → Zzz` once settled, "Heading home" while walking. |
| `FLEEING_FROM_DANGER` | No — active movement | Flee restricted to 8 mob types matching vanilla villager flee list (zombie variants, evoker, vindicator, pillager, illusioner, ravager, vex, zoglin). Resumes pre-flee state (`StateBeforeFlee` persisted) after ~0.5s of confirmed calm. |

### Shared Gatherer States (Lumberjack + Miner)

| State | Description |
|---|---|
| `COLLECTING_DROP` | Picking up item drops; chases drifted items with timeout |
| `WALKING_TO_CHEST` | Navigating to DepositChest with stuck detection |
| `DEPOSITING` | Transferring carried items into DepositChest |
| `WAITING_FOR_DEPOSIT_CHEST` | No deposit chest in range; holds items until one is found |

### Lumberjack States

| State | Description |
|---|---|
| `FETCHING_AXE` | Walking to WorkerChest to physically pick up an axe |
| `FINDING_LOG` | Scanning zone for a log block using BFS tree detection |
| `WALKING_TO_LOG` | Navigating to the target log with stuck detection |
| `BREAKING_LOG` | Destroying the log block and damaging the held axe |

### Miner States

| State | Description |
|---|---|
| `FETCHING_PICKAXE` | Walking to WorkerChest to physically pick up a pickaxe |
| `FINDING_RESOURCE_NODE` | Scanning zone AABB for the nearest unclaimed `ResourceNodeBlock` |
| `WALKING_TO_NODE` | Navigating to target node; stuck detection skips and re-searches on failure |
| `MINING_NODE` | Mining for N ticks (per-resource duration); destroys+respawns block, spawns item entity |

### Forester States

| State | Description |
|---|---|
| `SCANNING_FOR_SAPLING_DROPS` | **Companion mode only.** Scans zone AABB for dropped sapling item entities from leaf decay |
| `COLLECTING_SAPLING_DROP` | **Companion mode only.** Navigates to and picks up the nearest sapling item entity |
| `SCANNING_FOR_BYPRODUCTS` | **Companion mode only.** Scans zone AABB for dropped sticks/apples from leaf decay |
| `COLLECTING_BYPRODUCT_DROP` | **Companion mode only.** Navigates to and picks up the nearest stick/apple item entity |
| `FETCHING_FORESTER_SUPPLIES` | Walks to WorkerChest, takes saplings and bonemeal; clears unreachable-drop blacklists |
| `FINDING_PLANT_SPOT` | Scans zone for empty ground with 10-block clearance and 3-block horizontal spacing |
| `WALKING_TO_PLANT_SPOT` | Navigates to chosen planting spot; re-validates the spot on each tick |
| `PLANTING_SAPLING` | Places sapling block at `targetSpot.above()`; backs away before bonemealing |
| `APPLYING_BONEMEAL` | Applies bonemeal up to `bonemealApplications` times or until the sapling grows into a tree |
| `DEPOSITING_BYPRODUCTS` | Walks to SharedDepositChest, deposits accumulated sticks and apples |

## State Transition Diagram

```
                    ┌──────────────────────────────────┐
                    │              IDLE                 │
                    └─────────────────┬────────────────┘
                                      │ always
                                      ▼
                           ┌──────────────────┐
                           │  CHECKING_NEEDS  │◄─────────────────────────────┐
                           └──────────────────┘                              │
                    ┌──────────┬──────────┬──────────┐                       │
                    │          │          │           │                       │
               no salary   no food   no tool     all met                     │
                    │          │          │           │                       │
                    ▼          ▼          ▼           ▼                       │
           ┌──────────┐ ┌──────────┐ ┌──────────┐  ┌───────────────┐        │
           │RESTING_  │ │RESTING_  │ │FETCHING_ │  │  FINDING_LOG  │        │
           │NEEDS_    │ │NEEDS_    │ │AXE       │  └──────┬────────┘        │
           │SALARY    │ │FOOD      │ └────┬─────┘         │ found tree       │
           └────┬─────┘ └────┬─────┘     │ got axe        │                 │
                │ salary     │ food       │ → IDLE         ▼                 │
                │ found      │ found      │          ┌──────────────┐        │
                └────────────┴────────────────────────►WALKING_TO_ │        │
                                                     │ LOG          │        │
                                                     └──────┬───────┘        │
                                                            │ in range        │
                                                            ▼                 │
                                                    ┌──────────────┐         │
                                                    │ BREAKING_LOG │         │
                                                    └──────┬───────┘         │
                                                           │ block broken     │
                                                           ▼                  │
                                                   ┌───────────────┐         │
                                                   │COLLECTING_DROP│         │
                                                   └──────┬────────┘         │
                                                          │                   │
                                         ┌───────────────┴────────────┐      │
                                    more logs                    tree done    │
                                    in queue                          │       │
                                         │                            ▼       │
                                         └──► WALKING_TO_LOG  ┌────────────┐ │
                                                               │WALKING_TO_ │ │
                                                               │CHEST       │ │
                                                               └──────┬─────┘ │
                                                                      │        │
                                                                 ┌────┴────┐  │
                                                            full │         │  │
                                                                 ▼    at chest │
                                                          ┌──────────┐  ▼     │
                                                          │RESTING_  │ DEPOSITING
                                                          │FULL_CHEST│  │     │
                                                          └──────────┘  │     │
                                                                   space opens │
                                                                         └─────┘
                                                                    all deposited
                                                                         │
                                                                         └──► IDLE
```

## Transition Rules

### CHECKING_NEEDS priority order
Checks are evaluated **in this exact order** — a later check is never reached if an earlier one fails:

1. `hasSalary()` — if false → `RESTING_NEEDS_SALARY`
2. `hasFood()` — if false → `RESTING_NEEDS_FOOD`
3. `hasRequiredTool()` / `onToolMissing()` — if false → `FETCHING_AXE` or `RESTING_NEEDS_TOOL`
4. All pass → `onNeedsSatisfied()` → `FINDING_LOG`

### Resting state resume conditions
Each resting state polls on every state-machine tick (every 5 ticks / 0.25s):

| Resting state | Resume condition |
|---|---|
| `RESTING_NEEDS_SALARY` | `hasSalary()` returns true → `CHECKING_NEEDS` |
| `RESTING_NEEDS_FOOD` | `hasFood()` returns true → `CHECKING_NEEDS` |
| `RESTING_NEEDS_TOOL` | `hasRequiredTool()` OR chest has axe → `CHECKING_NEEDS` |
| `RESTING_FULL_CHEST` | Any empty slot or stackable slot in DepositChest → `DEPOSITING` or `WALKING_TO_CHEST` |
| `WAITING_FOR_DEPOSIT_CHEST` | `depositChestPos != null` → `WALKING_TO_CHEST` |

### Periodic interrupts
Two timers run independently of the state machine and can override state mid-cycle:

| Timer | Frequency | Action |
|---|---|---|
| Salary | Every 48,000 ticks (2 MC days) | Consume 1 emerald or → `RESTING_NEEDS_SALARY` |
| Food | Every 600 ticks (30 seconds) | Consume 1 food or → `RESTING_NEEDS_FOOD` |

These interrupts fire **before** the state machine switch, so they take priority over any running state.

Two additional interrupts are evaluated at the top of every state-machine tick:

| Trigger | Frequency | Action |
|---|---|---|
| Night (`Level.isDarkOutside()`) | Every tick | Interrupt any state → `SLEEPING`; save interrupted state to `StateBeforeSleep` |
| Hostile mob within flee radius | Every tick (4×/second) | Interrupt any state → `FLEEING_FROM_DANGER`; save to `StateBeforeFlee` |

Sleep and flee are both suspending — all saved states are restored after the interrupt resolves.

## Timing Reference

| Operation | Ticks | Real time |
|---|---|---|
| State machine tick | 5 | 0.25 seconds |
| Food consumption | 600 | 30 seconds |
| Salary consumption | 48,000 | ~40 minutes (2 MC days) |
| Stuck detection threshold | 12 state-ticks | 3 seconds |
| Max stuck cycles before blacklist | 3 | 9 seconds total |
| Item fall wait | 8 state-ticks | 2 seconds |
| Item chase timeout | 12 state-ticks | 3 seconds |
