package com.villagelabor.mod;

import net.minecraft.util.StringRepresentable;

public enum ZoneType implements StringRepresentable {
    LUMBER, MINING, FORESTRY;

    @Override
    public String getSerializedName() { return name().toLowerCase(); }

    public ZoneType next() {
        ZoneType[] values = values();
        return values[(ordinal() + 1) % values.length];
    }
}
