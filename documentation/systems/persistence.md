# Persistence

NBT-based world persistence using NeoForge's `ValueOutput` / `ValueInput` API (NeoForge 26.1.2 equivalents of `CompoundTag`).

---

## What Survives World Reload

### BaseWorkerEntity (all workers)

| NBT Key | Type | What it stores |
|---|---|---|
| `WorkerState` | String | Current state enum name (e.g., `"FINDING_LOG"`) |
| `StateBeforeInterrupt` | String | State to resume after `RESTING_NEEDS_FOOD` resolves (omitted if null) |
| `StateBeforeSleep` | String | State to resume after `SLEEPING` ends (omitted if null) |
| `StateBeforeFlee` | String | State to resume after `FLEEING_FROM_DANGER` ends (omitted if null) |
| `SalaryTimer` | Int | Ticks since last salary payment |
| `FoodTimer` | Int | Ticks since last food consumption |
| `WorkerChest/x,y,z` | Child ints | Cached position of WorkerChestBlockEntity |
| `SalaryChest/x,y,z` | Child ints | Cached position of SalaryChestBlockEntity |
| `DepositChest/x,y,z` | Child ints | Cached position of DepositChestBlockEntity |
| `Zone/c1/x,y,z` | Child ints | Zone corner 1 |
| `Zone/c2/x,y,z` | Child ints | Zone corner 2 |
| `ShowZone` | Boolean | Whether the zone bounds visualizer is currently ON (default false) |
| `TrackedDrop` | String | UUID of the gatherer's in-flight drop `ItemEntity` (omitted if none) — lets `COLLECTING_DROP` re-find the exact drop after reload |

### LumberjackWorkerEntity (additional)

| NBT Key | Type | What it stores |
|---|---|---|
| `TargetLog/x,y,z` | Child ints | Position of the log being chopped |
| `TargetChest/x,y,z` | Child ints | Target chest being walked to |
| `HeldAxe/id` | String | Registry key of held axe (e.g., `"minecraft:iron_axe"`) |
| `HeldAxe/Damage` | Int | Current damage value of held axe |
| `CarriedItems` | Child (count + indexed items) | Items being carried to the deposit chest |
| `TreeLogQueue` | Child (count + indexed BlockPos) | Remaining logs in the current tree |

### MinerWorkerEntity (additional)

| NBT Key | Type | What it stores |
|---|---|---|
| `TargetNode/x,y,z` | Child ints | Position of the ResourceNode being mined |
| `ResourceType` | String | Serialized `ResourceType` enum value |
| `HeldPickaxe/id` | String | Registry key of held pickaxe |
| `HeldPickaxe/Damage` | Int | Current damage value of held pickaxe |
| `CarriedItems` | Child (count + indexed items) | Items being carried to the deposit chest |

### SorterWorkerEntity (additional)

| NBT Key | Type | What it stores |
|---|---|---|
| `SorterStation/x,y,z` | Child ints | Position of the linked SorterStation block |
| `DestChest_WOOD/x,y,z` | Child ints | Destination chest for WOOD category |
| `DestChest_STONE/x,y,z` | Child ints | Destination chest for STONE category |
| `DestChest_ORES/x,y,z` | Child ints | Destination chest for ORES category |
| `DestChest_MISC/x,y,z` | Child ints | Destination chest for MISC category |
| `ToDeliver_WOOD` | Child (count + indexed items) | Items queued for delivery to the WOOD chest |
| `ToDeliver_STONE` | Child (count + indexed items) | Items queued for delivery to the STONE chest |
| `ToDeliver_ORES` | Child (count + indexed items) | Items queued for delivery to the ORES chest |
| `ToDeliver_MISC` | Child (count + indexed items) | Items queued for delivery to the MISC chest |

### Block Entities (all chest types)

All 27 slots saved per-slot:

```
slot_0, slot_1, ... slot_26  →  ItemStack (via ItemStack.CODEC)
```

Only non-empty slots are written. Empty slots default to `ItemStack.EMPTY` on load.

