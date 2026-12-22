# Village Labor — Patch Notes

---

## Assets & Credits

### Worker Skins
*Original textures by Lishko, in villager UV format. The links are visual inspiration only.*
- **Lumberjack skin** (`textures/entity/lumberjack.png`)
  - Inspired by: https://namemc.com/minecraft-skins/tag/villager
- **Sorter skin** (`textures/entity/sorter.png`)
  - Inspired by: https://minecraft.novaskin.me/tag/villager
- **Miner skin** (`textures/entity/miner.png`)
  - Inspired by: https://minecraft.novaskin.me/tag/villager
- **Forester skin** (`textures/entity/forester.png`)
  - Inspired by: https://minecraft.novaskin.me/post/5361594931/crimson-forest-villager

---

## MC 26.2 Port
*2026-07-13 — branch `MC-26.2-Port`; `master` remains the 26.1.2 version*

### Context
Running `village_labor-1.0.0.jar` (built for 26.1.2) on MC 26.2 / NeoForge 26.2.0.11-beta crashed on the first mod entity rendered (`NoSuchMethodError: SubmitNodeCollector.submitNameTag(...)` at `VillageLaborClient$WorkerRenderer.submitNameDisplay`). Every MC version needs its own compiled jar; this port recompiles against 26.2 and fixes the changed APIs. All replacements were verified against the decompiled 26.2 sources (`build/neoForm/.../transformSource/outputs.jar`), not guessed.

### Changes
- **Version bump (`gradle.properties`)** — `minecraft_version` 26.1.2 → 26.2, `minecraft_version_range` → `[26.2,26.3)`, `neo_version` 26.1.2.71 → 26.2.0.11-beta, `mod_version` 1.0.0 → `1.0.0+26.2` (keeps the two jars distinguishable). Kept NeoForge at .11-beta (not .12) so `mods.toml`'s `versionRange="[${neo_version},)"` still accepts the user's .11 instance.
- **NeoGradle 7.1.36 → 7.1.38 (`build.gradle`)** — required: 7.1.36's jar-merge tool injected `@OnlyIn` annotations on inner classes that 26.2's NeoForm patches don't expect, failing `neoFormPatch` with 8 hunk rejects. 7.1.38 matches the tooling the 26.2 patches were generated with.
- **`submitNameTag` signature (THE crash fix, `VillageLaborClient.java`)** — 26.2 removed the `double distanceToCameraSq` parameter; dropped that argument from both calls (name line + status sub-line) in `WorkerRenderer.submitNameDisplay`. Behavior unchanged: gold name + colored status, sub-line within 10 blocks.
- **Screen management moved to `Gui` (`VillageLaborClient.java`)** — `Minecraft.setScreen(...)` / `Minecraft.screen` no longer exist; Traveller GUI open/close now uses `mc.gui.setScreen(...)` / `mc.gui.screen()`.
- **`BlockPos.getCenter()` removed (`AgentSpawnHandler`, `TravellerSpawnHandler`)** — replaced with `Vec3.atCenterOf(spawnPos)` at both NPC spawn sites.
- **Block/item tags unified (`ForesterWorkerEntity`)** — `BlockTags.SAPLINGS` no longer exists (vanilla merged paired tags into `BlockItemTags`); replaced with `BlockItemTags.SAPLINGS.block()` at all 3 usages. `BlockTags.LOGS` and `ItemTags.SAPLINGS` still exist and were left untouched.
- **EntityType constants moved (`TravellerEntity`)** — `EntityType.CAMEL` → `EntityTypes.CAMEL` (new `net.minecraft.world.entity.EntityTypes` holder class) in `spawnCamel()`.
- **Mod metadata polish (`neoforge.mods.toml`, also applied to `master`)** — rewrote the mods-list description ("Autonomous worker villagers that gather, sort, and manage resources - a survival-friendly village labor economy.") and enabled `displayURL` pointing to the GitHub repo.
- **README platform line updated for this branch** — the header still said NeoForge 26.1.2.71 / MC 26.1.2; now says 26.2.0.11-beta / 26.2 (the branch table below it was already correct).

### Bug Fixes (found during the 26.2 smoke test)
- **Traveller camel re-leash sound loop** — when the camel died or wandered out of lead range, the 60-tick re-leash check retried forever; in 26.2 every failed cycle plays the vanilla lead-break sound (~every 3 s). Automatic re-leashes are now capped at 3 per camel (`releashAttempts` counter, session-only): the counter resets when the lead actually holds or a new camel is spawned/adopted, and after 3 consecutive failures the Traveller gives up (logged once) — matching the intended "camel died / went far away, that's fine" behavior.
- **Lumberjack never used the KI-2 hop escape** — Phase 15 wired `tryHopOffObstacle` only into the Forester; the Lumberjack's three legacy stuck handlers (tool fetch, walking-to-log, deposit walk) only cleared leaves and cycled approach angles, so a Lumberjack wedged on a chest/partial block never jumped free (observed in run-2026-07-13_11-30-04.log: repeated "Stuck at ... clearing leaves" at one position). `BaseWorkerEntity.tryHopOffObstacle` is now `protected`, and each of the three handlers attempts one hop on the first stuck cycle at a spot (counters reset on movement — same one-hop-per-spot policy as the base helper).
- **Miner and Sorter hop escape (all-workers parity)** — same gap and same fix as the Lumberjack: the Miner's three legacy stuck handlers (pickaxe fetch, walking-to-node, deposit walk) and the Sorter's two (deposit walk, destination walk) now attempt one `tryHopOffObstacle` hop on the first stuck cycle before the existing approach-angle rerouting escalates. Every task-navigating worker (Lumberjack, Miner, Sorter, Forester) now has jump + reroute + abort; Traveller and Agent are deliberately excluded (cosmetic wandering only, no task navigation).

### Build-infrastructure notes (not code changes)
- **Corrupt `server.jar` download poisoned two cache layers** — the first 26.2 build truncated Mojang's server.jar at 48 MB (expected 60,894,273 bytes); NeoGradle cached it as "healthy" in `~/.gradle/caches/ng_execute/` and Gradle's build cache stored it too, so every rebuild silently restored the corrupt copy. Fix: purge the poisoned `build-cache-1` entry, replace the jar inside the `ng_execute` entry with a SHA-1-verified fresh download.

---

## Phase 15 — KI-2 Fix & Mod Completion
*2026-07-12*

### Bug Fixes
- **KI-2 universal stuck-navigation detection (base class)** — added `tickStuckDetection(BlockPos)` / `resetStuckDetection()` and session-only counters to `BaseWorkerEntity`: if a worker's block position is unchanged for 40 state ticks (~10 s) in a navigation state, the path is stopped and re-issued to a ±2-block random offset of the target; after 2 failed reroutes the helper reports "stuck" and the caller aborts the task. Counters reset on sleep start, flee start, and zone change (base class), so subclasses can't forget interrupt resets.
- **KI-2 deviation from spec: position tracking is not gated on nav-in-progress** — the CLAUDE.md §16 spec gated counting on `getNavigation().isInProgress()`, but an unreachable target makes the pathfinder complete a *partial* path and go idle between re-issues, so the gate would never fire in exactly the observed failure case. The helper now counts static position unconditionally, matching the battle-tested local pattern in Lumberjack/Miner/Sorter.
- **KI-2 deviation from spec: only the Forester needed wiring** — code review showed Lumberjack, Miner, and Sorter already carry proven local position-tracking stuck detection (12-tick cycles, approach-angle retries, abort) in every walking state; per the "patch minimally / don't regenerate working code" rule those were left untouched. The Forester — the worker in both observed KI-2 incidents — had none, and now calls the universal helper in all 5 of its navigation states: `FETCHING_FORESTER_SUPPLIES` (abort → IDLE), `WALKING_TO_PLANT_SPOT` (abort → `FINDING_PLANT_SPOT`), `DEPOSITING_BYPRODUCTS` (abort → keep byproducts, resume cycle, logged via `logByproductIssue("deposit chest unreachable")`), and `COLLECTING_SAPLING_DROP` / `COLLECTING_BYPRODUCT_DROP` (mid-path wedge → blacklist drop, rescan; complements the existing `isDone`-based timeout which only catches ended-path stalls).

### Bug Fixes (Session 2 — 2026-07-12, after V-trap test)
- **KI-2 reroute couldn't free a worker wedged on chest geometry** — `log1.log` V-trap test: detection, reroute, and abort all fired on schedule, but the Forester stayed physically stuck until the player broke a chest. Root cause: when a mob stands ON a partial-height block (chest/fence/wall), the vanilla pathfinder cannot build a valid path *start* node, so every `moveTo` fails no matter the target — and the old reroute only varied the *destination*.
- **KI-2 escape upgrade (two-pronged reroute + hop-off)** — `tickStuckDetection` now: (1) if standing on a partial-height block, issues a physical jump impulse (`setDeltaMovement`, never a teleport) toward the first adjacent tile with open feet+head room — one hop per stuck spot, with a full 10 s window before reroutes resume; (2) reroute attempt 1 targets a ±2-block offset of the *destination* (route partially blocked case); (3) attempt 2 escape-moves 2–4 blocks away from the *worker's own position* (wedge-at-our-end case) before the caller's normal re-path resumes the original walk. Abort behavior unchanged.

### Bug Fixes (Session 3 — 2026-07-12, after second V-trap test)
- **Hop-off was dead code (off-by-one)** — second `log1.log` V-trap run: reroutes and abort fired on schedule but the hop never triggered ("he didnt even jump"). Root cause: a mob standing on a chest has the chest in its OWN feet block (feet rest at y+0.875, inside the chest's block space), but `tryHopOffObstacle` only inspected the block *below* the feet — solid ground under the chest — so the partial-block condition could never be true in exactly the intended scenario. Now both the feet block and the block below are checked.
- **Hop-UP pass added (climb over chest walls)** — when the worker is boxed in at ground level *by* partial-height blocks rather than standing on one, `tryHopOffObstacle` now jumps him up ONTO an adjacent chest that has two open blocks above it; the next stuck cycle's hop-off pass then carries him down the far side — a visible two-stage climb over a chest wall (~20 s), matching the tester's expectation that the worker should just jump on the chest.

### Changes (Session 3 — 2026-07-12)
- **KI-2 verified in-game** — third V-trap run (`log1.log`, 23:45): both chest-wedge incidents self-resolved via the hop-up ("Stuck against Worker Chest ... — hopping up onto it") within 2–5 seconds, no reroutes or aborts needed, no player intervention, and zero false positives during normal work. KI-2 is closed.

### Changes (Session 4 — 2026-07-12, CV)
- **CV framing finalized** — `documentation/portfolio/cv-framing.md` updated for the finished project: new top section "For Your Actual CV" with a paste-ready 3-bullet project entry, role-specific swap-in bullets, and a one-line fallback; new talking point 9 (stuck-navigation recovery as the flagship debugging story: partial-path gate falsification + feet-block off-by-one, both found from runtime logs); section 7/8 numbering fixed; stuck-detection references, skills table, citable numbers, paste-ready bullets, and demo script updated for Phase 15.

### Changes
- **Mod declared feature-complete** — Phase 15 scope discussion concluded: no further features will be built. All remaining roadmap ideas (Builder/Farmer/Fisher/Excavator/Courier workers, V2 task-claiming, V3 load balancing, DestinationChest filter GUI + ChestLinkerTool, WorkerContract, worker leveling, animated zone visualizer) were moved to "Possible Future Expansion" across CLAUDE.md, README.md, and documentation/. CV/portfolio work follows separately.

---

## Phase 14 — Agent NPC
*In progress: 2026-07-12*

### New Features
- **Agent NPC entity** — `AgentEntity extends BaseWorkerEntity implements Merchant`: permanent village merchant that sells all mod items for emeralds via the **vanilla villager trade screen** (first use of `net.minecraft.world.item.trading` in the mod). Needs system fully suppressed (Traveller pattern); inherits flee behaviour; wanders its home village by day within `agent.wanderRadius`; idles at night; one customer at a time (`isTrading()` guard); killable, never despawns.
- **Config-driven trade catalog** — 13 sell-only, infinite-stock, zero-XP trades built fresh on every GUI open: 5 spawn eggs (Lumberjack/Miner/Sorter/Forester/Traveller, default 2 emeralds), 7 blocks (WorkerChest/SalaryChest/DepositChest/DestinationChest/ZoneMarker/ResourceNode/SorterStation, default 3), Zone Assignment Tool (default 1). Prices in new `agent.price.*` TOML keys. Traveller's Token deliberately excluded — only purchasable from the Traveller.
- **Agent village spawning** — `AgentSpawnHandler` mirrors the Traveller dawn-spawn flow: one Agent per village (≥3 beds within 128 blocks), respawns next dawn if killed, interval-guarded via `agent.spawnCheckIntervalTicks`. Village detection and surface-finding extracted from `TravellerSpawnHandler` into shared static helpers (`findVillageCentres`, `findSurface`) — no behaviour change for the Traveller.
- **`AgentSavedData`** — world-level `SavedData` (`village_agents`) registering spawned Agents (UUID, pos, isDead) so the one-per-village check works with unloaded chunks and kill+respawn re-anchoring works on right-click.
- **Agent spawn egg + registration** — `agent_spawn_egg` item (creative Spawn Eggs tab, after Traveller egg), `ModEntities.AGENT`, attributes (villager-speed 0.5), `AgentRenderer` reusing the Miner entity texture and Miner egg item texture as **placeholders** until custom Agent art is supplied.
- **Phase 14 implementation spec** — `documentation/development/phase-14-agent-spec.md`: full resumable design doc (verified 26.1.2 trading API surface, file-by-file plan, progress checklist, test plan) written before implementation.

### New Features (Session 2 — 2026-07-12)
- **Categorized offer list inside the vanilla trade screen** — the Agent keeps the untouched vanilla trading UI (`Merchant` + `MerchantMenu`: slots, arrow, emerald deduction, shift-click), but the left offer list is grouped into three always-unlocked collapsible category rows (▶/▼ Spawn Eggs / Blocks / Tools). Clicking a header expands/collapses it in place; clicking an offer selects the trade exactly like vanilla; the vanilla scrollbar handles overflow. Implemented client-side only: new `AgentTradeScreen` (adapted from `MerchantScreen`, same villager.png texture and geometry; categories derived from the offer's result item type) is swapped in via `ScreenEvent.Opening` when a tiny new `AgentTradeMarkerPayload` (S→C, sent just before `openTradingScreen`) flags that the next merchant screen belongs to the Agent. Vanilla villagers are unaffected. (An earlier fully-custom panel GUI built this session was discarded at the user's request in favour of this in-list approach.)
- **Villager "happy trade" sound on purchase** — comes free with the vanilla menu: `MerchantMenu.playTradeSound()` plays the Agent's `getNotifyTradeSound()` (`VILLAGER_YES`) at the Agent's position on every completed trade.
- **Bed-adjacent night idling (Traveller + Agent)** — at dusk both NPCs search for the nearest bed POI (`PoiTypes.HOME`, occupancy ignored) within 48 blocks of their spawn point via new `BaseWorkerEntity.findBedStandSpot()`, walk to an adjacent air-over-solid tile, and stand there until morning — purely cosmetic, the bed is never claimed or occupied so villagers keep full use of it. One POI search per night (cached, reset at dawn); no bed → rest in place as before. Implemented via new base hooks `sleepHomePos()`/`sleepHomeName()` (workers still default to their WorkerChest — behaviour unchanged).

### Bug Fixes (Session 2 — 2026-07-12)
- **Traveller/Agent sprinting to bed at night** — the walk to the sleep spot used the workers' hardcoded `1.0` speed multiplier, but the village NPCs have a `0.5` base `MOVEMENT_SPEED` (vs the workers' `0.3`), making them visibly sprint. Added `BaseWorkerEntity.sleepWalkSpeed()` hook (default `1.0`, unchanged for workers); Traveller and Agent override with `0.6` for the same effective `0.3` walking pace — mirrors the existing `fleeNavigationSpeed()` pattern.
- **Agent trade GUI category names too dark** — the collapsible category headers (▶/▼ Spawn Eggs / Blocks / Tools) were drawn in the vanilla dark label grey (`0x404040`) with no shadow, which is unreadable on the dark row-button texture. Now drawn in white with drop shadow — the standard vanilla button-label style.
- **Agent frozen ~30–39 s after trading** — the Traveller's `postInteractionCooldown = 600` had been copied into `AgentEntity.mobInteract`, but the Agent had no CLOSE_GUI packet to reset it (the Traveller's custom screen sends one in `removed()`). Fixed by the categorized-GUI rework: `AgentScreen.removed()` now sends CLOSE_GUI on any exit (ESC included), releasing the freeze instantly. Fleeing is suppressed while a customer has the shop open (vanilla merchants stand their ground mid-trade — `TradeWithPlayerGoal` holds the MOVE flag).

### New Features (Session 3 — 2026-07-12)
- **Custom Agent skin + spawn egg art** — `textures/entity/agent.png` and `textures/item/agent_spawn_egg.png` added; `AgentRenderer` and the spawn egg item model switched off the Miner placeholders to the new art. Stale "placeholder" comment removed from `VillageLaborClient`.

### Bug Fixes (Session 3 — 2026-07-12)
- **Agent trade sound never played** — vanilla `MerchantMenu.playTradeSound()` calls `Level.playLocalSound()`, which is a no-op on the server (verified from the decompiled 26.1.2 bytecode), so it produces no sound for any server-side merchant entity. `AgentEntity.notifyTrade()` now broadcasts `getNotifyTradeSound()` (VILLAGER_YES) itself via the existing `playVoice()` helper. This corrects the Session-2 claim that the sound "comes free with the vanilla menu."
- **Config edits in `Config.java` not taking effect in-game** — changing a default in code does not update an already-generated TOML (NeoForge rewrites comments but preserves values). Updated `run/client/config/village_labor-common.toml` in place: spawn egg prices 2 → 3, block prices 3 → 2, `agent.wanderRadius` 20 → 30.

### Changes (Session 3 — 2026-07-12)
- **Docs corrected: Java 21 → Java 25** — `build.gradle` uses a Java 25 toolchain; README, CLAUDE.md, and documentation/ claimed Java 21. All version claims updated to match reality.

