// src/main/java/com/villagelabor/mod/WorkerNeedsHelper.java
package com.villagelabor.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.List;

/**
 * Utility class for checking and consuming worker needs
 * (food, tools, salary) from the linked chest block entities.
 *
 * All methods are static so the entity just calls them with its level + positions.
 */
public class WorkerNeedsHelper {

    // ── Food ──────────────────────────────────────────────────────────────

    /** Returns true if the Worker Chest contains at least one accepted food item. */
    public static boolean hasFood(Level level, BlockPos workerChestPos) {
        WorkerChestBlockEntity be = getWorkerChest(level, workerChestPos);
        if (be == null) return false;
        for (int i = 0; i < be.getContainerSize(); i++) {
            if (isFood(be.getItem(i))) return true;
        }
        return false;
    }

    /**
     * Consumes one food item from the Worker Chest.
     * Returns true if food was found and consumed.
     */
    public static boolean consumeFood(Level level, BlockPos workerChestPos) {
        WorkerChestBlockEntity be = getWorkerChest(level, workerChestPos);
        if (be == null) return false;
        for (int i = 0; i < be.getContainerSize(); i++) {
            ItemStack stack = be.getItem(i);
            if (isFood(stack)) {
                stack.shrink(1);
                be.setItem(i, stack);
                be.setChanged();
                return true;
            }
        }
        return false;
    }

    private static boolean isFood(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return stack.getItem() == Items.BREAD
                || stack.getItem() == Items.CARROT
                || stack.getItem() == Items.BAKED_POTATO
                || stack.getItem() == Items.COOKED_BEEF
                || stack.getItem() == Items.COOKED_PORKCHOP
                || stack.getItem() == Items.PUMPKIN_PIE
                || stack.getItem() == Items.GOLDEN_CARROT;
    }

    // ── Axe (tool for Lumberjack) ─────────────────────────────────────────

    /**
     * Returns true if the Worker Chest has a usable axe
     * (any material, not completely broken).
     */
    public static boolean hasAxe(Level level, BlockPos workerChestPos) {
        WorkerChestBlockEntity be = getWorkerChest(level, workerChestPos);
        if (be == null) return false;
        for (int i = 0; i < be.getContainerSize(); i++) {
            if (isAxe(be.getItem(i))) return true;
        }
        return false;
    }

    public static boolean isAxe(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return stack.getItem() == Items.WOODEN_AXE
                || stack.getItem() == Items.STONE_AXE
                || stack.getItem() == Items.COPPER_AXE
                || stack.getItem() == Items.IRON_AXE
                || stack.getItem() == Items.GOLDEN_AXE
                || stack.getItem() == Items.DIAMOND_AXE
                || stack.getItem() == Items.NETHERITE_AXE;
    }

    // ── Pickaxe (tool for Miner) ──────────────────────────────────────────

    /** Returns true if the Worker Chest has a usable pickaxe (any material, not broken). */
    public static boolean hasPickaxe(Level level, BlockPos workerChestPos) {
        WorkerChestBlockEntity be = getWorkerChest(level, workerChestPos);
        if (be == null) return false;
        for (int i = 0; i < be.getContainerSize(); i++) {
            if (isPickaxe(be.getItem(i))) return true;
        }
        return false;
    }

    /**
     * Removes the first pickaxe found from the Worker Chest and returns it.
     * Returns empty if no pickaxe is present.
     */
    public static ItemStack takePickaxeFromChest(Level level, BlockPos workerChestPos) {
        WorkerChestBlockEntity be = getWorkerChest(level, workerChestPos);
        if (be == null) return ItemStack.EMPTY;
        for (int i = 0; i < be.getContainerSize(); i++) {
            ItemStack stack = be.getItem(i);
            if (isPickaxe(stack)) {
                ItemStack taken = stack.copy();
                be.setItem(i, ItemStack.EMPTY);
                be.setChanged();
                return taken;
            }
        }
        return ItemStack.EMPTY;
    }

