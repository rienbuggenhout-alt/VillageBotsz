package com.villagebots.village;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Block palette of a village, chosen from the biome it is founded in. */
public enum Style {
    OAK(Blocks.OAK_LOG, Blocks.OAK_PLANKS, Blocks.OAK_PLANKS, Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_SLAB, Blocks.OAK_FENCE, Blocks.OAK_DOOR),
    SPRUCE(Blocks.SPRUCE_LOG, Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_SLAB, Blocks.SPRUCE_FENCE, Blocks.SPRUCE_DOOR),
    BIRCH(Blocks.DARK_OAK_LOG, Blocks.BIRCH_PLANKS, Blocks.BIRCH_PLANKS, Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_SLAB, Blocks.DARK_OAK_FENCE, Blocks.BIRCH_DOOR),
    ACACIA(Blocks.ACACIA_LOG, Blocks.BIRCH_PLANKS, Blocks.ACACIA_PLANKS, Blocks.ACACIA_STAIRS, Blocks.ACACIA_SLAB, Blocks.ACACIA_FENCE, Blocks.ACACIA_DOOR),
    JUNGLE(Blocks.JUNGLE_LOG, Blocks.JUNGLE_PLANKS, Blocks.JUNGLE_PLANKS, Blocks.OAK_STAIRS, Blocks.OAK_SLAB, Blocks.JUNGLE_FENCE, Blocks.JUNGLE_DOOR),
    DESERT(Blocks.STRIPPED_BIRCH_LOG, Blocks.SMOOTH_SANDSTONE, Blocks.BIRCH_PLANKS, Blocks.SANDSTONE_STAIRS, Blocks.SANDSTONE_SLAB, Blocks.BIRCH_FENCE, Blocks.BIRCH_DOOR);

    public final Block log, wall, floor, stairs, slab, fence, door;

    Style(Block log, Block wall, Block floor, Block stairs, Block slab, Block fence, Block door) {
        this.log = log;
        this.wall = wall;
        this.floor = floor;
        this.stairs = stairs;
        this.slab = slab;
        this.fence = fence;
        this.door = door;
    }
}
