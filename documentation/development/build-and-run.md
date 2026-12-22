# Build and Run

## Requirements

| Tool | Version |
|---|---|
| Java | 21 (JDK, not JRE) |
| IDE | IntelliJ IDEA (recommended) |
| Build system | Gradle 9.2.1 (included via wrapper) |
| NeoForge | 26.1.2.71 |
| Minecraft | 26.1.2 |

Do **not** use Java 21 or earlier — the project targets Java 25 language features. The active platform is NeoForge **26.1.2.71** (official release) / MC **26.1.2**. Do **not** change these versions without verifying API compatibility across all source files.

---

## First-Time Setup

1. Open the project root in IntelliJ IDEA (`File → Open` → select the `MDK-26.1.2-NeoGradle-main` folder)
2. Wait for Gradle sync to complete (downloads NeoForge deobf sources — several GB, takes a few minutes first time)
3. If prompted, set JDK to Java 25

---

## Build

```
./gradlew build
```

Output: `build/libs/village_labor-<version>.jar`

The `build.gradle` excludes BlockBench files (`.bbmodel`) and datagen caches from the JAR automatically.

---

## Run Configurations

| Config | Command | Purpose |
|---|---|---|
| Client | `./gradlew runClient` | Launches Minecraft client with mod loaded |
| Server | `./gradlew runServer` | Headless server (no GUI) |
| Game test | `./gradlew runGameTestServer` | Automated game test framework |
| Client data | `./gradlew runClientData` | Data generation (JSON assets) |

In IntelliJ, these appear as run configurations after the first Gradle sync.

---

## Testing in-game (Client)

1. `./gradlew runClient` or use IntelliJ run config
2. Create a new Creative world (or use an existing test world)
3. Required setup:
   - Open creative inventory → **Spawn Eggs** → drag **Lumberjack Spawn Egg** to hotbar
   - Open creative inventory → **Building Blocks** → get Worker Chest, Salary Chest, Deposit Chest
4. Place all three chests within 20 blocks of where you'll spawn the worker
5. Open Worker Chest → add: 1 iron axe + 10 bread
6. Open Salary Chest → add: 10 emeralds
7. Right-click to place Lumberjack Spawn Egg
8. Make sure trees (any log type) are within 20 blocks

---

## Watching Logs

Worker actions are logged at INFO level. To monitor in real-time during a session:

**Windows PowerShell:**
```powershell
Get-Content "run\client\logs\latest.log" -Wait -Tail 50
```

**Or open** `run/client/logs/latest.log` in a text editor with auto-refresh.

Log prefix format: `[Lumberjack] <message>` for Lumberjack, `Worker: <message>` for POC Worker.

---

## Resource File Locations

| Asset type | Path |
|---|---|
| Block models | `src/main/resources/assets/village_labor/models/block/` |
| Item models | `src/main/resources/assets/village_labor/models/item/` |
| Block states | `src/main/resources/assets/village_labor/blockstates/` |
| Item definitions | `src/main/resources/assets/village_labor/items/` |
| Language | `src/main/resources/assets/village_labor/lang/en_us.json` |
| Loot tables | `src/main/resources/data/village_labor/loot_table/blocks/` |
| Mod metadata | `src/main/resources/META-INF/neoforge.mods.toml` |

---

## gradle.properties Key Values

```
minecraft_version=26.1.2
neo_version=26.1.2.71
mod_id=village_labor
mod_group_id=com.villagelabor.mod
mod_name=VillageLabor
```

Do not change `minecraft_version` or `neo_version` without verifying API compatibility across all source files. Target is NeoForge 26.1.2.71 (official release).

---

## Common Issues

**Gradle sync fails with Java version error:**
- Ensure IntelliJ uses JDK 21 (`File → Project Structure → SDK`)
- Also set Gradle JVM to Java 25 (`Settings → Build → Gradle → Gradle JVM`)

**`runClient` crashes on launch:**
- Check `run/client/logs/latest.log` for the cause
- Most common: missing attribute registration — verify `registerAttributes()` in `VillageLabor.java` includes all entity types

**Worker doesn't move:**
- All three chests must be within 20 blocks (XZ), ±4 Y
- Check that Worker Chest has an axe AND food
- Check that Salary Chest has emeralds
- Right-click the worker to see current state