### Bug Fixes (Session 4 — 2026-07-12, pre-finalization proofread)
- **Sorter server crash when DepositChest vanishes mid-take** — `handleTakingFromDeposit()` passed a null `depositChestPos` into `level().getBlockEntity()` (NPE → server crash) when the chest was broken or left the station sphere between state ticks; the removal scan runs every game tick while the FSM ticks every 5. Added the same null guard every sibling handler already has (→ `POLLING_DEPOSIT`).
- **Lumberjack carried logs deleted on death** — `dropCustomDeathLoot()` dropped only the axe; up to 64 carried logs vanished. Now drops all `carriedItems`, matching the Miner/Sorter/Forester convention.
- **Forester byproducts deleted on death** — death drops included saplings and bonemeal but not `byproductSticks`/`byproductApples` (up to 64 + 64 items). Now dropped as stacks.
- **Workers could despawn after `/summon`** — despawn safety rested on the `persistenceRequired` flag, which vanilla NBT loading overwrites (false when absent, e.g. plain `/summon`), silently discarding the worker once all players are >128 blocks away. Added a structural `removeWhenFarAway() → false` override in `BaseWorkerEntity` — no flag state can re-enable despawn for any worker or NPC.
- **Miner stalled in an active state with no deposit chest** — with `depositChestPos == null` the Miner stood still in `WALKING_TO_CHEST` (food-draining) forever. Now transitions to the food-paused `WAITING_FOR_DEPOSIT_CHEST` like the Lumberjack: new FSM case + handler, `handleDepositing()` null branches redirected, and the state added to the empty-carry reload demotion list.
- **Forester burned food while scanning for byproducts** — `SCANNING_FOR_BYPRODUCTS` was missing from the food-pause list in `isInActiveWorkState()`; a zone-full companion Forester cycling scan states consumed food while doing no work. Added alongside `SCANNING_FOR_SAPLING_DROPS`.
- **Agent `wanderRadius` config comment said "Default 20"** — comment updated to match the actual default (30).
- **Mod chests always faced one direction** — the four chest blocks (Worker/Salary/Deposit/Destination) had no `FACING` blockstate property and `AbstractWorkerChestRenderer` hardcoded `Direction.SOUTH`. Added vanilla-chest facing to `AbstractWorkerChestBlock` (`getStateForPlacement` → front faces the player) and the renderer now reads it from the blockstate. No blockstate JSON changes needed (they use the `""` catch-all variant). `DestinationChestBlock.createBlockStateDefinition` now calls `super` so CATEGORY and FACING coexist (missing this crashed registration). Chests placed before this fix load with the default NORTH facing — break and re-place to reorient.
- **Zone barrier survived breaking both ZoneMarkers** — the cosmetic red zone bounds kept rendering after both corner marker blocks were destroyed. `ZoneBoundsRenderer` now skips a worker's barrier unless at least one of its two corner positions still holds a ZoneMarker block; placing a marker back at either corner restores it. The toggle state and the actual working zone are unaffected.

### Changes (Session 5 — 2026-07-12, phase finalization)
- **Removed unused zone types EXCAVATION / BUILD / STORAGE** — `ZoneType` is now LUMBER, MINING, FORESTRY only (all serialization is name-based, so nothing breaks; ZoneMarkers cycled to a removed type in old worlds fall back to LUMBER). Sorter's never-used `getAcceptedZoneType()` placeholder re-pointed from STORAGE to LUMBER; `zone_marker.json` blockstate variants trimmed. ZoneMarker now cycles through 3 types instead of 6.
- **Phase 14 finalization doc pass** — roadmap marked ✅ and Agent added across CLAUDE.md (class hierarchy, section 7 worker description, doc index), README.md (worker table, roadmap, completed line, CV bullet), new `documentation/workers/agent.md`, and updates to all affected documentation/ files (workers, systems, blocks, architecture, registry, roadmap, cv-framing).

## Phase 13 — Traveller NPC
*In progress: 2026-06-24*

