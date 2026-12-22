# Agent — Village Merchant NPC (Phase 14)

The Agent makes the entire mod **survival-acquirable**: a permanent village merchant that sells every mod item for emeralds through the real vanilla trade menu. One Agent per village, spawned automatically at dawn, respawning if killed.

**Class:** `AgentEntity extends BaseWorkerEntity implements Merchant`
**Registry ID:** `village_labor:agent` · **Spawn egg:** `village_labor:agent_spawn_egg`
**Supporting classes:** `AgentSavedData`, `AgentSpawnHandler`, `AgentTradeScreen` (client), `AgentTradeMarkerPayload` (S→C network)

---

## What it sells

All trades are **sell-only, infinite stock, zero villager XP**, rebuilt fresh from config on every GUI open (config edits apply without restart — NeoForge hot-reloads the TOML).

| Category | Items | Default price |
|---|---|---|
| Spawn Eggs | Lumberjack, Miner, Sorter, Forester, Traveller | 3 emeralds |
| Blocks | WorkerChest, SalaryChest, SharedDepositChest, DestinationChest, ZoneMarker, ResourceNode, SorterStation | 2 emeralds |
| Tools | Zone Assignment Tool | 1 emerald |

The **Traveller's Token is deliberately excluded** — it is only sold by the Traveller.

Prices live in `config/village_labor-common.toml` under `[agent.price]` (one key per item, range 1–64).

---

## Trade GUI

The purchase flow is **untouched vanilla `MerchantMenu`**: payment slots, result slot, arrow, emerald deduction, shift-click, and the villager "happy trade" sound (broadcast from `AgentEntity.notifyTrade()` — vanilla's `MerchantMenu.playTradeSound()` calls `Level.playLocalSound()`, a server-side no-op, so the Agent plays it itself).

The only customization is the **left offer list**, grouped into three always-unlocked collapsible category rows (▶/▼ Spawn Eggs / Blocks / Tools). Clicking a header expands/collapses in place; clicking an offer selects the trade exactly like vanilla; the vanilla scrollbar handles overflow. Category headers render white-with-shadow on the row-button texture.

**Screen swap mechanism (client-side only):** just before `openTradingScreen`, the server sends `AgentTradeMarkerPayload`. The client sets a pending flag; when the next `MerchantScreen` opens (`ScreenEvent.Opening`), it is replaced with `AgentTradeScreen` (adapted from `MerchantScreen`, same `villager.png` texture and geometry; categories derived from each offer's result item). **Vanilla villagers are unaffected.**

---

## Spawning — one per village

`AgentSpawnHandler` mirrors the Traveller's dawn-spawn flow (shared static helpers `findVillageCentres` / `findSurface` extracted from `TravellerSpawnHandler`):

- A **village** = ≥3 bed POIs (`PoiTypes.HOME`) within 128 blocks, player-anchored detection.
- Spawn checks run on the dawn transition, interval-guarded by `agent.spawnCheckIntervalTicks` (default 24000 = 1 MC day).
- `AgentSavedData` (world-level `SavedData`, id `village_agents`) registers every spawned Agent (UUID, position, `isDead`) so the one-per-village check works with unloaded chunks.
- A killed Agent is marked dead in SavedData (`die()` override) and a replacement spawns at the next dawn check. Right-clicking an Agent refreshes its SavedData registration (re-anchors after kill+respawn).

---

## Behavior

- **Needs system fully suppressed** (Traveller pattern): no food, salary, tool, or zone. `checkNeeds()` always passes; zone status hidden; "Idle" floating status suppressed.
- **Day:** wanders every ~9 s in short random steps (≤10 blocks), clamped to `agent.wanderRadius` (default 30) around its spawn point, at calm 0.6 speed.
- **Night:** walks (0.6 sleep-walk speed via `sleepWalkSpeed()` override — base `MOVEMENT_SPEED` is 0.5 vs workers' 0.3) to a tile beside the nearest bed POI within 48 blocks and stands there until morning. Purely cosmetic — the bed is never claimed or occupied. One POI search per night, cached, reset at dawn; no bed → rests in place.
- **Trading lock:** one customer at a time (`isTrading()`); wandering pauses and the Agent faces the player while the shop is open. Safety net releases the lock if the customer dies, disconnects, or walks >4 blocks away.
- **Fleeing:** flees hostiles (0.84 flee-speed override) **except while a customer is trading** — vanilla merchants stand their ground mid-trade.
- **Persistence:** never despawns (`setPersistenceRequired()` + structural `removeWhenFarAway() → false` in the base class); killable; `SpawnPos` saved to NBT.

---

## Config keys (`[agent]` in `village_labor-common.toml`)

| Key | Default | Meaning |
|---|---|---|
| `spawnCheckIntervalTicks` | 24000 | Ticks between dawn spawn checks |
| `wanderRadius` | 30 | Blocks the Agent wanders from its spawn point |
| `price.*` | 3 / 2 / 1 | Per-item emerald prices (spawn eggs / blocks / ZAT) |

---

## Assets

- Entity skin: `textures/entity/agent.png` (64×64 humanoid layout), rendered by `AgentRenderer` (`VillageLaborClient`).
- Spawn egg: `items/agent_spawn_egg.json` → `models/item/agent_spawn_egg.json` → `textures/item/agent_spawn_egg.png`; creative Spawn Eggs tab, after the Traveller egg.

## Testing notes

- Buy each item once (T14 test series) — emeralds deducted, villager "yes" sound at the Agent, items received.
- Kill the Agent → replacement at next dawn; `/summon village_labor:agent` works and never despawns.
- Trade prices react to config edits without restarting the game (offers rebuilt per GUI open).
