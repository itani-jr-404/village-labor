# Registry Reference

All registered objects for mod ID `village_labor`. Last updated: Phase 14 complete.

---

## Blocks

| Registry Key | Block Class | Block Entity Class | Creative Tab |
|---|---|---|---|
| `village_labor:worker_chest` | `WorkerChestBlock` | `WorkerChestBlockEntity` | Functional Blocks |
| `village_labor:salary_chest` | `SalaryChestBlock` | `SalaryChestBlockEntity` | Functional Blocks |
| `village_labor:deposit_chest` | `DepositChestBlock` | `DepositChestBlockEntity` | Functional Blocks |
| `village_labor:destination_chest` | `DestinationChestBlock` | `DestinationChestBlockEntity` | Functional Blocks |
| `village_labor:zone_marker` | `ZoneMarkerBlock` | — | Functional Blocks |
| `village_labor:resource_node` | `ResourceNodeBlock` | — | Functional Blocks |
| `village_labor:sorter_station` | `SorterStationBlock` | `SorterStationBlockEntity` | Functional Blocks |

Notes:
- All chest blocks: `strength(2.5f)`, `SoundType.WOOD`, `noOcclusion()`
- `destination_chest` has a `CATEGORY` blockstate property (`DestinationCategory` enum: WOOD/STONE/ORES/MISC)
- `zone_marker` has a `ZONE_TYPE` blockstate property (`ZoneType` enum: LUMBER/MINING/FORESTRY — Excavation/Build/Storage removed in Phase 14, never used)
- All four chest blocks (`worker_chest`, `salary_chest`, `deposit_chest`, `destination_chest`) have a vanilla-style `FACING` blockstate property since Phase 14 — placed facing the player
- `resource_node` has a `RESOURCE_TYPE` blockstate property (`ResourceType` enum: IRON/COAL/COPPER/GOLD/STONE)
- `sorter_station` has no blockstate properties beyond default

---

## Block Entity Types

| Registry Key | Block Entity Class | Associated Block |
|---|---|---|
| `village_labor:worker_chest_be` | `WorkerChestBlockEntity` | `village_labor:worker_chest` |
| `village_labor:salary_chest_be` | `SalaryChestBlockEntity` | `village_labor:salary_chest` |
| `village_labor:deposit_chest_be` | `DepositChestBlockEntity` | `village_labor:deposit_chest` |
| `village_labor:destination_chest_be` | `DestinationChestBlockEntity` | `village_labor:destination_chest` |
| `village_labor:sorter_station_be` | `SorterStationBlockEntity` | `village_labor:sorter_station` |

---

## Entity Types

| Registry Key | Entity Class | Category | Attributes |
|---|---|---|---|
| `village_labor:lumberjack` | `LumberjackWorkerEntity` | `MobCategory.MISC` | health 20, speed 0.3, followRange 32 |
| `village_labor:miner` | `MinerWorkerEntity` | `MobCategory.MISC` | health 20, speed 0.3, followRange 32 |
| `village_labor:sorter` | `SorterWorkerEntity` | `MobCategory.MISC` | health 20, speed 0.3, followRange 32 |
| `village_labor:forester` | `ForesterWorkerEntity` | `MobCategory.MISC` | health 20, speed 0.3, followRange 32 |
| `village_labor:traveller` | `TravellerEntity` | `MobCategory.MISC` | health 20, speed 0.5, followRange 32 |
| `village_labor:agent` | `AgentEntity` (implements `Merchant`) | `MobCategory.MISC` | health 20, speed 0.5, followRange 32 |

Note: `PocWorkerEntity` was removed in Phase 8 cleanup. It exists as a legacy file only.

---

## Items

