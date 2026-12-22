# Traveller NPC

**Phase:** 13
**File:** `TravellerEntity.java`
**Extends:** `BaseWorkerEntity`
**Status:** Implemented ✅

---

## Purpose

The Traveller is a permanent village service NPC, not a laborer. It wanders its home village with a leashed Camel companion and provides a named-position teleportation service to players via the **Traveller's Token** item. One Traveller spawns per village and never despawns naturally.

---

## Key Differences from Worker Entities

| Property | Workers | Traveller |
|---|---|---|
| Needs system | Food + salary + tool | **Suppressed** — `checkNeeds()` always returns `true` |
| Zone | Required | **None** — wanders by radius from spawn point |
| Chest links | Required | **None** |
| FSM | 4–14 job states | **2 states only**: `IDLE` (wander) + `SLEEPING` (night) |
| Purpose | Labor | Service NPC (sells token, opens GUI) |

---

## FSM

```
IDLE ──────────────────────── wanders within wanderRadius of spawnPos
 │                            picks random surface block, navigates there, repeats
 │
 └──[nightfall]──► SLEEPING  walks to the nearest bed (calm 0.6 speed) and stands beside it; wakes at dawn; resumes IDLE
```

Neither state uses `CHECKING_NEEDS` or any resting state — they are never entered.