### Bug Fixes (Session 2 — 2026-06-24)
- **Traveller despawning** — `TravellerEntity` constructor now calls `setPersistenceRequired()`, preventing the vanilla mob despawn check from removing the Traveller when the player moves away. Same call added in `TravellerSpawnHandler` as belt-and-suspenders.
- **Too many Travellers spawning** — `TravellerSpawnHandler` spawn-check condition was `gameTime % 24000 > 20` (fires for 21 consecutive ticks per dawn window, spawning up to 21 Travellers before the previous one appears in the entity list). Fixed to `gameTime % 24000 != 0` — runs exactly once per MC day.
- **Traveller wanders non-stop** — Manual `moveTo()` with radius 80 every 100 ticks caused constant cross-village navigation. Fixed: wander now uses short 6-block steps from current position (clamped to `wanderRadius` around the village spawn point) every 300 ticks. `Config.WANDER_RADIUS` default reduced from 80 to 20.
- **Traveller moves at half villager speed** — `MOVEMENT_SPEED` attribute was 0.25 (half of vanilla villager's 0.5), causing noticeably slow animation. Fixed to 0.5.
- **Camel leash breaking** — Wander step limited to max 6 blocks so the Camel (10-block leash range) always stays within range. Added periodic re-leash in `perTickLogic()` every 60 ticks: if the Camel is alive but not leashed, `setLeashedTo(this, true)` is called.
- **Traveller ignores player on right-click** — `mobInteract()` now calls `getNavigation().stop()` and `getLookControl().setLookAt(player, 30f, 30f)` before opening the GUI, and resets `travellerTick = 1` to delay the next wander ~300 ticks.
- **Registered Traveller label shows stale coordinates** — `REGISTER_TRAVELLER` handler now looks up the entity by UUID and uses `getDisplayName().getString()` (e.g. "Traveller 2") as the base name, producing labels like "Traveller 2 (at X, Z)" instead of "Traveller @ X,Z".

### New Features (Session 2 — 2026-06-24)
- **"Locate Travellers" view** — Fourth button in the main menu (`View.LOCATE`). Shows all registered Travellers with their last-known positions as a read-only list. No teleport action — purely for navigation reference.

### Changes (Session 2 — 2026-06-24)
- **UI background lighter grey** — `TravellerScreen` panel background changed from near-black `0xFF1D1D1D` to light grey `0xFFC6C6C6` to match vanilla MC GUI style. Border updated to dark outer + white inner highlight (bevel effect). Section header and empty-state text colors adjusted for readability on the lighter background.
- **Main view buttons centered** — All main-view buttons are now vertically centered in the panel content area. "Register This Traveller" is no longer pinned to the bottom — it's part of the button column, removing the large dead-space gap.

### Bug Fixes (Session 3 — 2026-06-24)
- **All workers despawning** — `BaseWorkerEntity` constructor now calls `setPersistenceRequired()`, so every worker (Lumberjack, Miner, Sorter, Forester, Traveller) persists regardless of player distance. Previously only `TravellerEntity` had this call.
- **Token menu title wrong** — `TravellerScreen` title for the MAIN view now shows "Traveller's Token" when opened via `TravellerTokenItem` right-click (NIL UUID), vs. "The Traveller" when opened via NPC right-click.
- **Body only rotates head on right-click** — `mobInteract()` now sets `setYRot()`, `setYHeadRot()`, and `setYBodyRot()` explicitly after stopping navigation, so the Traveller's entire body faces the player on interaction.
- **RegisteredTraveller pos update missing isDead** — Position refresh in `mobInteract()` was constructing a new `RegisteredTraveller` without passing `old.isDead()`, always resetting dead status to false. Fixed to pass `old.isDead()`.
- **Traveller walks too little** — Wander interval reduced 300 → 180 ticks (~9 s) after over-correction in Session 2.
- **Camel companion lost permanently** — Added camel-respawn logic: if `sl.getEntity(camelUUID)` returns null for 2 consecutive 60-tick checks (2 minutes), `camelUUID` is cleared and `spawnCamel()` is called on the next tick to spawn a fresh companion.

### New Features (Session 3 — 2026-06-24)
- **Dead Traveller tracking** — `RegisteredTraveller` record now has `isDead boolean` field (Codec-optional for backwards compat). `TravellerEntity.die()` override marks the entry dead in `TravellerWaypointData` at death position. In the WAYPOINTS view, dead entries show a grey "✕ [DIED]" prefix but still allow teleporting to the last known position.
- **Live Traveller data in payload** — `OpenTravellerGuiPayload` now carries a `List<LiveTraveller>` (uuid, name, pos) for all loaded `TravellerEntity` instances. Built via `getEntitiesOfClass()` scan in `mobInteract()` and `TravellerTokenItem.onRightClickItem()`.
- **LOCATE view shows live entities** — "Locate Travellers" now displays all Travellers currently loaded in the world (within 1024-block search box), with "In render: N" total count. Was previously showing only registered travellers from SavedData.

### Changes (Session 3 — 2026-06-24)
- **Menu colors reverted** — `TravellerScreen` panel colors reverted to dark scheme: `0xFF1D1D1D` background, `0xFF888888` borders. The light-grey change from Session 2 was rejected by the user.
- **Main view layout fixed** — Replaced dynamic vertical centering algorithm with fixed 8px top padding (`startY = contentY() + 8`). The centering pushed buttons too far down leaving excessive empty space at the top.
- **Wander step size increased** — `wander()` step size increased from ±6 to ±10 blocks for more natural village movement while keeping the Camel leash (10-block limit) stress-free.
- **TravellerTokenItem uses AABB scan** — Token right-click now builds a `liveTravellers` list via `getEntitiesOfClass(TravellerEntity.class, ...)` and passes it to `OpenTravellerGuiPayload`, matching the NPC interaction behavior.

### Bug Fixes (Session 4 — 2026-06-30)
- **Traveller wanders while GUI is open** — `travellerTick = 1` on interaction only delayed the next wander by ~9 s, causing the Traveller to walk away while the player browsed the waypoint menu. Replaced with a dedicated `postInteractionCooldown` counter (600 ticks = 30 s) that suppresses the wander check entirely until it drains to zero.
- **Waypoints view shows stale Traveller coordinates** — `TravellerScreen.buildFullRows()` used `tv.pos()` (stored at last player interaction), so registered Travellers showed old positions after moving. Fixed: now cross-references the `liveTravellers` list by UUID — if the Traveller is currently loaded, its live `blockPosition()` is used instead.
- **Camel leash visually floats in air during zombie encounter** — Traveller inherited `maybeStartFleeing()` from `BaseWorkerEntity`, causing it to sprint away from its Camel companion (breaking the leash rendering) whenever a zombie appeared — including while sleeping. Fixed: added `protected boolean shouldFlee()` hook in `BaseWorkerEntity`; `TravellerEntity` overrides it to return `false`. The Traveller is a permanent ambient NPC, not a survival worker, and has no need to flee.
- **Traveller auto-respawns killed Camel** — `perTickLogic()` respawned a fresh Camel after 2 consecutive 60-tick checks where `getEntity(camelUUID)` returned null. This fired within ~6 s of the Camel being killed, making the Camel effectively unkillable. Removed the `camelMissingTicks` respawn logic; the `camelUUID` now stays set so the Traveller simply wanders without a Camel until it is given one (a killed Camel stays dead, an unloaded Camel returns automatically when its chunk reloads).
- **Traveller never spawning — bell POI not registered in NeoForge 26.1.2** — `TravellerSpawnHandler` searched for `PoiTypes.MEETING` (village bell) to find villages. Diagnostic logging confirmed 53 POIs exist near the village (beds, job sites) but zero MEETING POIs — the bell block does not register a `minecraft:meeting` POI in NeoForge 26.1.2. Replaced the bell-based lookup with a bed-cluster approach: ≥3 `PoiTypes.HOME` (bed) POIs within 128 blocks of any player = one village. Village centre is computed as the centroid of those beds; a 64-block grid quantisation prevents double-spawning the same village when multiple players are online.
- **Spawn check fires at wrong time of day** — `TravellerSpawnHandler` used `getGameTime() % 24000 == 0` (absolute tick counter), which fires at a fixed interval unrelated to in-game time of day and `getDayTime()` didn't exist on `ServerLevel`. Replaced with an `isDarkOutside()` night→day transition detector (`wasNight && !isNight`) so the spawn always fires at sunrise. A session-local `lastSpawnCheckTick` guard prevents double-firing if the player rapidly cycles time with commands. Config value `SPAWN_CHECK_INTERVAL_TICKS` (previously ignored) now correctly gates the inter-check gap.
- **Traveller shows "Idle" floating status** — Traveller has no worker states so the floating status line showing "Idle" was meaningless and visually cluttered. `TravellerEntity` now overrides `floatingStatusOverride()` to return an empty component, suppressing the status line entirely. Only the name tag ("Traveller") is shown.

### Bug Fixes (Session 5 — 2026-06-30)
- **Traveller locked permanently after GUI interaction** — `postInteractionCooldown` (600 ticks) counted down server-side regardless of whether the player still had the GUI open, leaving the Traveller frozen for 30 seconds after every right-click even if the player immediately closed the screen. Fixed: `TravellerScreen.removed()` now sends a `CLOSE_GUI` packet to the server; `TravellerActionHandler` calls `traveller.resetInteractionCooldown()` so the Traveller is free to wander the moment the player exits the menu.
- **Teleport fade animation never plays** — `sendTeleport()` called `onClose()` before the server could send the `ANIMATE` packet, so the screen was always closed when `ANIMATE` arrived and the fade was silently discarded. `pendingFadeIn` was left set as a static flag, causing a spurious fade-in animation on the NEXT GUI open. Fixed: replaced the in-screen fade fields/methods with a dedicated `FadeInScreen` (inner class of `VillageLaborClient`). On teleport: screen closes immediately; `ANIMATE` packet closes screen if still open (safety net); `FADE_IN` packet opens `FadeInScreen` which fades from black to transparent over ~1.5 s, then closes itself. Removed `TravellerScreen.pendingFadeIn` static field entirely.
- **Teleport drops player into solid block** — `performTeleport()` only checked one block above the destination, leaving the player stuck if the waypoint was inside a 2+ block solid (cliff, dungeon floor). Fixed: loops up to 10 blocks until a non-solid position is found.
- **Token purchase cost hardcoded** — `BUY_TOKEN` handler had `int cost = 1` hardcoded, while the teleport cost was already configurable. Added `TOKEN_COST_EMERALDS` config key (default 1) to `Config.java` and `config/village_labor-common.toml`.
- **NIL_UUID referenced inline** — `TravellerScreen.buildMainWidgets()` and `extractRenderState()` used `new UUID(0, 0)` directly instead of the `TravellerWaypointData.RegisteredTraveller.NIL_UUID` constant. Replaced both with the constant.

### Bug Fixes (Session 7 — 2026-06-30)
- **Traveller no longer flees from zombies** — `shouldFlee()` was overridden to `return false` in Session 4 to avoid a camel leash visual artifact during sprinting. User confirmed flee behaviour is more important than the cosmetic. Removed the override entirely; Traveller now flees hostile mobs again via the base class logic.
- **Traveller has super speed when fleeing** — `TravellerEntity` has `MOVEMENT_SPEED = 0.5` (vs `0.3` for all other workers) for smooth ambient wandering. `handleFleeing()` in `BaseWorkerEntity` used a hardcoded `1.4` nav multiplier, giving the Traveller an effective flee speed of `0.70` vs `0.42` for other workers — 67% faster. Fixed: extracted the multiplier to a `protected double fleeNavigationSpeed()` hook (returns `1.4` by default, no change to other workers). `TravellerEntity` overrides it to `0.84` so its effective flee speed (`0.5 × 0.84 = 0.42`) matches the other workers exactly.
- **Traveller shows no sleeping ZZZ or flee status** — `floatingStatusOverride()` returned `Component.literal("")` unconditionally, which short-circuits `floatingStatusText()` before the sleeping/fleeing status logic runs. Changed to return empty component only when `state == WorkerState.IDLE` (suppressing the meaningless "Idle" label), and `null` otherwise so sleeping ZZZ and fleeing warnings display normally.

### Bug Fixes (Session 11 — 2026-06-30)
- **A2 — Black screen stuck forever if FADE_IN packet is lost** — `TravellerFadeOverlay` had no timeout: if `fadingToBlack=true` reached alpha=1.0 and the FADE_IN packet never arrived (disconnect, server lag, packet loss), the screen stayed permanently black until the player relogged. Added `stuckFadeTicks` counter: increments every tick while fully black and waiting; resets `alpha=0`, `fadingToBlack=false` after 100 ticks (5 seconds).
- **Documentation full pass** — corrected all stale references across 6 docs: `PoiTypes.MEETING` → `PoiTypes.HOME` bed clustering (CLAUDE.md, class-hierarchy.md, cv-framing.md); `wanderRadius` default 80 → 20 (CLAUDE.md, registry-reference.md); `RegisteredTraveller` field list corrected to 4 fields in class-hierarchy.md; `TravellerScreen` view count 3→5 in class-hierarchy.md; "60-tick" fade reference removed from class-hierarchy.md and cv-framing.md; `traveller.md` fully rewritten to match implemented system (all sections were pre-implementation design spec); PATCHES.md initial "New Features" block updated (bell→bed spawning, LOCATE view, CLOSE_GUI action type).

### Bug Fixes (Session 10 — 2026-06-30)
- **B2 — Dimension ignored on waypoint teleport** — `performTeleport()` sent and received only a `BlockPos`, so a waypoint created in the Nether would teleport the player to those coordinates in their *current* dimension. Fixed: `TravellerScreen.sendTeleport()` now looks up the waypoint's stored dimension string and passes it via the `name` field of `TravellerActionPayload`. `TravellerActionHandler.performTeleport()` now takes a `dimensionId` parameter; if non-empty and mismatched, it sends "§cThat waypoint is in another dimension" and aborts.
- **B3 — Scroll down arrow miscounts section headers** — The down-arrow condition `scrollOffset + MAX_VISIBLE < entryCount()` used raw entry count but `buildListWidgets` renders headers as visual rows without incrementing `visibleEntries`. Changed to `scrollOffset + visibleEntries < entryCount()` — strictly correct: if fewer than MAX_VISIBLE entries were rendered (due to headers consuming space), the arrow shows only when entries remain unrendered.
- **B4 — `TravellerEntity.perTickLogic()` has no `isClientSide()` guard** — `perTickLogic()` increments ticks and then calls `spawnCamel()`, `wander()`, and the camel re-leash block, all of which cast `level()` to `ServerLevel`. While `BaseWorkerEntity.tick()` already guards `perTickLogic()` at the tick level, the override in `TravellerEntity` had no guard of its own, leaving it fragile to any future call path that skips the base tick. Added `if (level().isClientSide()) return;` immediately after the tick-counter increments.
- **README — single-player notice** — Added a visible notice below the platform line stating this mod is for personal single-player use only, not designed or tested for server/multiplayer use.

### Bug Fixes (Session 9 — 2026-06-30)
- **Teleport fails silently when player is riding a Camel** — `player.teleportTo()` moved the player entity but left the Camel at its original position. On the next server tick the Camel reasserted its passenger positions, snapping the player back. Emeralds were charged and the FADE_IN animation played, making the teleport appear to succeed. Fixed by calling `player.stopRiding()` before `teleportTo()` so the player is ejected from the vehicle first.
- **Teleport cooldown (5 s)** — Added `COOLDOWNS: Map<UUID, Long>` in `TravellerActionHandler`. Checked at the top of `performTeleport`; sends "§cTeleport on cooldown — Xs remaining." and returns early. Cooldown recorded when the teleport is scheduled (not when it executes), preventing button spam during the wind-up window.
- **Distance-scaled emerald cost** — Cost is now `baseCost - 1` (min 1) under 500 blocks, `baseCost` for 500–2000, and `baseCost + 1` beyond 2000. Default (`teleportCostEmeralds = 2`) gives 1 / 2 / 3 emerald tiers. "Not enough emeralds" message now shows the distance-accurate required cost.
- **Two-way fade transition** — `TravellerFadeOverlay` refactored: `startFadeOut()` fades 0→1 on ANIMATE (1 s, no particles); `startFadeIn()` snaps to 1 and fades 1→0 on FADE_IN (1 s, with portal particles + arrival sound). The actual teleport is deferred 20 ticks via a `PendingTeleport` list in `TravellerActionHandler`, processed by `TravellerSpawnHandler.onLevelTick` every tick. This ensures the full fade-to-black completes before the player is moved.
- **Wind-up sound before teleport** — `SoundEvents.CAMEL_STAND` (volume 0.8, pitch 1.0, ~2.5 s) plays in `VillageLaborClient` on ANIMATE receipt, covering the full 2-second transition (1 s fade-to-black + 1 s fade-from-black) and reinforcing the Traveller's Camel companion theme.
- **FadeInScreen blocks player movement during teleport fade** — `FadeInScreen extends Screen` captures all keyboard and mouse input while open, preventing WASD movement during the 1-second fade. Replaced the Screen approach with a static overlay: `TravellerFadeOverlay` (new class) subscribes to `RenderGuiEvent.Post` to draw the fullscreen black overlay and `PlayerTickEvent.Post` to decrement alpha (1 tick = 1/20 s → 1-second total). No Screen = no input capture. Eliminates the Screen cleanup lag at the end of the fade.
- **No sound or particles during teleport** — Teleport arrived silently. `TravellerFadeOverlay.start()` now plays `SoundEvents.ENDERMAN_TELEPORT` (pitched to 0.75) immediately on FADE_IN receipt, plus spawns an initial burst of 30 `ParticleTypes.PORTAL` particles around the player and a trickle of 5 particles per tick throughout the 1-second fade.

### Bug Fixes (Session 8 — 2026-06-30)
- **Teleport into 1-block ceiling causes suffocation** — `performTeleport()` scanned upward while the foot block was solid, exiting at the first non-solid block. A 1-block-ceiling gap (air at foot, solid at head) passed the check and placed the player's head inside a block. Fixed: loop now requires both `safePos` and `safePos.above()` to be non-solid before accepting the position. Iteration count raised to 12.
- **Emeralds charged even when position is invalid** — `removeEmeralds()` was called before the safety scan, so failed teleports (fully enclosed positions) still deducted the cost with no visible benefit. Safety check moved to before the emerald deduction; emeralds are only taken after a valid position is confirmed.
- **Dead Traveller teleport destination may be lava** — A Traveller that died in lava has its death position stored in `SavedData`. Teleporting to that position placed the player in lava (lava is not `isSolid()`, so the upward scan did not advance). Added an explicit `FluidTags.LAVA` check on `safePos` after the position scan; sends "§cInvalid position for teleport." and aborts without charging emeralds.
- **REMOVE view shows stale baked coordinates for Traveller entries** — The REMOVE view button rendered `entry.label()` directly, which contains the registration-time `(at x, z)` suffix. If the Traveller had moved, the label showed outdated coordinates. Applied the same live-coordinate rebuild already present in the non-remove (WAYPOINTS) path: strips the old `(at …)` suffix and appends the current `entry.pos()` coordinates.
- **FadeInScreen too fast and mutates state in render path** — `alpha` was decremented by `1f/30f` per render frame inside `extractRenderState`, giving a ~0.5 s fade at 60 fps and running logic during the render phase. Moved decrement to `tick()` (called at 20 TPS): `1f/20f` per tick = exactly 1 second. `extractRenderState` is now a pure read/render method. Also fixes Bug 7 from the Phase 13 final code review.

### Bug Fixes (Session 6 — 2026-06-30)
- **Second Traveller spawns despite one already existing** — `hasTraveller` check in `TravellerSpawnHandler` used a 64-block radius around the village centroid. If the existing Traveller had wandered (or had an incorrect `spawnPos` from a legacy session), it could be >64 blocks away, causing `hasTraveller=false` and an unwanted second spawn. Fixed: increased radius to 256 blocks. Added a SavedData fallback: if no loaded entity matches, also check `TravellerWaypointData.travellers` (all registered Travellers, including unloaded ones) against the same radius.
- **Camel re-leash plays loud sound every 3 seconds** — `setLeashedTo(this, true)` was called with `broadcast=true` on every 60-tick re-leash check, playing the leash pickup sound every 3 real seconds whenever the Camel became unhooked. Changed to `setLeashedTo(this, false)` (silent) for automatic re-leash checks.
- **Traveller cannot adopt a new Camel after original one is killed** — `camelUUID` stayed set to the dead Camel's UUID forever; the re-leash code only looked for that specific entity and never found it. Added: after 5 consecutive 60-tick checks where `getEntity(camelUUID)` returns null, the Traveller scans within 10 blocks for any unleashed, non-ridden Camel and adopts it (updates `camelUUID`, silent leash). The missing-tick counter resets each time the stored Camel is successfully found.
- **Waypoints view shows stale position after Traveller kill+respawn** — When a Traveller is killed and respawns, its entity UUID changes. The position-refresh block in `mobInteract()` matched only by UUID, so the new entity never updated the registered entry — `tv.pos()` stayed as the original registration position, and the `liveTravellers` cross-reference in `buildFullRows()` also failed (UUID mismatch). Fixed: added a Phase 2 proximity fallback — if no UUID match is found, the code searches for any registered entry within 128 blocks (same village) and re-anchors it with the new UUID and current position. Next right-click after a respawn heals the stale entry automatically.
- **Waypoints view shows registration coordinates instead of live position** — The Waypoints entry button displayed `entry.label()`, a string like "Traveller 1 (at 769, -1580)" baked at registration time and never updated. The `displayPos` computed in `buildFullRows()` (correctly cross-referenced from `liveTravellers`) was stored in `DisplayRow.pos()` but only used for the teleport destination, not for display. Fixed: in the Waypoints (non-remove) view, TRAVELLER_ENTRY buttons now strip the old `(at x, z)` suffix via `lastIndexOf(" (at ")` and rebuild it from `entry.pos()` — so the shown coordinates always match the live position at GUI-open time, identical to the LOCATE tab.

### New Features
- **`TravellerEntity`** — permanent village NPC with villager model and a leashed Camel companion. No food/salary/tool needs. Wanders its home village within `wanderRadius` blocks of its spawn position (spawnPos auto-initializes from blockPosition on first tick if placed via spawn egg).
- **`TravellerTokenItem`** — non-stackable item. Right-clicking the Traveller from inventory opens the waypoint GUI without requiring a second NPC interaction.
- **`TravellerWaypointData`** — world-level `SavedData` using MC 26.x `Codec` + `SavedDataType<T>` pattern. Stores custom named waypoints and registered Traveller entries (with UUID for live-position tracking, falling back to last known position if the entity is unloaded).
- **`TravellerSpawnHandler`** — spawns one Traveller per village at dawn (night→day `isDarkOutside` transition). Village detection uses `PoiTypes.HOME` bed clustering (≥3 beds within 128 blocks per player) — `PoiTypes.MEETING` is not registered in NeoForge 26.1.2. Killed Travellers respawn the next morning. Includes SavedData fallback to catch Travellers in unloaded chunks.
- **`OpenTravellerGuiPayload`** — S→C network packet carrying the full waypoint list, Traveller UUID, and `playerHasToken` flag.
- **`TravellerActionPayload`** — C→S network packet with actions: `ADD_WAYPOINT`, `REMOVE_WAYPOINT`, `TELEPORT`, `TELEPORT_TO_TRAVELLER` (looks up entity by UUID for live position), `REGISTER_TRAVELLER`, `BUY_TOKEN`, `CLOSE_GUI` (resets NPC interaction cooldown on screen close).
- **`TravellerActionHandler`** — handles all C→S actions, including emerald validation, safe-Y teleport (skips solid block at destination), and live-position lookup for registered Travellers.
- **`TravellerScreen`** — vanilla-style GUI with dark panel, gold title, and two-tone border. Views: MAIN (with Buy Token button when applicable), WAYPOINTS (two sections: Travellers and Waypoints with headers and dividers), ADD, REMOVE, LOCATE (live Traveller positions). Empty-state messages in WAYPOINTS and REMOVE views. Screen does not pause the game (`isPauseScreen() = false`).

### Bug Fixes
- **Pause on open** — `TravellerScreen` now overrides `isPauseScreen()` to return `false`, matching crafting table / inventory behavior.
- **Menu not closing after teleport** — screen now calls `onClose()` immediately after sending the TELEPORT or TELEPORT_TO_TRAVELLER action.
- **Teleport Y inside block** — `TravellerActionHandler.performTeleport()` now checks if the destination Y is solid and bumps up by 1 if so.
- **Duplicate Traveller registration** — dedup is now by entity UUID (not position), so a Traveller that has moved cannot be registered twice.
- **Traveller standing still** — `spawnPos` is now auto-initialized from `blockPosition()` on the first tick if it was left as `BlockPos.ZERO` (e.g. spawned via spawn egg). The wander target now correctly uses the village center.

### Changes
- **Token purchase rework** — right-clicking the Traveller always opens the GUI. A "Buy Traveller's Token" button (green, visible only when the player lacks a token) inside the MAIN view handles the transaction. `TOKEN` mode removed from `OpenTravellerGuiPayload.Mode`.
- **`RegisteredTraveller`** — record now includes `UUID uuid` (optional field in Codec for backwards compat, falls back to NIL_UUID for old saves) alongside the last-known `BlockPos pos`.
- **Village spawning** — spawn check now scans around each loaded player (512-block radius) instead of only scanning a fixed 4096-block origin box, covering all inhabited areas.

---

## Phase 12 — Forester Worker
*Completed: 2026-06-14*

### New Features
- **`ForesterWorkerEntity`** — new worker entity that closes the lumber regeneration loop. Operates in two modes depending on assigned zone type: **Companion mode** (LUMBER zone, works alongside the Lumberjack) and **Solo Planter mode** (new FORESTRY zone, restores deforested areas independently).
- **Companion mode** — Forester scans the zone for sapling item entities dropped by leaf decay, collects them, then falls back to the WorkerChest if none are found. Plants saplings in empty ground slots with configurable minimum spacing. Applies bonemeal to accelerate growth (optional; skips if none available).
- **Solo Planter mode** — Forester fetches saplings and bonemeal directly from the WorkerChest, plants systematically across the zone with spacing and clearance checks, then idles once the zone is fully planted.
- **7 new `WorkerState` values** — `SCANNING_FOR_SAPLING_DROPS`, `COLLECTING_SAPLING_DROP`, `FETCHING_FORESTER_SUPPLIES`, `FINDING_PLANT_SPOT`, `WALKING_TO_PLANT_SPOT`, `PLANTING_SAPLING`, `APPLYING_BONEMEAL`.
- **`ZoneType.FORESTRY`** — new zone type for the Forester's solo planter mode.
- **`getAcceptedZoneTypes()`** on `BaseWorkerEntity` — default implementation wraps `getAcceptedZoneType()`; Forester overrides to accept both LUMBER and FORESTRY. `ZoneAssignmentTool` updated to use the set-based check, showing an "accepts FORESTRY or LUMBER" error message for mismatches.
- **Sapling and bonemeal helpers in `WorkerNeedsHelper`** — `isSapling()`, `isBonemeal()`, `takeSaplingsFromChest()`, `takeBonemealFromChest()`. Uses `ItemTags.SAPLINGS` so all vanilla and modded sapling types are supported.
- **4 new config entries** in `village_labor-common.toml` under `[forester]`: `carryCapacity` (16), `minTreeSpacingBlocks` (3), `bonemealApplications` (6), `minClearanceBlocks` (10).
- **Forester spawn egg** — registered and added to the Spawn Eggs creative tab.
- **Forester texture placeholder** — `textures/entity/forester.png` (copy of lumberjack skin; replace with a custom skin).

### New Features (continued)
- **Byproduct collection** — Forester now picks up sticks and apples dropped by leaf decay in companion mode. New cycle step `SCANNING_FOR_BYPRODUCTS` → `COLLECTING_BYPRODUCT_DROP` runs after sapling collection and before fetching from chest. Collected byproducts are stored as int counts (`byproductSticks`, `byproductApples`) capped at 64 each.
- **Byproduct deposit** — New `DEPOSITING_BYPRODUCTS` state navigates to the SharedDepositChest at the end of each planting pass (no spots left or no saplings) and deposits sticks/apples. If the chest is full or missing, logs once per 16-item threshold and resumes planting; continues accumulating until the next deposit opportunity.
- **Byproduct warning** — When either byproduct count reaches 64, the floating status line above the worker changes to a red "Byproducts full — needs deposit" warning via a new `floatingStatusOverride()` hook on `BaseWorkerEntity`.
- **Byproduct NBT persistence** — `byproductSticks` and `byproductApples` are saved/loaded; `DEPOSITING_BYPRODUCTS` state survives reload (deposit chest position is already persisted by the base class).
- **Inventory breakdown in logs and chat** — Sapling type/count breakdown logged on every collect, plant, and fetch event. Right-click chat status shows carried saplings by type, bonemeal count, and byproduct counts (red if at cap).
- **3 new `WorkerState` values** — `SCANNING_FOR_BYPRODUCTS`, `COLLECTING_BYPRODUCT_DROP`, `DEPOSITING_BYPRODUCTS`.
- **`floatingStatusOverride()` hook** — Protected method on `BaseWorkerEntity` that subclasses can override to inject a custom warning text into the floating status line, bypassing the default state display.
- **`monitor-logs.ps1` committed** — Dev log monitoring tool added to `tools/` (removed from `.gitignore`). Header comment block describing purpose added at the top of the script.

### Bug Fixes
- **Forester: navigation not stopped on zone reset** — `onZoneChanged()` was missing `getNavigation().stop()`; worker continued walking toward its old target after zone reassignment.
- **Forester: inventory wiped on zone reset** — `onZoneChanged()` previously cleared `carriedSaplings` and reset `carriedBonemeal`; saplings and bonemeal are now preserved across zone reassignments.
- **Forester: log spam — "No sapling drops in zone — fetching"** — Message fired every tick while the worker cycled in IDLE with no drops. Fixed with `noDropsFetchLogged` flag (subsequently removed when the transition was replaced by `SCANNING_FOR_BYPRODUCTS`).
- **Forester: log spam — "No valid planting spots"** — `handleFindingSpot()` logged every tick when the zone was fully planted. Fixed with `noSpotLogged` guard flag.
- **Forester: log spam — "No WorkerChest"** — Unguarded path in `handleFetchingSupplies()`. Fixed with `noChestLogged` guard flag.
- **Forester: stuck collecting drop on undecayed leaves** — Worker would re-path forever if a drop landed on leaves with no walkable path. Added `COLLECT_STUCK_TIMEOUT = 100` tick counter; abandons and rescans after ~5 seconds.
- **Forester: reruns stuck drop every scan — loops on unreachable sapling** — After timing out on an unreachable drop, `COLLECTING_SAPLING_DROP` returned to `SCANNING_FOR_SAPLING_DROPS`, which immediately found the same drop (still on leaves) and tried again, looping indefinitely. Fixed with a session-scoped `unreachableSaplingDrops: Set<UUID>` blacklist: the timed-out drop's UUID is added on timeout and excluded from the scan predicate. The blacklist is cleared at the start of `handleFetchingSupplies()` so every chest-visit cycle retries previously skipped drops (the leaves may have decayed by then, letting the drop fall to reachable ground).
- **Forester spawn egg missing item model** — `items/forester_spawn_egg.json` was not created when the Forester was added, causing a `Missing item model` WARN on every load. Added the file matching the lumberjack/miner/sorter pattern.
- **Forester: byproduct cap → wrong next state** — When both `byproductSticks` and `byproductApples` reached 64, `handleScanningForByproducts()` transitioned to `FETCHING_FORESTER_SUPPLIES` instead of `DEPOSITING_BYPRODUCTS`, causing an unnecessary WorkerChest trip. Fixed to go directly to deposit.
- **Forester: idle on full zone instead of scanning for drops** — When `handleFindingSpot()` found no planting spots and no byproducts, the worker went straight to IDLE. In companion mode, it now does one scan pass for dropped saplings AND byproducts (via `SCANNING_FOR_SAPLING_DROPS`) before resting, so it can collect fallen saplings while waiting for a spot to reopen. On the second no-spots check (after the scan returns empty), it goes to deposit-or-IDLE as before.
- **Forester: capacity shortcut prevented drop collection on full zone** — `handleScanningForDrops()` skipped to `FINDING_PLANT_SPOT` whenever the worker was already at carry capacity, even when `noSpotLogged=true` (zone fully planted). Added `!noSpotLogged` guard so the shortcut is suppressed when the zone is full, allowing drop scanning to proceed.
- **Forester: "Found DepositChest" logged after every deposit cycle** — `resumeAfterDeposit()` unconditionally nulled `depositChestPos`, triggering rediscovery (and a log message) after every normal deposit. Added `isZoneChangeDeposit` flag: the field is set only when `onZoneChanged()` triggers a deposit; `resumeAfterDeposit()` nulls the pos only when the flag is set. Normal cycle deposits now preserve the cached chest position.
- **Forester: "Fetched 0 sapling(s) and 0 bonemeal" log** — `handleFetchingSupplies()` logged the fetch line even when the worker arrived at the chest and took nothing new (already at capacity from prior carry). Log is now suppressed when `taken == 0 && boneTaken == 0`.
- **Forester: "idling" log message wrong in companion mode** — "No saplings in WorkerChest — idling." fired when the worker was about to rescan the zone for drops, not actually idle. Message is now companion-mode-aware: "rescanning zone" vs "idling".
- **Forester: worker stops visiting WorkerChest after first cycle (noSpotLogged=true)** — A previous bug fix incorrectly routed `SCANNING_FOR_BYPRODUCTS` → `FINDING_PLANT_SPOT` when `noSpotLogged=true`, bypassing `FETCHING_FORESTER_SUPPLIES` entirely. After the first chest visit, subsequent scan passes never checked the chest again, causing the worker to loop in SCAN → IDLE forever without planting even with saplings in hand. Reverted: `SCANNING_FOR_BYPRODUCTS` now always routes to `FETCHING_FORESTER_SUPPLIES`.
- **Forester: won't plant with saplings already in hand** — Consequence of the above: with no path to `FETCHING_FORESTER_SUPPLIES`, the worker never reached `FINDING_PLANT_SPOT`. Fixed by the same revert.
- **Forester: doesn't drop inventory on death** — Missing `dropCustomDeathLoot()` override. Added: drops all `carriedSaplings` stacks and a bonemeal stack (`Items.BONE_MEAL` × `carriedBonemeal`) at death position, matching the Lumberjack/Miner pattern.
- **Forester: deposit→take infinite loop on full zone** — In `handleFetchingSupplies()`, after `depositCarriedSaplingsToWorkerChest()` put saplings back into the WorkerChest, the immediately-following `takeSaplingsFromChest()` call pulled them straight back out again. Worker never left the chest; the chest opened and closed every ~1.5 seconds indefinitely. Fixed by returning early after deposit with `state = SCANNING_FOR_SAPLING_DROPS` — the worker now scans for new drops with an empty inventory, then re-visits the chest on the next pass; at that point `getTotalCarriedSaplings() < capacity` so the deposit branch is skipped and it takes normally.
- **Forester: stuck-drop blacklist timeout too slow** — `COLLECT_STUCK_TIMEOUT = 100` state ticks equates to ~25 seconds real time (100 × 5 game ticks / 20 Hz), not the ~5 seconds the comment claimed. Reduced to `12` (3 seconds: 12 state ticks × 0.25 s/tick). Applies to both sapling and byproduct drop stuck detection.
- **Forester: byproduct drops loop same as unreachable sapling bug** — `handleCollectingByproductDrop()` timed out and returned to `SCANNING_FOR_BYPRODUCTS`, which immediately re-targeted the same unreachable drop (stick/apple on leaves or inaccessible spot), looping indefinitely. Fixed with a session-scoped `unreachableByproductDrops: Set<UUID>` blacklist matching the sapling pattern: UUID added on timeout, excluded from scan predicate, cleared in `handleFetchingSupplies()` alongside `unreachableSaplingDrops`.

### New Features (continued)
- **Forester: deposit saplings to WorkerChest when zone full and at capacity** — In `handleFetchingSupplies()`, when `noSpotLogged=true` (zone fully planted) and the worker is already at carry capacity, it deposits all carried saplings to the WorkerChest before trying to take more. This frees inventory so the worker can collect any new drops that appear (e.g. from the Lumberjack cutting trees) without sapling waste. If the chest is full, excess saplings are discarded — intentional trade-off. Implemented via new `depositCarriedSaplingsToWorkerChest()` private method.

### Changes
- `BaseWorkerEntity` status color, active-work timer, and tool-display switches updated to classify `SCANNING_FOR_SAPLING_DROPS`, `SCANNING_FOR_BYPRODUCTS`, and `FINDING_PLANT_SPOT` as gray/inactive states (searching isn't labor; tool is hidden).
- **Worker floating name display distance capped to 20 blocks** — Vanilla shows custom entity names within 64 blocks; overridden in `WorkerRenderer.extractRenderState` to null `state.nameTag` beyond 400 sq (20 blocks). Status text retains vanilla 10-block limit. Both are now legible at a reasonable working distance without cluttering the screen at range.
- **Zone unassign with byproducts** — If the Forester has accumulated byproducts when its zone is changed, it deposits them first before resetting (consistent with Lumberjack depositing carried logs on zone change).
- **`handleScanningForDrops()` simplified** — Transition when no drops found changed from `FETCHING_FORESTER_SUPPLIES` (with spam-guard log) to `SCANNING_FOR_BYPRODUCTS` (instant state change, no logging needed). `noDropsLogged` and `noDropsFetchLogged` fields removed.

### Bug Fixes (continued)
- **BUG 1 — Forester: salary-chest removal not detected during companion-mode loop** — In companion mode the FSM cycles between scan/plant states without passing through `IDLE → CHECKING_NEEDS`, so `handleCheckingNeeds()` (which calls `hasSalary()`) never fired. Removing the salary chest during active work left the Forester running indefinitely with no detection. Fixed in `BaseWorkerEntity` by adding a `periodicNeedsCheckTicks` counter and `PERIODIC_NEEDS_CHECK_INTERVAL = 40` constant (40 state ticks ≈ 10 s). Every 10 s while `isInJobState()` is true, `hasSalary()` and `hasFood()` are checked proactively; if either fails the worker enters the corresponding `RESTING_*` state immediately. Applies to all workers.
- **BUG 2 — Forester: food depletion detected reactively (~24 s late) instead of proactively** — The food consumption timer fired correctly after ~30 s of labor, but `hasFood()` was only checked in `handleCheckingNeeds()`, which the Forester companion loop bypasses. The worker kept working for up to 24 s after food ran out before the consumption timer triggered. Fixed by the same `periodicNeedsCheckTicks` mechanism as BUG 1 — the proactive `hasFood()` check now fires every ~10 s in all job states.
- **BUG 3 — Forester (solo / FORESTRY zone): infinite deposit→fetch loop when zone is fully planted** — When `noSpotLogged=true` (all spots occupied by trees) and the WorkerChest had saplings, the solo Forester cycled: `FETCHING_FORESTER_SUPPLIES` deposits saplings to WorkerChest → routes to `SCANNING_FOR_SAPLING_DROPS` (unconditional) → no drops → `FETCHING_FORESTER_SUPPLIES` → fetches those same saplings back → `FINDING_PLANT_SPOT` → no spots → `IDLE` → repeats at ~1 Hz with chest-open sounds each cycle. Fixed by two changes: (1) `onNeedsSatisfied()` now routes solo mode with `noSpotLogged=true` to `FINDING_PLANT_SPOT` instead of `FETCHING_FORESTER_SUPPLIES`, so the worker re-verifies spots before fetching; (2) the deposit path in `handleFetchingSupplies()` now goes to `IDLE` for solo mode and `SCANNING_FOR_SAPLING_DROPS` for companion mode (was unconditionally `SCANNING_FOR_SAPLING_DROPS`). Combined result: when the zone is full in solo mode, the Forester silently loops `IDLE → FINDING_PLANT_SPOT → IDLE` with no chest visits until a spot opens.
- **BUG 4 — Forester (solo / FORESTRY zone): incorrectly entered `SCANNING_FOR_SAPLING_DROPS` state** — Solo Planter mode spec: "No drop scanning in solo mode." The deposit path in `handleFetchingSupplies()` routed to `SCANNING_FOR_SAPLING_DROPS` unconditionally, so the solo Forester would scan for and collect sapling drops when the zone was full — a design violation. Fixed as part of BUG 3 fix (2): deposit path now mode-checks before routing to scanning.
- **BUG 5 — Clearance check above planting spot rejected leaf blocks as obstructions** — `isAirColumn()` required all `minClearanceBlocks` above the soil to be `isAir()`. Overhanging leaf blocks from adjacent trees caused valid spots to be skipped even though Minecraft allows planting and bonemeal-ing saplings with leaves in the clearance column. Fixed: `isAirColumn()` now also accepts `BlockTags.LEAVES` as passable. The planting slot itself (soil+1) is checked separately with a strict `isAir()` guard (a sapling block must fit there), while the overhead column (soil+2 onward) accepts air or leaves.

- **BUG 6 — Forester (companion / LUMBER zone): chest open/close sound spam when zone is fully planted** — In companion mode, when `noSpotLogged=true` (all spots occupied) and the worker still carried saplings, `handleScanningForByproducts()` routed to `FETCHING_FORESTER_SUPPLIES` regardless. This caused a tight loop: `SCANNING_FOR_SAPLING_DROPS → SCANNING_FOR_BYPRODUCTS → FETCHING (opens chest) → SCANNING_FOR_SAPLING_DROPS → …` producing constant chest-open/close sound every ~1.25 s. Fixed by splitting the condition: if saplings > 0 and zone is full (`noSpotLogged=true`), route to `IDLE` instead of `FETCHING` so the worker waits quietly for a spot to open. If saplings > 0 and spots are available (`!noSpotLogged`), route to `FINDING_PLANT_SPOT` as before. Chest is only visited when saplings == 0.
- **BUG 7 — Lumberjack: navigation path reset every state tick in `WALKING_TO_LOG`** — `handleWalkingToLog()` called `moveTo()` unconditionally on every state tick (every 5 game ticks), which restarted the nav path mid-walk and caused jittery navigation. Fixed by guarding the `moveTo()` call with `if (getNavigation().isDone())` so the path is only (re-)issued when navigation has finished or was never started.
- **BUG 8 — Forester: no-bonemeal state at start of `APPLYING_BONEMEAL` re-fetched unnecessarily** — If `carriedBonemeal == 0` when `APPLYING_BONEMEAL` started (bonemeal was never fetched, not run out mid-cycle), the worker routed to `FETCHING_FORESTER_SUPPLIES` with `targetSpot` preserved — but bonemeal is optional and the chest may be empty. Fixed: when entering bonemeal application with 0 bonemeal, the worker clears `targetSpot` and routes to `FINDING_PLANT_SPOT` to continue without it.

### Changes
- **Proposal 1 — Bonemeal run-out triggers mid-cycle fetch** — Previously, running out of bonemeal mid-planting skipped bonemeal for that sapling and continued to `FINDING_PLANT_SPOT`. Now: if `carriedBonemeal == 0` after planting (`handlePlanting()`) or during application (`handleApplyingBonemeal()`), the worker routes to `FETCHING_FORESTER_SUPPLIES` with `targetSpot` preserved. If the WorkerChest has bonemeal and the sapling is still alive at `targetSpot`, `handleFetchingSupplies()` resumes `APPLYING_BONEMEAL` on return. If no bonemeal is available, `targetSpot` is cleared and work continues without it.
- **Bonemeal carry capacity increased to 32 via new config key** — Previous bonemeal take limit was shared with `forester.carryCapacity` (default 16). New config key `forester.maxBonemeal` (default 32, range 1–128) controls bonemeal separately. `handleFetchingSupplies()` now uses `Config.FORESTER_MAX_BONEMEAL.get()` for the bonemeal take limit.

---

## Phase 11 — Portfolio & CV
*Completed: 2026-06-14*

### New Features
- **`cv-framing.md` fully written** — one-liner, 7 technical talking points, employer skills table, corrected numbers (25 states, 7 blocks, 4 items), 5 paste-ready CV bullet points, updated demo scenario including sleep/flee and floating status display.
- **README.md portfolio section enriched** — Portfolio/CV Framing section expanded to 9 bullet points covering all major technical dimensions; CV one-liner updated (removed stale "template-based construction" reference); Future Plans section updated to reference Phases 12–15 explicitly.

### Changes
- **Phase roadmap restructured** — Phases 11–15 defined: Portfolio & CV (11), Forester (12), Traveller (13), Agent NPC (14), Future scope discussion (15). CV update added as a required fifth doc at the end of every phase.
- **Stale documentation fixed** — `lumberjack.md` stale "Phase 11 will add tool rendering" note replaced with accurate Phase 10 implementation description; `miner.md` missing tool rendering paragraph added; `registry-reference.md` updated from Phase 8 to Phase 10 with accurate config key list; `persistence.md` client-synced entity data section added; `CLAUDE.md` Forester reference corrected from Phase 11 → Phase 12.

---

## Phase 10 — Polish
*Started: 2026-06-12*

### New Features

- **Spawn egg item models** — the three spawn eggs (`lumberjack_spawn_egg`, `sorter_spawn_egg`, `miner_spawn_egg`) rendered as missing textures because MC 26.1.2 dropped the old two-color tinted egg system (each vanilla egg now has its own flat texture). Added `items/*.json` client item definitions, `models/item/*.json` models (parent `item/generated`), and three generated textures — hue-shifted variants of the vanilla villager egg (lumberjack = green, sorter = blue, miner = gray). Player-replaceable later by overwriting the PNGs.
- **Death log now includes the damage source** — `BaseWorkerEntity.die()` logs and chats `"<name> has died (<msgId> — killed by <attacker>)."` instead of the undiagnosable bare `"has died."`.
- **Lumberjack drops resolved via loot table** — `handleBreakingLog()` now calls `Block.getDrops(state, level, pos, null, this, heldAxe)` instead of `block.asItem()`. Identical for vanilla logs; modded logs now drop what their loot table defines. The primary stack is spawned in-world and UUID-tracked as before (new `trackedDropExpected` count, persisted as `TrackedDropCount`, so merged player items are still excluded); extra stacks from multi-drop modded loot tables go directly into `carriedItems`; empty drop lists advance without a collect cycle.
- **TOML config file for balance parameters** — `Config.java` rewritten from the MDK example into 8 real settings (salary interval, food interval, miner carry capacity, max zone side, sleep toggle, flee toggle + radius, floating status toggle), generated as `config/village_labor-common.toml` on first launch. Salary/food intervals and miner carry capacity replaced their hardcoded constants.
- **Floating status display** — every worker shows `"<name> — <activity>"` as a name tag above its head, refreshed 4×/second from the live FSM state (`display.floatingStatus` config toggle, default on). While sleeping the activity cycles `Z → Zz → Zzz` once per second as a sleep indicator.
- **Workers sleep at night** — when the sky darkens (`Level.isDarkOutside()`), workers interrupt work (finishing any in-flight `COLLECTING_DROP` first so the tracked drop isn't lost overnight), walk to within 3 blocks of their WorkerChest, and stand asleep until morning, then resume the exact pre-sleep state (`StateBeforeSleep` persisted). Salary/food checks are deferred while asleep; the timers keep accruing and fire right after waking. Config: `sleep.enabled`.
- **Workers flee from hostile mobs** — any `Monster` within `flee.radius` blocks (default 8) interrupts every state including sleep: the worker runs directly away at 1.4× speed, re-evaluating 4×/second, and resumes its pre-flee state (`StateBeforeFlee` persisted) after ~0.5s of confirmed calm (+2 block hysteresis prevents radius-edge flip-flopping). A worker that fled its sleep returns to sleeping, then to its pre-sleep work in the morning. Config: `flee.enabled`, `flee.radius`.
- **Flee whitelist narrowed to match vanilla villagers** — workers previously fled all `Monster` subclasses (Skeletons, Creepers, etc.). Now restricted to the exact eight mob types that vanilla villagers flee from: Zombie (all variants), Evoker, Vindicator, Pillager, Illusioner, Ravager, Vex, Zoglin. Implemented via `isVillagerFleeMob()` filter in `BaseWorkerEntity`.
- **Max zone size enforced** — `ZoneAssignmentTool.tryAssignZone()` rejects zones whose span on any axis exceeds `work.maxZoneSide` (default 64) with a red error message stating the offending dimensions. (Verified in test: after the rejection, the NeoForge entity-click fallback event also resets the pending corner selection — the player re-picks both corners, which is the desired flow since both were part of the oversized zone.)
- **Held tool renders on the worker model** — the Lumberjack's axe and Miner's pickaxe now render in front of the villager's crossed arms (vanilla `CrossedArmsItemLayer` — the same layer vanilla villagers use to show held items). The server mirrors the authoritative `heldAxe`/`heldPickaxe` field into the display-only main-hand equipment slot whenever the worker is on the job — including walking to/from work and fleeing — and clears it when idle, resting, or sleeping. Main-hand equipment drop chance is zeroed so the explicit `dropCustomDeathLoot` tool drop can't duplicate.
- **Work and voice sounds** — workers now use the villager voice set (ambient hum while awake, hurt/death sounds); a chest-open sound plays on every chest interaction (gatherer deposits, sorter take + sorted delivery); the Miner plays pickaxe-tap sounds against the node block's own material while mining is in progress (vanilla hit-sound volume/pitch formula); workers grunt `villager.no` when a need check fails and `villager.yes` when salary is paid. All vanilla sounds — no custom audio assets.

### Bug Fixes

- **Chest items now render as 3D chests in the inventory** — all four chest item models (`items/worker_chest.json`, `salary_chest.json`, `deposit_chest.json`, `destination_chest.json`) were using `minecraft:model` → `cube_all` block model, so the items appeared as flat coloured cubes in the hotbar and inventory. Fixed: updated each to `minecraft:special` + `"base": "minecraft:item/chest"` + `"type": "minecraft:chest"` with the correct texture name (`village_labor:<name>`, without the `entity/chest/` prefix that the chest renderer adds automatically).

- **Floating status redesigned as a two-line display** — test feedback: the single-line `"name — state"` tag was too big and the state was wanted UNDER the name. The name now renders as a normal gold name tag, and the activity renders directly below it at 0.65× scale (custom `WorkerRenderer.submitNameDisplay` + the vanilla `belowNameDisplay` slot, synced via a `DATA_STATUS_TEXT` entity-data Component). Hypixel-style coloring: green = actively working, gray = idle/searching, yellow = waiting (full chest / no deposit chest), red = blocked needs or fleeing, aqua = sleeping Zzz. The activity line is only visible within 10 blocks (vanilla below-name rule); the name shows at the normal name-tag distance.
- **Held tool no longer flickers between jobs** — the IDLE → CHECKING_NEEDS → FINDING_LOG cycle between trees re-rendered/un-rendered the axe several times a second. The displayed tool now hides only after 2 continuous seconds in a non-working state (show is still instant), so brief between-job transitions keep the tool in hand.
- **Custom chests now have chest sounds** — test feedback: WorkerChest/SalaryChest/DepositChest/DestinationChest were silent. All four block entities now play vanilla chest open/close sounds when a player opens/closes their GUI (`startOpen`/`stopOpen`, fired by `ChestMenu`), and workers play the chest sound when physically fetching an axe/pickaxe from the WorkerChest.
- **Custom chests now render as animated 3D chests** — all four chest blocks use a `BlockEntityRenderer` (extending `ChestRenderer`) so the lid smoothly opens when a player opens the GUI. `RenderShape.INVISIBLE` suppresses the old cube model in the world; the BE renderer provides the full animated chest visual. Each chest has its own unique texture registered in the `chests` atlas under `village_labor:entity/chest/<name>`. Lid timing is driven by `ContainerOpenersCounter` + `ChestLidController` (first opener triggers open animation, last closer triggers close), with sounds correctly playing on first open / last close only. Abstract base classes `AbstractWorkerChestBlockEntity` and `AbstractWorkerChestRenderer` keep all shared logic in one place.
- **Sleep walk-back made observable and stall-proof** — the walk to the WorkerChest at nightfall now logs `"Walking back to the WorkerChest to sleep (N block(s) away)"` and `"Reached the WorkerChest — sleeping until morning"`, and only re-issues the navigation path when the previous path has ended instead of restarting it 4×/second (a possible cause of the observed stop-in-place). Arrival radius is 3 blocks.
- **Floating display flipped to true Hypixel NPC layout** — test feedback: the status line under the name overlapped the worker's head. Now the gold name renders at the normal vanilla name-tag position (normal margin above the head) and the smaller status line renders ABOVE the name.
- **Tool no longer stuck rendered while idle** — test feedback (sessions 12-09-04/12-13-57): a worker with no work cycles IDLE→CHECKING_NEEDS→FINDING_LOG forever, and FINDING_* counted as "working" for tool display, so each pass reset the 2-second hide debounce and the axe never disappeared. Searching states (FINDING_LOG, FINDING_RESOURCE_NODE, POLLING_DEPOSIT) now count as non-working for tool display, matching the food-timer philosophy.
- **Zzz only when actually settled** — test feedback: the status showed Zzz the instant night fell, even while the worker was still walking home. While in SLEEPING but more than 3 blocks from the WorkerChest, the status now shows "Heading home" (aqua); the Z→Zz→Zzz cycle starts once he arrives and stands still.
- **Status line no longer touches the name** — the vanilla name-tag collector internally anchors at `attachment + 0.5`, and the scale compensation omitted the `+0.5`, dropping the status line ~0.18 blocks onto the name. Compensation now uses the full anchor, plus a 1.1× line lift for a clean Hypixel-like gap.
- **Right-click chat status matches the floating display while sleeping** — confirmed intended that the walk home is part of the single `SLEEPING` FSM state (simplest persistence/resume); the chat line now disambiguates as `SLEEPING (heading home)` vs `SLEEPING (Zzz)`.
- **Status line gap halved** — per test feedback the lift above the name went from 1.1× to 0.9× of a name-line height for a tighter Hypixel-like spacing.
- **"Walks to destroyed logs" report investigated: not a bug (verified)** — sessions 12-32-12 and 14-00-29 show every `Found tree at X` → `Target log at X already gone` gap is ≤1.5s, and the zone scan only targets blocks that are live logs at scan time — so each phantom-looking walk targeted a log that was destroyed (by the player, mid-test) *after* the worker set out. `handleWalkingToLog` re-validates the target 4×/second and `perTickLogic` halts navigation the same game tick a target log vanishes, so the maximum possible chase of a destroyed log is one evaluation (0.25s). The user's clean re-test at the end of session 14-00-29 reproduced nothing.

### New Features (continued)

- **Zone Bounds Visualizer** — ZAT + shift + right-click on a ZoneMarker toggles a semi-transparent reddish box showing the 4 wall faces (no top/bottom) of the assigned zone, from the lowest to the highest corner block. Uses the same `SubmitCustomGeometryEvent` + `RenderTypes.debugQuads()` pattern as the Sorter sphere renderer. Three synced entity-data fields (`DATA_SHOW_ZONE`, `DATA_ZONE_CORNER1`, `DATA_ZONE_CORNER2`) on `BaseWorkerEntity` carry the visibility state and corners to the client; `ZoneBoundsRenderer` (new file, `@EventBusSubscriber`, no manual registration needed) iterates all entities each frame and draws the box for any worker with the flag set. Toggle uses group semantics: all workers sharing that corner move to the same state together (any showing → all off; none showing → all on), eliminating de-sync when multiple workers share a zone or corner. Toggle message: `"Zone bounds: ON/OFF"` (aqua). If no worker uses that marker: `"No worker zone uses this marker yet."` (red).
- **Zone bounds + sorter sphere color unified** — both effects now use `0x2EFF4422` (warm tomato red, 18% alpha) instead of the zone bounds having orange-red (`0x2EFF5030`) and the sphere having pure red (`0x2EFF0000`). Consistent look across all visualizer overlays.

### Bug Fixes (continued)

- **Zone bounds visualizer broken after world reload** — `DATA_ZONE_CORNER1` and `DATA_ZONE_CORNER2` were only set when `assignZone()` was called live. On reload, `assignedZone` was loaded directly into the field (bypassing `assignZone()`), so the entity-data corners stayed `Optional.empty()`. `ZoneBoundsRenderer` checks for empty corners and skips drawing, making the zone box impossible to show until the zone was manually reassigned. Fixed: after loading `assignedZone` in `readAdditionalSaveData()`, the entity-data corners are now populated from the loaded zone. `DATA_SHOW_ZONE` intentionally resets to false on reload (user re-toggles with ZAT+shift); the corners are now always ready.
- **Zone bounds show-state does not survive world reload** — `DATA_SHOW_ZONE` was never written to NBT, so the visualizer always started hidden after a reload even if it was ON before quitting. Fixed: `addAdditionalSaveData()` now writes `ShowZone` (boolean), and `readAdditionalSaveData()` restores it via `getBooleanOr("ShowZone", false)` after the zone corners are repopulated.

### Changes

- **Custom blocks moved from Building Blocks to Functional Blocks creative tab** — all mod blocks (four chests, zone marker, resource node, sorter station) were in `BUILDING_BLOCKS`. Moved to `FUNCTIONAL_BLOCKS` to match vanilla chest placement; none of the mod blocks are structural building materials.
- **Creative tab ordering via `insertAfter`** — chest items now appear immediately after vanilla's chest in Functional Blocks (`Items.CHEST` → WorkerChest → SalaryChest → DepositChest → DestinationChest). Spawn eggs appear immediately after the vanilla villager egg in Spawn Eggs (Villager → Lumberjack → Miner → Sorter). Previously all mod items appended to the end of their tabs.

- **Sleep interrupts work instantly (decision)** — confirmed after testing: when night falls, a worker drops its current task immediately and heads home rather than finishing the task first (more vanilla-villager-like; the interrupted state resumes exactly in the morning via `StateBeforeSleep`). Sleep "arrival" is within 3 blocks of the WorkerChest — the same threshold used for deposits and tool fetching.
- **Line-of-sight block breaking: skipped (decision)** — Per the Phase 10 note in CLAUDE.md: no LOS-related issues surfaced in Phases 2–9 (the only reach bug was fixed by the 4-block threshold in Phase 8), so LOS detection is intentionally not implemented.

---

## Phase 9 — Full Persistence
*Added: 2026-06-10 — verified complete 2026-06-12 (adversarial testing: drop theft, player-item interference, mid-task reloads, station/radius changes)*

### New Features

- **`carriedItems` persisted for Lumberjack** — `List<ItemStack>` saved under key `CarriedItems` using a count + indexed child pattern. Restored on load; `WALKING_TO_CHEST`, `DEPOSITING`, `RESTING_FULL_CHEST`, and `WAITING_FOR_DEPOSIT_CHEST` states resume correctly after world reload when items are present.
- **`treeLogQueue` persisted for Lumberjack** — `List<BlockPos>` saved under key `TreeLogQueue`. Restored on load; worker resumes chopping the same tree from where it left off rather than re-detecting from scratch.
- **`carriedItems` persisted for Miner** — `List<ItemStack>` saved under key `CarriedItems`. Restored on load; `WALKING_TO_CHEST`, `DEPOSITING`, and `RESTING_FULL_CHEST` states resume correctly after world reload when items are present.
- **`COLLECTING_DROP` resumes correctly on reload (Lumberjack + Miner)** — Item entities persist across world reloads. Both workers stay in `COLLECTING_DROP` and rescan the proximity area on the next tick to collect the item, avoiding wasted tool durability.
- **State-reset logic tightened** — Replaced the old blanket reset with a precise rule: deposit states (`WALKING_TO_CHEST`, `DEPOSITING`, `RESTING_FULL_CHEST`, `WAITING_FOR_DEPOSIT_CHEST`) reset to IDLE only if `carriedItems` is empty; `COLLECTING_DROP`, `WALKING_TO_LOG`, and `BREAKING_LOG` are all safe (`COLLECTING_DROP` because item entities persist on reload and both workers rescan by proximity; `WALKING_TO_LOG`/`BREAKING_LOG` because `targetLog` is already persisted).
- **Miner node claim re-registered for `COLLECTING_DROP` on reload** — the claim was only restored for `MINING_NODE` and `WALKING_TO_NODE`; if the world was saved while Miner 1 was collecting its drop, the node appeared unclaimed on reload and Miner 2 could steal it. Fixed by including `COLLECTING_DROP` in the re-registration condition.
- **`toDeliver` persisted for Sorter** — `Map<DestinationCategory, List<ItemStack>>` saved per-category under keys `ToDeliver_WOOD`, `ToDeliver_STONE`, etc. Items taken from the deposit chest but not yet delivered no longer vanish on world reload. On reload, the Sorter resets to `POLLING_DEPOSIT`; `handlePolling()` calls `advanceToNextCategory()` first, so it resumes delivery of any saved items before re-polling the deposit chest.

### Bug Fixes

- **Tree claim not restored on reload (Lumberjack)** — `TREE_CLAIMS` is a static in-memory map that is cleared on server start. After reload, a Lumberjack whose `treeLogQueue` was restored from NBT had no entry in `TREE_CLAIMS`, allowing a second idle Lumberjack (first to run `FINDING_LOG`) to claim and begin chopping the same tree. Fixed: `readAdditionalSaveData` now re-registers all `treeLogQueue` positions plus `targetLog` into `TREE_CLAIMS` and `claimedTreeLogs` when the restored state is `WALKING_TO_LOG`, `BREAKING_LOG`, or `COLLECTING_DROP`. Mirrors the pattern already used for the Miner's `NODE_CLAIMS`.
- **Food interrupt resumed from scratch instead of from interrupted state** — When the food timer fired mid-work (e.g. during `WALKING_TO_CHEST`), the worker entered `RESTING_NEEDS_FOOD`. On food found, the worker transitioned to `CHECKING_NEEDS` → `onNeedsSatisfied()`, restarting the work cycle entirely rather than resuming from where it stopped. Added `stateBeforeInterrupt` field to `BaseWorkerEntity`: saved in both the timer-based interrupt and the `CHECKING_NEEDS` explicit check; restored on food found; cleared after restore. Persisted in NBT under key `StateBeforeInterrupt` so a reload during `RESTING_NEEDS_FOOD` also resumes correctly.
- **Miner collected player-dropped items as mining drops** — `handleCollectingDrop()` matched any nearby `ItemEntity` by item *type*, so coal dropped by the player near a coal node was collected as if mined. The Miner now remembers the UUID of the exact `ItemEntity` it spawns and collects only that entity; player items of the same type are ignored. The `ITEMS_PER_MINE` cap is kept for the case where a player stack merges into the tracked drop.
- **Lumberjack vacuumed any nearby log items during collection** — `collectNearby()`/`findNearestLogItem()` matched any `ItemTags.LOGS` item entity within range (up to 20 blocks while chasing), so player-dropped logs were collected and inflated carry counts. The Lumberjack now breaks the log without vanilla loot (`destroyBlock(pos, false)`), spawns its own 1× log drop (mirroring the Miner's node flow), and collects only that UUID-tracked entity. Chase/drift handling now follows the tracked drop specifically.
- **Shared tracked-drop helpers in `BaseWorkerEntity`** — new `spawnTrackedDrop()` / `findTrackedDrop()` / `clearTrackedDrop()` protected helpers used by both gatherers (no job-specific logic in the base). The tracked UUID is persisted in NBT under key `TrackedDrop`, so a worker saved mid-`COLLECTING_DROP` still finds its exact drop after reload (entity UUIDs survive reloads). A tracked drop that merges into another item entity is treated as lost — the worker times out and advances, same as a stolen drop.
- **Lumberjack drop was collected too fast to be visible** — after the tracked-drop revamp, the self-spawned log was picked up on the next state tick (~0.25s), so it never visibly appeared. Added `MIN_COLLECT_WAIT` (2 state ticks = 0.5s) to the Lumberjack's `COLLECTING_DROP`, mirroring the Miner's existing delay, so the drop is visible before pickup. Total give-up timeout is unchanged (the min wait consumes the first 2 of the existing 8 ticks).
- **Lumberjack collection log spam removed** — the per-state-tick "Item still falling — waiting (x/8 s)" and "Still chasing item (x/12 s)" lines flooded the log whenever a drop was stolen or missed (5+ lines per miss, every cycle). The Lumberjack now waits and chases silently and logs only the final outcome, matching the Miner's single-line logging style.
- **Lumberjack give-up messages mislabeled ticks as seconds** — "Item not found after 8 s" / "Chased item for 12s" printed the raw state-tick constants as seconds (real durations: 2s and 3s). Replaced both with the Miner's honest format: "Item not collected (picked up or missed / chase timed out). Carrying: N." — no time claim, plus the current carry count.
- **Sorter salary/worker chest discovery required a deposit chest** — `scanForChests()` only assigned `workerChestPos`/`salaryChestPos` when a DepositChest was found in the station sphere ("nearest to deposit" pick was gated on it). No deposit chest → salary/worker candidates were collected then silently discarded → permanent `RESTING_NEEDS_SALARY` even with a valid SalaryChest inside the sphere. Fixed: when no deposit chest is known, the pick falls back to nearest-to-**station**; the nearest-to-deposit preference still applies whenever a deposit chest exists.
- **Sorter silently dropped supply chests on radius shrink** — shrinking the station radius logged removals for destination chests but cleared `workerChestPos`/`salaryChestPos`/`depositChestPos` with no log line, making "wdym no salary" situations undiagnosable. All three now log "left station sphere — removing" like destination chests do.
- **Food timer ran while workers were idle-searching** — `FINDING_LOG`, `FINDING_RESOURCE_NODE`, and `POLLING_DEPOSIT` counted as active work states, so a Lumberjack/Miner cycling IDLE→FINDING in an empty zone slowly burned food (~every 90s), and an assigned Sorter burned food at full speed while merely polling an empty deposit chest. The three searching/polling states are now inactive for the food timer; all physical-work states (walking, breaking, mining, collecting, fetching, hauling, depositing) still count.

---

## Phase 8 — Zone-Based Chest Detection & Sorter Station
*Added: 2026-06-08*

### New Features

- **`SorterStationBlock` + `SorterStationBlockEntity`** — New block that defines the Sorter's detection sphere. Stores `radius` (10–100, step 10, default 30) and `showSphere` toggle. Empty-hand right-click: +10 radius; sneak + right-click: −10 radius. Radius and toggle sync to client via `ClientboundBlockEntityDataPacket`. Registered in Building Blocks creative tab.

- **Sorter Station assignment flow** — Right-click a SorterStation with ZoneAssignmentTool (no-sneak) → station pending. Then right-click the Sorter → station assigned and all previously cached chests cleared for re-discovery. Sorter stores `sorterStationPos` in NBT. Sneak + right-click a SorterStation with ZoneAssignmentTool → toggles sphere visibility on/off.

- **Semi-transparent red sphere visualisation (`SorterSphereRenderer`)** — Client-side `@EventBusSubscriber` renders a UV sphere (32×32 stacks/slices, alpha 0.18) around each SorterStation that has `showSphere = true`. Rendered at `AFTER_TRANSLUCENT_BLOCKS` stage with back-face culling disabled. Stays rendered at any distance when toggled on. Maintained via `SorterStationBlockEntity.VISIBLE_STATIONS` static set on the client.

- **Zone-expanded chunk-based chest detection (`BaseWorkerEntity`)** — New `protected AABB getChestSearchAABB()` hook (default: null = no scan). `scanForChests()` replaced with chunk-based block entity iteration over the returned AABB using `ServerLevel.getChunkSource().getChunkNow()` — O(~1000 BEs max) vs O(2.7M for a triple-loop on large zones). Lumberjack and Miner both override the hook to return `zone ± CHEST_ZONE_MARGIN(20)`.

- **Sorter station-sphere chest detection (`SorterWorkerEntity`)** — Sorter completely overrides `scanForChests()` to do a 3-phase check: (1) invalidate stale WorkerChest/SalaryChest/DepositChest; (2) prune stale DestinationChest entries; (3) chunk-iterate the station sphere to discover DepositChest + DestinationChests anywhere within the sphere radius, and WorkerChest/SalaryChest as the nearest-to-DepositChest candidates (shared supply hub). New `assignSorterStation(BlockPos)` method clears all cached chests to force re-discovery.

### Bug Fixes

- **Sphere toggle had no visual effect after the first world load** — `onDataPacket` (the update-packet path) routes through `loadWithComponents` → `loadAdditional`, not through `handleUpdateTag`. `loadAdditional` set `showSphere` but never called `refreshClientVisibility()`, so `VISIBLE_STATIONS` was never updated after a live toggle. Only the initial chunk-load path (via `handleUpdateTag` → `onLoad`) worked. Fixed: added `refreshClientVisibility()` to `loadAdditional` guarded by `level != null && level.isClientSide()`.

- **ZAT right-click on SorterStation triggered radius increase** — When holding the ZoneAssignmentTool and right-clicking a SorterStation without sneak, the event was not cancelled, so the block's `useWithoutItem` fired and increased the radius. Fixed: ZAT always cancels the event on SorterStation. ZAT + right-click = toggle sphere ON/OFF (prints "Sorter Station sphere: ON/OFF" in aqua). ZAT + sneak + right-click = select station for Sorter assignment (unchanged).

- **Lumberjack and Miner scanned `(worker pos ± RANGE) ∩ zone AABB`, missing far-zone targets** — `handleFindingLog()` and `handleFindingResourceNode()` clamped the scan to a worker-centered radius intersected with the zone, so trees and nodes at the far end of a zone were invisible. Fixed by removing the proximity clamping — both workers now scan the full zone AABB directly. The now-unused `LOG_SEARCH_RANGE_*` and `NODE_SEARCH_RANGE` constants were removed.

- **Sorter discovered destination chests within 20 blocks of its walking position** — Replaced entirely by the station-sphere discovery system described above. Destination chests are now discovered relative to the SorterStation block, not the Sorter's current position.

---

## Phase 8 — Miner Worker (in progress)
*Started: 2026-06-05*

### New Features

- **`ResourceType` enum** — Five resource types: IRON, COAL, COPPER, GOLD, STONE. Each holds its drop item (`RAW_IRON`, `COAL`, `RAW_COPPER`, `RAW_GOLD`, `COBBLESTONE`). Implements `StringRepresentable` for blockstate serialization. Has `next()` for cycling.

- **`ResourceNodeBlock`** — Persistent simulated mining target placed by the player inside a MINING zone. Has a `RESOURCE_TYPE` EnumProperty blockstate. Plain right-click shows current type; sneak + right-click cycles to next type. The block never breaks when mined by the worker — it is a permanent target. Registered in Building Blocks creative tab. Drops itself when player breaks it. Renders using the corresponding vanilla ore texture per resource type (5 block models: `resource_node_iron` through `resource_node_stone`).

- **`MinerWorkerEntity`** — Full miner worker extending `BaseWorkerEntity`. Accepted zone type: MINING. Required tool: pickaxe (any tier), physically carried in `heldPickaxe` field. FSM:
  - `FETCHING_PICKAXE` — navigates to WorkerChest, takes pickaxe via `WorkerNeedsHelper.takePickaxeFromChest()`; if none → `RESTING_NEEDS_TOOL`.
  - `FINDING_RESOURCE_NODE` — scans zone AABB for the nearest `ResourceNodeBlock`; logs once if none found (guarded by `noNodeFoundLogged`); transitions to `WALKING_TO_NODE`.
  - `WALKING_TO_NODE` — navigates to target node; stuck detection (12 ticks per cycle, 3 cycles max) skips node and re-searches on failure; node removed mid-walk → re-searches immediately.
  - `MINING_NODE` — mines for 8 state-ticks (2 seconds); calls `level().destroyBlock(pos, false)` (plays break particles/sound, no loot table drop) then immediately `level().setBlockAndUpdate(pos, state)` (node respawns — one-block mine effect); manually spawns a resource `ItemEntity` at `y+0.7` so it pops out above the block; damages pickaxe by 1 durability; → `COLLECTING_DROP`.
  - `COLLECTING_DROP` (reused state) — waits `MIN_COLLECT_WAIT` (2) ticks minimum so the player sees the item; scans ±3 block AABB around node for the expected item type; collects it into `carriedItems`; times out after `MAX_COLLECT_WAIT` (8) ticks if item not found; then decides: pickaxe broke → deposit or fetch; carrying ≥16 → `WALKING_TO_CHEST`; else → `MINING_NODE` again.
  - `WALKING_TO_CHEST` (reused) — navigates to DepositChest; "no deposit chest" warning fires once per gap (guarded by `noChestFoundLogged`), not every tick.
  - `DEPOSITING` (reused) — inserts `carriedItems` into DepositChest; if chest full → `RESTING_FULL_CHEST`; on completion and pickaxe intact → `FINDING_RESOURCE_NODE`; if pickaxe broke mid-trip → `onToolMissing()`.
  - `RESTING_FULL_CHEST` — waits for deposit chest space, then walks back to deposit.
  - Death drops the held pickaxe and all carried items.
  - NBT persists: target node position, pickaxe identity + damage. Carry state resets on reload (Phase 10).

- **`WorkerState` additions** — Four new miner states: `FETCHING_PICKAXE`, `FINDING_RESOURCE_NODE`, `WALKING_TO_NODE`, `MINING_NODE`.

- **`WorkerNeedsHelper` additions** — Three new pickaxe methods: `hasPickaxe()`, `takePickaxeFromChest()` (removes and returns the pickaxe), `isPickaxe()` (covers all tiers wooden → netherite).

### Bug Fixes

- **Right-click status showed "N item(s)" instead of specific item names** — `appendWorkerStatus()` summed all stack counts into one number. Fixed: groups `carriedItems` by item type using `LinkedHashMap`, prints each as `Nx Item Name` (e.g. `10x Raw Iron`, `6x Coal`), matching lumberjack and sorter style.

- **Miner produced 2 items per mine action** — `ITEMS_PER_MINE` was set to 2. Fixed: reduced to 1.

- **Log spam: "No deposit chest found" printed every state-machine tick** — `handleWalkingToChest()` had no guard on that warning path. Fixed: added `noChestFoundLogged` flag; message fires once per gap (same pattern as `noZoneWarningLogged` / `noNodeFoundLogged`); resets when the chest is found.

- **Block-and-respawn mechanic** — Original implementation collected items directly into inventory without any world interaction. Replaced: `handleMiningNode()` now calls `destroyBlock(pos, false)` (break particles + sound) then immediately `setBlockAndUpdate(pos, state)` (node respawns), then manually spawns a resource `ItemEntity` at `y+0.7`. New `handleCollectingDrop()` state waits a minimum of 2 ticks (player sees the item), then scans a ±3 block AABB to collect it, with a 3-tick total timeout to avoid long waits if the player picks it up first. If the item is not found on timeout, logs "Item not collected (picked up or missed)" instead of the misleading "Collected" message.

- **Multiple miners targeted the same ResourceNode simultaneously** — No claim system existed; all miners in the same MINING zone would scan and pick the nearest node, which is the same node for everyone. Fixed: added a static server-side `NODE_CLAIMS: Map<BlockPos, UUID>` in `MinerWorkerEntity`. When a miner finds a node in `handleFindingResourceNode()`, it calls `tryClaimNode(pos)` which fails if another miner already owns that position; claimed nodes are skipped in the scan. The claim is released (via `releaseNodeClaim()`) when: the node disappears mid-walk or mid-mine, the miner fills its inventory and heads to deposit, the pickaxe breaks, or the miner dies. If all nodes in the zone are claimed, the miner goes IDLE and retries next cycle — once a miner deposits and releases its claim, the second miner picks it up.

- **Miner kept walking to destroyed deposit chest position** — When the deposit chest was broken mid-walk, `scanForChests()` cleared `depositChestPos` to null but `handleWalkingToChest()` returned early without calling `getNavigation().stop()`, so the pathfinder continued to the last known position. Fixed: added `getNavigation().stop()` in the null-chest guard branch. Same fix pattern as the Sorter's walking-to-destroyed-destination fix.

- **Miner collected player-dropped items near the node** — `handleCollectingDrop()` searched for any `ItemEntity` of the correct type nearby and took the whole stack. Minecraft auto-merges item entities of the same type, so the miner's own 1x Raw Iron could merge with player-dropped iron, resulting in the miner collecting 2–3 items per mine action. Fixed: instead of copying and discarding the entire found entity, `shrink(ITEMS_PER_MINE)` takes exactly 1 item from the stack, leaving any excess for the player. Entity is discarded only if the remaining count reaches zero.

- **COLLECTING_DROP not reset on world reload** — If the world was saved while the miner was in `COLLECTING_DROP`, on reload `carriedItems` would be empty but the item entity no longer exists. Fixed: added `COLLECTING_DROP` to the NBT reload fallback that resets to `IDLE` when `carriedItems` is empty.

- **Miner spawn egg** — `miner_spawn_egg` registered in Spawn Eggs creative tab.

- **Miner continued walking toward broken node** — When the miner was in `WALKING_TO_NODE` and the player broke the target node, the miner kept walking toward the empty position for up to 5 game ticks (one full TICK_RATE window) before the state machine detected the removal and called `stop()`. Fixed: added `perTickLogic()` hook to `BaseWorkerEntity` (called every game tick, before the TICK_RATE gate) and overridden in `MinerWorkerEntity` to check for node removal every tick. Navigation now stops within 1 tick (~0.05s) of the node being broken.

- **Miner went IDLE with carried items when node was broken mid-mine** — When a ResourceNode was destroyed while the miner was in `MINING_NODE` or `WALKING_TO_NODE`, both code paths unconditionally transitioned to `FINDING_RESOURCE_NODE`, discarding all carried items. Fixed: both paths (`handleMiningNode()` node-gone guard and `perTickLogic()` per-tick guard) now check `carriedItems.isEmpty()` — if the miner is carrying anything it transitions to `WALKING_TO_CHEST` first; only then (or if empty-handed) does it re-search for a node.

- **Lumberjack and Sorter also got per-tick navigation stop** — Applied the same `perTickLogic()` pattern to `LumberjackWorkerEntity` (stops walking immediately when `targetLog` block is no longer a log) and `SorterWorkerEntity` (stops walking immediately when `currentCategory` is no longer in `destChests`, which is already pruned every tick by `scanForDestinationChests()`). Neither override changes state or calls algorithm methods — that is left to the TICK_RATE state machine as before.

- **Sorter deposit-detection delay reduced from ~1 s to ~0.25 s** — `POLL_INTERVAL` was 4 state-machine ticks (4 × TICK_RATE=5 = 20 game ticks ≈ 1 s), causing a visible ~2 s lag from "items placed in deposit + destination placed" to "sorter starts walking to destination". Reduced to 1 (= 5 game ticks ≈ 0.25 s). Destination chests are already detected every tick; this fix closes the gap on the item-polling side.

- **Sorter per-tick stop also covers `WALKING_TO_DEPOSIT`** — The initial `perTickLogic()` for `SorterWorkerEntity` only guarded `WALKING_TO_DESTINATION`. Breaking the DepositChest mid-walk left the sorter walking to the empty position for up to 5 ticks. Fixed: added a second check in `perTickLogic()` — when state is `WALKING_TO_DEPOSIT` and `depositChestPos` is null (already cleared by `scanForChests()` every tick), navigation is stopped immediately.

- **Miner renderer** — `MinerRenderer` inner class in `VillageLaborClient`, using `VillagerModel` + `VillagerRenderState` with `village_labor:textures/entity/miner.png`.

- **Miner went IDLE with carried items when node was broken mid-mine** — When a ResourceNode was destroyed while the miner was in `MINING_NODE` or `WALKING_TO_NODE`, both code paths unconditionally transitioned to `FINDING_RESOURCE_NODE`, discarding all carried items. Fixed: both paths now check `carriedItems.isEmpty()` — if the miner is carrying anything it transitions to `WALKING_TO_CHEST` first; only then (or if empty-handed) does it re-search for a node.

- **Sorter ZAT assignment showed "area assigned" but assigned nothing** — `SorterWorkerEntity.mobInteract()` fell back to `ZoneAssignmentTool.tryAssignZone()` when no pending station was found. That call matched any two-corner pending selection and reported "Zone assigned!" but `assignedZone` is unused by the Sorter, so sorting never started. Fixed: replaced the `tryAssignZone` fallback with a chat error message: "Sorter uses a SorterStation — sneak + ZAT on a SorterStation block first, then right-click me."

- **Right-click status showed "Zone: None (idle until assigned)" for Sorter** — `BaseWorkerEntity.sendStatusToPlayer()` always rendered the zone block, which showed red "None" for the Sorter (which uses a SorterStation, not a zone). Fixed: added `protected boolean showZoneStatus()` hook (default `true`). `SorterWorkerEntity` overrides it to return `false`. The zone block in `sendStatusToPlayer` is now wrapped in `if (showZoneStatus())`, so Sorter status skips it entirely.

- **Sorter kept stale chests after station radius change** — `scanForChests()` Phase 1 and Phase 2 only validated chests by block entity type and destination-category match; they did not check whether cached chests were still inside the current station sphere. Shrinking the radius left nearby chests cached indefinitely. Growing the radius did nothing until something was already "missing." Fixed: (1) Phase 1 now queries `station.getRadius()` and nulls out `workerChestPos`, `salaryChestPos`, and `depositChestPos` if their distance-squared to the station exceeds `radius²`. (2) Phase 2's `removeIf` predicate now also removes destination chests outside the sphere. After clearing, Phase 3 naturally re-scans and re-discovers any chests now in range. Added private static `distSq(BlockPos, BlockPos)` helper used by both phases.

- **`SorterStationBlock.codec()` threw `UnsupportedOperationException`** — `BaseEntityBlock.codec()` is abstract in NeoForge 26.1.2 and the implementation was left throwing. Fixed: added `public static final MapCodec<SorterStationBlock> CODEC = simpleCodec(SorterStationBlock::new)` field and returned it from `codec()`.

- **Lumberjack blacklisted reachable logs when standing on a ZoneMarker** — When a lumberjack stood on top of a solid ZoneMarker block adjacent to a tree, it was elevated by 1 block. The pathfinder would stop at `blockPosition = (-32,-59,-9)` and the float distance to the tree base log at e.g. (-35,-59,-10) was ~3.8 blocks (distSq ≈ 14.5), just beyond the old `distSq < 9.0` (3-block) threshold. All three stuck-handling cycles expired and the log was blacklisted. Fixed: increased the baseline `distanceToSqr` threshold in `isWithinBreakingReach()` from `< 9.0` to `< 16.0` (4-block radius), covering this elevated-position case without relaxing the extended-reach guards.

- **`WAITING_FOR_DEPOSIT_CHEST` advanced the food timer** — `isInActiveWorkState()` in `BaseWorkerEntity` returned `true` for this state, so food was consumed while the lumberjack idled waiting for a deposit chest. Fixed: added `WAITING_FOR_DEPOSIT_CHEST` to the `false` branch of the switch.

- **Duplicate `// ── NBT persistence ──` comment in `SorterWorkerEntity`** — A stray section header appeared before the `mobInteract` override, duplicating the real header before the NBT methods. Removed the orphaned comment.

- **Freshly spawned worker with no zone entered `RESTING_NEEDS_SALARY` instead of staying `IDLE`** — `IDLE → CHECKING_NEEDS` was unconditional, so a worker with no zone assigned would immediately check needs and enter a resting state. Fixed: added `protected boolean isReadyToStart()` hook to `BaseWorkerEntity` (default: `assignedZone != null`). The `IDLE` case now only advances to `CHECKING_NEEDS` when `isReadyToStart()` is true, otherwise it stays `IDLE`. `SorterWorkerEntity` overrides the hook to return `sorterStationPos != null` since it uses a station instead of a zone.

---

## Phase 8 Worker Numbering & Polish
*Added: 2026-06-05*

### New Features

- **Worker numbering system** — Each worker is assigned a unique number per type on their first server tick. `WORKER_NUMBERS: Map<String, Set<Integer>>` in `BaseWorkerEntity` tracks used numbers per job type. The lowest available positive integer is assigned (so if Miner 1 dies, the next miner spawned takes number 1 again). Number survives world reload (persisted to NBT as `WorkerNumber`; re-registered in `readAdditionalSaveData`). The abstract method `getJobName()` was renamed to `getWorkerTypeName()` (returns pure type name). A new concrete `getJobName()` returns `"Miner 1"`, `"Lumberjack 2"`, etc. — all log messages and UI automatically use the numbered name with no other changes needed.

- **Death message** — `die(DamageSource)` override in `BaseWorkerEntity` sends a red chat message to all players in the level (e.g. `Miner 1 has died.`) and logs to terminal. Also releases the worker number so it can be reused.

- **Right-click header** — Status display now shows `── Miner 1 ──` instead of `── Miner Worker ──`.

### Bug Fixes

- **Subclass log calls showed unnumbered type name** — Subclasses (`MinerWorkerEntity`, `LumberjackWorkerEntity`, `SorterWorkerEntity`) had hardcoded `"[Miner] "`, `"[Lumberjack] "`, `"[Sorter] "` strings in their own log calls. These bypassed `getJobName()` entirely. Fixed: added `protected final String tag()` to `BaseWorkerEntity` returning `"[" + getJobName() + "] "` (includes trailing space). All hardcoded bracket strings in subclasses replaced with `tag() + "message..."` via `replace_all`.

- **Second Sorter continued to empty deposit chest even after first Sorter took everything (complete fix)** — Two guards added. Guard 1 in `handleWalkToDeposit()`: on every walking tick, check `depositHasRoutableItems()`; if the chest is now empty (another sorter took items while this one was en route), stop navigation and return to polling immediately. Guard 2 in `handleTakingFromDeposit()`: when the sorter arrives, check again before taking anything; this covers the simultaneous-arrival race where both sorters are in the same position when the chest is full, both pass the walk guard, both enter TAKING_FROM_DEPOSIT, then the second one to run finds an empty chest and silently returns to polling instead of logging "Took 0 stacks".

- **Second Sorter walked to empty deposit chest after first Sorter already took everything (partial, see above)** — Both sorters detect items in the deposit chest simultaneously and both transition to WALKING_TO_DEPOSIT. By the time the slower sorter arrives, the faster one has already taken everything. The slower sorter then logs "Took 0 stacks" and returns to polling. Fixed: added a `depositHasRoutableItems()` check at the top of `handleWalkToDeposit()`. On every state-machine tick while walking, if the chest is now empty, the sorter stops navigation and immediately returns to POLLING_DEPOSIT — without walking the rest of the way.

- **Miner continued mining from far away after being knocked back** — `handleMiningNode()` had no distance check. Once in that state the miner counted mine ticks regardless of its position. If knocked >5 blocks away it would mine the air. Fixed: added `distanceToSqr > 25` guard at the top of `handleMiningNode()`; if too far, resets to `WALKING_TO_NODE` to navigate back first.

- **Worker numbers starting at 3/4 after world reload in same game session** — `WORKER_NUMBERS` is a `static` map that lives for the entire JVM. When the old world loaded (registering LJ1 and LJ2), then the world was deleted and a new one created, those numbers stayed in the map. New spawns got 3 and 4 because 1 and 2 appeared "taken". Fixed: added `BaseWorkerEntity.resetWorkerNumbers()` and called it from `VillageLabor.onServerStarting()`. Every new world start clears the map; entities re-register their numbers from NBT as they load.

- **Worker number leaked on death — new spawns got wrong numbers** — `die()` called `releaseWorkerNumber()` (sets `workerNumber = -1`), but entities continue ticking during death animation. `tick()` saw `-1` and immediately called `assignWorkerNumber()` again, re-locking the freed slot on the dying entity. After every kill the freed number was permanently lost, so spawning new workers always got the next higher unused number. Fixed: added `&& isAlive()` guard to the `tick()` assignment check — dying entities no longer re-claim numbers.

- **Assignment log showed unnumbered type** — `assignWorkerNumber()` used `getWorkerTypeName()` in its own log, so it always printed `[Miner] Assigned worker number 1.` instead of `[Miner 1] Assigned worker number 1.`. Fixed: changed to use `tag()`.

- **Lumberjack inventory breakdown** — `appendWorkerStatus()` in `LumberjackWorkerEntity` now groups carried items by type (e.g. `64x Oak Log`, `9x Acacia Log`), matching the Miner and Sorter display format.

---

## Phase 8 Multi-Worker Fixes
*Fixed: 2026-06-05*

### Bug Fixes

- **Multiple lumberjacks targeted the same tree simultaneously (second fix)** — The first fix claimed only the BFS-root log. Two lumberjacks running the same scan could find different entry points into the same connected tree: LJ2 claims root `(3,-60,-6)`, LJ1 skips it, finds `(3,-59,-6)` (same tree, different y-level) which is not in TREE_CLAIMS, and claims it too. Both then chop the same tree. Fixed: after BFS collects the full tree, ALL logs in the result are added to `TREE_CLAIMS`. `claimedTreeLog: BlockPos` replaced with `claimedTreeLogs: Set<BlockPos>`. `releaseTreeClaim()` removes every log in the set.

- **Multiple lumberjacks targeted the same tree simultaneously (original)** — No claim system existed; all lumberjacks in the same LUMBER zone would scan in identical order and pick the same first log. Fixed: added a static server-side `TREE_CLAIMS: Map<BlockPos, UUID>` in `LumberjackWorkerEntity`. When a lumberjack finds a tree in `handleFindingLog()`, it claims the BFS-root log position; other lumberjacks skip claimed logs in the scan (continue instead of break outer). The claim is held until `handleFindingLog()` is called again for the next tree (released at entry), or on death. With one tree and two lumberjacks: LJ1 claims it, LJ2 finds no unclaimed log, goes IDLE; when LJ1 finishes and finds the next tree, LJ2 picks up at the start of the next cycle.

---

## Phase 8 Lumberjack Fixes
*Fixed: 2026-06-05*

### Bug Fixes

- **Lumberjack kept walking to destroyed deposit chest position** — `handleWalkingToChest()` sets `targetChest` once and navigates to it, but never checked whether `depositChestPos` was cleared by `scanForChests()` when the chest was broken. Worker would walk to the empty spot indefinitely. Fixed: added a `depositChestPos == null` guard after the initial null check; stops navigation, clears `targetChest`, transitions to `WAITING_FOR_DEPOSIT_CHEST`. Same fix as the Miner and Sorter.

- **Lumberjack spammed "Waiting — carrying N item(s), no deposit chest" every tick** — `handleWaitingForDepositChest()` logged unconditionally on every state-machine call (~4x/second). Fixed: added `noDepositChestLogged` flag (same pattern as `noZoneWarningLogged` / `noLogFoundLogged`); message fires once when waiting begins, resets when a chest is found.

---

## Phase 8 Codebase Cleanup & Balance
*Fixed: 2026-06-07*

### Bug Fixes

- **Stale `NODE_CLAIMS` and `TREE_CLAIMS` across world loads** — Both static claim maps persisted across world unload/reload within the same JVM session. If a miner or lumberjack died while holding a claim, the next world load would still have that entry, causing the first available node or tree to be permanently blacklisted until server restart. Fixed: added `MinerWorkerEntity.clearNodeClaims()` and `LumberjackWorkerEntity.clearTreeClaims()` static methods; both called from `VillageLabor.onServerStarting()` alongside `resetWorkerNumbers()`.

- **`ZoneAssignmentTool` pending selections leaked across world loads** — `pendingCorner1/2/type` are static maps keyed by player UUID. If a player set Corner 1 in one world, left, loaded a new world, and right-clicked a worker, the zone assignment would use the corner from the previous world's coordinates. Fixed: added `ZoneAssignmentTool.clearPendingSelections()` and called it from `VillageLabor.onServerStarting()`.

- **`WorkerNeedsHelper.damageAxe()` dead code** — The method existed in the helper but was never called; lumberjack uses its own `damageHeldAxe()` in `LumberjackWorkerEntity`. Removed to reduce confusion.

- **MDK template leftovers in `VillageLabor.java`** — `EXAMPLE_BLOCK`, `EXAMPLE_BLOCK_ITEM`, `EXAMPLE_ITEM`, `EXAMPLE_TAB`, `CREATIVE_MODE_TABS` and their associated unused imports (`BuiltInRegistries`, `Registries`, `Component`, `BlockItem`, `CreativeModeTab`, `Block`, `DeferredBlock`) were still present from the MDK starting template. Removed all template-only code and imports; mod entry-point is now clean with only used declarations.

- **Two miners both mining the same node after world reload** — `NODE_CLAIMS` is cleared by `onServerStarting()` before entities deserialize. A miner in `MINING_NODE` restored its `targetNode` from NBT but its claim entry was gone. A second miner scanning for nodes saw the node as unclaimed and claimed it, then both mined the same block. Fixed: `readAdditionalSaveData()` now re-registers the node claim in `NODE_CLAIMS` when `targetNode`, `currentResourceType`, and a node-active state (`MINING_NODE` or `WALKING_TO_NODE`) are all restored from NBT.

- **Miner and Lumberjack kept walking to destroyed target after detection** — `handleWalkingToNode()` and `handleWalkingToLog()` correctly detected when the target block was removed mid-walk (and transitioned to re-search), but neither called `getNavigation().stop()`. The pathfinder kept the old destination active and the entity continued walking to the empty spot before the new state's navigation overrode it. Fixed: `getNavigation().stop()` added immediately before the state transition in both handlers.

- **`WorkerZone.sameAs()` now compares bounding boxes instead of raw corners** — Assigning the same zone with corners in reverse order (C2→C1 instead of C1→C2) produced a different `corner1`/`corner2` pair, causing `sameAs()` to return `false` and incorrectly triggering `onZoneChanged()`. Fixed: `sameAs()` now compares `minX/maxX/minY/maxY/minZ/maxZ()` (the normalised bounding box), which is identical regardless of corner assignment order.

- **Zone change with carried items now deposits first** — `MinerWorkerEntity.onZoneChanged()` and `LumberjackWorkerEntity.onZoneChanged()` previously always reset to `IDLE`, stranding any items already in `carriedItems` indefinitely if the new zone had no nodes. Fixed: if `carriedItems` is non-empty when zone changes, state transitions to `WALKING_TO_CHEST` to deposit first; only resets to `IDLE` if inventory is empty. Also added `chestWalkLastPos = null` and `chestWalkStuckTicks = 0` resets to both override methods, preventing stale stuck-detection state from a prior deposit walk.

- **Unused `VillageLabor.BLOCKS` DeferredRegister removed** — A `DeferredRegister.Blocks` field and its `register(modEventBus)` call were declared in `VillageLabor.java` but never used to register any block; all blocks go through `ModBlocks.BLOCKS`. Removed the empty register to eliminate a redundant event bus subscription.

- **MDK template comment fixed** — `VillageLabor.java` line 60 still referenced "ExampleMod" in a comment. Updated to "VillageLabor".

- **Lumberjack and Miner scanned only the intersection of zone AABB and worker proximity radius** — Both `handleFindingLog()` (Lumberjack) and `handleFindingResourceNode()` (Miner) computed search bounds using `Math.max(origin - RANGE, zone.min)` / `Math.min(origin + RANGE, zone.max)`. This clipped the scan to a 20-block-around-the-worker bubble even if the zone extended further, so logs and nodes at the far end of a large zone were invisible. Fixed: removed the `origin`-based clamping entirely; both methods now iterate the full zone AABB directly. The now-unused `LOG_SEARCH_RANGE_H/UP/DN` and `NODE_SEARCH_RANGE` constants were also removed.

- **POC Worker removed** — `PocWorkerEntity.java` deleted; all references removed from `ModEntities`, `VillageLabor` (spawn egg field, `addCreative`, `registerAttributes`), `VillageLaborClient` (renderer + registration), `en_us.json`. The `examplemod` MDK assets folder also deleted. `PocWorkerEntity.java` kept as the sole legacy file for historical reference in the documentation.

- **Examplemod MDK asset folder deleted** — `src/main/resources/assets/examplemod/` contained only MDK template lang keys with no relevance to Village Labor.

### Changes

- **Per-resource mining duration** — `MINE_TICKS` flat constant replaced with per-resource values encoded directly on the `ResourceType` enum as a `mineTickDuration` field (`getMineTickDuration()`). Each cycle has two phases: mine phase (mineTickDuration ticks) + collect phase (2 ticks fixed overhead from `MIN_COLLECT_WAIT`). Values are set so the TOTAL cycle matches the target: Stone ≈0.75s (mine=0), Coal 1.0s (mine=2), Copper 1.0s (mine=2), Iron 3.0s (mine=10), Gold 5.0s (mine=18). `MinerWorkerEntity.handleMiningNode()` now reads `currentResourceType.getMineTickDuration()` instead of the removed constant.

- **Crash on world load — `currentResourceType` null in `MINING_NODE`** — `currentResourceType` was not persisted to NBT. If the world was saved while a miner was mid-mining, it reloaded in `MINING_NODE` with a null resource type and immediately crashed with `NullPointerException`. Fixed: `currentResourceType` now saved as `"ResourceType"` string in NBT and restored on load. Added fallback: if resource type is still null after load (old save data), any node-related state (`MINING_NODE`, `WALKING_TO_NODE`, `FINDING_RESOURCE_NODE`) resets to `IDLE`. Added null guard at the top of `handleMiningNode()` as a secondary safety net.

- **Zone reassignment mid-work now resets worker to IDLE** — Previously, assigning a new zone to an active Miner or Lumberjack had no effect on their current task: miners kept walking to/mining the old node, lumberjacks kept chopping the old tree, and claim entries were never released. Added a `protected onZoneChanged()` hook to `BaseWorkerEntity`, called from `assignZone()` whenever the new zone differs from the current one. `MinerWorkerEntity` overrides it to call `releaseNodeClaim()`, clear `targetNode`/`currentResourceType`/`mineTicksElapsed`, stop navigation, and reset to `IDLE`. `LumberjackWorkerEntity` overrides it to call `releaseTreeClaim()`, clear `targetLog`/`targetChest`/`treeLogQueue`/`blacklistedLogs`, stop navigation, and reset to `IDLE`. Sorter has no spatial claims and needs no override. Added `WorkerZone.sameAs(WorkerZone)` to detect actual zone changes vs re-assigning the same zone (which is a no-op for the hook).

---

## Phase 8 Sorter Polish
*Fixed: 2026-06-09*

### New Features

- **SorterStation destruction unassigns the sorter** — When the `SorterStationBlock` is broken, the sorter immediately detects it via `perTickLogic()` and calls `unassignStation("station block destroyed")`: clears `sorterStationPos`, all cached chest positions, `destChests`, `toDeliver`, stops navigation, transitions to `IDLE`. Added private `unassignStation(String reason)` helper to centralise the teardown.

- **Shift + right-click any worker to unassign** — `BaseWorkerEntity.mobInteract()` now checks `player.isShiftKeyDown()` first (before ZAT and empty-hand paths). If shift is held, calls `resetAssignment(player)`: for Lumberjack/Miner triggers `onZoneChanged()` (releases claim, deposits carrying items first if any, then waits IDLE for new zone) then clears `assignedZone`. If deposit chest is gone after reset, worker enters `WAITING_FOR_DEPOSIT_CHEST`; when new zone is assigned `onZoneChanged()` fires again → `WALKING_TO_CHEST` → finds chest in new zone → deposits → IDLE. Sorter overrides `resetAssignment()`: if `toDeliver` is empty → `unassignStation()` immediately; if items remain → sets `pendingUnassign = true`, finishes delivering the batch, then `handlePolling()` calls `unassignStation()`. `unassignStation()` preserves `toDeliver` — items are NOT lost; when a new station is assigned and destination chests are rediscovered, `handlePolling()` delivers them first via `advanceToNextCategory()`.

- **`WAITING_FOR_DEPOSIT_CHEST` shows meaningful status** — `BaseWorkerEntity.displayState()` now returns `"Carrying items — waiting for deposit chest"` instead of the raw state name when state is `WAITING_FOR_DEPOSIT_CHEST`.

- **Radius boundary feedback in `SorterStationBlock`** — `increaseRadius()` and `decreaseRadius()` now return `boolean` (true = changed, false = already at boundary). `useWithoutItem` checks the return value: if at boundary, sends a red chat message ("Minimum/Maximum radius reached (X blocks)") instead of the normal yellow radius message. Previously the server logged a WARN (invisible to the player in-game) and the chat still showed the unchanged radius, giving no in-game indication that the limit was hit.

### Bug Fixes

- **`POLLING_DEPOSIT` displayed confusingly in the status screen** — After sorting a batch, the sorter returned to `POLLING_DEPOSIT` but the status screen showed that internal state name, which looks like the sorter is mid-job rather than idle. Added `protected String displayState()` hook to `BaseWorkerEntity` (default: `state.name()`). `SorterWorkerEntity` overrides it to return `"IDLE"` when `state == WorkerState.POLLING_DEPOSIT`, so the screen shows `IDLE` between jobs.

- **Full-chest oscillation spam on partial destination chest** — When a destination chest had leftover slots for a different item type (e.g., one stone slot free, but 26 cobblestone slots full), `isFull()` returned false (not all slots at max), so `handleRestingFullChest()` immediately resumed depositing, `insert()` got a leftover again, and the sorter oscillated every state-machine tick (~4×/second). The `fullChestLogged` flag suppressed the per-tick logging but not the oscillation itself. Root fix: added `hasSpaceFor(ItemStack)` to `DestinationChestBlockEntity` — checks if any slot is empty or has a partial stack of the same item. `handleRestingFullChest()` now waits until `destBe.hasSpaceFor(batch.get(0))` instead of `!destBe.isFull()`, so the sorter only resumes when the specific pending item can actually be inserted.

- **Ghost sorter sphere rendered in new worlds** — `SorterStationBlockEntity.VISIBLE_STATIONS` is a `static LinkedHashSet` on the client side. When a new world was loaded in the same JVM session, the set was never cleared, so stations from the prior world remained in it and the sphere rendered at their positions in the new world. Fixed by adding a `LevelEvent.Unload` handler to `SorterSphereRenderer` that calls `VISIBLE_STATIONS.clear()` when the client-side level unloads.

- **Shift+right-click sorter with ZAT triggered "Sorter uses a SorterStation" error instead of unassigning** — `SorterWorkerEntity.mobInteract()` checked for the ZAT before calling `super.mobInteract()`, so the sneak-check in the base class never ran when the player was holding the ZAT. Fixed by adding an early `if (player.isShiftKeyDown()) return super.mobInteract(player, hand)` guard at the top of the ZAT check, so shift+right-click always reaches the base class reset path regardless of held item.

- **Sorter deferred unassign even when not carrying items (pre-collection shift+right-click)** — Two bugs combined: (1) `toDeliver.isEmpty()` always returned `false` because the map is initialized with 4 category keys (all pointing to empty lists); (2) even with a correct emptiness check, leftover undeliverable batches from previous cycles (e.g., no STONE chest) would wrongly trigger "will unassign after delivering." The fix replaces the emptiness check with a state-based gate: only defer unassign if the sorter is in `WALKING_TO_DESTINATION`, `DEPOSITING_SORTED`, or `RESTING_FULL_CHEST` AND actually has items in those lists. All other states (POLLING_DEPOSIT, WALKING_TO_DEPOSIT, TAKING_FROM_DEPOSIT, RESTING_NEEDS_*, etc.) trigger immediate unassign.

- **Sorter kept working after station block was broken** — `scanForChests()` runs before `perTickLogic()` every tick. When the station block was broken, `scanForChests()` Phase 3 reached its station-validity check (`if !(getBlockEntity(sorterStationPos) instanceof SorterStationBlockEntity)`), set `sorterStationPos = null`, and returned. By the time `perTickLogic()` ran its station-destruction guard (`if sorterStationPos != null`), the value was already null, so the guard was false and `unassignStation()` was never called. `destChests` and `depositChestPos` remained populated, and the FSM kept cycling through WALKING_TO_DEPOSIT / WALKING_TO_DESTINATION indefinitely. Fixed by replacing `sorterStationPos = null; return;` in Phase 3 with `unassignStation("station block destroyed"); return;`, so all cached state is always fully cleared the moment the broken station is detected.

- **Workers unassigned on any shift+right-click instead of ZAT+shift only** — `BaseWorkerEntity.mobInteract()` had a bare `if (player.isShiftKeyDown()) resetAssignment()` at the top, triggering unassign regardless of held item. Fixed by removing the standalone sneak check and placing `resetAssignment()` inside the ZAT branch with a `player.isShiftKeyDown()` guard, so unassign only fires when the player is holding the ZAT and shift+right-clicking. `SorterWorkerEntity.mobInteract()` updated to match: the `if (isShiftKeyDown()) return super` guard moved inside the ZAT block.

- **SorterStation ZAT interactions swapped to match expected UX** — Previously ZAT+right-click toggled the sphere and ZAT+sneak+right-click selected the station for assignment. Swapped in `ZoneAssignmentTool.onRightClickBlock()`: ZAT+right-click now selects the station, ZAT+shift+right-click now toggles the sphere. Updated the error message in `SorterWorkerEntity.mobInteract()` ("sneak + ZAT on a SorterStation block" → "ZAT on a SorterStation block") to match.

---

## Phase 7 — Sorter Worker
*Completed: 2026-06-03*

### New Features

- **`DestinationCategory` enum** — Four sort categories: WOOD, STONE, ORES, MISC. Implements `StringRepresentable` for blockstate/NBT serialization. Has `next()` helper for cycling (sneak + right-click on DestinationChestBlock).

- **`DestinationChestBlock`** — Container block (extends `AbstractWorkerChestBlock`) with a `CATEGORY` EnumProperty blockstate. Sneak + right-click cycles category and notifies the player. Regular right-click opens the 27-slot inventory GUI. Default category: WOOD. Registered in Building Blocks creative tab.

- **`DestinationChestBlockEntity`** — 27-slot container for sorted items. Includes `isFull()` helper (returns true when all slots are at max stack size) and `insert(ItemStack)` helper (merges into existing stacks first, then fills empty slots, returns leftover).

- **`SorterWorkerEntity`** — Full sorter worker extending `BaseWorkerEntity`. No tool required (`hasRequiredTool()` always returns true). Accepted zone type: STORAGE (zone not required for V1 operation). FSM:
  - `POLLING_DEPOSIT` — polls every 20 ticks; transitions to `WALKING_TO_DEPOSIT` when DepositChest has items.
  - `WALKING_TO_DEPOSIT` — navigates to DepositChest; arrives within 2 blocks → `TAKING_FROM_DEPOSIT`.
  - `TAKING_FROM_DEPOSIT` — scans DepositChest, takes only items with a known destination (uncategorizable items stay in the chest), classifies into per-category batches → `WALKING_TO_DESTINATION`.
  - `WALKING_TO_DESTINATION` — picks next non-empty category batch, navigates to that DestinationChest.
  - `DEPOSITING_SORTED` — deposits current batch via `DestinationChestBlockEntity.insert()`; if chest fills mid-batch → `RESTING_FULL_CHEST`; if more categories pending → `WALKING_TO_DESTINATION`; else → `POLLING_DEPOSIT`.
  - `RESTING_FULL_CHEST` — waits until destination chest has space.
  - Auto-discovers all 4 DestinationChests within 20-block range; rescans if any disappear.
  - Destination chest positions persisted via NBT; carry state resets on reload.
  - Right-click status shows item stacks being carried and which destination categories have been found.

- **V1 item classification** in `SorterWorkerEntity.classify()`:
  - WOOD: `ItemTags.LOGS`, `ItemTags.PLANKS`, `ItemTags.SAPLINGS`
  - ORES: coal tag, ore block tags, raw metals (raw_iron/gold/copper), smelted ingots, gems (diamond, emerald, redstone, lapis, quartz, amethyst_shard), netherite_scrap
  - STONE: cobblestone, stone, gravel, dirt, sand, red_sand, sandstone, red_sandstone, cobbled_deepslate, deepslate, blackstone, netherrack, basalt, andesite, diorite, granite, tuff, calcite
  - MISC: catch-all for everything else

- **`WorkerState` additions** — Five new states for the sorter: `POLLING_DEPOSIT`, `WALKING_TO_DEPOSIT`, `TAKING_FROM_DEPOSIT`, `WALKING_TO_DESTINATION`, `DEPOSITING_SORTED`.

- **Sorter spawn egg** — `sorter_spawn_egg` registered in Spawn Eggs creative tab.

- **Sorter renderer** — `SorterRenderer` inner class in `VillageLaborClient`, using `VillagerModel` + `VillagerRenderState` with a distinct custom skin (`village_labor:textures/entity/sorter.png`).

### Bug Fixes

- **Sorter silently dropped carried items when revisiting deposit chest** — `handleTakingFromDeposit()` cleared ALL `toDeliver` batches at the start of every visit, including batches from categories whose destination was temporarily unavailable (e.g., WOOD logs held while only STONE dest existed). Every deposit visit wiped those stranded items. Fixed: removed the blanket clear; items already in `toDeliver` are preserved and newly taken items are merged in. Switching from `total` to `newlyTaken` counter keeps the log accurate.

- **Sorter walked to deposit even when no items inside could be routed to any known destination** — `handlePolling()` only checked `depositHasItems()`, so it would walk to the deposit and take 0 items whenever no matching destination existed (e.g., cobblestone in deposit, only WOOD destination). Fixed: added `depositHasRoutableItems()` helper that peeks at deposit contents and checks if any item's classified category is in `destChests`. Walking now only starts when ≥1 routable item exists. Logs once via `noRoutableLogged` guard when waiting due to no match.

- **Sorter kept walking toward destroyed destination chest instead of stopping** — When the destination chest was removed while the sorter was in `WALKING_TO_DESTINATION`, the state was set to `POLLING_DEPOSIT` but `getNavigation().stop()` was never called, so the pathfinder AI continued walking to the old position. Fixed: added `getNavigation().stop()` before transitioning to `POLLING_DEPOSIT` when no valid destination is found. "Return to deposit" was rejected as it would cause item loss (`handleTakingFromDeposit` clears `toDeliver` on arrival).

- **Sorter walked to deposit chest and logged "Took 0 stacks" every second when no destinations registered** — When the deposit chest contained items but no destination chest was found yet, `handlePolling()` still walked to the chest, `handleTakingFromDeposit()` classified all items as having no destination and took 0 stacks, then immediately polled again. Fixed: (1) `handlePolling()` now skips the walk when `destChests` is empty and logs once via `noDestLogged` guard; (2) `handleTakingFromDeposit()` adds a `took0Logged` guard so the "Took 0 stacks" message fires once and silences until a successful take.

- **Sorter deposited items to wrong category chest after category change** — `scanForDestinationChests()` had an early exit before the invalidation loop, so changing a chest's category (sneak+right-click) was never detected and the old mapping stayed forever. Fixed: invalidation now runs first every tick, also checking that the blockstate category still matches the stored key.

- **Sorter got stuck after destination chest destroyed mid-carry** — After the destination chest was removed, the sorter went to `POLLING_DEPOSIT` with items still in `toDeliver`, but `handlePolling()` only checked the deposit chest (which was empty) and never re-checked `toDeliver`. Fixed: `handlePolling()` now calls `advanceToNextCategory()` first; if there are pending items with a known destination, it immediately transitions to `WALKING_TO_DESTINATION` without waiting for the deposit chest.

- **Sorter took 5 seconds between deposit-chest polls** — `POLL_INTERVAL = 20` incremented once per state-machine tick (`TICK_RATE = 5` game ticks), giving an effective interval of 100 game ticks (5 s). Fixed: reduced to `POLL_INTERVAL = 4` (20 game ticks ≈ 1 s). Also, `onNeedsSatisfied()` now pre-sets `pollTick = POLL_INTERVAL` so the first check after activation is immediate.

- **Sorter stood still after taking items from DepositChest** — `handleWalkToDeposit()` started navigation once in `handlePolling()` but never repeated it; `handleWalkToDestination()` never started navigation at all. Fixed: both walk handlers now call `getNavigation().moveTo(...)` every tick in the else branch, matching the lumberjack chest-walk pattern. One-shot nav calls removed.

- **Sorter did not drop carried items on death** — `toDeliver` items are in a plain Java map, not an equipment/inventory slot, so they were silently lost on death. Fixed: `die()` override iterates all category batches and spawns `ItemEntity` instances at the sorter's position for each carried stack.

- **Right-click status showed "3 stacks" instead of actual item names** — `appendWorkerStatus()` only counted the number of ItemStack objects. Fixed: now prints each category as a header (`[WOOD]`, `[ORES]`, etc.) followed by each stack with its count and display name (e.g. `4x Oak Log`). Shows "Carrying: nothing" when hands are empty.

- **Destination Chest GUI always showed "Destination Chest" regardless of category** — `getDefaultName()` returned a static string. Fixed: reads `CATEGORY` from the block's current blockstate via `level.getBlockState(getBlockPos())` and appends it in brackets (e.g. `Destination Chest [WOOD]`). Falls back to the translatable key if level is unavailable.

- **`spawnAtLocation(ItemStack)` compile error** — API changed in NeoForge 26.1.2: `spawnAtLocation` requires `ServerLevel` as first arg. Fixed: replaced with direct `ItemEntity` construction and `level().addFreshEntity()`.

---

> Developer reference: every addition, fix, and design decision per phase.
> Use this to avoid re-introducing known bugs and to trace when each feature was built.

---

## Phase 6 — Zone System
*Completed: 2026-06-02*

### New Features

- **`ZoneType` enum** — Five zone types: LUMBER, MINING, EXCAVATION, BUILD, STORAGE. Implements `StringRepresentable` for NBT serialization. Each type has a `next()` helper for cycling.

- **`ZoneMarkerBlock`** — A solid lime-green block with a `ZONE_TYPE` blockstate property (default: LUMBER). Empty-hand right-click cycles the zone type and notifies the player. All five zone types share the same visual model. Registered in `ModBlocks`, placed in Building Blocks creative tab. Drops itself on break.

- **`ZoneAssignmentTool`** — Non-stackable item (looks like a blaze rod). Workflow:
  1. Right-click first `ZoneMarkerBlock` → records corner 1 + zone type, messages player.
  2. Right-click second `ZoneMarkerBlock` → records corner 2, messages player to right-click a worker.
  3. Right-click any worker entity → assigns the `WorkerZone` to that worker, clears pending corners.
  - If both corners are already recorded and you click a third marker, corner 1 resets.
  - Per-player state stored in static server-side maps (keyed by player UUID). Not persisted across server restart — just pick the corners again.
  - Placed in Tools creative tab.

- **`WorkerZone` updated** — Added `ZoneType type` field to the constructor. `save()`/`load()` persist the zone type under key `"type"` in the same `"Zone"` NBT child. Old zone saves without a type default to LUMBER on load.

- **`BaseWorkerEntity.assignZone(WorkerZone)`** — Public method that sets `assignedZone` and logs the assignment.

- **Zone info in right-click status** — Right-clicking any worker now shows zone info: type + min/max corners, or "None (idle until assigned)" if no zone is set.

- **Zone Assignment Tool intercept in `mobInteract()`** — Right-clicking a worker while holding the Zone Assignment Tool triggers assignment instead of opening the status display.

- **Zone required for Lumberjack** — `handleFindingLog()` now returns to IDLE immediately if `assignedZone == null`, with log: `[Lumberjack] No zone assigned — going IDLE.` The zone-free fallback search range has been removed.

---

### Bug Fixes

- **Zone Assignment Tool in wrong creative tab** — Used `CreativeModeTabs.TOOLS` which does not exist in this NeoForge version. Fixed: changed to `CreativeModeTabs.TOOLS_AND_UTILITIES`. Zone Marker stays in Building Blocks; tool now correctly appears in Tools & Utilities.

- **Zone Assignment Tool had no effect when right-clicking Zone Marker** — `Item.useOn()` was not intercepting the right-click before `ZoneMarkerBlock.useWithoutItem()` ran (block interaction was taking priority). Fixed: replaced `useOn()` with a `@EventBusSubscriber` / `@SubscribeEvent` handler on `PlayerInteractEvent.RightClickBlock`. The event fires before any block or item interaction, and `event.setCanceled(true)` prevents the zone-type cycling from also triggering.

- **Build failure: `EventBusSubscriber.Bus.GAME` does not exist** — `Bus` enum / `bus()` method not present on `@EventBusSubscriber` in this NeoForge version. Fixed: removed the `bus` parameter entirely. The annotation without `bus` registers on the correct event bus for `PlayerInteractEvent`.

- **Terminal flooded with "All needs met" and "No zone assigned" every second** — Both messages were logged on every state-machine cycle (every 5 ticks ≈ 4×/second) because the worker loops IDLE → CHECKING_NEEDS → FINDING_LOG → IDLE continuously. Fixed: `needsMetLogged` flag in `BaseWorkerEntity` silences "All needs met" after the first print; resets whenever the worker enters a resting state so the message fires again after each recovery. `noZoneWarningLogged` flag in `LumberjackWorkerEntity` silences "No zone assigned" after the first print; resets when a zone is actually assigned.

- **"No log found — going IDLE." spammed every second when zone is empty** — Same one-shot log pattern missing. Fixed: added `noLogFoundLogged` flag; silences the message after the first print, resets when a log is found so the message fires again if the zone empties out again.

- **BFS collected logs outside zone bounds** — `bfsCollectLogs()` followed connected logs without checking zone containment. A single log inside the zone could pull the entire connected tree including logs outside the zone. Fixed: added `assignedZone.contains(neighbor)` check to the BFS neighbor expansion. Only logs within the zone bounds are added to the queue.

- **Mismatched zone corners could be silently accepted** — Setting Corner 2 to a different zone type (e.g., Corner 1 = LUMBER, Corner 2 = MINING) was accepted without complaint; the zone type from Corner 1 was silently used. Fixed: `onRightClickBlock()` now compares Corner 2's type against Corner 1's stored type and rejects the assignment with a red chat error and terminal warning if they differ. Corner 1 is preserved so the player can pick a matching marker.

- **Zone Assignment Tool: right-click air to reset selection** — Added `@SubscribeEvent` on `PlayerInteractEvent.RightClickItem`. Clears pending corners and sends a yellow confirmation. `InteractionResultHolder` does not exist in this NeoForge version so `Item.use()` was not usable.

- **Reset fired immediately after setting Corner 1** — `RightClickItem` fires as a NeoForge fallback whenever `RightClickBlock` is canceled (`event.setCanceled(true)`), so setting a corner instantly triggered the reset. Fixed: `onRightClickItem` now calls `player.pick(5.0, 1.0f, false)` and returns early if the player is looking at a block (`HitResult.Type.BLOCK`), ignoring the false-positive event.

- **"Zone selection is already empty" shown after assigning zone to worker** — `RightClickItem` also fires as a fallback after entity interaction. By then `tryAssignZone()` has already cleared pending corners, so the handler hit the "nothing to reset" branch and displayed the message. Fixed: removed the "nothing to reset" message entirely — when nothing is pending the handler returns silently. This cleanly swallows all false-positive `RightClickItem` calls (from block clicks, entity clicks, etc.) while still showing the yellow reset message when there actually is something to clear.

- **Wrong zone type could be assigned to a worker** — A MINING zone could be assigned to the Lumberjack, which would silently accept it and still chop wood in the zone. Fixed: added abstract `getAcceptedZoneType()` to `BaseWorkerEntity`; `LumberjackWorkerEntity` returns `ZoneType.LUMBER`. `tryAssignZone()` compares zone type against the worker's accepted type and rejects with a red chat error and terminal warning on mismatch. Pending corners are preserved so the player can try a different worker.

- **Worker consumed food while idle/unassigned** — `ticksSinceLastFood` was incrementing every server tick regardless of worker state, causing food to be consumed even when the worker had no zone and was doing nothing. Fixed: the food timer now only advances when `isInActiveWorkState()` returns true (any state other than IDLE, CHECKING_NEEDS, RESTING_*, SLEEPING, FLEEING). The timer **pauses** when the worker goes idle and **resumes** from the same value when work begins — it never resets mid-cycle.

---

## Phase 5 — Lumberjack Worker
*Completed: 2026-06-02*

### New Features

- **`BaseWorkerEntity`** — Abstract base class all future workers extend. Handles: periodic tick loop (every 20 ticks), salary + food timers, chest scanning (WorkerChest / SalaryChest / DepositChest), needs state routing, zone field, NBT persistence, right-click inspection hook.

- **`LumberjackWorkerEntity`** — Full lumberjack extending `BaseWorkerEntity`. Replaces the monolithic `PocWorkerEntity` for logging work.

- **`WorkerZone`** — Data class (two `BlockPos` corners, `contains()`, min/max helpers, NBT save/load). Zone-aware log search: if a zone is assigned, the lumberjack clamps its scan to that box. Zone assignment mechanism comes in Phase 6.

- **26-neighbor BFS tree detection** — When a log is found, BFS flood-fills all orthogonally AND diagonally connected logs (full 3×3×3 neighborhood). Handles acacia branches, which connect one block sideways + one block up simultaneously. Capped at 64 logs per tree.

- **Full tree chopping in one trip** — Entire tree is queued from BFS. Worker chops log by log, collecting drops after each, depositing only when the full queue is empty. No round-trips mid-tree.

- **Session-persistent blacklist** — Logs the worker cannot reach after `MAX_STUCK_CYCLES` (3 attempts) are blacklisted for the session. Blacklist is checked during the initial scan AND during BFS traversal, so blacklisted blocks are invisible to both discovery and connectivity. Blacklist resets on entity respawn/world reload.

- **Leaf-clearing stuck detection** — If the worker's position doesn't change for 3 consecutive state-machine ticks (3 seconds) while navigating to a log, it silently destroys all leaf blocks within a 3-block radius and resets pathfinding.

- **Extended break reach** — Worker can break logs beyond the standard 3-block radius:
  - *Upward:* within ±2.5 XZ and up to 10 blocks above (handles floating tree tops)
  - *Downward:* within ±2.0 XZ and up to 3 blocks below (vanilla safe-fall threshold — no fall damage)

- **Two-phase item collection** (`COLLECTING_DROP`):
  - *Phase A — close scan:* ±5 XZ, -12 to +12 Y. Waits up to 2 seconds for a falling item to land before escalating.
  - *Phase B — chase:* Wide scan (±20 XZ, ±20 Y). If item is found within safe height (≤3 blocks below), worker navigates toward it for up to 3 seconds. If item fell more than 3 blocks below (unsafe to follow), logs a warning and advances.

- **Worker physically carries axe** — Axe is transferred from WorkerChest into the worker's own inventory (`heldAxe` field). The axe is visually held in the worker's main hand (`setItemInHand`). Food consumption remains a remote chest check; only the tool mechanic is physical.

- **`FETCHING_AXE` state** — Worker walks to WorkerChest and takes the axe. If the chest has no axe, enters `RESTING_NEEDS_TOOL`. If a spare becomes available while resting, transitions to `FETCHING_AXE` via `canResumeAfterToolMissing()`.

- **Axe durability logging** — Each chop logs: `Broke log at X — N in tree | Axe: 230/250.`

- **Axe-breaks mid-chop recovery** — When the axe durability hits zero during a chop: (1) the dropped log item is always collected first, (2) if carrying items, deposits them, (3) then fetches a replacement axe from the chest. Worker never abandons the current chop's drop.

- **Deposit chest stuck warning** — If the worker's position doesn't change for 3 consecutive ticks while navigating to the deposit chest, logs: `Cannot reach deposit chest at [pos] — still trying.` State is preserved; worker keeps attempting.

- **Right-click inspection** — Player right-clicks worker with empty main hand → chat displays:
  ```
  ── Lumberjack Worker ──
  State: FINDING_LOG
  Tool: Iron Axe (230/250 durability)
  Carrying: 12 log(s)
  ```
  Implemented in `BaseWorkerEntity` via `mobInteract()` + `appendWorkerStatus()` hook. All future worker types get this for free by overriding `appendWorkerStatus`.

---

### Bug Fixes

- **Worker stuck on leaf obstruction** — Leaves blocking the path caused permanent stuck state. Fixed: stuck detection triggers leaf-clearing + navigation reset.

- **Worker only cut one log per tree** — After each log, worker deposited and restarted. Fixed: BFS pre-collects the full tree queue; worker stays in the tree until it's done.

- **Floating tree tops unreachable** — After the trunk was chopped, floating logs were outside the old 3-block break reach and the pathfinder couldn't navigate to mid-air positions. Fixed: extended upward reach (10 blocks) + navigation targets ground position below floating logs.

- **Log search Y range too small** — Original scan was ±3 Y, missing floating logs and sunken terrain. Fixed: expanded to -10 / +20 Y.

- **Acacia branches not detected as connected** — Acacia logs connect diagonally; 6-directional BFS missed them. Fixed: 26-neighbor BFS.

- **Blacklist cleared between cycles** — Unreachable logs were re-detected and re-attempted every cycle, causing infinite loops. Fixed: blacklist is session-persistent (no clear between cycles). Blacklisted positions are also excluded from BFS traversal, preventing connected logs from pulling the blacklisted block back into the queue.

- **Item not collected after high log chop** — Items from logs broken with extended reach (6-9 blocks above ground) fell below the close-scan window before collection fired. Fixed: close-scan AABB extended to -12 Y below worker; 2-second wait timer added.

- **Item drifted off platform edge** — Dropped items drifted sideways off platforms and landed outside the collection AABB. Fixed: Phase B chase behavior navigates toward the item for up to 3 seconds; gives up if item fell more than 3 blocks below (unsafe).

- **Worker couldn't detect or break logs below** — Downward Y detection was only 3 blocks; no extended reach existed for below. Fixed: detection expanded to 10 blocks down; downward break reach added (3 blocks below, 2.0 XZ tolerance = safe-fall zone).

- **Axe durability tracked remotely in chest** — Violated the "physically visible" design constraint. Fixed: axe physically carried; durability tracked on the item in the worker's hand.

- **Dropped log abandoned when axe breaks** — If the axe broke on a chop, the drop was skipped. Fixed: worker always enters `COLLECTING_DROP` before handling the broken-axe condition.

- **Worker stuck while returning to deposit chest** — Leaves blocking the path home caused the worker to freeze mid-return while carrying items. Fixed: after 3 seconds of no movement, the worker clears nearby leaves and resets navigation. If still stuck, it logs every 3 seconds and keeps retrying until it reaches the chest.

---

### Known Limitations (deferred)

- **Axe not visually rendered in hand** — `setItemInHand()` correctly stores the axe in the entity's equipment slot and the durability system works, but `VillagerModel` / `VillagerRenderState` have no `ItemInHandLayer`. Vanilla villagers never render held items. Fix requires switching the renderer to `HumanoidModel` + `HumanoidRenderState` + adding `ItemInHandLayer`. Deferred to Phase 11 renderer overhaul.
  > **⚠ REJECTED / CHANGED:** Switching to `HumanoidModel` was attempted but rejected — workers must keep the villager body shape. The original fix path is no longer valid. If item-in-hand rendering is needed in Phase 11, it requires a custom render layer on top of `VillagerModel`, not a model swap.
- **Line-of-sight for breaking** — Worker can break logs through solid blocks (no raycasting). Deferred to Phase 11 polish. Would require `Level.clip()` ray cast from worker's eye to target block, with a transparency whitelist (leaves, glass, fences).
- **Item persistence** — `carriedItems` and `treeLogQueue` are not saved across world reloads. Worker resets to IDLE on reload. Full persistence deferred to Phase 10.
- **Zone assignment UI** — `WorkerZone` data class exists; `assignedZone` is always `null` until Phase 6 implements `ZoneMarkerBlock` + `ZoneAssignmentTool`.
- **Session-only blacklist** — Blacklist resets on reload. If a log is structurally unreachable, it will be re-attempted once per session. Acceptable for Phase 5.

---

## Phase 4 — Worker Needs System
*Completed: prior session*

### New Features
- Food consumption (bread, carrot, baked potato, cooked beef/pork, pumpkin pie, golden carrot) from WorkerChest every ~30 seconds.
- Salary consumption (emerald) from SalaryChest every 2 Minecraft days (48,000 ticks).
- `RESTING_NEEDS_FOOD`, `RESTING_NEEDS_TOOL`, `RESTING_NEEDS_SALARY` states.
- `WorkerNeedsHelper` — static utility for checking and consuming needs from chest block entities.

---

## Phase 3 — Core Storage Blocks
*Completed: prior session*

### New Features
- `WorkerChestBlock` + `WorkerChestBlockEntity` — holds food and tools for workers.
- `SalaryChestBlock` + `SalaryChestBlockEntity` — holds emerald salary pool.
- `DepositChestBlock` + `DepositChestBlockEntity` — shared drop-off point for all gatherers.
- All three chests have functional 27-slot inventories openable by right-click.
- Block models, blockstates, item models, loot tables, and lang entries for all three.

---

## Phase 2 — POC Worker Entity
*Completed: prior session*

### New Features
- `PocWorkerEntity` — proof-of-concept lumberjack with 13-state machine: IDLE → check needs → find log → walk → break → collect drop → walk to chest → deposit. Chest scanning (20-block radius). NBT persistence for state, timers, chest positions. Rendered using vanilla villager model.
- `WorkerState` enum — canonical state list.
- `ModEntities` — deferred entity registration pattern established.
- `VillageLaborClient` — client-side entity renderer registration.

---

## Phase 1 — Mod Identity
*Completed: prior session*

### New Features
- Replaced `examplemod` namespace with `village_labor` throughout.
- `VillageLabor` main class — mod ID, logger, deferred registers for blocks/items/tabs.
- `neoforge.mods.toml` configured for NeoForge 26.1.2.66-beta, Minecraft 26.1.2.

---

## Phase 0 — Environment Setup
*Completed: prior session*

### New Features
- Java 25, IntelliJ IDEA, NeoForge MDK 26.1.2 configured.
- Gradle build verified. `runClient` launches correctly.
