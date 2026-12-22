package com.villagelabor.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record TravellerActionPayload(
        ActionType actionType,
        String name,
        BlockPos pos,
        int index
) implements CustomPacketPayload {

    public enum ActionType { ADD_WAYPOINT, REMOVE_WAYPOINT, TELEPORT, REGISTER_TRAVELLER, TELEPORT_TO_TRAVELLER, BUY_TOKEN, CLOSE_GUI }

    public static final Type<TravellerActionPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(VillageLabor.MODID, "traveller_action"));

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }

    public static final StreamCodec<RegistryFriendlyByteBuf, TravellerActionPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeVarInt(p.actionType().ordinal());
                        buf.writeUtf(p.name());
                        buf.writeLong(p.pos().asLong());
                        buf.writeVarInt(p.index());
                    },
                    buf -> new TravellerActionPayload(
                            ActionType.values()[buf.readVarInt()],
                            buf.readUtf(),
                            BlockPos.of(buf.readLong()),
                            buf.readVarInt()
                    )
            );
}
