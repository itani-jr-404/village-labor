# Lumberjack Worker

**Class:** `LumberjackWorkerEntity.java`
**Entity ID:** `village_labor:lumberjack`
**Spawn egg:** `village_labor:lumberjack_spawn_egg` (Creative → Spawn Eggs)

The Lumberjack is the first production worker. It finds trees inside its assigned zone, chops all logs using BFS traversal, collects the drops, and deposits them in the DepositChest.

---

## State Flow (in order)

```
IDLE → CHECKING_NEEDS → FETCHING_AXE → FINDING_LOG → WALKING_TO_LOG
     → BREAKING_LOG → COLLECTING_DROP → [next log or deposit]
     → WALKING_TO_CHEST → DEPOSITING → IDLE
```

---

## Phase 1: CHECKING_NEEDS

`BaseWorkerEntity.handleCheckingNeeds()` runs first. If all pass, `onNeedsSatisfied()` sets `FINDING_LOG`.

If no axe in hand:
- Chest has axe → `FETCHING_AXE`
- Chest empty → `RESTING_NEEDS_TOOL`

---

## Phase 2: FETCHING_AXE

The Lumberjack walks to the `WorkerChest` and physically removes the axe from the chest inventory into its `heldAxe` field.

```java
// Arrival check: distanceToSqr < 9 (within 3 blocks)
if (distSq < 9) {
    takeAxeFromChest();    // removes from WorkerChestBlockEntity slot
    heldAxe = stack.copy();
    state = WorkerState.IDLE;  // re-run needs check before working
}
```

After fetching, the worker returns to `IDLE` to re-validate all needs before starting work.

**Why hold the axe in a field instead of the equipment slot?**
Vanilla has an 8.5% chance of dropping equipped items on death. By keeping the axe only in `heldAxe`, that random drop system never applies. The axe is manually dropped via `dropCustomDeathLoot()` at 100% chance. The server mirrors `heldAxe` into the display-only main-hand equipment slot (via `CrossedArmsItemLayer`, the same layer vanilla villagers use) while the worker is actively on the job — including walking to/from work and fleeing — and clears it during idle, resting, or sleeping states. Main-hand drop chance is zeroed to prevent duplication with `dropCustomDeathLoot`. A 2-second hide debounce prevents flickering between trees. (Implemented Phase 10.)

---

## Phase 3: FINDING_LOG

Scans a rectangular region for any log block matching `BlockTags.LOGS` (all log types, all wood species).

**Search bounds:**

| Axis | Default (no zone) | With assigned zone |
|---|---|---|
| Horizontal (X/Z) | ±20 blocks | Intersected with zone bounds |
| Up | +20 blocks | Intersected with zone bounds |
| Down | -10 blocks | Intersected with zone bounds |

When a log is found, BFS runs immediately to collect the entire connected tree.

### BFS Tree Collection

```
bfsCollectLogs(startLog):
  Uses 26-neighbor adjacency (all diagonals)
  Skips blacklisted positions
  Caps at MAX_TREE_LOGS = 64
  Returns ordered List<BlockPos> of the whole tree
```

The result becomes `treeLogQueue`. The worker then calls `advanceToNextLogOrDeposit()` to target the first log.

---

## Phase 4: WALKING_TO_LOG

The worker navigates toward `targetLog`. Breaking reach is checked with:

```java
isWithinBreakingReach(log):
  distanceToSqr < 9.0         → true (within 3 blocks, any direction)
  dx ≤ 2.5, dz ≤ 2.5,
    0 ≤ dy ≤ 10.0             → true (above: tall trees)
  dx ≤ 2.0, dz ≤ 2.0,
    -3.0 ≤ dy < 0             → true (slightly below: slopes)
```

### Stuck Detection

Every state-machine tick, the worker's position is compared to the previous tick:

1. Same position → `stuckTickCount++`
2. `stuckTickCount >= 12` (3 seconds) → stuck cycle triggered:
   - Clear nearby leaves (±3 block radius, `BlockTags.LEAVES`, silently destroyed)
   - `totalStuckCycles++`
   - If `totalStuckCycles >= 3` → **blacklist** this log position and skip it
3. Different position → reset counters

**Blacklisting** prevents the worker from returning to an unreachable log indefinitely. The blacklist is in-memory only; it clears on world reload.

**Navigation:** On high logs, Y-target is clamped to the worker's own Y to avoid pathfinding failures on tall trees:
```java
int navY = (targetLog.getY() > workerY) ? workerY : targetLog.getY();
```

---

## Phase 5: BREAKING_LOG

```java
if (level().getBlockState(targetLog).is(BlockTags.LOGS)) {
    List<ItemStack> drops = Block.getDrops(state, level, pos, null, this, heldAxe);
    level().destroyBlock(targetLog, false);          // break without vanilla loot
    // Primary drop spawned in-world as UUID-tracked entity
    spawnTrackedDrop(x+0.5, y+0.7, z+0.5, drops.get(0));
    // Extra stacks from modded multi-drop loot tables go directly to carriedItems
    for (int i = 1; i < drops.size(); i++) carriedItems.add(drops.get(i));
    damageHeldAxe();                                 // -1 durability to heldAxe field
    state = WorkerState.COLLECTING_DROP;
}
```

`Block.getDrops()` is used instead of `block.asItem()` so modded logs that define custom loot tables (multiple drop stacks, tool-dependent drops, etc.) behave correctly. For vanilla logs the result is identical. The primary drop is spawned in-world and UUID-tracked; extra stacks go straight to `carriedItems`. Player-dropped logs are never collected.

