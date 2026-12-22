# Worker Chest

**Block ID:** `village_labor:worker_chest`
**Block Entity ID:** `village_labor:worker_chest_be`
**Class:** `WorkerChestBlock.java` + `WorkerChestBlockEntity.java`
**Abstract base:** `AbstractWorkerChestBlock`

---

## Purpose

Holds **food and replacement tools** for one worker. The worker scans for the nearest WorkerChest within 20 blocks and caches its position.

---

## Contents

Workers look for specific item types only. Items the worker ignores are not consumed.

### Accepted Food Items

| Item | Minecraft ID |
|---|---|
| Bread | `minecraft:bread` |
| Carrot | `minecraft:carrot` |
| Baked Potato | `minecraft:baked_potato` |
| Cooked Beef | `minecraft:cooked_beef` |
| Cooked Porkchop | `minecraft:cooked_porkchop` |
| Pumpkin Pie | `minecraft:pumpkin_pie` |
| Golden Carrot | `minecraft:golden_carrot` |

### Accepted Axes (Lumberjack)

| Item | Minecraft ID |
|---|---|
| Wooden Axe | `minecraft:wooden_axe` |
| Stone Axe | `minecraft:stone_axe` |
| Copper Axe | `minecraft:copper_axe` |
| Iron Axe | `minecraft:iron_axe` |
| Golden Axe | `minecraft:golden_axe` |
| Diamond Axe | `minecraft:diamond_axe` |
| Netherite Axe | `minecraft:netherite_axe` |

Any material works; higher durability = fewer trips to restock.

---

## How Workers Use It

### Food consumption
- Every 600 ticks (30 seconds), `WorkerNeedsHelper.consumeFood()` scans slots 0–26 and removes 1 item from the first food stack found
- If no food is found when the interval fires → `RESTING_NEEDS_FOOD`
- If no food is found at `CHECKING_NEEDS` startup → `RESTING_NEEDS_FOOD`

### Axe handling (Lumberjack)
- At `CHECKING_NEEDS`, `hasRequiredTool()` checks if `heldAxe` field is non-empty
- If empty and chest has an axe → `FETCHING_AXE` (worker walks here and physically removes the axe)
- If empty and chest has no axe → `RESTING_NEEDS_TOOL`
- When axe breaks mid-chop, the worker deposits any carried items, then returns here for a replacement

---

## Block Properties

| Property | Value |
|---|---|
| Strength | 2.5f (same as vanilla wood) |
| Sound | `SoundType.WOOD` |
| Occlusion | None (`noOcclusion()`) — transparent model |
| Container size | 27 slots (3×9, like a vanilla single chest) |

---

## GUI

Right-clicking opens a standard 3-row chest GUI. Title: `container.village_labor.worker_chest` (resolved from `en_us.json` → "Worker Chest").

---

## NBT Persistence

Inventory is saved per-slot using `ItemStack.CODEC`:

```
slot_0 → slot_26: ItemStack data (only non-empty slots are written)
```

Handled in `loadAdditional()` / `saveAdditional()` — slots missing from the NBT default to `ItemStack.EMPTY`.

---

## Setup Checklist

Place within 20 blocks of your worker (any direction, max ±4 Y). Stock with:
- At least 1 accepted food item (bread is cheapest)
- At least 1 axe (iron or diamond recommended for durability)

The worker will auto-discover the chest and cache its position. If you move the chest, the old position is invalidated on the next tick and re-scanned.
