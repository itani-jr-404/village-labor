# Class Hierarchy

## Entity Classes

```
net.minecraft.world.entity.PathfinderMob   (Minecraft base)
│
└── BaseWorkerEntity                        (abstract — shared worker logic)
    │   File: BaseWorkerEntity.java
    │   Responsibilities:
    │     - Tick driver and state machine skeleton (TICK_RATE = 5 game ticks)
    │     - perTickLogic() — every-tick hook for navigation stops
    │     - Periodic salary and food consumption
    │     - Chunk-based chest auto-discovery (scanForChests via getChestSearchAABB())
    │     - Worker numbering (assigned on first tick, persisted to NBT)
    │     - Death message + item drops
    │     - Right-click status display (sendStatusToPlayer / appendWorkerStatus)
    │     - NBT save/load for base fields
    │     - isReadyToStart() hook — prevents needs-check before zone/station assigned
    │     - onZoneChanged() hook — release claims, reset state on reassignment
    │
    ├── LumberjackWorkerEntity              (concrete — tree harvesting)
    │       File: LumberjackWorkerEntity.java
    │       Adds: heldAxe field, BFS 26-neighbor tree detection, stuck detection,
    │             leaf clearing, drop collection, TREE_CLAIMS static map,
    │             blacklistedLogs set, full gatherer FSM
    │
    ├── MinerWorkerEntity                   (concrete — ResourceNode mining)
    │       File: MinerWorkerEntity.java
    │       Adds: heldPickaxe field, ResourceNode targeting, NODE_CLAIMS static map,
    │             per-resource mine duration, block-destroy-and-respawn mechanic,
    │             full gatherer FSM
    │
    ├── SorterWorkerEntity                  (concrete — item sorting and routing)
    │       File: SorterWorkerEntity.java
    │       Adds: sorterStationPos field, destChests map, toDeliver map,
    │             sphere-based chest discovery, classify() item categorisation,
    │             unassignStation() teardown, pendingUnassign deferred flow,
    │             full sorter FSM
    │
    ├── ForesterWorkerEntity                 (concrete — sapling planting + bonemeal; Phase 12)
    │       File: ForesterWorkerEntity.java
    │       Special: no tool required; two modes derived from assigned zone type
    │                (LUMBER → companion mode with drop scanning; FORESTRY → solo planter)
    │       Adds: carriedSaplings/carriedBonemeal, byproductSticks/byproductApples counters,
    │             planting-spot validation (clearance + spacing), full planting/scan FSM
    │
    ├── TravellerEntity                     (concrete — village service NPC; Phase 13)
    │       File: TravellerEntity.java
    │       Special: needs system fully suppressed (checkNeeds always true);
    │                hasValidZone always true; no zone, chest, tool, or salary fields used.
    │       Adds: spawnPos field (wander center), camelUUID (leashed Camel companion),
    │             mobInteract() right-click handler (token purchase + waypoint GUI open),
    │             TravellerSpawnHandler (LevelTickEvent — spawns one per village via PoiTypes.HOME bed clustering; ≥3 beds within 128 blocks = village; fires at dawn)
    │             sleepWalkSpeed() override (0.6) + sleepHomePos()/findBedStandSpot() — stands beside the nearest bed at night (cosmetic)
    │       FSM: uses IDLE (random wander within wanderRadius) + SLEEPING only
    │
    └── AgentEntity implements Merchant      (concrete — village merchant NPC; Phase 14)
            File: AgentEntity.java
            Special: needs system fully suppressed (same pattern as Traveller); sells every
                     mod item for emeralds via the untouched vanilla MerchantMenu trade flow.
            Adds: AgentSavedData-backed one-per-village registration, AgentSpawnHandler
                  (reuses TravellerSpawnHandler's village-detection/surface-finding helpers),
                  buildOffers() config-driven trade catalog, notifyTrade() explicit trade-sound
                  broadcast (vanilla playTradeSound() is a server-side no-op), same night
                  bed-standing behavior as Traveller (sleepWalkSpeed() = 0.6)
            FSM: uses IDLE (random wander) + SLEEPING only
```

Note: `PocWorkerEntity` does NOT extend `BaseWorkerEntity`. It predates the shared base and is kept as a legacy reference only.

---

## Block & BlockEntity Classes

