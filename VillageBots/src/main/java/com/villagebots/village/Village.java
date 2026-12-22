package com.villagebots.village;

import com.villagebots.BotConfig;
import com.villagebots.VillageBots;
import com.villagebots.bot.BotEntity;
import com.villagebots.bot.Role;
import com.villagebots.sim.Person;
import com.villagebots.sim.Polity;
import com.villagebots.sim.Trait;
import java.util.*;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;

public class Village extends Polity {
    /** Distance between building plots. */
    private static final int PLOT = 14;
    private static final int MAX_NEWS = 6;

    public final int id;
    public final String name;
    public final BlockPos center;
    public final Style style;
    public final List<Building> buildings = new ArrayList<>();
    public final Deque<BlockPos> pathQueue = new ArrayDeque<>();
    public final Deque<String> news = new ArrayDeque<>();
    /** Finished while nobody was near; they get a place in the world as soon as somebody comes by. */
    private final List<BuildType> owed = new ArrayList<>();
    @Nullable private BuildType awayType;
    private int awayIndex;
    @Nullable private List<Blueprint.Step> awaySteps;
    private int owedAttempts;
    int loadedTicks;

    /** Last known chunk of every member, so nobody is left behind in an unloaded chunk. */
    final Map<UUID, Long> positions = new HashMap<>();
    public final Army army = new Army(this);
    final ChunkKeeper chunks = new ChunkKeeper(this);
    private final Map<UUID, Integer> missing = new HashMap<>();

    // Not saved: who is busy with what.
    public final Map<BlockPos, UUID> claims = new HashMap<>();
    private long retryRoomTime;
    private long nextPlanTime;
    private long lastMeal;

    public Village(int id, String name, BlockPos center, Style style) {
        this.id = id;
        this.name = name;
        this.center = center;
        this.style = style;
    }

    public static Style pickStyle(ServerLevel level, BlockPos center) {
        if (level.getBlockState(center).is(BlockTags.SAND)) return Style.DESERT;
        var biome = level.getBiome(center);
        if (biome.is(BiomeTags.IS_TAIGA) || biome.is(BiomeTags.IS_MOUNTAIN)) return Style.SPRUCE;
        if (biome.is(BiomeTags.IS_SAVANNA)) return Style.ACACIA;
        if (biome.is(BiomeTags.IS_JUNGLE)) return Style.JUNGLE;
        return level.random.nextBoolean() ? Style.OAK : Style.BIRCH;
    }

    // ---- queries ----