**Night behavior (Phase 14):** at dusk, `findBedStandSpot()` finds the nearest bed POI (`PoiTypes.HOME`, occupancy ignored) within 48 blocks of spawn and returns an adjacent air-over-solid tile; the Traveller walks there and stands until morning. This is purely cosmetic — the bed is never claimed or occupied, so villagers keep full use of it. One POI search per night (cached, reset at dawn); no bed found → rests in place. The walk uses a `sleepWalkSpeed()` override of `0.6` (not the workers' default `1.0`) — the Traveller's base `MOVEMENT_SPEED` (0.5) is higher than a worker's (0.3), so the default multiplier made it visibly sprint before this fix.

`postInteractionCooldown` suppresses new wander targets for a short window after a player right-clicks the Traveller, preventing it from walking away mid-conversation.

---

## Camel Companion

Spawned on the **first tick of `perTickLogic()`** when `camelUUID == null` (not `finalizeMob`):
- A vanilla `Camel` entity is summoned at the Traveller's position.
- Leashed silently via `camel.setLeashedTo(this, false)` (no broadcast sound).
- The Camel's UUID is saved to NBT (`CamelUUID` key).

On each 60-tick re-leash check:
- If the stored Camel is alive and present, re-leash if it came free (silent).
- If the Camel is missing for **5 consecutive 60-tick checks** (`camelMissingTicks >= 5`), the Traveller scans within 10 blocks for any unleashed, non-ridden Camel and adopts it, updating `camelUUID`.

---

## Right-Click Behavior

The Traveller overrides `mobInteract()`. Any right-click (regardless of whether the player has a Token) sends `OpenTravellerGuiPayload(Mode.NPC, ...)` to the client and opens `TravellerScreen` in NPC mode.

Token purchase is handled by a **"Buy Traveller's Token"** button inside the MAIN view (visible only when the player does not already have a Token). Cost: 1 emerald (configurable via `tokenCostEmeralds`).

---

## Traveller's Token (`TravellerTokenItem`)

- Non-stackable item (`village_labor:traveller_token`, `stacksTo(1)`).
- Right-click from inventory → same as right-clicking the NPC, but with a NIL UUID (no "Register This Traveller" button shown).
- Sold for 1 emerald. Not craftable.

---

## Waypoint GUI (`TravellerScreen`)

Pure `Screen` (no `AbstractContainerMenu`). Five views:

### MAIN
Buttons: `[Existing Waypoints]`, `[Add Current Location]`, `[Remove a Waypoint]`, `[Locate Travellers]`. In NPC mode: also `[Register This Traveller]`. Buy Token button when applicable.

### WAYPOINTS
Scrollable list with two labeled sections:
- **Traveller Locations** — registered Traveller NPCs; each row: live coordinates + `[Teleport]`.
- **My Waypoints** — player-named positions; each row: name + dimension label + `[Teleport]`.

Section headers are rendered between sections; scroll arrow uses `scrollOffset + visibleEntries < entryCount()` for accurate arrow visibility.

### ADD
`EditBox` for name + `[Save Location]`. Sends `ADD_WAYPOINT` packet with current player position and current dimension string.

### REMOVE
Combined scrollable list (Traveller Locations first, then My Waypoints). Each row: `[x] label` removes on click. Index mapped against `data.travellers.size()` to distinguish type.

### LOCATE
Read-only view showing live Traveller positions cross-referenced from `liveTravellers` payload data. No interactive buttons.

---

## Teleport Flow

1. Player clicks `[Teleport]` → client looks up waypoint's stored dimension, sends `TravellerActionPayload(TELEPORT, dimensionId, dest, 0)`.
2. Server checks: **dimension match** (rejects cross-dimension with message), **cooldown** (5s, 100 ticks), **distance-scaled cost** (`baseCost−1` / `baseCost` / `baseCost+1` for <500 / 500–2000 / >2000 blocks), **emerald count**.
3. **Safety scan** — bumps destination Y up (max 12 blocks) until both foot and head blocks are non-solid and not lava.
4. Emeralds deducted. Cooldown recorded. `OpenTravellerGuiPayload(ANIMATE)` sent to client.
5. Client: `TravellerFadeOverlay.startFadeOut()` (fade to black over 20 ticks), `CAMEL_STAND` sound plays.
6. Server schedules `PendingTeleport` at `gameTime + 20`.
7. On execution: `player.stopRiding()` → `player.teleportTo(safePos)` → `OpenTravellerGuiPayload(FADE_IN)` sent.
8. Client: `TravellerFadeOverlay.startFadeIn()` (snap to black, fade back over 20 ticks), `ENDERMAN_TELEPORT` sound + 30 portal particles burst + 5/tick trickle.
9. Chat: `"§6The Traveller found you and took you to your destination. §7(§fN emerald(s)§7)"`

If FADE_IN packet is lost, `TravellerFadeOverlay` auto-resets after 100 ticks (5 seconds) — screen cannot stay permanently black.

---

## Data Storage (`TravellerWaypointData`)

```java
class TravellerWaypointData extends SavedData {
    List<NamedWaypoint> customWaypoints;       // player-added
    List<RegisteredTraveller> travellers;      // discovered NPCs

    record NamedWaypoint(String name, BlockPos pos, String dimension) {}
    record RegisteredTraveller(String label, UUID uuid, BlockPos pos, boolean isDead) {}

    static TravellerWaypointData get(ServerLevel level) { ... }
}
```

- Key: `traveller_waypoints` in Overworld `DataStorage`.
- **World-shared** — all players see the same list.
- Persists via MC 26.x `Codec` + `SavedDataType<T>` pattern (not legacy `CompoundTag.read/write`).
- `isDead` flag marks Travellers killed since registration; not removed from list so their last position is preserved.

---

## Village Spawning (`TravellerSpawnHandler`)

Registered on the **game event bus** (`LevelTickEvent.Post`). Only runs in the Overworld.

**Trigger:** exact `isDarkOutside` night→day transition (fires once per dawn, not on a tick interval). An interval guard (`spawnCheckIntervalTicks`, default 24000) is skipped entirely when no Travellers exist — so a killed Traveller can always respawn the very next dawn.

**Village detection:** `PoiTypes.HOME` (beds) — scans within 128 blocks of each loaded player. ≥3 beds within that radius = one village. (`PoiTypes.MEETING` / village bells are not registered in NeoForge 26.1.2.) Village centroid is the mean of bed positions, quantized to a 64-block grid to prevent double-processing overlapping villages.

**Presence check:** entity scan (loaded chunks) within 256 blocks of centroid, plus SavedData fallback for unloaded-chunk Travellers. If neither finds a living Traveller, one is spawned at a valid surface block near the centroid.

---

## Network Packets

| Payload | Direction | Fields |
|---|---|---|
| `OpenTravellerGuiPayload` | S→C | `Mode` (NPC/ANIMATE/FADE_IN), `npcPos`, `travellerUuid`, `playerHasToken`, waypoint list, traveller list, liveTravellers list |
| `TravellerActionPayload` | C→S | `ActionType`, `name` (string), `pos` (BlockPos), `index` (int) |

Both use ordinal-based `STREAM_CODEC` (varInt for enums). `TravellerActionPayload.name` is reused to carry the waypoint dimension string for `TELEPORT` actions and the UUID string for `TELEPORT_TO_TRAVELLER`.

**ActionType enum:** `ADD_WAYPOINT`, `REMOVE_WAYPOINT`, `TELEPORT`, `REGISTER_TRAVELLER`, `TELEPORT_TO_TRAVELLER`, `BUY_TOKEN`, `CLOSE_GUI`

---

## Config Keys (`[traveller]` section)

| Key | Default | Range | Description |
|---|---|---|---|
| `teleportCostEmeralds` | 2 | 1–64 | Base emerald cost per teleport (distance-scaled ±1) |
| `tokenCostEmeralds` | 1 | 1–64 | Cost to buy the Traveller's Token from the NPC |
| `spawnCheckIntervalTicks` | 24000 | 1200–96000 | Min ticks between spawn checks (when Travellers already exist) |
| `wanderRadius` | 20 | 16–256 | Radius the Traveller wanders from its spawn point |

---

## NBT Fields

| Key | Type | Description |
|---|---|---|
| `SpawnPos` | Compound (BlockPos via `saveBlockPos`) | Village center / wander origin; auto-initialized to `blockPosition()` on first tick if zero |
| `CamelUUID` | UUID | UUID of the leashed Camel companion; absent until first camel is spawned |
| *(base fields)* | — | Standard `BaseWorkerEntity` NBT (state, worker number, etc.) |

---

## Persistence Notes

- `TravellerWaypointData` persists independently of any entity — waypoints survive even if the Traveller is killed and respawns with a new UUID. A proximity fallback in `mobInteract()` re-anchors stale registrations automatically on the next right-click.
- The Camel can be re-adopted from a nearby Camel after the original is killed (adoption after 5 missed checks). It does not auto-spawn a fresh Camel.
- `spawnPos` defaults to `BlockPos.ZERO` and is set on first tick, so spawn-egg-placed Travellers also get a valid wander origin.
