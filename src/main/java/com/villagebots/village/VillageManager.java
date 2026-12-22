package com.villagebots.village;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.OptionalInt;
import java.util.TreeMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.saveddata.SavedData;

/** All villages of one dimension, saved with the world. */
public class VillageManager extends SavedData {
    private static final String FILE = "villagebots_villages";
    private static final String[] FIRST = {"Oak", "Stone", "River", "Sunny", "Moss", "Copper", "Wolf", "Honey", "Fern", "Ember",
            "Willow", "Raven", "Clover", "Frost", "Amber", "Pine", "Bramble", "Star"};
    private static final String[] LAST = {"ford", "haven", "dale", "brook", "wick", "field", "hollow", "ridge", "stead", "ton", "mere", "gate"};

    private final TreeMap<Integer, Village> villages = new TreeMap<>();
    private int nextId = 1;

    public static VillageManager get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(VillageManager::load, VillageManager::new, FILE);
    }

    public Collection<Village> villages() {
        return villages.values();
    }

    @Nullable
    public Village byId(int id) {
        return villages.get(id);
    }

    @Nullable
    public Village nearest(BlockPos pos, double maxDistance) {
        Village best = null;
        double bestSq = maxDistance * maxDistance;
        for (Village v : villages.values()) {
            double dx = v.center.getX() - pos.getX(), dz = v.center.getZ() - pos.getZ();
            double d = dx * dx + dz * dz;
            if (d <= bestSq) {
                bestSq = d;
                best = v;
            }
        }
        return best;
    }

    /** Looks for a flat, untouched spot, spiralling outwards. */
    @Nullable
    public BlockPos findSite(ServerLevel level, BlockPos around, int radius) {
        for (int r = 0; r <= radius; r += 8) {
            for (int dx = -r; dx <= r; dx += 8) {
                for (int dz = -r; dz <= r; dz += 8) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    BlockPos p = around.offset(dx, 0, dz);
                    if (nearest(p, 76) != null) continue;
                    OptionalInt y = Terrain.plotBase(level, p.getX(), p.getZ(), 5, 2);
                    if (y.isPresent()) return p.atY(y.getAsInt());
                }
            }
        }
        return null;
    }

    public Village found(ServerLevel level, BlockPos center) {
        Village v = new Village(nextId++, newName(level.random), center, Village.pickStyle(level, center));
        villages.put(v.id, v);
        setDirty();
        return v;
    }

    private String newName(RandomSource random) {
        String name = "";
        for (int i = 0; i < 20; i++) {
            name = FIRST[random.nextInt(FIRST.length)] + LAST[random.nextInt(LAST.length)];
            final String candidate = name;
            if (villages.values().stream().noneMatch(v -> v.name.equals(candidate))) break;
        }
        return name;
    }

    public static void registerChunkCallback() {
        ChunkKeeper.registerCallback();
    }

    /** Runs once per second. */
    public void tick(ServerLevel level) {
        List<Village> all = new ArrayList<>(villages.values());
        for (Village v : all) {
            v.chunks.update(level);
            if (!Terrain.loaded(level, v.center)) continue;
            v.army.tick(level);
            if (level.getGameTime() % 200 == 0) v.tick(level);
        }
        if (!all.isEmpty()) setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("NextId", nextId);
        ListTag list = new ListTag();
        for (Village v : villages.values()) list.add(v.save());
        tag.put("Villages", list);
        return tag;
    }

    public static VillageManager load(CompoundTag tag) {
        VillageManager m = new VillageManager();
        m.nextId = Math.max(1, tag.getInt("NextId"));
        ListTag list = tag.getList("Villages", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            Village v = Village.load(list.getCompound(i));
            m.villages.put(v.id, v);
        }
        return m;
    }
}
