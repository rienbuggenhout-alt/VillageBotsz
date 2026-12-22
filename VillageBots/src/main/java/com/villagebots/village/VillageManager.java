package com.villagebots.village;

import com.villagebots.BotConfig;
import com.villagebots.VillageBots;
import com.villagebots.bot.BotEntity;
import com.villagebots.bot.Role;
import com.villagebots.sim.Chronicle;
import com.villagebots.sim.Names;
import com.villagebots.sim.Person;
import com.villagebots.sim.Polity;
import com.villagebots.sim.Relation;
import com.villagebots.sim.Simulation;
import com.villagebots.sim.Trait;
import java.util.*;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.common.world.ForgeChunkManager;

/** All villages of one dimension, saved with the world. */
public class VillageManager extends SavedData {
    private static final String FILE = "villagebots_villages";
    private static final String[] FIRST = {"Oak", "Stone", "River", "Sunny", "Moss", "Copper", "Wolf", "Honey", "Fern", "Ember",
            "Willow", "Raven", "Clover", "Frost", "Amber", "Pine", "Bramble", "Star"};
    private static final String[] LAST = {"ford", "haven", "dale", "brook", "wick", "field", "hollow", "ridge", "stead", "ton", "mere", "gate"};

    private final TreeMap<Integer, Village> villages = new TreeMap<>();
    private int nextId = 1;
    private final Map<Long, Relation> relations = new HashMap<>();
    private final Chronicle chronicle = new Chronicle();
    /** Days the simulation has run. Counts up even when somebody changes the time. */
    private int day;
    private long clockDay = -1;
    private long lastDawn;
    private final List<Expedition> expeditions = new ArrayList<>();

    /** Settlers on their way to a place that has to be explored first. */
    private static final class Expedition {
        final int parent;
        final List<UUID> people = new ArrayList<>();
        final boolean rebels;
        BlockPos target;
        int seconds, attempts;

        Expedition(int parent, boolean rebels) {
            this.parent = parent;
            this.rebels = rebels;
        }
    }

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

