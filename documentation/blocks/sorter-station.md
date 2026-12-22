# Sorter Station Block

**Block class:** `SorterStationBlock`
**Block entity class:** `SorterStationBlockEntity`
**Registry key:** `village_labor:sorter_station`
**Creative tab:** Functional Blocks

---

## Purpose

The SorterStation defines the Sorter worker's discovery sphere. All chest scanning (WorkerChest, SalaryChest, SharedDepositChest, DestinationChests) is relative to this block's position and radius — not the Sorter's current position. One Sorter = one SorterStation; breaking the station unassigns the Sorter immediately.

---

## Block Interactions (empty hand)

| Action | Result |
|---|---|
| Right-click | Increase radius by 10 (max 100); sends yellow chat |
| Sneak + right-click | Decrease radius by 10 (min 10); sends yellow chat |
| Either at boundary | Sends red "Minimum/Maximum radius reached (X blocks)" message |

---

## ZoneAssignmentTool Interactions

| Action | Result |
|---|---|
| ZAT + right-click | Selects this station for Sorter assignment (stores in `pendingStation` map) |
| ZAT + sneak + right-click | Toggles sphere visibility ON/OFF; sends aqua "Sorter Station sphere: ON/OFF" |

After selecting a station with ZAT, right-click a Sorter to assign it.

---

## Sphere Visualisation

`SorterSphereRenderer` (client-side `@EventBusSubscriber`) renders a semi-transparent warm-red UV sphere (`0x2EFF4422`, alpha ~18%, 32×32 stacks/slices) at `AFTER_TRANSLUCENT_BLOCKS` stage when `showSphere = true`. Back-face culling disabled. Stays rendered at any distance. Color matches the Zone Bounds Visualizer (`ZoneBoundsRenderer`) — all visualizer overlays share the same ARGB value.

`VISIBLE_STATIONS: static LinkedHashSet<BlockPos>` on the client is cleared on `LevelEvent.Unload` to prevent ghost spheres across world loads.

---

## Data Stored

| Field | NBT key | Description |
|---|---|---|
| `radius` | `"Radius"` | Detection sphere radius (10–100, step 10, default 30) |
| `showSphere` | `"ShowSphere"` | Client-side sphere visibility toggle |

Both fields sync to the client via `ClientboundBlockEntityDataPacket` on every change.

---

## Codec

```java
public static final MapCodec<SorterStationBlock> CODEC = simpleCodec(SorterStationBlock::new);
```
Required by NeoForge 26.1.2 — `BaseEntityBlock.codec()` is abstract.

---

## How Chest Discovery Works

`SorterWorkerEntity.scanForChests()` runs every game tick and performs a 3-phase check:
1. **Phase 1** — Invalidate `workerChestPos`, `salaryChestPos`, `depositChestPos` if they're outside the current sphere radius or are no longer the correct block entity type.
2. **Phase 2** — Remove entries from `destChests` if they're outside the sphere or their blockstate category no longer matches.
3. **Phase 3** — Verify station block still exists; if not → `unassignStation()`. Otherwise chunk-iterate the sphere AABB to discover DepositChest + DestinationChests anywhere within radius, and WorkerChest + SalaryChest as the nearest candidates. The nearest-to reference is the DepositChest when one is known (shared supply hub pattern), otherwise the station itself — so salary/worker chests are registered even when no deposit chest is in the sphere. All chest removals (including radius shrink) are logged.
