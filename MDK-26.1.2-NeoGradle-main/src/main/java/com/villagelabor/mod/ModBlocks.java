package com.villagelabor.mod;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModBlocks {

    public static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks(VillageLabor.MODID);

    public static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(VillageLabor.MODID);

    public static final DeferredBlock<WorkerChestBlock> WORKER_CHEST =
            BLOCKS.registerBlock("worker_chest", WorkerChestBlock::new,
                    properties -> properties.strength(2.5f).sound(SoundType.WOOD).noOcclusion());

    public static final DeferredBlock<SalaryChestBlock> SALARY_CHEST =
            BLOCKS.registerBlock("salary_chest", SalaryChestBlock::new,
                    properties -> properties.strength(2.5f).sound(SoundType.WOOD).noOcclusion());

    public static final DeferredBlock<DepositChestBlock> DEPOSIT_CHEST =
            BLOCKS.registerBlock("deposit_chest", DepositChestBlock::new,
                    properties -> properties.strength(2.5f).sound(SoundType.WOOD).noOcclusion());

    public static final DeferredItem<BlockItem> WORKER_CHEST_ITEM =
            ITEMS.registerSimpleBlockItem("worker_chest", WORKER_CHEST);

    public static final DeferredItem<BlockItem> SALARY_CHEST_ITEM =
            ITEMS.registerSimpleBlockItem("salary_chest", SALARY_CHEST);

    public static final DeferredItem<BlockItem> DEPOSIT_CHEST_ITEM =
            ITEMS.registerSimpleBlockItem("deposit_chest", DEPOSIT_CHEST);

    // ── Phase 6: Zone System ──────────────────────────────────────────────

    public static final DeferredBlock<ZoneMarkerBlock> ZONE_MARKER =
            BLOCKS.registerBlock("zone_marker", ZoneMarkerBlock::new,
                    properties -> properties.strength(1.5f).sound(SoundType.STONE));

    public static final DeferredItem<BlockItem> ZONE_MARKER_ITEM =
            ITEMS.registerSimpleBlockItem("zone_marker", ZONE_MARKER);

    public static final DeferredItem<ZoneAssignmentTool> ZONE_ASSIGNMENT_TOOL =
            ITEMS.registerItem("zone_assignment_tool",
                    properties -> new ZoneAssignmentTool(properties.stacksTo(1)));

    // ── Phase 7: Destination Chest ────────────────────────────────────────

    public static final DeferredBlock<DestinationChestBlock> DESTINATION_CHEST =
            BLOCKS.registerBlock("destination_chest", DestinationChestBlock::new,
                    properties -> properties.strength(2.5f).sound(SoundType.WOOD).noOcclusion());

    public static final DeferredItem<BlockItem> DESTINATION_CHEST_ITEM =
            ITEMS.registerSimpleBlockItem("destination_chest", DESTINATION_CHEST);

    // ── Phase 8: Resource Node ─────────────────────────────────────────────

    public static final DeferredBlock<ResourceNodeBlock> RESOURCE_NODE =
            BLOCKS.registerBlock("resource_node", ResourceNodeBlock::new,
                    properties -> properties.strength(3.0f).sound(SoundType.STONE));

    public static final DeferredItem<BlockItem> RESOURCE_NODE_ITEM =
            ITEMS.registerSimpleBlockItem("resource_node", RESOURCE_NODE);

    // ── Phase 8: Sorter Station ───────────────────────────────────────────

    public static final DeferredBlock<SorterStationBlock> SORTER_STATION =
            BLOCKS.registerBlock("sorter_station", SorterStationBlock::new,
                    properties -> properties.strength(2.5f).sound(SoundType.STONE));

    public static final DeferredItem<BlockItem> SORTER_STATION_ITEM =
            ITEMS.registerSimpleBlockItem("sorter_station", SORTER_STATION);

    public static void register(IEventBus eventBus) {
        BLOCKS.register(eventBus);
        ITEMS.register(eventBus);
    }
}