    /** A grown-up stranger who joins a village. */
    public Person newcomer(ServerLevel level, Village v, Role role) {
        Random rand = new Random(level.random.nextLong());
        Person p = new Person(UUID.randomUUID(), Names.fresh(rand, v.people.values()), Trait.values()[rand.nextInt(6)], role, day - 15 - rand.nextInt(20));
        p.remember(day, "I came to " + v.name, 6);
        v.people.put(p.id, p);
        return p;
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

    public int day() {
        return day;
    }

    public Chronicle chronicle() {
        return chronicle;
    }

    public Relation relation(Village a, Village b) {
        return Simulation.relation(relations, a, b);
    }

    public boolean atWar(Village a, Village b) {
        Relation r = relations.get(Simulation.key(a.id, b.id));
        return r != null && r.war;
    }

    @Nullable
    public Village byName(String name) {
        for (Village v : villages.values()) if (v.name.equalsIgnoreCase(name)) return v;
        return null;
    }

    private Simulation simulation(ServerLevel level) {
        return new Simulation(villages.values(), relations, chronicle, new Host(level), new Random(level.random.nextLong()));
    }

    /** A war was decided by bots that really fought it out. */
    void victory(ServerLevel level, Village winner, Village loser) {
        simulation(level).victory(day, winner, loser);
        setDirty();
    }

    /** Every tick. */
    public void tick(ServerLevel level) {
        if (villages.isEmpty()) return;
        for (Village v : villages.values()) if (Terrain.loaded(level, v.center)) v.catchUp(level);
        long now = level.getGameTime();
        if (now % 20 != 0) return;
        for (Village v : villages.values()) {
            v.chunks.update(level);
            if (!Terrain.loaded(level, v.center)) continue;
            v.army.tick(level);
            if (now % 200 == 0) v.tick(level);
        }
        for (Expedition e : new ArrayList<>(expeditions)) explore(level, e);

        long clock = level.getDayTime() / 24000;
        if (clockDay < 0) {
            clockDay = clock;
            lastDawn = now;
        }
        if (clock != clockDay) {
            // Skipping many days at once with a command shouldn't freeze the game.
            long days = clock > clockDay ? Math.min(20, clock - clockDay) : 0;
            clockDay = clock;
            for (long i = 0; i < days; i++) newDay(level, now, i == 0);
        }
        setDirty();
    }

    /** Runs one simulated day right now. */
    public void newDay(ServerLevel level, long now, boolean realTime) {
        day++;
        double length = Math.max(1, now - lastDawn);
        for (Village v : villages.values()) {
            v.away = realTime ? Math.max(0, 1 - v.loadedTicks / length) : 1;
            if (v.away < 0.05) v.away = 0;
            v.loadedTicks = 0;
        }
        lastDawn = now;
        simulation(level).runDay(day);
        for (Village v : villages.values()) v.army.plan(level);
        setDirty();
    }

    /** The simulation's view of the game. */
    private final class Host implements Simulation.Host {
        private final ServerLevel level;

        Host(ServerLevel level) {
            this.level = level;
        }

        @Override
        public boolean peaceful() {
            return BotConfig.WAR_MODE.get() == WarMode.PEACEFUL;
        }

        @Override
        public boolean villageWars() {
            return BotConfig.VILLAGE_WARS.get();
        }

        @Override
        public int maxPopulation() {
            return BotConfig.MAX_POPULATION.get();
        }

        @Override
        public int maxVillages() {
            return BotConfig.MAX_VILLAGES.get() - expeditions.size();
        }

        @Override
        public void colony(Polity parent, List<Person> settlers, boolean rebels) {
            Expedition e = new Expedition(parent.id(), rebels);
            for (Person p : settlers) e.people.add(p.id);
            e.target = somewhere(level, (Village) parent);
            expeditions.add(e);
            parent.witness(day, "the day " + settlers.get(0).name + " and others left to found a new village", 5, 0);
        }

        @Override
        public boolean relocate(Person p, Polity from, Polity to) {
            if (!(level.getEntity(p.id) instanceof BotEntity b)) return false;
            from.people.remove(p.id);
            if (p.id.equals(from.leader)) from.leader = null;
            if (p.partner != null && !to.people.containsKey(p.partner)) {
                Person o = from.people.get(p.partner);
                if (o != null) o.partner = null;
                p.partner = null;
            }
            if (p.role == Role.SOLDIER) p.role = Role.GUARD;
            to.people.put(p.id, p);
            ((Village) from).untrack(p.id);
            b.embody((Village) to, p);
            return true;
        }

        @Override
        public boolean fighting(Polity a, Polity b) {
            return ((Village) a).army.raid() != null || ((Village) b).army.raid() != null;
        }
    }

    // ---- new villages ----

    private static BlockPos somewhere(ServerLevel level, Village parent) {
        double angle = level.random.nextDouble() * Math.PI * 2;
        double dist = BotConfig.VILLAGE_DISTANCE.get() * (0.9 + level.random.nextDouble() * 0.5);
        return parent.center.offset((int) (Math.cos(angle) * dist), 0, (int) (Math.sin(angle) * dist));
    }

    private static void hold(ServerLevel level, BlockPos target, boolean add) {
        int cx = target.getX() >> 4, cz = target.getZ() >> 4;
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) ForgeChunkManager.forceChunk(level, VillageBots.MODID, target, cx + x, cz + z, add, false);
        }
    }

    /** Loads a small area for a moment to look at the terrain, then lets go of it again. */
    private void explore(ServerLevel level, Expedition e) {
        Village parent = byId(e.parent);
        if (parent == null) {
            if (e.seconds > 0) hold(level, e.target, false);
            expeditions.remove(e);
            return;
        }
        if (e.seconds++ == 0) hold(level, e.target, true);
        boolean ready = true;
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) ready &= Terrain.loaded(level, e.target.offset(x * 16, 0, z * 16));
        }
        if (!ready && e.seconds < 60) return;
        BlockPos site = ready ? findSite(level, e.target, 24) : null;
        if (site == null) {
            hold(level, e.target, false);
            if (++e.attempts >= 6) {
                expeditions.remove(e);
                chronicle.add(day, parent, "", 1, "settlers from " + parent.name + " found no good land", "they came back home");
                return;
            }
            e.target = somewhere(level, parent);
            e.seconds = 0;
            return;
        }
        expeditions.remove(e);
        List<Person> going = new ArrayList<>();
        for (UUID id : e.people) {
            Person p = parent.people.get(id);
            if (p != null) going.add(p);
        }
        if (going.size() >= 2) {
            Village v = found(level, site);
            Simulation sim = simulation(level);
            for (Person p : going) {
                sim.transfer(p, parent, v);
                p.remember(day, "we left " + parent.name + " and founded " + v.name, 9);
            }
            v.food = 30;
            Relation r = relation(parent, v);
            r.kin = !e.rebels;
            r.score = e.rebels ? -40 : 35;
            chronicle.add(day, v, parent.name, 3, going.get(0).name + " founded " + v.name + " with " + (going.size() - 1) + " others from " + parent.name,
                    e.rebels ? "it is fiercely independent" : "the two villages stay friends");
            parent.addNews(going.get(0).name + " founded " + v.name);
        }
        hold(level, e.target, false);
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("NextId", nextId);
        ListTag list = new ListTag();
        for (Village v : villages.values()) list.add(v.save());
        tag.put("Villages", list);
        tag.put("Relations", SimNbt.relations(relations));
        tag.put("Chronicle", SimNbt.chronicle(chronicle));
        tag.putInt("Day", day);
        tag.putLong("ClockDay", clockDay);
        tag.putLong("LastDawn", lastDawn);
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
        SimNbt.relations(m.relations, tag.getList("Relations", Tag.TAG_COMPOUND));
        SimNbt.chronicle(m.chronicle, tag.getList("Chronicle", Tag.TAG_COMPOUND));
        m.day = tag.getInt("Day");
        m.clockDay = tag.contains("ClockDay") ? tag.getLong("ClockDay") : -1;
        m.lastDawn = tag.getLong("LastDawn");
        return m;
    }
}
