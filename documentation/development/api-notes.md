# NeoForge API Notes

Documented gotchas and API decisions specific to NeoForge 26.1.2.71 / Minecraft 26.1.2.
For the MC 26.2 branch (`MC-26.2-Port`), see the section below — future ports start there.

---

## MC 26.2 API Changes (MC-26.2-Port branch)

Every vanilla/NeoForge API that changed between MC 26.1.2 and 26.2 and affected this mod.
All replacements were verified against the decompiled 26.2 sources
(`build/neoForm/neoFormJoined26.2-1/steps/transformSource/outputs.jar`) — grep there first on future ports.

| 26.1.2 API | 26.2 replacement | Affected files |
|---|---|---|
| `SubmitNodeCollector.submitNameTag(PoseStack, Vec3, int, Component, boolean, int, double, CameraRenderState)` | same minus the `double distanceToCameraSq` param | `VillageLaborClient` (×2 — THE 26.2 crash site) |
| `Minecraft.setScreen(s)` / `Minecraft.screen` | `mc.gui.setScreen(s)` / `mc.gui.screen()` — screen management moved into `Gui` (public field) | `VillageLaborClient` |
| `BlockPos.getCenter()` | `Vec3.atCenterOf(pos)` (method removed from `BlockPos`) | `AgentSpawnHandler`, `TravellerSpawnHandler` |
| `BlockTags.SAPLINGS` | `BlockItemTags.SAPLINGS.block()` — vanilla merged paired block/item tags into `net.minecraft.tags.BlockItemTags`; `BlockTags.LOGS` and `ItemTags.SAPLINGS` still exist | `ForesterWorkerEntity` (×3) |
| `EntityType.CAMEL` | `EntityTypes.CAMEL` — entity type constants moved to new `net.minecraft.world.entity.EntityTypes` holder | `TravellerEntity` |

**Behavioral change (no compile error):** `Leashable` in 26.2 plays an audible `LEAD_BREAK` world sound whenever a lead snaps (too-far behavior). The Traveller's silent 60-tick camel re-leash loop became an endless sound loop — fixed with a 3-attempt cap (`releashAttempts` in `TravellerEntity`).

