package com.villagebots.village;

import com.villagebots.BotConfig;
import com.villagebots.VillageBots;
import com.villagebots.bot.BotEntity;
import com.villagebots.bot.Role;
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

public class Village {
    /** Distance between building plots. */
    private static final int PLOT = 14;
    private static final int MAX_NEWS = 6;

    public final int id;
    public final String name;
    public final BlockPos center;
    public final Style style;
    public final List<Building> buildings = new ArrayList<>();
    public final Map<UUID, String> members = new LinkedHashMap<>();
    public final Deque<BlockPos> pathQueue = new ArrayDeque<>();
    public final Deque<String> news = new ArrayDeque<>();
    public int wood = 48, stone = 48, food = 24, iron, coal, diamonds;
    /** What the bots talked each other into building next. */
    @Nullable public BuildType wish;

    /** Last known chunk of every member, so nobody is left behind in an unloaded chunk. */
    final Map<UUID, Long> positions = new HashMap<>();
    public final Army army = new Army(this);
    final ChunkKeeper chunks = new ChunkKeeper(this);
    private final Map<UUID, Integer> missing = new HashMap<>();

    // Not saved: who is busy with what.
    public final Map<BlockPos, UUID> claims = new HashMap<>();
    private final Set<BuildType> noRoom = EnumSet.noneOf(BuildType.class);
    private long retryRoomTime;
    private long nextPlanTime;
    private long lastMeal;
    private long lastArrival;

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

    public int population() {
        return members.size();
    }

    /** Everybody except the soldiers. */
    public int civilians() {
        return Math.max(0, members.size() - army.soldiers.size());
    }

    public void track(UUID bot, ChunkPos chunk) {
        if (members.containsKey(bot)) positions.put(bot, chunk.toLong());
    }

    public void removeMember(UUID bot) {
        members.remove(bot);
        positions.remove(bot);
        army.soldiers.remove(bot);
        missing.remove(bot);
    }

    public int count(BuildType type) {
        int n = 0;
        for (Building b : buildings) if (b.type == type) n++;
        return n;
    }

    public int houses() {
        return count(BuildType.COTTAGE) + count(BuildType.LONGHOUSE);
    }