**SorterStationBlockEntity** saves `radius` (int) and `showSphere` (boolean) via `saveAdditional`.

---

## What Does NOT Survive World Reload

| Data | Worker | Impact on reload |
|---|---|---|
| `blacklistedLogs` | Lumberjack | Blacklist resets; worker may retry unreachable logs (session-only optimisation by design) |

All other worker state — including carried items, task queues, tool durability, and chest positions — survives reload as of Phase 9.

---

## State Safety on Reload

| State after reload | Behavior |
|---|---|
| `IDLE` | Safe — restarts the cycle normally |
| `CHECKING_NEEDS` | Safe — re-validates all needs from scratch |
| `SLEEPING` | Safe — `StateBeforeSleep` persisted; worker resumes job state when it wakes |
| `FLEEING_FROM_DANGER` | Safe — `StateBeforeFlee` persisted; worker resumes job state after calm period |
| `FINDING_LOG` | Safe — re-scans for logs |
| `FETCHING_AXE` | Safe — `workerChestPos` loaded; walks back to fetch |
| `RESTING_NEEDS_FOOD` | Safe — polls until food found; resumes from `stateBeforeInterrupt` (persisted) not from scratch |
| `RESTING_NEEDS_TOOL` / `RESTING_NEEDS_SALARY` | Safe — polls until condition met |
| `WALKING_TO_LOG` | Safe — `targetLog` is persisted |
| `BREAKING_LOG` | Safe — `targetLog` is persisted |
| `COLLECTING_DROP` | Safe — the in-flight drop's entity UUID is persisted (`TrackedDrop`) and item entities survive reload, so the worker re-finds its exact drop. Tree claims are also re-registered from `treeLogQueue` + `targetLog` on reload so no other Lumberjack can steal the tree. |
| `WALKING_TO_CHEST` | Safe if `carriedItems` non-empty; else resets to IDLE |
| `DEPOSITING` | Safe if `carriedItems` non-empty; else resets to IDLE |
| `RESTING_FULL_CHEST` | Safe if `carriedItems` non-empty; else resets to IDLE |
| `WAITING_FOR_DEPOSIT_CHEST` | Safe if `carriedItems` non-empty; else resets to IDLE |
| `WALKING_TO_NODE` | Safe if `currentResourceType` non-null; else resets to IDLE |
| `MINING_NODE` | Safe if `currentResourceType` non-null; node claim re-registered |
| `FINDING_RESOURCE_NODE` | Resets to IDLE if `currentResourceType` is null |
| `POLLING_DEPOSIT` | Safe — re-polls deposit chest from scratch |
| `WALKING_TO_DEPOSIT` | Resets to `POLLING_DEPOSIT` on reload |
| `TAKING_FROM_DEPOSIT` | Resets to `POLLING_DEPOSIT` on reload |
| `WALKING_TO_DESTINATION` | Resets to `POLLING_DEPOSIT` on reload |
| `DEPOSITING_SORTED` | Resets to `POLLING_DEPOSIT` on reload |

---

## Entity Despawn Safety (Phase 14)

No worker or NPC should ever vanish except by dying. Previously this relied entirely on `setPersistenceRequired()` called in the `BaseWorkerEntity` constructor — but vanilla NBT loading overwrites that flag from the tag (defaults to `false` when absent, e.g. a plain `/summon`), which could silently re-enable despawn on an otherwise-correct entity. `BaseWorkerEntity` now also overrides `removeWhenFarAway()` to unconditionally return `false`, making despawn-safety structural rather than flag-dependent — it applies to every worker and NPC regardless of how it was created or what its saved NBT contains.

## Death Drops

All four production workers drop their full carried inventory on death via `dropCustomDeathLoot()` (in addition to their held tool, where applicable):

