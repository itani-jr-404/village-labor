# Adding a New Worker Type

This guide walks through adding a fully functional new worker (e.g., Sorter, Miner) that integrates with the shared infrastructure. Follow each step in order.

---

## Step 1: Add states to WorkerState.java

Open `WorkerState.java` and add a section for your new worker's states:

```java
// ── Sorter states ──────────────────────────────────────────────────────
CHECKING_DEPOSIT,
TAKING_FROM_DEPOSIT,
WALKING_TO_DESTINATION,
DEPOSITING_SORTED,
```

Use the existing naming convention: `VERB_NOUN` or `VERB_ING_NOUN`. Keep base states (IDLE, CHECKING_NEEDS, RESTING_*) in the base section — do not add them again.

---

## Step 2: Create the entity class

Create `SorterWorkerEntity.java` in `com.villagelabor.mod`:

```java
package com.villagelabor.mod;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.Level;

public class SorterWorkerEntity extends BaseWorkerEntity {

    public SorterWorkerEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
    }

    // ── Required overrides ────────────────────────────────────────────────

    @Override
    protected String getWorkerTypeName() {
        return "Sorter";  // pure type name; getJobName() in base returns "Sorter 1", "Sorter 2", etc.
    }

    @Override
    protected boolean hasRequiredTool() {
        return true;  // Sorter needs no tool
    }

    @Override
    protected void onNeedsSatisfied() {
        state = WorkerState.CHECKING_DEPOSIT;
    }

    @Override
    protected void handleJobTick(WorkerState currentState) {
        switch (currentState) {
            case CHECKING_DEPOSIT       -> handleCheckingDeposit();
            case TAKING_FROM_DEPOSIT    -> handleTakingFromDeposit();
            case WALKING_TO_DESTINATION -> handleWalkingToDestination();
            case DEPOSITING_SORTED      -> handleDepositingSorted();
            default                     -> state = WorkerState.IDLE;
        }
    }

    // ── State handlers ────────────────────────────────────────────────────

    private void handleCheckingDeposit() {
        // TODO: check if SharedDepositChest has items
    }

    private void handleTakingFromDeposit() {
        // TODO: take items from SharedDepositChest
    }

    private void handleWalkingToDestination() {
        // TODO: navigate to destination chest
    }

    private void handleDepositingSorted() {
        // TODO: deposit into destination chest
    }

    // ── Optional: right-click status ──────────────────────────────────────

    @Override
    protected void appendWorkerStatus(Player player) {
        // Add carrying / sorting info here
    }

    // ── Optional: NBT if you have extra fields ────────────────────────────

    @Override
    public void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        // save your extra fields here
    }

    @Override
    public void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        // load your extra fields here
    }
}
```

---

## Step 3: Register the entity in ModEntities.java

```java
public static final Supplier<EntityType<SorterWorkerEntity>> SORTER =
        ENTITY_TYPES.registerEntityType("sorter", SorterWorkerEntity::new, MobCategory.MISC);
```

---

## Step 4: Register attributes in VillageLabor.java

In the `registerAttributes()` method:

```java
private void registerAttributes(net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent event) {
    event.put(ModEntities.POC_WORKER.get(), PocWorkerEntity.createAttributes().build());
    event.put(ModEntities.LUMBERJACK.get(), BaseWorkerEntity.createAttributes().build());
    event.put(ModEntities.SORTER.get(), BaseWorkerEntity.createAttributes().build());  // add this
}
```

If the worker needs different attributes (higher health, different speed), create a static `createAttributes()` in your class and use that instead.

---

## Step 5: Register the renderer in VillageLaborClient.java

Add to `registerRenderers()`:

```java
event.registerEntityRenderer(
        ModEntities.SORTER.get(),
        SorterRenderer::new
);
```

Add the renderer inner class (same as `LumberjackRenderer`, just different entity type):

```java
public static class SorterRenderer
        extends MobRenderer<SorterWorkerEntity, VillagerRenderState, VillagerModel> {

    private static final Identifier SORTER_TEXTURE =
            Identifier.withDefaultNamespace("textures/entity/villager/villager.png");

    public SorterRenderer(EntityRendererProvider.Context context) {
        super(context, new VillagerModel(context.bakeLayer(ModelLayers.VILLAGER)), 0.5f);
    }

    @Override public VillagerRenderState createRenderState() { return new VillagerRenderState(); }

    @Override
    public Identifier getTextureLocation(VillagerRenderState state) { return SORTER_TEXTURE; }
}
```

---

## Step 6: Add a spawn egg in VillageLabor.java

```java
public static final DeferredItem<net.minecraft.world.item.SpawnEggItem> SORTER_SPAWN_EGG =
        ITEMS.registerItem("sorter_spawn_egg",
                properties -> new net.minecraft.world.item.SpawnEggItem(
                        properties.spawnEgg(ModEntities.SORTER.get())
                ));
```

And in `addCreative()`:

```java
if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
    event.accept(POC_WORKER_SPAWN_EGG);
    event.accept(LUMBERJACK_SPAWN_EGG);
    event.accept(SORTER_SPAWN_EGG);  // add this
}
```

---

## Step 7: Add language keys

In `src/main/resources/assets/village_labor/lang/en_us.json`:

```json
"entity.village_labor.sorter": "Sorter",
"item.village_labor.sorter_spawn_egg": "Sorter Spawn Egg"
```

---

## Notes on Phase 10 base-class features

**Floating status display** — `BaseWorkerEntity.tick()` automatically syncs `DATA_STATUS_TEXT` to the client 4×/second using `displayState()` and your `getJobName()`. No override required unless you want custom status text.

**Sleep / flee** — Both behaviors are wired in `BaseWorkerEntity`. They interrupt any state, save it to `StateBeforeSleep`/`StateBeforeFlee`, and restore it on resume. No per-worker override needed.

**Held tool rendering** — `CrossedArmsItemLayer` is registered once in `VillageLaborClient`; it reads `getMainHandItem()` automatically. Mirror your tool into the main-hand slot in your state handlers (see `LumberjackWorkerEntity` as reference).

---

## Step 8: Verify

1. `./gradlew build` — no compile errors
2. `./gradlew runClient` — mod loads, no crash
3. Spawn egg appears in creative Spawn Eggs tab
4. Spawn the entity — it appears and right-click shows status message
5. Place the three chests — worker transitions through CHECKING_NEEDS

---

## Checklist

- [ ] States added to `WorkerState.java`
- [ ] Entity class created extending `BaseWorkerEntity`
- [ ] All 4 abstract methods implemented (`getWorkerTypeName`, `hasRequiredTool`, `onNeedsSatisfied`, `handleJobTick`)
- [ ] Entity registered in `ModEntities.java`
- [ ] Attributes registered in `VillageLabor.registerAttributes()`
- [ ] Renderer registered in `VillageLaborClient.java`
- [ ] Spawn egg registered in `VillageLabor.java`
- [ ] Spawn egg added to `addCreative()` in `VillageLabor.java`
- [ ] Language keys added to `en_us.json`
- [ ] Compiles and loads without crash
