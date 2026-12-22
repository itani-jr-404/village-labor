package com.villagelabor.mod;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public class ModEntities {

    public static final DeferredRegister.Entities ENTITY_TYPES =
            DeferredRegister.createEntities(VillageLabor.MODID);

    public static final Supplier<EntityType<LumberjackWorkerEntity>> LUMBERJACK =
            ENTITY_TYPES.registerEntityType("lumberjack", LumberjackWorkerEntity::new, MobCategory.MISC);

    public static final Supplier<EntityType<SorterWorkerEntity>> SORTER =
            ENTITY_TYPES.registerEntityType("sorter", SorterWorkerEntity::new, MobCategory.MISC);

    public static final Supplier<EntityType<MinerWorkerEntity>> MINER =
            ENTITY_TYPES.registerEntityType("miner", MinerWorkerEntity::new, MobCategory.MISC);

    public static final Supplier<EntityType<ForesterWorkerEntity>> FORESTER =
            ENTITY_TYPES.registerEntityType("forester", ForesterWorkerEntity::new, MobCategory.MISC);

    public static final Supplier<EntityType<TravellerEntity>> TRAVELLER =
            ENTITY_TYPES.registerEntityType("traveller", TravellerEntity::new, MobCategory.MISC);

    public static final Supplier<EntityType<AgentEntity>> AGENT =
            ENTITY_TYPES.registerEntityType("agent", AgentEntity::new, MobCategory.MISC);

    public static void register(IEventBus eventBus) {
        ENTITY_TYPES.register(eventBus);
    }
}