# Forester Worker

## Overview

The Forester closes the lumber regeneration loop: after the Lumberjack chops trees, the Forester replants saplings and bonemeals them so the zone stays productive indefinitely.

The Forester has **two modes** driven by which zone type it is assigned:

| Mode | Zone type | Behavior |
|---|---|---|
| **Companion** | LUMBER | Scans for dropped saplings from leaf decay first; falls back to WorkerChest |
| **Solo Planter** | FORESTRY | Goes straight to WorkerChest; restores a deforested area independently |

---

## Economy Requirements

| Need | Source | Notes |
|---|---|---|
| **Food** | WorkerChest | Same as all other workers |
| **Salary** | SalaryChest | Same as all other workers |
| **Tool** | — | None required |
| **Saplings** | Dropped items in zone (companion) or WorkerChest | Any `ItemTags.SAPLINGS` type |
| **Bonemeal** | WorkerChest | Optional — worker plants without it if none available |

---

## FSM States

```
IDLE
→ CHECKING_NEEDS

Companion mode (LUMBER zone):
→ SCANNING_FOR_SAPLING_DROPS   scan zone AABB for sapling item entities
    → found → COLLECTING_SAPLING_DROP   walk to and pick up the nearest
    → none  → SCANNING_FOR_BYPRODUCTS

→ SCANNING_FOR_BYPRODUCTS      scan zone AABB for stick/apple item entities
    → found → COLLECTING_BYPRODUCT_DROP  walk to and pick up the nearest
    → none (saplings > 0) → FINDING_PLANT_SPOT (or IDLE if zone full)
    → none (saplings = 0) → FETCHING_FORESTER_SUPPLIES

Solo mode (FORESTRY zone):
→ FETCHING_FORESTER_SUPPLIES   walk to WorkerChest, take saplings + bonemeal

Common:
→ FINDING_PLANT_SPOT           scan zone for valid soil + air clearance + spacing
    → no spots → IDLE (retry next tick cycle)
    → found   → WALKING_TO_PLANT_SPOT
→ PLANTING_SAPLING             place sapling block
→ APPLYING_BONEMEAL            apply bonemeal up to N times or until tree grows (skip if no bonemeal)
→ loop back to FINDING_PLANT_SPOT until saplings depleted
→ when no saplings remain (or no spots): DEPOSITING_BYPRODUCTS if byproducts > 0
→ DEPOSITING_BYPRODUCTS        walk to SharedDepositChest, deposit sticks + apples
→ back to supply phase (SCANNING_FOR_SAPLING_DROPS or FETCHING_FORESTER_SUPPLIES)
```

---

## Stuck-Navigation Handling (KI-2, Phase 15)

All 5 navigation states call `BaseWorkerEntity.tickStuckDetection(targetPos)` every state tick. If the Forester's block position is unchanged for 40 state ticks (~10 s), recovery escalates: physical hop if wedged on chest geometry (hop OFF a partial-height block, or climb UP onto an adjacent one when boxed in — one hop per stuck spot; the feet block itself is checked because a mob on a chest has the chest in its own feet block), then reroute attempt 1 to a ±2-block offset of the *destination*, then attempt 2 escape-moving 2–4 blocks away from the *worker's own position*. After both reroutes fail the task aborts to a safe state:

| State | Abort behavior |
|---|---|
| `FETCHING_FORESTER_SUPPLIES` | → `IDLE` ("Cannot reach WorkerChest — going IDLE.") so the player can reposition the chest |
| `WALKING_TO_PLANT_SPOT` | clear target → `FINDING_PLANT_SPOT` |
| `DEPOSITING_BYPRODUCTS` | keep byproducts, log "deposit chest unreachable", resume cycle (same continue-working behavior as a full chest) |
| `COLLECTING_SAPLING_DROP` | blacklist the drop (`unreachableSaplingDrops`) → rescan; complements the existing `isDone`-timeout, which only catches ended-path stalls, by catching mid-path wedges |
| `COLLECTING_BYPRODUCT_DROP` | blacklist the drop (`unreachableByproductDrops`) → rescan; same complement |

Counters reset on arrival, sleep start, flee start, and zone change (base class handles the interrupts). The detection deliberately does not gate on navigation-in-progress — unreachable targets produce completed *partial* paths with idle gaps, which is exactly the observed failure case.

The Lumberjack, Miner, and Sorter keep their own (older, equivalent) local stuck detection; the Forester was the only worker without any.

---

## Valid Planting Spot Rules

A position is accepted for planting if:

1. The block is `GRASS_BLOCK`, `DIRT`, `PODZOL`, `ROOTED_DIRT`, `MYCELIUM`, or `COARSE_DIRT`
2. The `minClearanceBlocks` (default 10) blocks directly above are all air
3. No existing sapling (`BlockTags.SAPLINGS`) or log (`BlockTags.LOGS`) within `minTreeSpacingBlocks` (default 3) blocks horizontally at the level above the soil
4. The position is within the assigned zone

---

## Config

```toml
[forester]
  carryCapacity = 16           # Max saplings carried per trip
  maxBonemeal = 32             # Max bonemeal carried per trip (fetched separately from carryCapacity)
  minTreeSpacingBlocks = 3     # Min horizontal blocks between planted saplings
  bonemealApplications = 6     # Max bonemeal uses per sapling before moving on
  minClearanceBlocks = 10      # Air blocks required above soil before planting
```

Set `minClearanceBlocks` lower (4-5) for short oak zones, higher (15+) for tall spruce.

---

## Zone Assignment

The Forester accepts two zone types:

- **LUMBER** → Companion mode (plant alongside the Lumberjack)
- **FORESTRY** → Solo Planter mode (restore a deforested area)

Use the `ZoneAssignmentTool` as normal: place two `ZoneMarker` blocks of the same type, click both, then right-click the Forester. If the zone is LUMBER type, the Forester enters Companion mode automatically; FORESTRY type → Solo mode.

Two Foresters can share the same zone without claiming conflicts — planting the same spot twice is wasteful but not broken.

---

## Persistence

Saved per-Forester across world reload:

| Field | NBT key | Notes |
|---|---|---|
| `targetSpot` | `TargetSpot` | Soil BlockPos of current planting target |
| `targetDropId` | `TargetDropId` | UUID of sapling item entity being collected |
| `carriedSaplings` | `CarriedSaplings` | List of sapling stacks (id + count) |
| `carriedBonemeal` | `CarriedBonemeal` | Integer count |
| `byproductSticks` | `ByproductSticks` | Accumulated stick count (capped at 64) |
| `byproductApples` | `ByproductApples` | Accumulated apple count (capped at 64) |

**State safety on reload:**
- `WALKING_TO_PLANT_SPOT`, `PLANTING_SAPLING`, `APPLYING_BONEMEAL` → reset to `FINDING_PLANT_SPOT` (if targetSpot present) or `IDLE`
- `COLLECTING_SAPLING_DROP` → reset to `SCANNING_FOR_SAPLING_DROPS`
- `SCANNING_FOR_BYPRODUCTS`, `COLLECTING_BYPRODUCT_DROP` → reset to `SCANNING_FOR_BYPRODUCTS`
- `FETCHING_FORESTER_SUPPLIES` → reset to `IDLE`
- `DEPOSITING_BYPRODUCTS` → safe to resume (depositChestPos is persisted by base class)

---

## Testing Checklist

1. **Companion mode:** Assign Forester to the same LUMBER zone as an active Lumberjack. Stock WorkerChest with bread + emeralds + oak saplings + bonemeal. Observe: Forester scans for drops → collects leaf-decay saplings → plants in empty ground → bonemeals → cycle repeats.
2. **Solo mode:** Assign Forester to a FORESTRY zone over empty plains. Observe: Forester fetches from WorkerChest → plants with spacing → bonemeals → idles when zone is full.
3. **Bonemeal optional:** Remove bonemeal from WorkerChest. Confirm Forester plants saplings and skips to the next spot without blocking.
4. **No saplings:** Empty both chest and zone drops. Confirm Forester enters IDLE (companion: scans and finds nothing; solo: fetches and finds nothing).
5. **Clearance check:** Place a block at `soilY + 3`. Confirm Forester skips that column.
6. **World reload:** Save and reload. Confirm Forester resumes from the correct state.
7. **Two Foresters in one zone:** Spawn a second Forester with the same zone. Confirm they don't crash or fight — they may plant the same spot, which is acceptable.
8. **T-KI2-A (stuck abort):** Place the WorkerChest in a 1×1 alcove and block the only approach tile with a slab. Confirm: after ~10 s the log shows `"Stuck at ... — rerouting attempt 1 ..."`, then attempt 2, then `"Stuck after 2 reroutes — aborting task."` and `"Cannot reach WorkerChest — going IDLE."` (~30 s total). Floating status leaves `FETCHING_FORESTER_SUPPLIES`.
9. **T-KI2-B (no false positives):** Normal open zone — confirm a full work cycle produces no reroute logs.
10. **T-KI2-D (plant spot blocked):** Wall off the chosen plant spot mid-walk. Confirm reroutes then return to `FINDING_PLANT_SPOT`.
