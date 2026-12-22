package com.villagelabor.mod;

import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

// The value here should match an entry in the META-INF/neoforge.mods.toml file
@Mod(VillageLabor.MODID)
public class VillageLabor {
    // Define mod id in a common place for everything to reference
    public static final String MODID = "village_labor";
    // Directly reference a slf4j logger
    public static final Logger LOGGER = LogUtils.getLogger();
    // Spawn eggs only — all blocks and block entities are registered through ModBlocks/ModBlockEntities
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);

    public static final DeferredItem<net.minecraft.world.item.SpawnEggItem> LUMBERJACK_SPAWN_EGG =
            ITEMS.registerItem("lumberjack_spawn_egg",
                    properties -> new net.minecraft.world.item.SpawnEggItem(
                            properties.spawnEgg(ModEntities.LUMBERJACK.get())
                    ));

    public static final DeferredItem<net.minecraft.world.item.SpawnEggItem> SORTER_SPAWN_EGG =
            ITEMS.registerItem("sorter_spawn_egg",
                    properties -> new net.minecraft.world.item.SpawnEggItem(
                            properties.spawnEgg(ModEntities.SORTER.get())
                    ));

    public static final DeferredItem<net.minecraft.world.item.SpawnEggItem> MINER_SPAWN_EGG =
            ITEMS.registerItem("miner_spawn_egg",
                    properties -> new net.minecraft.world.item.SpawnEggItem(
                            properties.spawnEgg(ModEntities.MINER.get())
                    ));

    public static final DeferredItem<net.minecraft.world.item.SpawnEggItem> FORESTER_SPAWN_EGG =
            ITEMS.registerItem("forester_spawn_egg",
                    properties -> new net.minecraft.world.item.SpawnEggItem(
                            properties.spawnEgg(ModEntities.FORESTER.get())
                    ));

    public static final DeferredItem<TravellerTokenItem> TRAVELLER_TOKEN =
            ITEMS.registerItem("traveller_token",
                    properties -> new TravellerTokenItem(properties.stacksTo(1)));

    public static final DeferredItem<net.minecraft.world.item.SpawnEggItem> TRAVELLER_SPAWN_EGG =
            ITEMS.registerItem("traveller_spawn_egg",
                    properties -> new net.minecraft.world.item.SpawnEggItem(
                            properties.spawnEgg(ModEntities.TRAVELLER.get())
                    ));

    public static final DeferredItem<net.minecraft.world.item.SpawnEggItem> AGENT_SPAWN_EGG =
            ITEMS.registerItem("agent_spawn_egg",
                    properties -> new net.minecraft.world.item.SpawnEggItem(
                            properties.spawnEgg(ModEntities.AGENT.get())
                    ));

    public VillageLabor(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener(this::registerAttributes);
        modEventBus.addListener(this::registerPayloads);

        ITEMS.register(modEventBus);
        ModEntities.register(modEventBus);
        ModBlocks.register(modEventBus);
        ModBlockEntities.register(modEventBus);

        // Register ourselves for server and other game events we are interested in.
        // Note that this is necessary if and only if we want *this* class (VillageLabor) to respond directly to events.
        // Do not add this line if there are no @SubscribeEvent-annotated functions in this class, like onServerStarting() below.
        NeoForge.EVENT_BUS.register(this);

        // Register the item to a creative tab
        modEventBus.addListener(this::addCreative);

        // Register our mod's ModConfigSpec so that FML can create and load the config file for us
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        LOGGER.info("HELLO FROM COMMON SETUP");
    }

    private void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.insertAfter(
                    new ItemStack(Items.CHEST),
                    new ItemStack(ModBlocks.WORKER_CHEST_ITEM.get()),
                    CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
            );
            event.insertAfter(
                    new ItemStack(ModBlocks.WORKER_CHEST_ITEM.get()),
                    new ItemStack(ModBlocks.SALARY_CHEST_ITEM.get()),
                    CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
            );
            event.insertAfter(
                    new ItemStack(ModBlocks.SALARY_CHEST_ITEM.get()),
                    new ItemStack(ModBlocks.DEPOSIT_CHEST_ITEM.get()),
                    CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
            );
            event.insertAfter(
                    new ItemStack(ModBlocks.DEPOSIT_CHEST_ITEM.get()),
                    new ItemStack(ModBlocks.DESTINATION_CHEST_ITEM.get()),
                    CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
            );
            event.accept(ModBlocks.ZONE_MARKER_ITEM.get());
            event.accept(ModBlocks.SORTER_STATION_ITEM.get());
            event.accept(ModBlocks.RESOURCE_NODE_ITEM.get());
        }
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(ModBlocks.ZONE_ASSIGNMENT_TOOL.get());
            event.accept(TRAVELLER_TOKEN.get());
        }
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.insertAfter(
                    new ItemStack(Items.VILLAGER_SPAWN_EGG),
                    new ItemStack(LUMBERJACK_SPAWN_EGG.get()),
                    CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
            );
            event.insertAfter(
                    new ItemStack(LUMBERJACK_SPAWN_EGG.get()),
                    new ItemStack(MINER_SPAWN_EGG.get()),
                    CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
            );
            event.insertAfter(
                    new ItemStack(MINER_SPAWN_EGG.get()),
                    new ItemStack(SORTER_SPAWN_EGG.get()),
                    CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
            );
            event.insertAfter(
                    new ItemStack(SORTER_SPAWN_EGG.get()),
                    new ItemStack(FORESTER_SPAWN_EGG.get()),
                    CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
            );
            event.insertAfter(
                    new ItemStack(FORESTER_SPAWN_EGG.get()),
                    new ItemStack(TRAVELLER_SPAWN_EGG.get()),
                    CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
            );
            event.insertAfter(
                    new ItemStack(TRAVELLER_SPAWN_EGG.get()),
                    new ItemStack(AGENT_SPAWN_EGG.get()),
                    CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS
            );
        }
    }

    // You can use SubscribeEvent and let the Event Bus discover methods to call
    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        LOGGER.info("HELLO from server starting");
        // Clear all session-static registries so entities reload cleanly from NBT.
        // Prevents stale entries leaking across world loads in the same JVM session.
        BaseWorkerEntity.resetWorkerNumbers();
        MinerWorkerEntity.clearNodeClaims();
        LumberjackWorkerEntity.clearTreeClaims();
        ZoneAssignmentTool.clearPendingSelections();
    }

    private void registerAttributes(net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent event) {
        event.put(ModEntities.LUMBERJACK.get(), BaseWorkerEntity.createAttributes().build());
        event.put(ModEntities.SORTER.get(),     BaseWorkerEntity.createAttributes().build());
        event.put(ModEntities.MINER.get(),      BaseWorkerEntity.createAttributes().build());
        event.put(ModEntities.FORESTER.get(),   BaseWorkerEntity.createAttributes().build());
        event.put(ModEntities.TRAVELLER.get(),  TravellerEntity.createAttributes().build());
        event.put(ModEntities.AGENT.get(),      AgentEntity.createAttributes().build());
    }

    private void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(
                OpenTravellerGuiPayload.TYPE,
                OpenTravellerGuiPayload.STREAM_CODEC,
                (payload, ctx) -> VillageLaborClient.handleOpenTravellerGui(payload, ctx));
        registrar.playToServer(
                TravellerActionPayload.TYPE,
                TravellerActionPayload.STREAM_CODEC,
                TravellerActionHandler::handle);
        registrar.playToClient(
                AgentTradeMarkerPayload.TYPE,
                AgentTradeMarkerPayload.STREAM_CODEC,
                (payload, ctx) -> VillageLaborClient.handleAgentTradeMarker(payload, ctx));
    }
}
