package com.villagelabor.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.Set;

public class SorterStationBlockEntity extends BlockEntity {

    public static final int MIN_RADIUS     = 10;
    public static final int MAX_RADIUS     = 100;
    public static final int RADIUS_STEP    = 10;
    public static final int DEFAULT_RADIUS = 30;

    // Client-side: stations whose sphere is visible. Populated via handleUpdateTag / onLoad.
    public static final Set<SorterStationBlockEntity> VISIBLE_STATIONS = new LinkedHashSet<>();

    private int     radius     = DEFAULT_RADIUS;
    private boolean showSphere = false;

    public SorterStationBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.SORTER_STATION_BE.get(), pos, state);
    }

    public int     getRadius()    { return radius; }
    public boolean isShowSphere() { return showSphere; }

    public boolean increaseRadius() {
        if (radius >= MAX_RADIUS) return false;
        radius = Math.min(radius + RADIUS_STEP, MAX_RADIUS);
        sync();
        return true;
    }

    public boolean decreaseRadius() {
        if (radius <= MIN_RADIUS) return false;
        radius = Math.max(radius - RADIUS_STEP, MIN_RADIUS);
        sync();
        return true;
    }

    public void toggleSphere() {
        showSphere = !showSphere;
        sync();
        VillageLabor.LOGGER.info("[SorterStation] Sphere visibility: {}", showSphere ? "ON" : "OFF");
    }

    // ── Client sync ───────────────────────────────────────────────────────

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    public @Nullable Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    // Server → client: pack radius + showSphere into a CompoundTag for the update packet.
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Radius",     radius);
        tag.putInt("ShowSphere", showSphere ? 1 : 0);
        return tag;
    }

    // Client: called when the update packet arrives (NeoForge IBlockEntityExtension hook).
    @Override
    public void handleUpdateTag(ValueInput input) {
        radius     = input.getIntOr("Radius",     DEFAULT_RADIUS);
        showSphere = input.getIntOr("ShowSphere", 0) != 0;
        refreshClientVisibility();
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && level.isClientSide()) {
            refreshClientVisibility();
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        VISIBLE_STATIONS.remove(this);
    }

    private void refreshClientVisibility() {
        if (showSphere) VISIBLE_STATIONS.add(this);
        else            VISIBLE_STATIONS.remove(this);
    }

    // ── NBT persistence ───────────────────────────────────────────────────

    @Override
    public void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putInt("Radius",     radius);
        output.putInt("ShowSphere", showSphere ? 1 : 0);
    }

    @Override
    public void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        radius     = input.getIntOr("Radius",     DEFAULT_RADIUS);
        showSphere = input.getIntOr("ShowSphere", 0) != 0;
        // Called both on server load (level may be null) and on client via onDataPacket.
        // onLoad() handles the initial chunk-load case; this handles live update packets.
        if (level != null && level.isClientSide()) {
            refreshClientVisibility();
        }
    }
}
