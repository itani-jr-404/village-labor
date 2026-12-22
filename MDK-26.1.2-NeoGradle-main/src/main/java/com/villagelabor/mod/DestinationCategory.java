package com.villagelabor.mod;

import net.minecraft.util.StringRepresentable;

public enum DestinationCategory implements StringRepresentable {
    WOOD, STONE, ORES, MISC;

    @Override
    public String getSerializedName() { return name().toLowerCase(); }

    public DestinationCategory next() {
        DestinationCategory[] values = values();
        return values[(ordinal() + 1) % values.length];
    }
}