If the axe breaks on this chop (`heldAxe` becomes empty):
- If carrying items → `WALKING_TO_CHEST` (deposit first)
- If not carrying → `onToolMissing()` (fetch or rest)

The tree queue is cleared on axe break so the worker re-detects trees with a fresh axe.

---

## Phase 6: COLLECTING_DROP

A two-phase collection strategy to handle physics drops. All phases look up the worker's own spawned drop **by entity UUID** (`findTrackedDrop()` in `BaseWorkerEntity`) — player-dropped logs are ignored.

A minimum delay of `MIN_COLLECT_WAIT = 2` state-ticks (0.5s) runs first so the drop is visible before pickup (mirrors the Miner). It consumes the first 2 of the 8 `MAX_COLLECT_WAIT` ticks, so total give-up timing is unchanged.

**Phase A: Immediate collection**
Searches a 5×12×5 box around the worker for the tracked drop. If found, takes exactly 1 log from it (player logs that merged into the drop are left behind).

**Phase B: Wait for falling item**
If not found immediately, waits up to `MAX_COLLECT_WAIT = 8` state-ticks (2 seconds) for the item to settle.

**Phase C: Chase drifted item**
If the tracked drop still not found near the worker after wait (searched in a 20×20 box):
- Drop fell more than 3 blocks down → give up (can't safely retrieve)
- Otherwise → chase it for up to `MAX_CHASE_WAIT = 12` state-ticks (3 seconds)
- If still not collected after chase → give up and advance

A tracked drop that was stolen, despawned, or merged into another item entity is treated as lost — the worker gives up and advances.

After collecting (or giving up), calls `afterCollecting()` → clears the tracked UUID → `advanceToNextLogOrDeposit()`.

---

## Phase 7: WALKING_TO_CHEST → DEPOSITING

`WALKING_TO_CHEST`: navigates to `depositChestPos`. Has its own stuck detection (leaf clearing after 3 seconds, same as log navigation).

`DEPOSITING`: iterates `carriedItems` and calls `tryDeposit()` for each:
1. First pass: find existing slot with matching item and room to stack
2. Second pass: find any empty slot

If no slot accepts the item → `RESTING_FULL_CHEST`.

All items deposited → `state = IDLE`, `targetChest = null`.

---

## Axe Lifecycle Summary

```
1. Player puts axe in WorkerChest
2. Worker in CHECKING_NEEDS → hasRequiredTool() = false (heldAxe empty)
3. onToolMissing() → FETCHING_AXE
4. Worker walks to WorkerChest, removes axe from chest slot into heldAxe field
5. Worker chops: damageHeldAxe() called each break
6. Axe breaks (damage >= maxDamage): heldAxe = ItemStack.EMPTY
7. Worker deposits any carried items, then calls onToolMissing() again
8. Player must put a new axe in WorkerChest to resume work
```

---

## NBT Persistence

Saved on world close, loaded on world open:

| Key | Type | Notes |
|---|---|---|
| `WorkerState` | String | From base class |
| `SalaryTimer` | Int | From base class |
| `FoodTimer` | Int | From base class |
| `WorkerChest` | Child node (x/y/z) | From base class |
| `SalaryChest` | Child node (x/y/z) | From base class |
| `DepositChest` | Child node (x/y/z) | From base class |
| `Zone` | Child node (c1/c2) | From base class |
| `TargetLog` | Child node (x/y/z) | Lumberjack-specific |
| `TargetChest` | Child node (x/y/z) | Lumberjack-specific |
| `HeldAxe` | Child node (id string, Damage int) | Lumberjack-specific |

**Also persisted (Phase 9):**
- `CarriedItems` — items being carried to the deposit chest (count + indexed children)
- `TreeLogQueue` — remaining logs in the current tree (count + indexed BlockPos)

**Not persisted (session-only by design):**
- `blacklistedLogs` — blacklist resets each world load (intentional: avoids stale skip entries across sessions)

---

## Constants Reference

| Constant | Value | Effect |
|---|---|---|
| `LOG_SEARCH_RANGE_H` | 20 | Horizontal search radius |
| `LOG_SEARCH_RANGE_UP` | 20 | Upward search limit |
| `LOG_SEARCH_RANGE_DN` | 10 | Downward search limit |
| `MAX_TREE_LOGS` | 64 | BFS stops at 64 connected logs |
| `STUCK_THRESHOLD` | 12 state-ticks | 3 seconds before stuck action |
| `MAX_STUCK_CYCLES` | 3 | Blacklist after 3 failed cycles |
| `LEAF_CLEAR_RADIUS` | 3 | Radius of leaves cleared when stuck |
| `MIN_COLLECT_WAIT` | 2 state-ticks | 0.5s — drop stays visible before pickup (mirrors Miner) |
| `MAX_COLLECT_WAIT` | 8 state-ticks | 2 seconds wait for falling item |
| `MAX_CHASE_WAIT` | 12 state-ticks | 3 seconds chasing a drifted item |

---

## Testing Checklist

1. Spawn Lumberjack with Lumberjack Spawn Egg
2. Place WorkerChest nearby with: iron axe, bread (×10)
3. Place SalaryChest nearby with: emeralds (×10)
4. Place DepositChest nearby
5. Observe worker progress through states in logs: `tail -f run/client/logs/latest.log`
6. Right-click worker to see live state and axe durability
7. Verify axe returns to worker's inventory on kill
8. Fill DepositChest completely — worker should enter `RESTING_FULL_CHEST`
9. Empty DepositChest — worker should resume automatically