| Worker | Drops on death |
|---|---|
| Lumberjack | `heldAxe` + all `carriedItems` (logs) |
| Miner | `heldPickaxe` + all `carriedItems` |
| Sorter | all queued `toDeliver` batches (no tool) |
| Forester | `carriedSaplings` + `carriedBonemeal` + `byproductSticks`/`byproductApples` (no tool) |

Traveller and Agent carry no inventory, so they drop nothing.

---

## Client-Synced Entity Data (non-NBT)

These fields are synced to the client each tick via `EntityDataAccessor` (NeoForge entity data system). They are not persisted to NBT — they are either re-derived from NBT on reload or intentionally reset.

| Field | Type | Purpose | Reset on reload? |
|---|---|---|---|
| `DATA_STATUS_TEXT` | `Component` | The activity line shown in the floating status display (e.g., "Chopping tree") | Re-derived from live FSM state each tick |
| `DATA_SHOW_ZONE` | `Boolean` | Whether the zone bounds visualizer box is rendered | Restored from NBT (`ShowZone` key) |
| `DATA_ZONE_CORNER1` | `Optional<BlockPos>` | Zone corner 1, sent to client for visualizer rendering | Restored from loaded `assignedZone` on reload |
| `DATA_ZONE_CORNER2` | `Optional<BlockPos>` | Zone corner 2, sent to client for visualizer rendering | Restored from loaded `assignedZone` on reload |

---

## Phase 9 Completion

Phase 9 (2026-06-10) added full carry-state persistence:

- `carriedItems` persisted for Lumberjack and Miner — count + indexed children, each with `id`, `n` (count), and `dmg` (damage value)
- `treeLogQueue` persisted for Lumberjack — count + indexed `BlockPos` children using the `saveBlockPos` helper
- State-reset rules tightened: `COLLECTING_DROP` is safe (item entity persists on reload, worker rescans); deposit states reset only if `carriedItems` is empty; `WALKING_TO_LOG` and `BREAKING_LOG` are safe since `targetLog` is persisted

---

## Implementation Pattern

All NBT helpers follow the same `ValueOutput`/`ValueInput` pattern:

```java
// Save a BlockPos
ValueOutput child = output.child("WorkerChest");
child.putInt("x", pos.getX());
child.putInt("y", pos.getY());
child.putInt("z", pos.getZ());

// Load a BlockPos (returns null if key missing)
ValueInput child = input.childOrEmpty("WorkerChest");
int x = child.getIntOr("x", Integer.MIN_VALUE);
if (x == Integer.MIN_VALUE) return null;
return new BlockPos(x, child.getIntOr("y", 0), child.getIntOr("z", 0));
```

The `Integer.MIN_VALUE` sentinel is used to distinguish "key not present" from "key present but zero" — important for positions near world origin.

List serialization pattern (used for `carriedItems` and `treeLogQueue`):

```java
// Save a List<ItemStack>
ValueOutput carried = output.child("CarriedItems");
carried.putInt("Count", carriedItems.size());
for (int i = 0; i < carriedItems.size(); i++) {
    ItemStack stack = carriedItems.get(i);
    ValueOutput itemOut = carried.child("I" + i);
    itemOut.putString("id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
    itemOut.putInt("n",   stack.getCount());
    itemOut.putInt("dmg", stack.getDamageValue());
}

// Load a List<ItemStack> (field must be final — clear before loading)
carriedItems.clear();
ValueInput carried = input.childOrEmpty("CarriedItems");
int cCnt = carried.getIntOr("Count", 0);
for (int i = 0; i < cCnt; i++) {
    ValueInput itemIn = carried.childOrEmpty("I" + i);
    String id = itemIn.getStringOr("id", "");
    if (!id.isEmpty()) {
        Identifier loc = Identifier.tryParse(id);
        if (loc != null) {
            var item = BuiltInRegistries.ITEM.getValue(loc);
            ItemStack stack = new ItemStack(item, itemIn.getIntOr("n", 1));
            stack.setDamageValue(itemIn.getIntOr("dmg", 0));
            if (!stack.isEmpty()) carriedItems.add(stack);
        }
    }
}
```
