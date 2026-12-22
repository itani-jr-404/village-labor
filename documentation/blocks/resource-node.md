# Resource Node Block

**Block class:** `ResourceNodeBlock`
**Registry key:** `village_labor:resource_node`
**Creative tab:** Building Blocks

---

## Purpose

The ResourceNode is a permanent, player-placed simulated mining target. It acts as a "mine point" inside a MINING zone — the Miner walks to it, plays a mine animation, spawns the resource item, and the block **immediately respawns** in place. It is never permanently destroyed by worker mining.

---

## Block Properties

| Property | Type | Values | Default |
|---|---|---|---|
| `RESOURCE_TYPE` | `EnumProperty<ResourceType>` | IRON, COAL, COPPER, GOLD, STONE | IRON |

---

## Block Interactions (empty hand)

| Action | Result |
|---|---|
| Right-click | Sends yellow chat: "Resource Node: [TYPE]" |
| Sneak + right-click | Cycles `RESOURCE_TYPE` to next value; sends green chat |

---

## Resource Types

| ResourceType | Drop Item | Mine Duration (ticks) | Total Cycle |
|---|---|---|---|
| `STONE` | Cobblestone | 0 | ≈0.75s |
| `COAL` | Coal | 2 | ≈1.0s |
| `COPPER` | Raw Copper | 2 | ≈1.0s |
| `IRON` | Raw Iron | 10 | ≈3.0s |
| `GOLD` | Raw Gold | 18 | ≈5.0s |

Total cycle = `mineTickDuration` + 2 ticks collect overhead (`MIN_COLLECT_WAIT`). Mine duration is encoded directly on the `ResourceType` enum as a `mineTickDuration` field; no global constant.

---

## Mine Mechanic (worker side)

When `MinerWorkerEntity.handleMiningNode()` completes its mine count:
1. `level().destroyBlock(pos, false)` — plays break particles and sound; no loot table drop.
2. `level().setBlockAndUpdate(pos, state)` — node respawns at same position with same `RESOURCE_TYPE`.
3. `new ItemEntity(...)` manually spawned at `y + 0.7` — pops out above the block.
4. `heldPickaxe.hurt(1, ...)` — pickaxe takes 1 durability.

The node is never absent for more than one game tick from the server's perspective.

---

## Block Models

Five separate block models, one per resource type:
- `resource_node_iron.json`
- `resource_node_coal.json`
- `resource_node_copper.json`
- `resource_node_gold.json`
- `resource_node_stone.json`

Each renders using the corresponding vanilla ore texture (e.g., `minecraft:block/iron_ore`).

---

## Placement Rules

- Must be inside a MINING zone marker boundary for the Miner to target it.
- Multiple ResourceNodes can exist in one zone; Miners claim them one at a time via `NODE_CLAIMS`.
- Breaking the node (player-side) causes the holding Miner to re-search for another node or go IDLE.