    @Override
    public int id() {
        return id;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public int x() {
        return center.getX();
    }

    @Override
    public int z() {
        return center.getZ();
    }

    public void track(UUID bot, ChunkPos chunk) {
        if (people.containsKey(bot)) positions.put(bot, chunk.toLong());
    }

    /** Forgets where a bot is. The person has to be moved or buried separately. */
    public void untrack(UUID bot) {
        positions.remove(bot);
        missing.remove(bot);
    }

    @Override
    public int count(BuildType type) {
        int n = awayType == type ? 1 : 0;
        for (Building b : buildings) if (b.type == type) n++;
        for (BuildType t : owed) if (t == type) n++;
        return n;
    }

    @Override
    public int built(BuildType type) {
        int n = 0;
        for (Building b : buildings) if (b.type == type && b.complete()) n++;
        for (BuildType t : owed) if (t == type) n++;
        return n;
    }

    @Override
    public boolean needsMine() {
        if (owed.contains(BuildType.MINE) || awayType == BuildType.MINE) return false;
        for (Building b : buildings) if (b.type == BuildType.MINE && !b.exhausted) return false;
        return true;
    }

    @Override
    protected void heard(String text) {
        addNews(text);
    }

    @Override
    protected void damage(int amount) {
        List<Building> l = new ArrayList<>();
        for (Building b : buildings) {
            if (b.done && b.type != BuildType.PLAZA && b.type != BuildType.MINE && b.type != BuildType.FARM) l.add(b);
        }
        Collections.shuffle(l);
        for (int i = 0; i < Math.min(amount, l.size()); i++) l.get(i).wrecks++;
    }

    /** Same plans and same prices as real building, only without the walking. */
    @Override
    protected boolean constructAway(int effort) {
        boolean finished = false;
        for (Building b : buildings) {
            if (b.wrecks > 0 && effort >= 300 && wood >= 40) {
                b.wrecks--;
                wood -= 40;
                effort -= 300;
            }
        }
        for (Building b : buildings) {
            if (b.done) continue;
            while (effort > 0 && b.progress + b.prepaid < b.steps().size()) {
                if (!pay(b.steps().get(b.progress + b.prepaid))) return finished;
                b.prepaid++;
                effort--;
            }
        }
        while (effort > 0) {
            if (awayType == null) {
                awayType = nextType(BotConfig.WAR_MODE.get() == WarMode.PEACEFUL, BotConfig.MAX_POPULATION.get());
                awayIndex = 0;
                awaySteps = null;
                if (awayType == null) return finished;
            }
            if (awaySteps == null) awaySteps = Blueprint.create(awayType, style, 0);
            while (effort > 0 && awayIndex < awaySteps.size()) {
                if (!pay(awaySteps.get(awayIndex))) return finished;
                awayIndex++;
                effort--;
            }
            if (awayIndex >= awaySteps.size()) {
                owed.add(awayType);
                addNews("we finished " + awayType.withArticle());
                if (awayType == wish) wish = null;
                awayType = null;
                finished = true;
            }
        }
        return finished;
    }

    private boolean pay(Blueprint.Step s) {
        int w = Blueprint.woodCost(s.state()), st = s.fill() ? 0 : Blueprint.stoneCost(s.state());
        if (wood < w || stone < st) return false;
        wood -= w;
        stone -= st;
        return true;
    }

    public boolean has(BuildType type) {
        return find(type) != null;
    }

    /** A finished building of this type. */
    @Nullable
    public Building find(BuildType type) {
        for (Building b : buildings) if (b.type == type && b.done) return b;
        return null;
    }

    @Nullable
    public Building activeMine() {
        for (Building b : buildings) if (b.type == BuildType.MINE && b.done && !b.exhausted) return b;
        return null;
    }

    public boolean insideBuilding(BlockPos pos, int margin) {
        for (Building b : buildings) if (b.covers(pos, margin)) return true;
        return false;
    }

    public BlockPos dropOff() {
        Building store = find(BuildType.STOREHOUSE);
        return store != null ? store.doorstep() : center.offset(0, 1, 3);
    }

    /** All living members that are loaded, wherever they are. */
    public List<BotEntity> loadedBots(ServerLevel level) {
        List<BotEntity> out = new ArrayList<>();
        for (UUID id : new ArrayList<>(people.keySet())) {
            if (level.getEntity(id) instanceof BotEntity b && b.isAlive()) out.add(b);
        }
        return out;
    }

    public void addNews(String text) {
        news.addFirst(text);
        while (news.size() > MAX_NEWS) news.removeLast();
    }

    // ---- planning ----

    /** The unfinished building, or a newly planned one. Null when there is nothing to build. */
    @Nullable
    public Building project(ServerLevel level) {
        for (Building b : buildings) if (!b.done && b.prepaid == 0) return b;
        if (!owed.isEmpty() || awayType != null) return null;
        if (level.getGameTime() < nextPlanTime) return null;
        BuildType type = nextType(BotConfig.WAR_MODE.get() == WarMode.PEACEFUL, BotConfig.MAX_POPULATION.get());
        if (type == null) {
            nextPlanTime = level.getGameTime() + 400;
            return null;
        }
        Building b = placeBuilding(level, type);
        if (b == null) {
            // Nowhere to put it. Build something else first and look again in five minutes.
            noRoom.add(type);
            retryRoomTime = level.getGameTime() + 6000;
            if (type == wish) wish = null;
            return null;
        }
        if (type == wish) wish = null;
        buildings.add(b);
        VillageManager.get(level).setDirty();
        return b;
    }

    public String reasonFor(BuildType type) {
        return switch (type) {
            case PLAZA -> "every village needs a place to sit around the fire";
            case MINE -> "we need stone, and lots of it";
            case COTTAGE, LONGHOUSE -> "not everybody has a bed yet";
            case FARM -> "we can't live on wild berries forever";
            case WELL -> "I'm tired of carrying water from miles away";
            case STOREHOUSE -> "our stuff is just lying in a pile";
            case SMITHY -> "wooden tools are holding us back";
            case WATCHTOWER -> "I want to see the monsters before they see us";
            case LIBRARY -> "somebody should write all of this down";
            case BARRACKS -> "one day we will have to defend all this";
            case MARKET -> "we have things to sell and nowhere to sell them";
            case TAVERN -> "a village without a tavern is just a pile of houses";
            case HALL -> "we're a real village now and should look like one";
        };
    }

    @Nullable
    private Building placeBuilding(ServerLevel level, BuildType type) {
        Building b = placeBuilding(level, type, false);
        return b != null || type != BuildType.MINE ? b : placeBuilding(level, type, true);
    }

    @Nullable
    private Building placeBuilding(ServerLevel level, BuildType type, boolean lastResort) {
        if (type == BuildType.PLAZA) {
            return new Building(type, center, Rotation.NONE, level.random.nextLong(), style);
        }
        for (int ring = 1; ring <= 4; ring++) {
            List<int[]> spots = new ArrayList<>();
            for (int x = -ring; x <= ring; x++) {
                for (int z = -ring; z <= ring; z++) {
                    if (Math.max(Math.abs(x), Math.abs(z)) == ring) spots.add(new int[]{x, z});
                }
            }
            // Mines go to the outskirts so tunnels don't run under houses.
            if (type == BuildType.MINE && ring < 3 && !lastResort) continue;
            Collections.shuffle(spots, new Random(level.random.nextLong()));
            for (int[] s : spots) {
                int px = center.getX() + s[0] * PLOT;
                int pz = center.getZ() + s[1] * PLOT;
                if (plotTaken(px, pz)) continue;
                OptionalInt y = Terrain.plotBase(level, px, pz, Math.min(type.half, 5), ring <= 2 ? 3 : 4);
                if (y.isEmpty()) continue;
                Building b = new Building(type, new BlockPos(px, y.getAsInt(), pz), facingCenter(s[0], s[1]),
                        level.random.nextLong(), style);
                b.descent = Math.max(10, y.getAsInt() - level.getMinBuildHeight() - 10);
                return b;
            }
        }
        return null;
    }

    private boolean plotTaken(int x, int z) {
        for (Building b : buildings) {
            if (Math.abs(b.origin.getX() - x) < PLOT && Math.abs(b.origin.getZ() - z) < PLOT) return true;
        }
        return false;
    }

    /** Blueprints face south; turn them so the front looks at the village square. */
    static Rotation facingCenter(int gx, int gz) {
        if (Math.abs(gz) >= Math.abs(gx)) return gz < 0 ? Rotation.NONE : Rotation.CLOCKWISE_180;
        return gx > 0 ? Rotation.CLOCKWISE_90 : Rotation.COUNTERCLOCKWISE_90;
    }

    /** Called by the bot that placed the last block. */
    public void finish(ServerLevel level, Building b) {
        b.done = true;
        b.prepaid = 0;
        if (!b.established) {
            b.established = true;
            if (b.type != BuildType.PLAZA) queuePath(b);
            addNews("we finished " + b.type.withArticle());
        } else addNews("we repaired the " + b.type.label);
        VillageManager.get(level).setDirty();
    }

    private void queuePath(Building b) {
        BlockPos from = b.doorstep();
        int x = from.getX(), z = from.getZ();
        boolean alongX = b.front().getStepX() != 0;
        for (int leg = 0; leg < 2; leg++) {
            if (alongX) {
                while (x != center.getX()) {
                    addPath(x, z, false);
                    x += Integer.signum(center.getX() - x);
                }
            } else {
                while (z != center.getZ()) {
                    addPath(x, z, true);
                    z += Integer.signum(center.getZ() - z);
                }
            }
            alongX = !alongX;
        }
    }

    private void addPath(int x, int z, boolean widenX) {
        for (int i = 0; i < 2; i++) {
            BlockPos p = new BlockPos(x + (widenX ? i : 0), 0, z + (widenX ? 0 : i));
            if (!insideBuilding(p, -1) && !pathQueue.contains(p)) pathQueue.add(p);
        }
    }

    // ---- life ----

    /** Runs every 10 seconds while the village is loaded. */
    void tick(ServerLevel level) {
        long now = level.getGameTime();
        loadedTicks += 200;
        if (lastMeal == 0) lastMeal = now;
        if (now - lastMeal > 2400) {
            lastMeal = now;
            food = Math.max(0, food - (population() + 1) / 2);
        }
        if (now > retryRoomTime) noRoom.clear();
        // No place for a mine (an island, for example): traders bring a little stone instead.
        if (activeMine() == null && noRoom.contains(BuildType.MINE) && stone < 100) stone += 16;
        if (abandoned) return;
        // Bots that vanished without dying get a new body. This is also how grown children and newcomers appear.
        boolean spawned = false;
        int today = VillageManager.get(level).day();
        for (Person p : new ArrayList<>(people.values())) {
            if (p.embodied) {
                Long chunk = positions.get(p.id);
                boolean gone = level.getEntity(p.id) == null
                        && (chunk == null || Terrain.loaded(level, new ChunkPos(chunk).getWorldPosition()));
                if (!gone) missing.remove(p.id);
                else if (missing.merge(p.id, 1, Integer::sum) > 30) {
                    missing.remove(p.id);
                    p.embodied = false;
                }
            } else if (!spawned && p.adult(today) && level.getEntity(p.id) == null) {
                spawned = spawnBot(level, center.offset(level.random.nextInt(13) - 6, 0, 8), p) != null;
            }
        }
    }

    /** Every tick: turns work done while nobody was near into real blocks. */
    void catchUp(ServerLevel level) {
        for (Building b : buildings) {
            if (b.done) {
                if (b.wrecks > 0 && Terrain.loaded(level, b.origin)) {
                    b.wrecks = 0;
                    Construction.wreck(level, b);
                }
                continue;
            }
            if (b.prepaid <= 0) continue;
            Construction.catchUp(level, b, 40);
            if (b.progress >= b.steps().size()) finish(level, b);
            return;
        }
        if (level.getGameTime() % 20 != 0) return;
        BuildType next = !owed.isEmpty() ? owed.get(0) : awayType;
        if (next == null) return;
        Building b = placeBuilding(level, next);
        if (b == null) {
            // Maybe the edge of the village isn't loaded yet. Give up after a few minutes.
            if (++owedAttempts > 200) {
                owedAttempts = 0;
                noRoom.add(next);
                wood += 60;
                if (!owed.isEmpty()) owed.remove(0);
                else awayType = null;
            }
            return;
        }
        owedAttempts = 0;
        if (!owed.isEmpty()) {
            owed.remove(0);
            b.prepaid = b.steps().size();
        } else {
            b.prepaid = awayIndex;
            awayType = null;
        }
        if (b.prepaid == 0) b.prepaid = 1;
        buildings.add(b);
        VillageManager.get(level).setDirty();
    }

    /** Gives a person a body, standing on the surface at this column. */
    @Nullable
    BotEntity spawnBot(ServerLevel level, BlockPos column, Person person) {
        if (!Terrain.loaded(level, column)) return null;
        BotEntity bot = VillageBots.BOT.get().create(level);
        if (bot == null) return null;
        BlockPos p = Terrain.surface(level, column.getX(), column.getZ());
        bot.setUUID(person.id);
        bot.moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, level.random.nextFloat() * 360F, 0F);
        bot.embody(this, person);
        if (!level.addFreshEntity(bot)) return null;
        person.embodied = true;
        track(person.id, new ChunkPos(p));
        return bot;
    }

