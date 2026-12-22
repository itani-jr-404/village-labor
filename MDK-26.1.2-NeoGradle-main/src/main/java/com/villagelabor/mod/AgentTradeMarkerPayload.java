package com.villagelabor.mod;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S→C: sent immediately before the Agent's {@code openTradingScreen} call. Flags the
 * client that the NEXT merchant screen to open belongs to the Agent, so the
 * ScreenEvent.Opening hook in {@link VillageLaborClient} swaps the vanilla
 * MerchantScreen for {@link AgentTradeScreen} (same menu, categorized offer list).
 * Both packets travel the same ordered connection, so the marker always arrives first.
 */
public record AgentTradeMarkerPayload() implements CustomPacketPayload {

    public static final Type<AgentTradeMarkerPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(VillageLabor.MODID, "agent_trade_marker"));

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static final StreamCodec<RegistryFriendlyByteBuf, AgentTradeMarkerPayload> STREAM_CODEC =
            StreamCodec.of((buf, p) -> {}, buf -> new AgentTradeMarkerPayload());
}