```
net.minecraft.world.level.block.BaseEntityBlock  (Minecraft base)
│
├── AbstractWorkerChestBlock                (abstract — shared chest block logic)
│   │   Right-click opens container GUI via MenuProvider
│   │   FACING blockstate property (Phase 14) — placed facing the player, like a vanilla chest
│   │
│   ├── WorkerChestBlock                    (food + tools for workers)
│   ├── SalaryChestBlock                    (emerald salary pool)
│   ├── DepositChestBlock                   (shared gatherer drop-off)
│   └── DestinationChestBlock               (sorted output; CATEGORY blockstate property)
│
└── SorterStationBlock                      (sphere radius + showSphere; ZAT assignment target)

net.minecraft.world.level.block.Block       (Minecraft base)
│
└── ZoneMarkerBlock                         (ZONE_TYPE blockstate property; no block entity)
    ResourceNodeBlock                       (RESOURCE_TYPE blockstate property; no block entity)

net.minecraft.world.level.block.entity.BaseContainerBlockEntity  (Minecraft base)
│
├── WorkerChestBlockEntity    (27-slot)
├── SalaryChestBlockEntity    (27-slot)
├── DepositChestBlockEntity   (27-slot)
└── DestinationChestBlockEntity (27-slot; hasSpaceFor(), insert(), isFull() helpers)

net.minecraft.world.level.block.entity.BlockEntity  (Minecraft base)
│
└── SorterStationBlockEntity  (radius, showSphere; syncs to client via update packet)
```

---

## Utility / Data Classes

```
WorkerNeedsHelper    Static utility — food/tool/salary check and consume operations;
                     pickaxe/axe take methods
WorkerZone           Value object — two-corner rectangular bounding box; contains(),
                     sameAs(), min/max helpers, NBT persistence
WorkerState          Enum — 35 canonical FSM states shared across all worker types
ResourceType         Enum — 5 resource types (IRON/COAL/COPPER/GOLD/STONE);
                     holds drop item + mineTickDuration
DestinationCategory  Enum — 4 sort categories (WOOD/STONE/ORES/MISC)
ZoneType             Enum — 3 zone types (LUMBER/MINING/FORESTRY). Excavation/Build/Storage
                     were defined but never used, and were removed in Phase 14.
ZoneAssignmentTool   Item + @EventBusSubscriber — intercepts right-click on ZoneMarker
                     and SorterStation before block interaction fires
TravellerWaypointData SavedData — world-level persistent storage; holds List<NamedWaypoint>
                     (name, BlockPos, dimension) and List<RegisteredTraveller> (label, UUID, BlockPos, boolean isDead);
                     accessed via TravellerWaypointData.get(ServerLevel); world-shared
AgentSavedData       SavedData (Phase 14) — world-level registry ("village_agents") of
                     RegisteredAgent entries (uuid, BlockPos, boolean isDead); enforces the
                     one-per-village invariant across unloaded chunks
```

---

## Renderer Classes (client-side)

```
VillageLaborClient   @EventBusSubscriber(Dist.CLIENT) — registers entity renderers:
                       LumberjackRenderer  (VillagerModel + lumberjack.png)
                       MinerRenderer       (VillagerModel + miner.png)
                       SorterRenderer      (VillagerModel + sorter.png)
                       TravellerRenderer   (VillagerModel + traveller.png)
                       AgentRenderer       (VillagerModel + agent.png)
                     Also registers handleOpenTravellerGui() — opens TravellerScreen on NPC mode,
                     drives fade-out/fade-in animation on ANIMATE/FADE_IN payloads via TravellerFadeOverlay.
                     Also registers onScreenOpening() (Phase 14) — swaps in AgentTradeScreen when
                     a MerchantScreen opens right after an AgentTradeMarkerPayload arrives.

AgentTradeScreen     Screen (client-only) — adapted from vanilla MerchantScreen; same texture
                     and geometry, but the offer list is grouped into three collapsible category
                     rows (▶/▼ Spawn Eggs / Blocks / Tools) derived from each offer's result item.

TravellerScreen      Screen (client-only) — pure Screen, no AbstractContainerMenu;
                     five views: MAIN, WAYPOINTS (Traveller Locations + My Waypoints with section headers),
                     ADD (EditBox + Save), REMOVE (list with Remove per row), LOCATE (live Traveller positions);
                     sends TravellerActionPayload to server (7 action types).

TravellerFadeOverlay @EventBusSubscriber(Dist.CLIENT) — static RenderGuiEvent.Post overlay for the
                     teleport animation; two-phase: fade-to-black (ANIMATE) + fade-from-black (FADE_IN);
                     20-tick per direction; 5-second black-screen timeout if FADE_IN packet is lost.

SorterSphereRenderer @EventBusSubscriber(Dist.CLIENT) — renders semi-transparent warm-red
                     sphere (0x2EFF4422, alpha 18%) at SorterStation positions where
                     showSphere = true; clears VISIBLE_STATIONS on LevelEvent.Unload

ZoneBoundsRenderer   @EventBusSubscriber(Dist.CLIENT) — renders semi-transparent zone
                     wall quads (0x2EFF4422, same color as sphere, 4 faces, no top/bottom)
                     for any BaseWorkerEntity whose DATA_SHOW_ZONE = true and corners are
                     populated. No separate registration needed — @EventBusSubscriber handles it.
```

