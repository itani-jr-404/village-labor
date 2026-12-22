package com.villagelabor.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@EventBusSubscriber(modid = VillageLabor.MODID)
public class TravellerTokenItem extends Item {

    public TravellerTokenItem(Properties properties) {
        super(properties);
    }

    // Right-clicking the Token item from inventory opens the waypoint menu.
    // Uses NIL UUID (no NPC context), so Register button is hidden.
    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getItemStack().getItem() instanceof TravellerTokenItem)) return;
        if (event.getLevel().isClientSide()) return;

        ServerPlayer player = (ServerPlayer) event.getEntity();
        ServerLevel sl = (ServerLevel) event.getLevel();
        TravellerWaypointData data = TravellerWaypointData.get(sl);

        // Collect all loaded Traveller entities for the LOCATE view
        List<OpenTravellerGuiPayload.LiveTraveller> liveTravellers = new ArrayList<>();
        AABB searchBox = player.getBoundingBox().inflate(1024, 256, 1024);
        for (TravellerEntity tv : sl.getEntitiesOfClass(TravellerEntity.class, searchBox)) {
            liveTravellers.add(new OpenTravellerGuiPayload.LiveTraveller(
                    tv.getUUID(), tv.getDisplayName().getString(), tv.blockPosition()));
        }

        OpenTravellerGuiPayload.sendToClient(player,
                OpenTravellerGuiPayload.Mode.NPC,
                BlockPos.ZERO,
                new UUID(0, 0),
                true, // player has token (they're right-clicking it)
                data.customWaypoints,
                data.travellers,
                liveTravellers);
        event.setCanceled(true);
    }
}
