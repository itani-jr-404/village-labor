# NeoForge API Notes

Documented gotchas and API decisions specific to NeoForge 26.1.2.71 / Minecraft 26.1.2.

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