---

## Registry Classes

```
ModBlocks            DeferredRegister for all blocks and their BlockItems
ModBlockEntities     DeferredRegister for BlockEntityTypes
ModEntities          DeferredRegister for EntityTypes (includes TravellerEntity from Phase 13
                     and AgentEntity from Phase 14)
VillageLabor         @Mod entrypoint — wires all registries, spawn eggs,
                     onServerStarting() hook (clears static claim/number maps),
                     RegisterPayloadHandlersEvent listener (registers OpenTravellerGuiPayload S→C
                     and TravellerActionPayload C→S from Phase 13, plus AgentTradeMarkerPayload
                     S→C from Phase 14)
```

---

## Abstract Method Contract (BaseWorkerEntity)

### Required overrides (abstract)

| Method | Purpose |
|---|---|
| `getWorkerTypeName()` | Pure type string, e.g. `"Lumberjack"` — used for numbering key |
| `hasRequiredTool()` | Returns true when the worker has their tool ready to work |
| `onNeedsSatisfied()` | Called when all needs pass — set the first job-specific state |
| `handleJobTick(WorkerState)` | Dispatches job-specific states in the FSM switch |
| `getAcceptedZoneType()` | Which `ZoneType` this worker accepts from the ZoneAssignmentTool |

### Optional hooks (concrete defaults in base)

| Method | Default | Override reason |
|---|---|---|
| `onToolMissing()` | `RESTING_NEEDS_TOOL` | Lumberjack/Miner go to `FETCHING_AXE`/`FETCHING_PICKAXE` first |
| `canResumeAfterToolMissing()` | `hasRequiredTool()` | Lumberjack/Miner also check the chest for a spare |
| `appendWorkerStatus(Player)` | No-op | Add job-specific lines to right-click status display |
| `getChestSearchAABB()` | Returns null (no scan) | Lumberjack/Miner return `zone ± CHEST_ZONE_MARGIN(20)` |
| `isReadyToStart()` | `assignedZone != null` | Sorter overrides to check `sorterStationPos != null`; Traveller/Agent return `false` (no zone needed) |
| `onZoneChanged()` | No-op | Lumberjack/Miner release claims + reset to IDLE |
| `perTickLogic()` | No-op | Lumberjack/Miner/Sorter stop navigation when target disappears |
| `showZoneStatus()` | `true` | Sorter/Traveller/Agent return `false` |
| `displayState()` | `state.name()` | Sorter returns `"IDLE"` when `POLLING_DEPOSIT` |
| `resetAssignment(Player)` | Clears zone, resets to IDLE | Sorter overrides for deferred unassign flow |
| `sleepHomePos()` | `workerChestPos` | Traveller/Agent return a bed-adjacent tile via `findBedStandSpot()` (Phase 14) |
| `sleepWalkSpeed()` | `1.0` | Traveller/Agent override `0.6` (calm walk, not a sprint — Phase 14) |
| `removeWhenFarAway()` | `false` (all workers) | Structural despawn guard added Phase 14 — no worker or NPC ever despawns naturally |

### Protected utilities (called by subclasses, not overridden)

| Method | Purpose |
|---|---|
| `tickStuckDetection(BlockPos)` | KI-2 (Phase 15): call each state tick in a walking state. Static position for ~10 s → escalating recovery: physical hop if wedged on chest geometry (off a partial block, or up onto an adjacent one when boxed in), reroute 1 to ±2-block offset of the destination, reroute 2 escape-move away from the worker's own position; returns `true` after both reroutes fail so the caller aborts the task. Used by all 5 Forester navigation states; Lumberjack/Miner/Sorter kept their older local equivalents. |
| `resetStuckDetection()` | Clears the KI-2 counters. Called automatically by the base class on sleep start, flee start, and zone change; subclasses call it on arrival/abort. |
