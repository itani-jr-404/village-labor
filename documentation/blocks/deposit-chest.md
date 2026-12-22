# Deposit Chest

**Block ID:** `village_labor:deposit_chest`
**Block Entity ID:** `village_labor:deposit_chest_be`
**Class:** `DepositChestBlock.java` + `DepositChestBlockEntity.java`
**Abstract base:** `AbstractWorkerChestBlock`

---

## Purpose

The **shared output chest** for all gatherer workers. Lumberjacks deposit collected logs here. In Phase 7, the Sorter Worker will poll this chest and route items to destination chests.

---

## Deposit Behavior

When a worker reaches the `DEPOSITING` state, it calls `tryDeposit()` for each carried item stack:

**Pass 1 — Stack onto existing:**
Searches for a slot that:
- Has the same item type
- Has room below max stack size

**Pass 2 — Place in empty slot:**
Searches for any empty slot.

If neither pass succeeds → the chest is full → worker enters `RESTING_FULL_CHEST`.

---

## Overflow Handling

`RESTING_FULL_CHEST` is a waiting state, not an error:

1. Worker holds all carried items in memory (`carriedItems` list)
2. Every 5 ticks, it checks if any slot in the DepositChest has space
3. As soon as space opens:
   - If within 3 blocks → immediately enters `DEPOSITING`
   - If further away → enters `WALKING_TO_CHEST` first, then `DEPOSITING`
4. Items are **never dropped** — the worker holds them indefinitely

**Practical implication:** A worker standing still near the chest with no log-breaking activity is a signal the chest is full and needs emptying.

---

## Multi-Worker Use

Multiple workers can share one DepositChest. There is no locking mechanism in V1 — workers read and write slots directly. Since the state machine runs every 5 ticks (not every tick), simultaneous writes are extremely rare in practice.

The Sorter reads from this chest and drains it on a timer (`TAKING_FROM_DEPOSIT` state). If the chest is broken (or leaves the SorterStation's sphere) in the narrow window between the Sorter arriving and the next state tick, it safely aborts back to `POLLING_DEPOSIT` instead of crashing (fixed Phase 14 — this previously could NPE the server).

---

## Block Properties

| Property | Value |
|---|---|
| Strength | 2.5f |
| Sound | `SoundType.WOOD` |
| Occlusion | None (`noOcclusion()`) |
| Container size | 27 slots |

---

## GUI

Right-clicking opens a 3-row chest GUI. Title: `container.village_labor.deposit_chest` → "Shared Deposit Chest".

Players can open and remove items at any time — this is the intended way to collect harvested resources.

---

## NBT Persistence

Same as WorkerChest — slot-by-slot `ItemStack.CODEC` serialization.

---

## Placement Recommendation

Place centrally between all workers that share it. Workers scan ±20 XZ, ±4 Y — the deposit chest must be within that radius of each worker's **current position** (not spawn point), since workers move during work.

If a worker cannot find any DepositChest in range after chop-and-collect, it enters `WAITING_FOR_DEPOSIT_CHEST` and announces this in the server log.
