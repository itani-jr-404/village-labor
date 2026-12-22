package com.villagelabor.mod;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

import java.util.Set;

public class ModBlockEntities {

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITY_TYPES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, VillageLabor.MODID);

    public static final Supplier<BlockEntityType<WorkerChestBlockEntity>> WORKER_CHEST_BE =
            BLOCK_ENTITY_TYPES.register("worker_chest_be",
                    () -> new BlockEntityType<>(
                            WorkerChestBlockEntity::new,
                            Set.of(ModBlocks.WORKER_CHEST.get())
                    ));

    public static final Supplier<BlockEntityType<SalaryChestBlockEntity>> SALARY_CHEST_BE =
            BLOCK_ENTITY_TYPES.register("salary_chest_be",
                    () -> new BlockEntityType<>(
                            SalaryChestBlockEntity::new,
                            Set.of(ModBlocks.SALARY_CHEST.get())
                    ));

    public static final Supplier<BlockEntityType<DepositChestBlockEntity>> DEPOSIT_CHEST_BE =
            BLOCK_ENTITY_TYPES.register("deposit_chest_be",
                    () -> new BlockEntityType<>(
                            DepositChestBlockEntity::new,
                            Set.of(ModBlocks.DEPOSIT_CHEST.get())
                    ));

    public static final Supplier<BlockEntityType<DestinationChestBlockEntity>> DESTINATION_CHEST_BE =
            BLOCK_ENTITY_TYPES.register("destination_chest_be",
                    () -> new BlockEntityType<>(
                            DestinationChestBlockEntity::new,
                            Set.of(ModBlocks.DESTINATION_CHEST.get())
                    ));

    public static final Supplier<BlockEntityType<SorterStationBlockEntity>> SORTER_STATION_BE =
            BLOCK_ENTITY_TYPES.register("sorter_station_be",
                    () -> new BlockEntityType<>(
                            SorterStationBlockEntity::new,
                            Set.of(ModBlocks.SORTER_STATION.get())
                    ));

    public static void register(IEventBus eventBus) {
        BLOCK_ENTITY_TYPES.register(eventBus);
    }
}