    public static boolean isPickaxe(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return stack.getItem() == Items.WOODEN_PICKAXE
                || stack.getItem() == Items.STONE_PICKAXE
                || stack.getItem() == Items.COPPER_PICKAXE
                || stack.getItem() == Items.IRON_PICKAXE
                || stack.getItem() == Items.GOLDEN_PICKAXE
                || stack.getItem() == Items.DIAMOND_PICKAXE
                || stack.getItem() == Items.NETHERITE_PICKAXE;
    }

    // ── Salary ────────────────────────────────────────────────────────────

    /**
     * Returns true if the Salary Chest contains at least one emerald.
     */
    public static boolean hasSalary(Level level, BlockPos salaryChestPos) {
        SalaryChestBlockEntity be = getSalaryChest(level, salaryChestPos);
        if (be == null) return false;
        for (int i = 0; i < be.getContainerSize(); i++) {
            if (be.getItem(i).getItem() == Items.EMERALD) return true;
        }
        return false;
    }

    /**
     * Consumes one emerald from the Salary Chest.
     * One emerald = 2 Minecraft days (configurable later).
     * Returns true if salary was found and consumed.
     */
    public static boolean consumeSalary(Level level, BlockPos salaryChestPos) {
        SalaryChestBlockEntity be = getSalaryChest(level, salaryChestPos);
        if (be == null) return false;
        for (int i = 0; i < be.getContainerSize(); i++) {
            ItemStack stack = be.getItem(i);
            if (stack.getItem() == Items.EMERALD) {
                stack.shrink(1);
                be.setItem(i, stack);
                be.setChanged();
                return true;
            }
        }
        return false;
    }

    // ── Saplings & Bonemeal (for Forester) ───────────────────────────────────

    public static boolean isSapling(ItemStack stack) {
        return !stack.isEmpty() && stack.is(ItemTags.SAPLINGS);
    }

    public static boolean isBonemeal(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() == Items.BONE_MEAL;
    }

    /**
     * Takes saplings from the WorkerChest into {@code dest} until {@code dest} total count
     * reaches {@code maxTotal}. Returns the number of sapling items taken.
     */
    public static int takeSaplingsFromChest(Level level, BlockPos pos, List<ItemStack> dest, int maxTotal) {
        WorkerChestBlockEntity be = getWorkerChest(level, pos);
        if (be == null) return 0;
        int current = dest.stream().mapToInt(ItemStack::getCount).sum();
        int taken = 0;
        for (int i = 0; i < be.getContainerSize() && current + taken < maxTotal; i++) {
            ItemStack stack = be.getItem(i);
            if (!isSapling(stack)) continue;
            int canTake = Math.min(stack.getCount(), maxTotal - current - taken);
            dest.add(stack.copyWithCount(canTake));
            stack.shrink(canTake);
            be.setItem(i, stack);
            taken += canTake;
        }
        if (taken > 0) be.setChanged();
        return taken;
    }

    /**
     * Takes up to {@code maxAmount} bonemeal items from the WorkerChest.
     * Returns the number of bonemeal items taken.
     */
    public static int takeBonemealFromChest(Level level, BlockPos pos, int maxAmount) {
        WorkerChestBlockEntity be = getWorkerChest(level, pos);
        if (be == null || maxAmount <= 0) return 0;
        int taken = 0;
        for (int i = 0; i < be.getContainerSize() && taken < maxAmount; i++) {
            ItemStack stack = be.getItem(i);
            if (!isBonemeal(stack)) continue;
            int canTake = Math.min(stack.getCount(), maxAmount - taken);
            stack.shrink(canTake);
            be.setItem(i, stack);
            taken += canTake;
        }
        if (taken > 0) be.setChanged();
        return taken;
    }

    // ── Private helpers ───────────────────────────────────────────────────

    private static WorkerChestBlockEntity getWorkerChest(Level level, BlockPos pos) {
        if (pos == null) return null;
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof WorkerChestBlockEntity wc) return wc;
        return null;
    }

    private static SalaryChestBlockEntity getSalaryChest(Level level, BlockPos pos) {
        if (pos == null) return null;
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof SalaryChestBlockEntity sc) return sc;
        return null;
    }
}