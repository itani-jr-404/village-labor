package com.villagelabor.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public class WorkerZone {

    public final BlockPos corner1;
    public final BlockPos corner2;
    public final ZoneType type;

    public WorkerZone(BlockPos corner1, BlockPos corner2, ZoneType type) {
        this.corner1 = corner1;
        this.corner2 = corner2;
        this.type    = type;
    }

    public boolean contains(BlockPos pos) {
        int minX = Math.min(corner1.getX(), corner2.getX());
        int maxX = Math.max(corner1.getX(), corner2.getX());
        int minY = Math.min(corner1.getY(), corner2.getY());
        int maxY = Math.max(corner1.getY(), corner2.getY());
        int minZ = Math.min(corner1.getZ(), corner2.getZ());
        int maxZ = Math.max(corner1.getZ(), corner2.getZ());
        return pos.getX() >= minX && pos.getX() <= maxX
                && pos.getY() >= minY && pos.getY() <= maxY
                && pos.getZ() >= minZ && pos.getZ() <= maxZ;
    }

    public int minX() { return Math.min(corner1.getX(), corner2.getX()); }
    public int maxX() { return Math.max(corner1.getX(), corner2.getX()); }
    public int minY() { return Math.min(corner1.getY(), corner2.getY()); }
    public int maxY() { return Math.max(corner1.getY(), corner2.getY()); }
    public int minZ() { return Math.min(corner1.getZ(), corner2.getZ()); }
    public int maxZ() { return Math.max(corner1.getZ(), corner2.getZ()); }

    /** Returns true if this zone covers the same spatial extent as the other zone (order of corners is irrelevant). */
    public boolean sameAs(WorkerZone other) {
        if (other == null) return false;
        if (type != other.type) return false;
        return minX() == other.minX() && maxX() == other.maxX()
            && minY() == other.minY() && maxY() == other.maxY()
            && minZ() == other.minZ() && maxZ() == other.maxZ();
    }

    public void save(ValueOutput output) {
        ValueOutput c1 = output.child("c1");
        c1.putInt("x", corner1.getX());
        c1.putInt("y", corner1.getY());
        c1.putInt("z", corner1.getZ());
        ValueOutput c2 = output.child("c2");
        c2.putInt("x", corner2.getX());
        c2.putInt("y", corner2.getY());
        c2.putInt("z", corner2.getZ());
        output.putString("type", type.getSerializedName());
    }

    public static WorkerZone load(ValueInput input) {
        ValueInput c1 = input.childOrEmpty("c1");
        int x1 = c1.getIntOr("x", Integer.MIN_VALUE);
        if (x1 == Integer.MIN_VALUE) return null;
        BlockPos p1 = new BlockPos(x1, c1.getIntOr("y", 0), c1.getIntOr("z", 0));

        ValueInput c2 = input.childOrEmpty("c2");
        int x2 = c2.getIntOr("x", Integer.MIN_VALUE);
        if (x2 == Integer.MIN_VALUE) return null;
        BlockPos p2 = new BlockPos(x2, c2.getIntOr("y", 0), c2.getIntOr("z", 0));

        String typeStr = input.getStringOr("type", "lumber");
        ZoneType type = ZoneType.LUMBER;
        for (ZoneType t : ZoneType.values()) {
            if (t.getSerializedName().equals(typeStr)) { type = t; break; }
        }

        return new WorkerZone(p1, p2, type);
    }
}