    public int beds() {
        int n = 0;
        for (Building b : buildings) if (b.done) n += b.type.beds();
        return n;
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
        for (UUID id : members.keySet()) {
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
        for (Building b : buildings) if (!b.done) return b;
        if (level.getGameTime() < nextPlanTime) return null;
        BuildType type = nextType();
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

    /** What the village needs most right now, skipping things there was no room for. */
    @Nullable
    public BuildType nextType() {
        int houses = houses();
        BuildType house = houses % 3 == 2 ? BuildType.LONGHOUSE : BuildType.COTTAGE;
        List<BuildType> wanted = new ArrayList<>();
        if (count(BuildType.PLAZA) == 0) wanted.add(BuildType.PLAZA);
        if (activeMine() == null) wanted.add(BuildType.MINE);
        if (houses == 0) wanted.add(house);
        if (count(BuildType.FARM) == 0) wanted.add(BuildType.FARM);
        if (beds() < civilians()) wanted.add(house);
        if (count(BuildType.STOREHOUSE) == 0) wanted.add(BuildType.STOREHOUSE);
        if (count(BuildType.BARRACKS) == 0 && BotConfig.WAR_MODE.get() != WarMode.PEACEFUL) wanted.add(BuildType.BARRACKS);
        if (count(BuildType.WELL) == 0) wanted.add(BuildType.WELL);
        if (population() >= 6 && count(BuildType.FARM) < 2) wanted.add(BuildType.FARM);
        if (wish != null && count(wish) == 0) wanted.add(wish);
        if (beds() < Math.min(civilians() + 2, BotConfig.MAX_POPULATION.get())) wanted.add(house);
        wanted.addAll(missingExtras());
        for (BuildType t : wanted) if (!noRoom.contains(t)) return t;
        return null;
    }

    public List<BuildType> missingExtras() {
        List<BuildType> out = new ArrayList<>();
        for (BuildType t : new BuildType[]{BuildType.SMITHY, BuildType.WATCHTOWER, BuildType.LIBRARY, BuildType.HALL}) {
            if (count(t) == 0) out.add(t);
        }
        return out;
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
        if (b.type != BuildType.PLAZA) queuePath(b);
        addNews("we finished " + b.type.withArticle());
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
        if (lastMeal == 0) lastMeal = now;
        if (now - lastMeal > 2400) {
            lastMeal = now;
            food = Math.max(0, food - (population() + 1) / 2);
        }
        if (now > retryRoomTime) noRoom.clear();
        // No place for a mine (an island, for example): traders bring a little stone instead.
        if (activeMine() == null && noRoom.contains(BuildType.MINE) && stone < 100) stone += 16;
        long time = level.getDayTime() % 24000;
        boolean day = time > 500 && time < 11000;
        // Forget members that no longer exist, so they don't keep chunks loaded forever.
        for (UUID id : new ArrayList<>(members.keySet())) {
            Long chunk = positions.get(id);
            boolean gone = level.getEntity(id) == null
                    && (chunk == null || Terrain.loaded(level, new ChunkPos(chunk).getWorldPosition()));
            if (!gone) missing.remove(id);
            else if (missing.merge(id, 1, Integer::sum) > 30) removeMember(id);
        }
        if (!day || population() == 0 || now - lastArrival < 1200) return;
        if (civilians() < BotConfig.MAX_POPULATION.get()) {
            if (food >= 16 && beds() > civilians()) {
                lastArrival = now;
                welcomeNewcomer(level);
            }
        } else if (missingExtras().isEmpty() && project(level) == null) {
            lastArrival = now;
            sendSettlers(level);
        }
    }

    private void welcomeNewcomer(ServerLevel level) {
        BotEntity bot = spawnBot(level, center.offset(level.random.nextInt(21) - 10, 0, 12));
        if (bot == null) return;
        food -= 8;
        addNews(bot.botName() + " moved in");
        bot.say("Hi! I heard " + name + " has a spare bed. I'm " + bot.botName() + "!");
        VillageManager.get(level).setDirty();
    }

    /** A new inhabitant, standing on the surface at this column. */
    @Nullable
    BotEntity spawnBot(ServerLevel level, BlockPos column) {
        if (!Terrain.loaded(level, column)) return null;
        BotEntity bot = VillageBots.BOT.get().create(level);
        if (bot == null) return null;
        BlockPos p = Terrain.surface(level, column.getX(), column.getZ());
        bot.moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, level.random.nextFloat() * 360F, 0F);
        bot.ensureIdentity();
        bot.joinVillage(this);
        track(bot.getUUID(), new ChunkPos(p));
        level.addFreshEntity(bot);
        return bot;
    }

    private void sendSettlers(ServerLevel level) {
        VillageManager manager = VillageManager.get(level);
        if (manager.villages().size() >= BotConfig.MAX_VILLAGES.get()) return;
        List<BotEntity> bots = loadedBots(level);
        bots.removeIf(b -> b.role() == Role.SOLDIER);
        if (bots.size() < 6) return;
        double angle = level.random.nextDouble() * Math.PI * 2;
        double dist = BotConfig.VILLAGE_DISTANCE.get();
        BlockPos around = center.offset((int) (Math.cos(angle) * dist), 0, (int) (Math.sin(angle) * dist));
        BlockPos site = manager.findSite(level, around, 32);
        if (site == null) return;
        Village colony = manager.found(level, site);
        Collections.shuffle(bots, new Random(level.random.nextLong()));
        for (int i = 0; i < 3; i++) {
            BotEntity b = bots.get(i);
            b.joinVillage(colony);
            b.setRole(Role.values()[i]);
        }
        bots.get(0).say("It's getting crowded here. We're leaving to start a new village: " + colony.name + "!");
        bots.get(3).say("Good luck out there! Come visit us in " + name + "!");
        addNews(bots.get(0).botName() + " left to found " + colony.name);
        colony.addNews("we came all the way from " + name);
        manager.setDirty();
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
        ListTag ml = new ListTag();
        members.forEach((u, n) -> {
            CompoundTag m = new CompoundTag();
            m.putUUID("Id", u);
            m.putString("Name", n);
            Long at = positions.get(u);
            if (at != null) m.putLong("Chunk", at);
            ml.add(m);
        });
        t.put("Members", ml);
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
        ListTag ml = t.getList("Members", Tag.TAG_COMPOUND);
        for (int i = 0; i < ml.size(); i++) {
            CompoundTag m = ml.getCompound(i);
            v.members.put(m.getUUID("Id"), m.getString("Name"));
            if (m.contains("Chunk")) v.positions.put(m.getUUID("Id"), m.getLong("Chunk"));
        }
        v.army.load(t.getCompound("Army"));
        ListTag nl = t.getList("News", Tag.TAG_STRING);
        for (int i = 0; i < nl.size(); i++) v.news.addLast(nl.getString(i));
        for (long l : t.getLongArray("Paths")) v.pathQueue.add(BlockPos.of(l));
        return v;
    }
}
