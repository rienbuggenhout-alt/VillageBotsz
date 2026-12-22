package com.villagebots.village;

import java.util.OptionalInt;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.common.Tags;

/** World queries. Nothing in here ever loads a chunk. */
public final class Terrain {
    private Terrain() {}

    public static boolean loaded(ServerLevel level, BlockPos pos) {
        return level.hasChunkAt(pos);
    }

    /** Can a bot stand inside this block? */
    public static boolean passable(ServerLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        return st.getFluidState().isEmpty() && st.getCollisionShape(level, pos).isEmpty();
    }

    /** Y of the ground block, ignoring trees and plants. Only call for loaded positions. */
    public static int groundY(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, y, z);
        while (p.getY() > level.getMinBuildHeight()) {
            BlockState st = level.getBlockState(p);
            boolean tree = st.is(BlockTags.LOGS) || st.is(BlockTags.LEAVES);
            if (!tree && !passable(level, p)) break;
            p.move(Direction.DOWN);
        }
        return p.getY();
    }

    /** Position where a bot's feet would be on the surface of this column. */
    public static BlockPos surface(ServerLevel level, int x, int z) {
        return new BlockPos(x, groundY(level, x, z) + 1, z);
    }

    /** Blocks that belong to the landscape. Anything else may be a player's build and is left alone. */
    public static boolean natural(BlockState st) {
        return st.isAir() || st.is(BlockTags.DIRT) || st.is(BlockTags.SAND) || st.is(BlockTags.BASE_STONE_OVERWORLD)
                || st.is(BlockTags.LOGS) || st.is(BlockTags.LEAVES) || st.is(BlockTags.SNOW) || st.is(BlockTags.TERRACOTTA)
                || st.is(BlockTags.FLOWERS) || st.is(BlockTags.SAPLINGS) || st.is(BlockTags.ICE) || st.is(Tags.Blocks.ORES)
                || st.is(Blocks.GRAVEL) || st.is(Blocks.CLAY) || st.is(Blocks.SANDSTONE) || st.is(Blocks.RED_SANDSTONE)
                || st.is(Blocks.CALCITE) || st.is(Blocks.DRIPSTONE_BLOCK) || st.is(Blocks.POINTED_DRIPSTONE)
                || st.is(Blocks.SUGAR_CANE) || st.is(Blocks.CACTUS) || st.is(Blocks.PUMPKIN) || st.is(Blocks.MELON)
                || st.is(Blocks.BROWN_MUSHROOM) || st.is(Blocks.RED_MUSHROOM) || st.is(Blocks.SWEET_BERRY_BUSH)
                || (st.canBeReplaced() && st.getFluidState().isEmpty());
    }

    /** Average ground height if a building fits here: loaded, dry, fairly flat and untouched by players. */
    public static OptionalInt plotBase(ServerLevel level, int cx, int cz, int half, int tolerance) {
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE, sum = 0, n = 0;
        for (int dx = -half; dx <= half; dx++) {
            for (int dz = -half; dz <= half; dz++) {
                BlockPos col = new BlockPos(cx + dx, 64, cz + dz);
                if (!loaded(level, col)) return OptionalInt.empty();
                int y = groundY(level, col.getX(), col.getZ());
                min = Math.min(min, y);
                max = Math.max(max, y);
                if (max - min > tolerance) return OptionalInt.empty();
                for (int dy = 0; dy <= 7; dy++) {
                    BlockState st = level.getBlockState(col.atY(y + dy));
                    if (!st.getFluidState().isEmpty() || !natural(st)) return OptionalInt.empty();
                }
                sum += y;
                n++;
            }
        }
        return OptionalInt.of(Math.round((float) sum / n));
    }

    /** True for the lowest log of a naturally grown tree. */
    public static boolean isTreeBase(ServerLevel level, BlockPos pos) {
        if (!loaded(level, pos) || !level.getBlockState(pos).is(BlockTags.LOGS)) return false;
        if (!level.getBlockState(pos.below()).is(BlockTags.DIRT)) return false;
        BlockPos top = pos;
        for (int i = 0; i < 24 && level.getBlockState(top.above()).is(BlockTags.LOGS); i++) top = top.above();
        for (BlockPos p : BlockPos.betweenClosed(top.offset(-2, -1, -2), top.offset(2, 2, 2))) {
            if (!loaded(level, p)) continue;
            BlockState st = level.getBlockState(p);
            // Leaves placed by hand are "persistent", so hedges and tree houses don't count.
            if (st.getBlock() instanceof LeavesBlock && !st.getValue(LeavesBlock.PERSISTENT)) return true;
        }
        return false;
    }
}
