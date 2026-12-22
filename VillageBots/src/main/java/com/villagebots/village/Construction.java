package com.villagebots.village;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Puts blocks down for work that was already done and paid for while nobody was near, and wrecks buildings in wars. */
final class Construction {
    private Construction() {}

    static boolean satisfied(ServerLevel level, Building b, Blueprint.Step s) {
        BlockPos pos = b.toWorld(s.pos());
        BlockState now = level.getBlockState(pos);
        if (s.fill()) return !Terrain.passable(level, pos) && now.getFluidState().isEmpty();
        if (s.state().isAir()) return now.isAir() || now.hasBlockEntity();
        return now.is(s.state().getBlock());
    }

    /** Places up to max finished steps. Returns how many were handled. */
    static int catchUp(ServerLevel level, Building b, int max) {
        List<Blueprint.Step> steps = b.steps();
        int n = 0;
        while (n < max && b.progress < steps.size() && b.prepaid > 0) {
            Blueprint.Step s = steps.get(b.progress);
            BlockPos pos = b.toWorld(s.pos());
            if (!Terrain.loaded(level, pos)) return n;
            int used = 1;
            if (!satisfied(level, b, s)) {
                BlockState old = level.getBlockState(pos), state = b.toWorld(s.state());
                boolean keep = !old.isAir() && old.hasBlockEntity();
                if (s.paired() && b.progress + 1 < steps.size()) {
                    Blueprint.Step second = steps.get(b.progress + 1);
                    if (!keep) {
                        level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                        level.setBlock(b.toWorld(second.pos()), b.toWorld(second.state()), Block.UPDATE_ALL);
                    }
                    used = 2;
                } else if (!keep && (state.isAir() || state.canSurvive(level, pos))) {
                    BlockState shaped = state.isAir() ? state : Block.updateFromNeighbourShapes(state, level, pos);
                    if (state.isAir() || !shaped.isAir()) level.setBlock(pos, shaped, Block.UPDATE_ALL);
                }
            }
            b.progress += used;
            b.prepaid = Math.max(0, b.prepaid - used);
            n += used;
        }
        return n;
    }

    /** Knocks holes in a finished building. The builders will find the missing blocks again. */
    static void wreck(ServerLevel level, Building b) {
        RandomSource r = level.random;
        List<Blueprint.Step> steps = b.steps();
        int first = steps.size();
        for (int i = 0; i < steps.size(); i++) {
            Blueprint.Step s = steps.get(i);
            if (s.fill() || s.state().isAir()) continue;
            first = Math.min(first, i);
            if (s.pos().getY() < 2 || r.nextInt(7) > 0) continue;
            BlockPos pos = b.toWorld(s.pos());
            if (!Terrain.loaded(level, pos)) continue;
            BlockState now = level.getBlockState(pos);
            if (now.is(s.state().getBlock()) && !now.hasBlockEntity()) level.destroyBlock(pos, false, null);
        }
        b.done = false;
        // Start after the clearing steps, so things players added inside survive the repair.
        b.progress = first;
        b.prepaid = 0;
    }
}