| Registry Key | Type | Creative Tab |
|---|---|---|
| `village_labor:worker_chest` | `BlockItem` | Functional Blocks |
| `village_labor:salary_chest` | `BlockItem` | Functional Blocks |
| `village_labor:deposit_chest` | `BlockItem` | Functional Blocks |
| `village_labor:destination_chest` | `BlockItem` | Functional Blocks |
| `village_labor:zone_marker` | `BlockItem` | Functional Blocks |
| `village_labor:resource_node` | `BlockItem` | Functional Blocks |
| `village_labor:sorter_station` | `BlockItem` | Functional Blocks |
| `village_labor:zone_assignment_tool` | `ZoneAssignmentTool` (extends `Item`) | Tools & Utilities |
| `village_labor:traveller_token` | `TravellerTokenItem` (extends `Item`, stacksTo 1) | Tools & Utilities |
| `village_labor:lumberjack_spawn_egg` | `SpawnEggItem` | Spawn Eggs |
| `village_labor:miner_spawn_egg` | `SpawnEggItem` | Spawn Eggs |
| `village_labor:sorter_spawn_egg` | `SpawnEggItem` | Spawn Eggs |
| `village_labor:forester_spawn_egg` | `SpawnEggItem` | Spawn Eggs |
| `village_labor:traveller_spawn_egg` | `SpawnEggItem` | Spawn Eggs |
| `village_labor:agent_spawn_egg` | `SpawnEggItem` | Spawn Eggs |

---

## Language Keys

From `assets/village_labor/lang/en_us.json`:

| Key | Display text |
|---|---|
| `block.village_labor.worker_chest` | Worker Chest |
| `block.village_labor.salary_chest` | Salary Chest |
| `block.village_labor.deposit_chest` | Shared Deposit Chest |
| `block.village_labor.destination_chest` | Destination Chest |
| `block.village_labor.zone_marker` | Zone Marker |
| `block.village_labor.resource_node` | Resource Node |
| `block.village_labor.sorter_station` | Sorter Station |
| `container.village_labor.worker_chest` | Worker Chest |
| `container.village_labor.salary_chest` | Salary Chest |
| `container.village_labor.deposit_chest` | Shared Deposit Chest |
| `entity.village_labor.lumberjack` | Lumberjack |
| `entity.village_labor.miner` | Miner |
| `entity.village_labor.sorter` | Sorter |
| `entity.village_labor.forester` | Forester |
| `entity.village_labor.traveller` | Traveller |
| `entity.village_labor.agent` | Agent |
| `item.village_labor.zone_assignment_tool` | Zone Assignment Tool |
| `item.village_labor.traveller_token` | Traveller's Token |
| `item.village_labor.lumberjack_spawn_egg` | Lumberjack Spawn Egg |
| `item.village_labor.miner_spawn_egg` | Miner Spawn Egg |
| `item.village_labor.sorter_spawn_egg` | Sorter Spawn Egg |
| `item.village_labor.forester_spawn_egg` | Forester Spawn Egg |
| `item.village_labor.traveller_spawn_egg` | Traveller Spawn Egg |
| `item.village_labor.agent_spawn_egg` | Agent Spawn Egg |

---

## Registrar Classes

| Class | DeferredRegister type | Purpose |
|---|---|---|
| `ModBlocks` | `DeferredRegister.Blocks` + `DeferredRegister.Items` | Block + BlockItem registration |
| `ModBlockEntities` | `DeferredRegister<BlockEntityType<?>>` | Block entity type registration |
| `ModEntities` | `DeferredRegister.Entities` | Entity type registration |
| `VillageLabor` | spawn eggs, `DeferredRegister.Items` | Spawn egg + tool item registration; server start hooks |

All registrars are initialized via their `register(IEventBus)` static methods called from `VillageLabor` constructor.

---

## Config

Config file added in Phase 10, extended in Phase 12, Phase 13, and Phase 14: `config/village_labor-common.toml`, generated on first launch via `Config.java`. Active keys: `salaryIntervalTicks`, `foodIntervalTicks`, `minerCarryCapacity`, `maxZoneSide`, `sleep.enabled`, `flee.enabled`, `flee.radius`, `display.floatingStatus`, `forester.carryCapacity`, `forester.maxBonemeal`, `forester.minTreeSpacingBlocks`, `forester.bonemealApplications`, `forester.minClearanceBlocks`, `traveller.teleportCostEmeralds` (default 2), `traveller.tokenCostEmeralds` (default 1), `traveller.spawnCheckIntervalTicks` (default 24000), `traveller.wanderRadius` (default 20), `agent.spawnCheckIntervalTicks` (default 24000), `agent.wanderRadius` (default 30), `agent.price.*` (per-item emerald prices: spawn eggs default 3, blocks default 2, `zoneAssignmentTool` default 1).
