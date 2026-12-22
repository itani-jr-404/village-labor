# Miner Worker

**Class:** `MinerWorkerEntity` extends `BaseWorkerEntity`
**Accepted zone type:** `ZoneType.MINING`
**Required tool:** Any pickaxe (wooden → netherite), physically carried in `heldPickaxe` field

---

## Purpose

The Miner works a player-placed `ResourceNodeBlock` inside its assigned MINING zone. It mines, collects the item drop, and deposits into the SharedDepositChest. It never breaks terrain or leaves its zone. Multiple miners can coexist in the same zone; a static `NODE_CLAIMS` map prevents two miners targeting the same node.

---

## FSM Walkthrough

### FETCHING_PICKAXE
Worker navigates to WorkerChest and calls `WorkerNeedsHelper.takePickaxeFromChest()`.
- Pickaxe found → transfers to `heldPickaxe`, transitions to IDLE → CHECKING_NEEDS → `FINDING_RESOURCE_NODE`.
- No pickaxe → `RESTING_NEEDS_TOOL`; resumes when one appears.

### FINDING_RESOURCE_NODE
Scans the full zone AABB for the nearest `ResourceNodeBlock`. Skips any node currently in `NODE_CLAIMS` (claimed by another miner). Logs once via `noNodeFoundLogged` guard if none are available (guarded against spam).
- Node found and claim succeeds → stores `targetNode` + `currentResourceType`, transitions to `WALKING_TO_NODE`.
- All nodes claimed → goes IDLE, retries next cycle.

### WALKING_TO_NODE
Navigates to `targetNode`. `perTickLogic()` checks every game tick for node removal; stops navigation within 1 tick if the node disappears.
- Stuck detection: 12 state-ticks × 3 cycles max → skips node and re-searches.
- Node removed mid-walk and carrying items → `WALKING_TO_CHEST`. Empty-handed → `FINDING_RESOURCE_NODE`.
- In range → `MINING_NODE`.

### MINING_NODE
Mines for `currentResourceType.getMineTickDuration()` ticks. On completion:
1. Calls `level().destroyBlock(pos, false)` — plays break particles and sound, no loot table drop.
2. Immediately calls `level().setBlockAndUpdate(pos, state)` — node respawns (permanent target).
3. Spawns the resource drop via `spawnTrackedDrop()` (`BaseWorkerEntity`) at `y+0.7` above the block — the drop's entity UUID is remembered so only this exact entity is collected later.
4. Damages `heldPickaxe` by 1 durability.
5. Distance guard: if worker is >5 blocks from node (knocked back), resets to `WALKING_TO_NODE` first.
→ `COLLECTING_DROP`

### COLLECTING_DROP
Waits `MIN_COLLECT_WAIT` (2) ticks minimum so the item entity settles, then looks up its own spawned drop **by entity UUID** (`findTrackedDrop()`) inside a ±3 block AABB around the node. Player-dropped items of the same type are never collected. Calls `shrink(ITEMS_PER_MINE)` on the tracked stack — takes exactly 1 item, so player items that merged into the tracked drop are left behind.
- Drop found → added to `carriedItems`; tracked UUID cleared.
- Timeout after `MAX_COLLECT_WAIT` (8) ticks (drop stolen, despawned, or merged away) → logs "Item not collected (picked up or missed)", clears the tracked UUID, moves on.
- After collection decision:
  - Pickaxe broke → deposit if carrying, then `FETCHING_PICKAXE`.
  - Carrying ≥ 16 items → `WALKING_TO_CHEST`.
  - Otherwise → `MINING_NODE` again (same node, same claim).

### WALKING_TO_CHEST
Navigates to `depositChestPos`.
- No deposit chest at all (or destroyed mid-walk) → `getNavigation().stop()`, transitions immediately to `WAITING_FOR_DEPOSIT_CHEST` (food-paused; previously stalled silently in `WALKING_TO_CHEST` and kept draining food — fixed to match the Lumberjack's behavior).
- In range → `DEPOSITING`.

### DEPOSITING
Inserts `carriedItems` into the DepositChest.
- Chest full → `RESTING_FULL_CHEST`; resumes when space opens.
- Chest missing (destroyed the instant the Miner arrived) → `WAITING_FOR_DEPOSIT_CHEST`.
- Success + pickaxe intact → releases node claim → `FINDING_RESOURCE_NODE`.
- Success + pickaxe broke → `onToolMissing()` → `FETCHING_PICKAXE` or `RESTING_NEEDS_TOOL`.

### WAITING_FOR_DEPOSIT_CHEST
Holds `carriedItems` until `depositChestPos != null`. No items are lost. Resumes `WALKING_TO_CHEST` when a chest is found.

### RESTING_FULL_CHEST
Polls until the DepositChest has space for at least one item. Then returns to `WALKING_TO_CHEST`.

---

## Node Claiming

`NODE_CLAIMS: Map<BlockPos, UUID>` — static, server-side.

- `tryClaimNode(pos)` — fails if another UUID already owns the position.
- `releaseNodeClaim()` — clears the claim. Called when: node disappears, inventory full (heading to deposit), pickaxe breaks, worker dies.
- Claims are cleared on server start (`VillageLabor.onServerStarting()`), and re-registered from NBT on load when restoring an active state (`MINING_NODE` / `WALKING_TO_NODE`).

---

## Pickaxe Lifecycle

1. Worker starts with no pickaxe (`heldPickaxe = null`).
2. `CHECKING_NEEDS` → `hasRequiredTool()` returns false → `FETCHING_PICKAXE`.
3. `FETCHING_PICKAXE` → takes pickaxe from WorkerChest, stores in `heldPickaxe`.
4. Each mine action → `heldPickaxe.hurt(1, ...)`.
5. Durability hits 0 → collected before handling break → deposit if carrying → `FETCHING_PICKAXE`.
6. Death → drops `heldPickaxe` + all `carriedItems` as item entities.

**Tool rendering (Phase 10):** The server mirrors `heldPickaxe` into the display-only main-hand equipment slot via `CrossedArmsItemLayer` while the worker is actively on the job (walking, mining, collecting, fetching); cleared during idle, resting, and sleeping states. Main-hand drop chance is zeroed to prevent duplication with `dropCustomDeathLoot`. A 2-second hide debounce prevents flickering between nodes.

---

## Resource Types

| ResourceType | Drop Item | Mine Duration |
|---|---|---|
| `STONE` | Cobblestone | 0 ticks (≈0.75s with collect overhead) |
| `COAL` | Coal | 2 ticks (≈1.0s) |
| `COPPER` | Raw Copper | 2 ticks (≈1.0s) |
| `IRON` | Raw Iron | 10 ticks (≈3.0s) |
| `GOLD` | Raw Gold | 18 ticks (≈5.0s) |

Total cycle = mine ticks + `MIN_COLLECT_WAIT` (2 ticks fixed). ResourceNode right-click shows current type; sneak+right-click cycles to next type.

---

## NBT Persistence

| Field | NBT key | Notes |
|---|---|---|
| `targetNode` | `"TargetNode"` | Restored with claim re-registration on active states |
| `currentResourceType` | `"ResourceType"` | Null-safe fallback resets to IDLE on old saves |
| `heldPickaxe` | `"HeldPickaxe"` (compound) | Item + damage value |
| `mineTicksElapsed` | `"MineTicksElapsed"` | Preserves partial mine progress |
| Worker number | `"WorkerNumber"` | Shared base class field |

Carry state (`carriedItems`) resets to empty on reload; worker re-searches for a node on next tick.
