package com.villagebots.village;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

public class Building {
    public final BuildType type;
    public final BlockPos origin;
    public final Rotation rotation;
    public final long seed;
    public final Style style;
    /** Next blueprint step to place. */
    public int progress;
    public boolean done;
    /** Mines only: how far the tunnel has been dug, and whether it can go further. */
    public int tunnel;
    public boolean exhausted;
    /** Mines only: length of the staircase before the tunnel levels out at diamond depth. */
    public int descent = 40;

    private List<Blueprint.Step> steps;

    public Building(BuildType type, BlockPos origin, Rotation rotation, long seed, Style style) {
        this.type = type;
        this.origin = origin;
        this.rotation = rotation;
        this.seed = seed;
        this.style = style;
    }

    public List<Blueprint.Step> steps() {
        if (steps == null) steps = Blueprint.create(type, style, seed);
        return steps;
    }

    public BlockPos toWorld(BlockPos local) {
        return origin.offset(local.rotate(rotation));
    }

    public BlockPos toWorld(int x, int y, int z) {
        return toWorld(new BlockPos(x, y, z));
    }

    public BlockState toWorld(BlockState state) {
        return state.rotate(rotation);
    }

    /** Direction the front door looks at. */
    public Direction front() {
        return rotation.rotate(Direction.SOUTH);
    }

    /** Spot just outside the front door, at ground level of the building. */
    public BlockPos doorstep() {
        return toWorld(0, 1, type.half);
    }

    public boolean covers(BlockPos pos, int margin) {
        int r = type.half + margin;
        return Math.abs(pos.getX() - origin.getX()) <= r && Math.abs(pos.getZ() - origin.getZ()) <= r;
    }

    public int remainingWood() {
        int n = 0;
        for (int i = progress; i < steps().size(); i++) n += Blueprint.woodCost(steps().get(i).state());
        return n;
    }

    public int remainingStone() {
        int n = 0;
        for (int i = progress; i < steps().size(); i++) {
            Blueprint.Step s = steps().get(i);
            if (!s.fill()) n += Blueprint.stoneCost(s.state());
        }
        return n;
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("Type", type.name());
        t.putLong("Origin", origin.asLong());
        t.putInt("Rotation", rotation.ordinal());
        t.putLong("Seed", seed);
        t.putString("Style", style.name());
        t.putInt("Progress", progress);
        t.putBoolean("Done", done);
        t.putInt("Tunnel", tunnel);
        t.putBoolean("Exhausted", exhausted);
        t.putInt("Descent", descent);
        return t;
    }

    public static Building load(CompoundTag t) {
        Building b = new Building(BuildType.valueOf(t.getString("Type")), BlockPos.of(t.getLong("Origin")),
                Rotation.values()[t.getInt("Rotation")], t.getLong("Seed"), Style.valueOf(t.getString("Style")));
        b.progress = t.getInt("Progress");
        b.done = t.getBoolean("Done");
        b.tunnel = t.getInt("Tunnel");
        b.exhausted = t.getBoolean("Exhausted");
        if (t.contains("Descent")) b.descent = t.getInt("Descent");
        return b;
    }
}
