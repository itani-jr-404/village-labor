# Worker Coordination

Workers are independent agents that coordinate through shared storage. There is no direct worker-to-worker communication in V1.

## Storage Architecture

```
WorkerChest (per worker)
  └── Supplies food and tools for one worker
      Workers scan for the nearest WorkerChest within 20 blocks

SalaryChest (per worker, or shared)
  └── Holds emeralds; consumed at a fixed rate
      Workers scan for the nearest SalaryChest within 20 blocks

DepositChest (shared by all gatherers)
  └── All gatherers deposit here
      Sorter (Phase 7) will poll this chest
```

## Coordination Tiers

### V1 — Implemented (final)
- Gatherers deposit into a single `DepositChest`
- No communication between workers — each independently scans, gathers, deposits
- Duplicate-target prevention via static claim maps (`TREE_CLAIMS`, `NODE_CLAIMS`) — two workers cannot target the same tree or node simultaneously
- Sorter polls the DepositChest on a timer (configurable interval)

The mod shipped with V1. V2/V3 below are possible-future-expansion ideas only (Phase 15 scope discussion concluded without building them).

### V2 — Idea only (never implemented)
- Gatherer emits a sort request after depositing
- Sorter prioritizes pending requests over its timer
- Lumberjack calls `NOTIFYING_SORTER` state after deposit

### V3 — Idea only (never implemented)
- Workers claim individual logs/blocks before moving to prevent duplication
- Multiple sorters divide load
- Shared job board for task assignment

## Chest Auto-Discovery

Workers do **not** require manual chest linking in V1. On every tick, `scanForChests()` in `BaseWorkerEntity`:

1. Validates cached positions — clears any that no longer hold the correct block entity type
2. If any position is null, scans a ±20 XZ, ±4 Y block radius from the worker's current position
3. Takes the **first** block entity of each type found

**Implication:** The closest chest of each type wins. Place one of each within 20 blocks per worker. In later phases (Phase 6 Zone System, Phase 7 Sorter), chest linking via a `ChestLinkerTool` may replace this.

## Deposit Chest Overflow

When the `DepositChest` is full:
1. Worker enters `RESTING_FULL_CHEST`
2. Every state-machine tick, the worker checks if any slot is empty or has a stackable match for carried items
3. As soon as space appears, the worker walks back and resumes `DEPOSITING`
4. Worker does **not** drop items on the ground — it holds them and waits

This means a full chest is a **player-visible signal**: a worker standing idle near the chest with logs is holding items waiting for you to empty the chest.

## Multi-Worker Interaction (Current Limitations)

- Two Lumberjacks in the same zone will independently scan for logs; they may find the same tree
- The second worker arrives to find the log already broken; it then calls `advanceToNextLogOrDeposit()` and moves on without error
- This is inefficient but not broken — Phase 7 will add task claiming

## Worker-to-Player Interaction

Right-clicking a worker with an empty hand sends a status message:
```
── Lumberjack Worker ──
State: FINDING_LOG
Tool: Iron Axe (237/251 durability)
Carrying: 0 log(s)
```

This works on both base (`state`) and subclass fields (`heldAxe`, `carriedItems`) via `appendWorkerStatus()`.
