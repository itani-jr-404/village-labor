# Needs System

**Class:** `WorkerNeedsHelper.java`

A static utility class that handles all food, tool, and salary validation and consumption. Workers call these methods — they never directly access chest inventories themselves.

---

## Overview

| Need | Source | Check method | Consume method | Failure state |
|---|---|---|---|---|
| Food | WorkerChest | `hasFood()` | `consumeFood()` | `RESTING_NEEDS_FOOD` |
| Tool (axe) | WorkerChest → heldAxe | `hasAxe()` / `hasRequiredTool()` | `damageAxe()` | `RESTING_NEEDS_TOOL` or `FETCHING_AXE` |
| Salary | SalaryChest | `hasSalary()` | `consumeSalary()` | `RESTING_NEEDS_SALARY` |

---

## Food

### Accepted Items

```java
Items.BREAD
Items.CARROT
Items.BAKED_POTATO
Items.COOKED_BEEF
Items.COOKED_PORKCHOP
Items.PUMPKIN_PIE
Items.GOLDEN_CARROT
```

Raw food (raw beef, raw potato) is **not** accepted. Cooked variants only.

### Consumption Logic

`consumeFood(level, workerChestPos)`:
1. Gets the `WorkerChestBlockEntity` at the cached position
2. Iterates slots 0–26 looking for the first accepted food item
3. Calls `stack.shrink(1)` on that slot — removes exactly 1 item
4. Calls `be.setChanged()` to mark the block entity dirty for save
5. Returns `true` if consumed, `false` if no food found

### Timing

- Triggered every **600 ticks (30 seconds)** by the `ticksSinceLastFood` counter in `BaseWorkerEntity`
- Also checked at `CHECKING_NEEDS` startup before work begins
- A worker resting for food will resume as soon as `hasFood()` returns true (polled every 5 ticks)

---

## Tool (Axe)

The Lumberjack has a two-stage tool system that differs from the POC worker:

### Stage 1: Chest check (CHECKING_NEEDS)
`WorkerNeedsHelper.hasAxe(level, workerChestPos)` scans the WorkerChest for any axe.

### Stage 2: Physical pickup (FETCHING_AXE)
`takeAxeFromChest()` in `LumberjackWorkerEntity`:
- Removes the axe from the WorkerChest slot
- Stores it in the `heldAxe` field (NOT the equipment slot)
- Worker is now "holding" the axe conceptually

### Stage 3: Use and durability (BREAKING_LOG)
`damageHeldAxe()` in `LumberjackWorkerEntity`:
```java
int newDamage = heldAxe.getDamageValue() + 1;
if (newDamage >= heldAxe.getMaxDamage()) {
    heldAxe = ItemStack.EMPTY;   // axe broke
} else {
    heldAxe.setDamageValue(newDamage);
}
```
One durability point lost per log broken. No enchantment modifiers applied (Unbreaking not considered in V1).

### Axe Durability Reference

| Axe | Max Durability | Logs per axe |
|---|---|---|
| Wooden | 59 | 59 |
| Stone | 131 | 131 |
| Copper | 195 | 195 |
| Iron | 250 | 250 |
| Golden | 32 | 32 |
| Diamond | 1561 | 1561 |
| Netherite | 2031 | 2031 |

Golden axe is unusually fragile — avoid for long sessions.

### Death drop

On death, `dropCustomDeathLoot()` always drops the `heldAxe` at 100% (not subject to vanilla's 8.5% equipment drop roll).

### Note on WorkerNeedsHelper.damageAxe()

This method exists and is used by the **POC Worker** which does NOT take the axe out of the chest. It damages the axe while it remains in the WorkerChest. The `LumberjackWorkerEntity` does NOT call this — it uses `damageHeldAxe()` instead.

---

## Salary

### Currency

Emeralds only (`Items.EMERALD`). No other item is accepted.

### Consumption Logic

`consumeSalary(level, salaryChestPos)`:
1. Gets `SalaryChestBlockEntity` at cached position
2. Finds first emerald stack
3. `stack.shrink(1)` — removes 1 emerald
4. Returns `true` if consumed

### Rate

**1 emerald per 48,000 ticks = 1 emerald per 2 Minecraft days**

At default Minecraft day length (24,000 ticks per day), this is approximately:
- 1 emerald per ~33 real minutes (assuming standard game speed)

### Timer behavior

The `ticksSinceLastSalaryPay` counter increments every game tick regardless of worker state (including resting states). The timer resets to 0 after each consumption attempt — whether or not it succeeded. This means:

- Worker rests for salary → salary timer continues → next check arrives in a full 2 MC days
- No back-pay or debt accumulation
- Salary consumed at `CHECKING_NEEDS` startup check as well (via `hasSalary()`)

The `ticksSinceLastFood` counter, by contrast, advances **only during physical-work states** (walking, breaking, mining, collecting, fetching, hauling, depositing). It pauses in `IDLE`, `CHECKING_NEEDS`, all resting states, `SLEEPING`, `FLEEING_FROM_DANGER`, `WAITING_FOR_DEPOSIT_CHEST`, **and the searching/polling states** (`FINDING_LOG`, `FINDING_RESOURCE_NODE`, `POLLING_DEPOSIT`, `SCANNING_FOR_SAPLING_DROPS`, `SCANNING_FOR_BYPRODUCTS`, `FINDING_PLANT_SPOT`) — looking for work isn't labor, so workers with nothing to do consume no food. (`SCANNING_FOR_BYPRODUCTS` was missing from this list until Phase 14 — a zone-full companion Forester was burning food while scanning with no work available.)

---

## Null Chest Handling

All `WorkerNeedsHelper` methods return `false` (not `null`) when the chest position is null or the block entity at that position is not the expected type. This means:

- A worker with no chest in range fails all needs checks → sits in `RESTING_NEEDS_SALARY`
- The worker will resume automatically once chests are placed within scan range

Workers re-scan for chests on every tick via `scanForChests()`, so chests placed after spawning are discovered quickly.