**Toolchain:** 26.2 requires NeoGradle **7.1.38+** (7.1.36's jar-merge tool injects `@OnlyIn` on inner classes, which makes `neoFormPatch` reject 8 hunks). If `neoFormSetup` fails with `zip END header not found`, a truncated Mojang jar got cached — check `~/.gradle/caches/ng_execute/*/server.jar` size against the version manifest and replace it (NeoGradle marks downloads "healthy" without verifying them).

---

## NBT: ValueOutput / ValueInput

NeoForge 26.1.2 uses `ValueOutput` and `ValueInput` instead of the older `CompoundTag` API:

```java
// Save
output.putString("WorkerState", state.name());
output.putInt("SalaryTimer", ticksSinceLastSalaryPay);
ValueOutput child = output.child("WorkerChest");
child.putInt("x", pos.getX());

// Load
state = WorkerState.valueOf(input.getStringOr("WorkerState", "IDLE"));
int x = child.getIntOr("x", Integer.MIN_VALUE);
```

`getStringOr()` and `getIntOr()` take a default value — use `Integer.MIN_VALUE` as sentinel for missing block positions to distinguish "absent" from "zero" (important near world origin).

**Do not** use `CompoundTag` directly — it's not the right API for entity save/load in this version.

---

## ItemStack Serialization

In block entities, use `ItemStack.CODEC` via the ValueOutput API:

```java
// Save
output.store("slot_" + i, ItemStack.CODEC, items.get(i));

// Load
items.set(i, input.read("slot_" + i, ItemStack.CODEC).orElse(ItemStack.EMPTY));
```

This is the correct pattern for NeoForge 26.1.2. Older tutorials using `ItemStack.save(CompoundTag)` will not compile.

---

## Block Tags vs Block References

Use `BlockTags.LOGS` instead of `Blocks.OAK_LOG` for log detection:

```java
// Correct (all wood species)
level().getBlockState(pos).is(BlockTags.LOGS)

// Incorrect (oak only — POC Worker pattern, do not replicate)
level().getBlockState(pos).is(Blocks.OAK_LOG)
```

Similarly, use `ItemTags.LOGS` when checking item drops:
```java
ie.getItem().is(ItemTags.LOGS)
```

---

## Entity Equipment Slot vs Field Storage

**Do not** use `setItemSlot(EquipmentSlot.MAINHAND, axe)` for tools workers carry. Vanilla applies a random 8.5% drop chance to equipped items on death, which would lose the player's axe unpredictably.

Instead, store tools in a dedicated field:
```java
private ItemStack heldAxe = ItemStack.EMPTY;
```

And drop explicitly on death:
```java
@Override
protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean droppedByPlayer) {
    super.dropCustomDeathLoot(level, source, droppedByPlayer);
    if (!heldAxe.isEmpty()) spawnAtLocation(level, heldAxe);
}
```

Phase 11 note: `setItemInHand()` will be re-added alongside a custom `HumanoidModel` renderer for visual correctness, but the drop logic above must remain.

---

## Entity Renderer (Client Side)

Entity renderers must be registered client-side only via `@EventBusSubscriber(Dist.CLIENT)`:

```java
@EventBusSubscriber(modid = VillageLabor.MODID, value = Dist.CLIENT)
public class VillageLaborClient {
    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) { ... }
}
```

Current renderer reuses vanilla `VillagerModel` and `VillagerRenderState`. Phase 11 will replace with `HumanoidModel` / custom render state for proper arm animation and held-item rendering.

---

## PathfinderMob Navigation

Workers use vanilla `PathfinderMob` pathfinding via `this.getNavigation().moveTo(x, y, z, speed)`.

Known behavior:
- `moveTo()` on a Y-position above the worker's head often fails — workers cannot pathfind directly to floating blocks. Clamp the Y target to the worker's current Y for tall trees:
  ```java
  int navY = (targetLog.getY() > workerY) ? workerY : targetLog.getY();
  this.getNavigation().moveTo(targetLog.getX(), navY, targetLog.getZ(), 1.0);
  ```

- Pathfinding can fail silently when leaves obstruct routes. The stuck detection + leaf-clearing system handles this.

- `this.getNavigation().stop()` clears the current path. Call this after clearing leaves to force a fresh pathfinding attempt.

---

## DeferredRegister Pattern

Always use `DeferredRegister.Blocks`, `DeferredRegister.Items`, `DeferredRegister.Entities` (typed variants) rather than the generic `DeferredRegister.create(Registries.BLOCK, ...)` form where possible. They provide cleaner `registerBlock()`, `registerItem()`, `registerEntityType()` helpers.

---

## Block Entity Type Registration

The `BlockEntityType` constructor takes a `Set<Block>` not a `Block[]` in NeoForge 26.1.2:

```java
() -> new BlockEntityType<>(
    WorkerChestBlockEntity::new,
    Set.of(ModBlocks.WORKER_CHEST.get())  // Set.of(), not Block[]
)
```

---

## AbstractWorkerChestBlock Codec Warning

`AbstractWorkerChestBlock.codec()` throws `UnsupportedOperationException`. This is intentional — codec serialization of block state is not needed for these simple chest blocks. NeoForge/Minecraft will complain if this method is not overridden, but the exception is never triggered during normal play.

If future versions require this, implement a proper `MapCodec<WorkerChestBlock>` per the NeoForge documentation for that version.

---

## Do Not Guess API Surface

When upgrading NeoForge versions or implementing a new feature:
1. Check the NeoForge changelog first
2. Check the MDK example code
3. Look at what methods exist on the relevant class via IntelliJ's autocomplete and `Ctrl+Q` (quick doc)
4. Use logs (`VillageLabor.LOGGER.info(...)`) to verify behavior, not assumptions
