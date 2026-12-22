# Zone System

**Class:** `WorkerZone.java`
**Status:** Complete (Phases 6–10). Data structure, containment, ZoneMarker block, ZoneAssignmentTool, and Zone Bounds Visualizer all implemented.

---

## What a Zone Is

A `WorkerZone` is a rectangular axis-aligned bounding box defined by two opposite corner `BlockPos` values. Workers only act within their assigned zone.

```java
public class WorkerZone {
    public final BlockPos corner1;
    public final BlockPos corner2;
}
```

The corners can be placed in any order — min/max are computed dynamically:

```java
public int minX() { return Math.min(corner1.getX(), corner2.getX()); }
public int maxX() { return Math.max(corner1.getX(), corner2.getX()); }
// same for Y and Z
```

---

## Containment Check

```java
public boolean contains(BlockPos pos) {
    return pos.getX() >= minX() && pos.getX() <= maxX()
        && pos.getY() >= minY() && pos.getY() <= maxY()
        && pos.getZ() >= minZ() && pos.getZ() <= maxZ();
}
```

This is **inclusive** on all six faces. A block at exactly the corner position is inside the zone.

---

## Current Usage (Phase 6+)

Both Lumberjack and Miner scan the **full zone AABB directly** — no proximity clamping. `FINDING_LOG` and `FINDING_RESOURCE_NODE` iterate `zone.minX()..zone.maxX()` etc. The old worker-centered radius clamping (`LOG_SEARCH_RANGE_*`, `NODE_SEARCH_RANGE`) was removed in Phase 8.

A zone is **required** to start work. Without an assigned zone, workers remain `IDLE` (`isReadyToStart()` returns false until `assignedZone != null`).

Maximum zone side enforced at assignment time via `Config.maxZoneSide` (default 64). Oversized zones are rejected with a red chat error; the player re-picks both corners.

---

## NBT Persistence

`WorkerZone` saves and loads via `ValueOutput`/`ValueInput`:

```
Zone/
  c1/  x, y, z  (corner1)
  c2/  x, y, z  (corner2)
```

This is saved as part of `BaseWorkerEntity.addAdditionalSaveData()` / `readAdditionalSaveData()`.

`WorkerZone.load()` returns `null` if the `c1.x` sentinel value is missing — the base entity stores `null` in `assignedZone` and workers operate zone-free.

---

## Zone Assignment (Phase 6, complete)

| Block / Item | Description |
|---|---|
| `ZoneMarkerBlock` | Solid block with `ZONE_TYPE` blockstate (LUMBER/MINING/FORESTRY). Empty-hand right-click cycles type. Excavation/Build/Storage were defined but never used, and were removed in Phase 14. |
| `ZoneAssignmentTool` | Blaze-rod item. Right-click Corner 1 marker → right-click Corner 2 marker (must match type) → right-click worker to assign. ZAT + shift + right-click a worker → unassign. |

Workers only accept zones whose `ZoneType` matches their `getAcceptedZoneType()` return value — mismatched assignments are rejected with a chat error.

---

## Zone Bounds Visualizer (Phase 10)

**ZAT + shift + right-click a ZoneMarker** toggles a semi-transparent zone boundary box around the zone it belongs to.

**Group toggle:** All workers sharing that marker corner are toggled together — if any are showing, all turn off; if none are showing, all turn on. This prevents de-sync when multiple workers share a zone.

**Implementation details:**
- Three synced entity-data fields on `BaseWorkerEntity`: `DATA_SHOW_ZONE` (boolean), `DATA_ZONE_CORNER1`, `DATA_ZONE_CORNER2`
- `ShowZone` NBT key persists the show-state across world reloads
- `ZoneBoundsRenderer` (client-side `@EventBusSubscriber`) draws 4 wall quads (N/S/E/W, no top/bottom) at `AFTER_TRANSLUCENT_BLOCKS` stage in color `0x2EFF4422` (warm tomato red, 18% alpha — same as Sorter sphere)

**Cosmetic marker-presence gate (Phase 14):** the barrier only renders while at least one of the zone's two corner positions still contains a `ZoneMarkerBlock`. Breaking both corner markers hides the barrier (the toggle state itself is untouched); placing a `ZoneMarkerBlock` back at either original corner shows it again. The zone assignment itself — and the worker's ability to work it — is completely unaffected either way; this check only gates the cosmetic render.

---

## Design Notes

- Zones are per-worker, not per-area — two workers can overlap zones
- A zone is defined in world coordinates, not relative to the worker's spawn
- Maximum zone size enforced at assignment time via `Config.maxZoneSide` (default 64 blocks per axis, Phase 10)
- `WorkerZone` is immutable — to change a zone, assign a new instance
