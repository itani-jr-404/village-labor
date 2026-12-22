package com.villagelabor.mod;

public enum WorkerState {
    // ── Base states (all workers) ──────────────────────────────────────────
    IDLE,
    CHECKING_NEEDS,
    RESTING_NEEDS_FOOD,
    RESTING_NEEDS_TOOL,
    RESTING_NEEDS_SALARY,
    RESTING_FULL_CHEST,
    SLEEPING,
    FLEEING_FROM_DANGER,

    // ── Lumberjack states ──────────────────────────────────────────────────
    FETCHING_AXE,          // walking to WorkerChest to physically pick up an axe
    FINDING_LOG,
    WALKING_TO_LOG,
    BREAKING_LOG,
    COLLECTING_DROP,

    WALKING_TO_CHEST,
    DEPOSITING,
    WAITING_FOR_DEPOSIT_CHEST,

    // ── Sorter states ──────────────────────────────────────────────────────
    POLLING_DEPOSIT,       // idle poll: check if DepositChest has items
    WALKING_TO_DEPOSIT,    // navigating to DepositChest
    TAKING_FROM_DEPOSIT,   // at DepositChest, pulling and classifying items
    WALKING_TO_DESTINATION,// navigating to a DestinationChest
    DEPOSITING_SORTED,     // at DestinationChest, depositing the current category batch

    // ── Miner states ───────────────────────────────────────────────────────
    FETCHING_PICKAXE,      // walking to WorkerChest to physically pick up a pickaxe
    FINDING_RESOURCE_NODE, // scanning zone for ResourceNode blocks
    WALKING_TO_NODE,       // navigating to target ResourceNode
    MINING_NODE,           // mining the node: consuming durability and collecting items

    // ── Forester states ────────────────────────────────────────────────────
    SCANNING_FOR_SAPLING_DROPS, // companion mode: scan zone for dropped sapling item entities
    COLLECTING_SAPLING_DROP,    // companion mode: walk to and collect a sapling item entity
    SCANNING_FOR_BYPRODUCTS,    // companion mode: scan zone for dropped stick/apple item entities
    COLLECTING_BYPRODUCT_DROP,  // companion mode: walk to and collect a stick/apple item entity
    FETCHING_FORESTER_SUPPLIES, // walk to WorkerChest to take saplings and bonemeal
    FINDING_PLANT_SPOT,         // scan zone for empty ground with clearance and spacing
    WALKING_TO_PLANT_SPOT,      // navigate to chosen planting spot
    PLANTING_SAPLING,           // place sapling block at spot
    APPLYING_BONEMEAL,          // apply bonemeal to the planted sapling (optional, up to N times)
    DEPOSITING_BYPRODUCTS,      // walk to SharedDepositChest to deposit collected sticks and apples
}