    // ---- saving ----

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putInt("Id", id);
        t.putString("Name", name);
        t.putLong("Center", center.asLong());
        t.putString("Style", style.name());
        t.putInt("Wood", wood);
        t.putInt("Stone", stone);
        t.putInt("Food", food);
        t.putInt("Iron", iron);
        t.putInt("Coal", coal);
        t.putInt("Diamonds", diamonds);
        if (wish != null) t.putString("Wish", wish.name());
        ListTag bl = new ListTag();
        for (Building b : buildings) bl.add(b.save());
        t.put("Buildings", bl);
        CompoundTag pos = new CompoundTag();
        positions.forEach((u, c) -> pos.putLong(u.toString(), c));
        t.put("Positions", pos);
        t.put("Society", SimNbt.polity(this));
        ListTag ol = new ListTag();
        for (BuildType o : owed) ol.add(StringTag.valueOf(o.name()));
        t.put("Owed", ol);
        if (awayType != null) {
            t.putString("AwayType", awayType.name());
            t.putInt("AwayIndex", awayIndex);
        }
        t.put("Army", army.save());
        ListTag nl = new ListTag();
        for (String s : news) nl.add(StringTag.valueOf(s));
        t.put("News", nl);
        t.putLongArray("Paths", pathQueue.stream().mapToLong(BlockPos::asLong).toArray());
        return t;
    }

    static Village load(CompoundTag t) {
        Village v = new Village(t.getInt("Id"), t.getString("Name"), BlockPos.of(t.getLong("Center")),
                Style.valueOf(t.getString("Style")));
        v.wood = t.getInt("Wood");
        v.stone = t.getInt("Stone");
        v.food = t.getInt("Food");
        v.iron = t.getInt("Iron");
        v.coal = t.getInt("Coal");
        v.diamonds = t.getInt("Diamonds");
        if (t.contains("Wish")) v.wish = BuildType.valueOf(t.getString("Wish"));
        ListTag bl = t.getList("Buildings", Tag.TAG_COMPOUND);
        for (int i = 0; i < bl.size(); i++) v.buildings.add(Building.load(bl.getCompound(i)));
        if (t.contains("Society")) SimNbt.polity(v, t.getCompound("Society"));
        // Worlds from version 1.1 and older only stored names.
        ListTag ml = t.getList("Members", Tag.TAG_COMPOUND);
        for (int i = 0; i < ml.size(); i++) {
            CompoundTag m = ml.getCompound(i);
            UUID u = m.getUUID("Id");
            Person p = new Person(u, m.getString("Name"), Trait.values()[Math.floorMod(u.hashCode(), 6)], Role.civilian(i), -10 - i);
            p.embodied = true;
            v.people.put(u, p);
        }
        CompoundTag pos = t.getCompound("Positions");
        for (String k : pos.getAllKeys()) v.positions.put(UUID.fromString(k), pos.getLong(k));
        ListTag ol = t.getList("Owed", Tag.TAG_STRING);
        for (int i = 0; i < ol.size(); i++) v.owed.add(BuildType.valueOf(ol.getString(i)));
        if (t.contains("AwayType")) {
            v.awayType = BuildType.valueOf(t.getString("AwayType"));
            v.awayIndex = t.getInt("AwayIndex");
        }
        v.army.load(t.getCompound("Army"));
        ListTag nl = t.getList("News", Tag.TAG_STRING);
        for (int i = 0; i < nl.size(); i++) v.news.addLast(nl.getString(i));
        for (long l : t.getLongArray("Paths")) v.pathQueue.add(BlockPos.of(l));
        return v;
    }
}
