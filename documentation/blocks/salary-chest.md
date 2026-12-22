# Salary Chest

**Block ID:** `village_labor:salary_chest`
**Block Entity ID:** `village_labor:salary_chest_be`
**Class:** `SalaryChestBlock.java` + `SalaryChestBlockEntity.java`
**Abstract base:** `AbstractWorkerChestBlock`

---

## Purpose

Holds **emeralds** consumed as the worker's salary. Without emeralds, the worker stops all work and enters `RESTING_NEEDS_SALARY`.

---

## Salary Rate

**1 emerald per 48,000 ticks (2 Minecraft days)**

The salary is consumed by a periodic timer in `BaseWorkerEntity.tick()`:

```java
if (ticksSinceLastSalaryPay >= SALARY_INTERVAL_TICKS) {  // 48,000
    ticksSinceLastSalaryPay = 0;
    if (!WorkerNeedsHelper.consumeSalary(level(), salaryChestPos)) {
        state = WorkerState.RESTING_NEEDS_SALARY;
    }
}
```

The timer resets to 0 regardless of whether salary was available (the timer doesn't "accumulate debt"). This means:
- If the chest was empty at pay time, the worker rests
- Once refilled, the worker resumes immediately, and the next salary is due in a full 2 MC days

---

## Startup Check

At `CHECKING_NEEDS`, salary is validated **first** (before food and tool):

```java
if (!WorkerNeedsHelper.hasSalary(level(), salaryChestPos)) {
    state = WorkerState.RESTING_NEEDS_SALARY;
    return;
}
```

A freshly spawned worker that finds no salary in range will never start working.

---

## Resume from RESTING_NEEDS_SALARY

The worker polls every 5 ticks. As soon as `hasSalary()` returns true, it transitions back to `CHECKING_NEEDS`. There is no penalty for the rest period — the salary interval timer continues ticking during rest.

---

## Block Properties

| Property | Value |
|---|---|
| Strength | 2.5f |
| Sound | `SoundType.WOOD` |
| Occlusion | None (`noOcclusion()`) |
| Container size | 27 slots |
| Accepted currency | Emeralds only (`minecraft:emerald`) |

---

## GUI

Right-clicking opens a 3-row chest GUI. Title: `container.village_labor.salary_chest` → "Salary Chest".

---

## Recommended Stocking

One emerald lasts 2 Minecraft days (~40 real minutes at default day length). For a worker you intend to leave running overnight:

| Playtime | Emeralds needed |
|---|---|
| 2 hours | 3 |
| 8 hours | 12 |
| Full stack (64) | ~53 real hours |

---

## NBT Persistence

Identical to WorkerChest — slot-by-slot `ItemStack.CODEC` serialization in `loadAdditional()` / `saveAdditional()`.
