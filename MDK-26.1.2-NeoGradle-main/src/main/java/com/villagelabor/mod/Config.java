package com.villagelabor.mod;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Balance parameters for the worker economy, generated as
 * config/village_labor-common.toml on first launch.
 *
 * All defaults match the pre-config hardcoded behaviour — editing the TOML
 * (then restarting the world) is the only way values change.
 */
public class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    // ── Salary ────────────────────────────────────────────────────────────

    public static final ModConfigSpec.IntValue SALARY_INTERVAL_TICKS = BUILDER
            .comment("Game ticks between salary payments of 1 emerald.",
                     "48000 = 2 Minecraft days (default). 24000 = 1 day. 300 = 15 seconds (testing).")
            .defineInRange("salary.intervalTicks", 48000, 20, 10_000_000);

    // ── Food ──────────────────────────────────────────────────────────────

    public static final ModConfigSpec.IntValue FOOD_INTERVAL_TICKS = BUILDER
            .comment("Game ticks of active work between meals (1 food item consumed).",
                     "600 = 30 seconds of physical labor (default). Idle/resting/searching time does not count.")
            .defineInRange("food.intervalTicks", 600, 20, 10_000_000);

    // ── Work ──────────────────────────────────────────────────────────────

    public static final ModConfigSpec.IntValue MINER_CARRY_CAPACITY = BUILDER
            .comment("Items the Miner carries before walking to the deposit chest. Default 16.")
            .defineInRange("work.minerCarryCapacity", 16, 1, 64);

    public static final ModConfigSpec.IntValue MAX_ZONE_SIDE = BUILDER
            .comment("Maximum side length (blocks, per axis) of a worker zone.",
                     "Zone assignment fails with an error message if either marker spacing exceeds this. Default 64.")
            .defineInRange("work.maxZoneSide", 64, 8, 512);

    // ── Forester ──────────────────────────────────────────────────────────

    public static final ModConfigSpec.IntValue FORESTER_CARRY_CAPACITY = BUILDER
            .comment("Max saplings the Forester carries per trip from the WorkerChest. Default 16.")
            .defineInRange("forester.carryCapacity", 16, 1, 64);

    public static final ModConfigSpec.IntValue FORESTER_MAX_BONEMEAL = BUILDER
            .comment("Max bonemeal the Forester carries per trip from the WorkerChest. Default 32.")
            .defineInRange("forester.maxBonemeal", 32, 1, 128);

    public static final ModConfigSpec.IntValue FORESTER_MIN_SPACING = BUILDER
            .comment("Minimum horizontal distance (blocks) between planted saplings. Default 3.")
            .defineInRange("forester.minTreeSpacingBlocks", 3, 1, 16);

    public static final ModConfigSpec.IntValue FORESTER_BONEMEAL_APPLICATIONS = BUILDER
            .comment("Max times bonemeal is applied per sapling before the Forester moves on. Default 6.")
            .defineInRange("forester.bonemealApplications", 6, 1, 32);

    public static final ModConfigSpec.IntValue FORESTER_MIN_CLEARANCE = BUILDER
            .comment("Consecutive air blocks required above soil before the Forester will plant there.",
                     "Set lower (4-5) for short oak zones, higher for tall spruce. Default 10.")
            .defineInRange("forester.minClearanceBlocks", 10, 1, 64);

    // ── Sleep ─────────────────────────────────────────────────────────────

    public static final ModConfigSpec.BooleanValue SLEEP_ENABLED = BUILDER
            .comment("Workers stop working and sleep near their WorkerChest at night. Default true.")
            .define("sleep.enabled", true);

    // ── Flee ──────────────────────────────────────────────────────────────

    public static final ModConfigSpec.BooleanValue FLEE_ENABLED = BUILDER
            .comment("Workers flee from nearby hostile mobs. Default true.")
            .define("flee.enabled", true);

    public static final ModConfigSpec.IntValue FLEE_RADIUS = BUILDER
            .comment("Distance (blocks) at which a worker notices a hostile mob and flees. Default 8.")
            .defineInRange("flee.radius", 8, 2, 32);

    // ── Display ───────────────────────────────────────────────────────────

    public static final ModConfigSpec.BooleanValue FLOATING_STATUS_ENABLED = BUILDER
            .comment("Show the worker's name and current activity as floating text above its head. Default true.")
            .define("display.floatingStatus", true);

    // ── Traveller ─────────────────────────────────────────────────────────

    public static final ModConfigSpec.IntValue TELEPORT_COST_EMERALDS;
    public static final ModConfigSpec.IntValue TOKEN_COST_EMERALDS;
    public static final ModConfigSpec.IntValue SPAWN_CHECK_INTERVAL_TICKS;
    public static final ModConfigSpec.IntValue WANDER_RADIUS;

    static {
        BUILDER.push("traveller");
        TELEPORT_COST_EMERALDS = BUILDER
                .comment("Emerald cost per teleport. Default 2.")
                .defineInRange("teleportCostEmeralds", 2, 1, 64);
        TOKEN_COST_EMERALDS = BUILDER
                .comment("Emerald cost to buy a Traveller's Token. Default 1.")
                .defineInRange("tokenCostEmeralds", 1, 1, 64);
        SPAWN_CHECK_INTERVAL_TICKS = BUILDER
                .comment("Ticks between village Traveller spawn checks (24000 = 1 Minecraft day). Default 24000.")
                .defineInRange("spawnCheckIntervalTicks", 24000, 1200, 96000);
        WANDER_RADIUS = BUILDER
                .comment("Radius in blocks the Traveller wanders from its spawn point. Default 20.")
                .defineInRange("wanderRadius", 20, 8, 256);
        BUILDER.pop();
    }

    // ── Agent ─────────────────────────────────────────────────────────────

    public static final ModConfigSpec.IntValue AGENT_SPAWN_CHECK_INTERVAL_TICKS;
    public static final ModConfigSpec.IntValue AGENT_WANDER_RADIUS;
    public static final ModConfigSpec.IntValue PRICE_LUMBERJACK_SPAWN_EGG;
    public static final ModConfigSpec.IntValue PRICE_MINER_SPAWN_EGG;
    public static final ModConfigSpec.IntValue PRICE_SORTER_SPAWN_EGG;
    public static final ModConfigSpec.IntValue PRICE_FORESTER_SPAWN_EGG;
    public static final ModConfigSpec.IntValue PRICE_TRAVELLER_SPAWN_EGG;
    public static final ModConfigSpec.IntValue PRICE_WORKER_CHEST;
    public static final ModConfigSpec.IntValue PRICE_SALARY_CHEST;
    public static final ModConfigSpec.IntValue PRICE_DEPOSIT_CHEST;
    public static final ModConfigSpec.IntValue PRICE_DESTINATION_CHEST;
    public static final ModConfigSpec.IntValue PRICE_ZONE_MARKER;
    public static final ModConfigSpec.IntValue PRICE_RESOURCE_NODE;
    public static final ModConfigSpec.IntValue PRICE_SORTER_STATION;
    public static final ModConfigSpec.IntValue PRICE_ZONE_ASSIGNMENT_TOOL;

    static {
        BUILDER.push("agent");
        AGENT_SPAWN_CHECK_INTERVAL_TICKS = BUILDER
                .comment("Ticks between village Agent spawn checks (24000 = 1 Minecraft day). Default 24000.")
                .defineInRange("spawnCheckIntervalTicks", 24000, 1200, 96000);
        AGENT_WANDER_RADIUS = BUILDER
                .comment("Radius in blocks the Agent wanders from its spawn point. Default 30.")
                .defineInRange("wanderRadius", 30, 8, 256);
        BUILDER.comment("Emerald prices for each item the Agent sells.").push("price");
        PRICE_LUMBERJACK_SPAWN_EGG = BUILDER.defineInRange("lumberjackSpawnEgg", 3, 1, 64);
        PRICE_MINER_SPAWN_EGG      = BUILDER.defineInRange("minerSpawnEgg", 3, 1, 64);
        PRICE_SORTER_SPAWN_EGG     = BUILDER.defineInRange("sorterSpawnEgg", 3, 1, 64);
        PRICE_FORESTER_SPAWN_EGG   = BUILDER.defineInRange("foresterSpawnEgg", 3, 1, 64);
        PRICE_TRAVELLER_SPAWN_EGG  = BUILDER.defineInRange("travellerSpawnEgg", 3, 1, 64);
        PRICE_WORKER_CHEST         = BUILDER.defineInRange("workerChest", 2, 1, 64);
        PRICE_SALARY_CHEST         = BUILDER.defineInRange("salaryChest", 2, 1, 64);
        PRICE_DEPOSIT_CHEST        = BUILDER.defineInRange("depositChest", 2, 1, 64);
        PRICE_DESTINATION_CHEST    = BUILDER.defineInRange("destinationChest", 2, 1, 64);
        PRICE_ZONE_MARKER          = BUILDER.defineInRange("zoneMarker", 2, 1, 64);
        PRICE_RESOURCE_NODE        = BUILDER.defineInRange("resourceNode", 2, 1, 64);
        PRICE_SORTER_STATION       = BUILDER.defineInRange("sorterStation", 2, 1, 64);
        PRICE_ZONE_ASSIGNMENT_TOOL = BUILDER.defineInRange("zoneAssignmentTool", 1, 1, 64);
        BUILDER.pop();
        BUILDER.pop();
    }

    static final ModConfigSpec SPEC = BUILDER.build();
}
