package com.villagelabor.mod;

import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

public enum ResourceType implements StringRepresentable {
    // mineTicks: mine phase only. Total cycle = mineTicks + 2 (collect wait) ticks × 0.25s each.
    IRON  ("Iron",   Items.RAW_IRON,   10),  // 10+2 = 12 ticks = 3.0s total
    COAL  ("Coal",   Items.COAL,        2),  //  2+2 =  4 ticks = 1.0s total
    COPPER("Copper", Items.RAW_COPPER,  2),  //  2+2 =  4 ticks = 1.0s total
    GOLD  ("Gold",   Items.RAW_GOLD,   18),  // 18+2 = 20 ticks = 5.0s total
    STONE ("Stone",  Items.COBBLESTONE, 0);  //  0+2 ≈  3 ticks ≈ 0.75s total (fastest achievable)

    private final String displayName;
    private final Item   drop;
    private final int    mineTickDuration;

    ResourceType(String displayName, Item drop, int mineTickDuration) {
        this.displayName      = displayName;
        this.drop             = drop;
        this.mineTickDuration = mineTickDuration;
    }

    public Item getDrop()              { return drop; }
    public String getDisplayName()     { return displayName; }
    public int getMineTickDuration()   { return mineTickDuration; }

    @Override
    public String getSerializedName() { return name().toLowerCase(); }

    public ResourceType next() {
        ResourceType[] values = values();
        return values[(ordinal() + 1) % values.length];
    }
}
