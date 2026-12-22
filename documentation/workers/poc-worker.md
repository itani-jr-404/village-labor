# POC Worker

**Class:** `PocWorkerEntity.java`
**Entity ID:** `village_labor:poc_worker`
**Spawn egg:** `village_labor:poc_worker_spawn_egg`

The POC Worker is a proof-of-concept entity built during Phase 2. It is **not** part of the production worker hierarchy and is kept for historical reference only.

---

## Key Differences from Production Workers

| Aspect | POC Worker | Lumberjack / Future Workers |
|---|---|---|
| Base class | Extends `PathfinderMob` directly | Extends `BaseWorkerEntity` |
| Tick rate | Every 20 ticks (1 second) | Every 5 ticks (0.25 seconds) |
| Log detection | `Blocks.OAK_LOG` only | `BlockTags.LOGS` (all wood types) |
| Search range | ±16 XZ, ±3 Y | ±20 XZ, +20/−10 Y |
| Axe handling | Axe stays in WorkerChest; `WorkerNeedsHelper.damageAxe()` called remotely | Axe removed from chest into `heldAxe` field |
| Tree detection | Single log only — no BFS | Full BFS tree collection |
| Stuck detection | None | 3-second stuck detection with leaf clearing |
| Chest fallback | Falls back to vanilla chest if no DepositChest found | No vanilla chest fallback |
| Zone awareness | None | Respects `assignedZone` bounds |
| Drop collection | Immediate, 3-block radius | Two-phase with fall wait and item chase |

---

## What it Demonstrates (Phase 2)

The POC Worker was the first test that the core loop worked end-to-end:

1. Entity loads in the world
2. Scans for chests (WorkerChest, SalaryChest, DepositChest)
3. Validates needs (salary, food, axe in chest)
4. Finds an oak log within 16 blocks
5. Walks to it
6. Breaks it and collects the drop
7. Walks to the nearest chest (DepositChest or vanilla chest fallback)
8. Deposits the oak log
9. Returns to IDLE

---

## Should You Use It?

No. Use the `LumberjackWorkerEntity` for all practical testing. The POC Worker may be removed or replaced in a later phase.

It remains registered and spawnable so that any Phase 2 test worlds don't break on upgrade.

---

## States Used

The POC Worker handles states directly in its own `tick()` method without delegating to a base class:

- `IDLE`
- `CHECKING_NEEDS`
- `FINDING_LOG`
- `WALKING_TO_LOG`
- `BREAKING_LOG`
- `COLLECTING_DROP`
- `WALKING_TO_CHEST`
- `DEPOSITING`
- `RESTING_NEEDS_FOOD`
- `RESTING_NEEDS_TOOL`
- `RESTING_NEEDS_SALARY`
- `RESTING_FULL_CHEST`
- `WAITING_FOR_DEPOSIT_CHEST`
