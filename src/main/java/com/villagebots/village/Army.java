package com.villagebots.village;

import com.villagebots.BotConfig;
import com.villagebots.bot.BotEntity;
import com.villagebots.bot.Role;
import java.util.*;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/** Recruiting, equipment, reputation and raids of one village. */
public class Army {
    private static final int MUSTER_TICKS = 500;
    private static final int RAID_TICKS = 9000;
    private static final int ANGER_TICKS = 1200;
    public static final int FRIEND = 50;
    private static final int HATED = -30;

    /** A march against a player, or against another village. */
    public static final class Raid {
        @Nullable final UUID player;
        final int village;
        final String name;
        final long start;
        final int size;
        boolean marching;

        Raid(@Nullable UUID player, int village, String name, long start, int size) {
            this.player = player;
            this.village = village;
            this.name = name;
            this.start = start;
            this.size = size;
        }

        public boolean marching() {
            return marching;
        }

        public String targetName() {
            return name;
        }
    }

    private final Village home;
    public final Set<UUID> soldiers = new LinkedHashSet<>();
    private final Map<UUID, Integer> reputation = new HashMap<>();
    private final Map<UUID, Long> truces = new HashMap<>();
    private final Map<UUID, Long> anger = new HashMap<>();
    private long nextRaid;
    private long nextRecruit;
    @Nullable private Raid raid;

    Army(Village home) {
        this.home = home;
    }

    @Nullable
    public Raid raid() {
        return raid;
    }

    private static WarMode mode() {
        return BotConfig.WAR_MODE.get();
    }

    private List<BotEntity> loaded(ServerLevel level) {
        List<BotEntity> out = new ArrayList<>();
        for (UUID id : soldiers) {
            if (level.getEntity(id) instanceof BotEntity b && b.isAlive()) out.add(b);
        }
        return out;
    }

    public BlockPos musterPoint() {
        Building barracks = home.find(BuildType.BARRACKS);
        return barracks != null ? barracks.doorstep() : home.center.offset(0, 1, 4);
    }

    // ---- who is an enemy ----

    private static boolean fightable(Player p) {
        return p.isAlive() && !p.isSpectator() && !p.getAbilities().instabuild;
    }

    public boolean isEnemy(LivingEntity e) {
        if (mode() == WarMode.PEACEFUL) return false;
        if (e instanceof Player p) {
            if (!fightable(p)) return false;
            if (raid != null && raid.marching && p.getUUID().equals(raid.player)) return true;
            return anger.getOrDefault(p.getUUID(), 0L) > e.level().getGameTime();
        }
        if (e instanceof BotEntity b) {
            Village other = b.village();
            return other != null && other != home && (fights(other) || other.army.fights(home));
        }
        return false;
    }

    private boolean fights(Village v) {
        return raid != null && raid.marching && raid.player == null && raid.village == v.id;
    }

    public int reputation(Player p) {
        return reputation.getOrDefault(p.getUUID(), 0);
    }

    public void addReputation(Player p, int amount) {
        reputation.merge(p.getUUID(), amount, (a, b) -> Math.max(-100, Math.min(100, a + b)));
    }

    /** Called when somebody hits one of our bots. */
    public void onAttacked(ServerLevel level, BotEntity victim, LivingEntity attacker) {
        if (attacker instanceof Player p) {
            if (!fightable(p)) return;
            addReputation(p, -5);
            truces.remove(p.getUUID());
            anger.put(p.getUUID(), level.getGameTime() + ANGER_TICKS);
        }
        if (mode() == WarMode.PEACEFUL || !isEnemy(attacker)) return;
        for (BotEntity b : home.loadedBots(level)) {
            boolean fighter = b.role() == Role.SOLDIER || b.role() == Role.GUARD || b == victim && b.getHealth() > 8F;
            if (fighter && !b.isSleeping() && b.getTarget() == null && b.distanceToSqr(victim) < 48 * 48) b.setTarget(attacker);
        }
    }

    /** True if the village agrees to leave this player alone for three days. */
    public boolean makePeace(ServerLevel level, Player p, boolean force) {
        if (!force && reputation(p) < 0) return false;
        if (force && reputation(p) < 0) reputation.put(p.getUUID(), 0);
        truces.put(p.getUUID(), level.getGameTime() + 72000);
        anger.remove(p.getUUID());
        if (raid != null && p.getUUID().equals(raid.player)) end(level, null);
        return true;
    }

    // ---- once per second ----

    void tick(ServerLevel level) {
        long now = level.getGameTime();
        soldiers.retainAll(home.members.keySet());
        if (raid != null) {
            if (mode() == WarMode.PEACEFUL) end(level, null);
            else tickRaid(level, now);
            return;
        }
        if (mode() == WarMode.PEACEFUL || !home.has(BuildType.BARRACKS)) return;
        if (now >= nextRecruit) {
            nextRecruit = now + 600;
            if (soldiers.size() < BotConfig.ARMY_SIZE.get() && home.food >= 14 && home.wood >= 20 && home.stone >= 20) {
                home.food -= 8;
                home.wood -= 10;
                home.stone -= 10;
                BotEntity b = recruit(level);
                if (b != null) b.say("Reporting for duty!");
            } else {
                upgradeOne(level);
            }
        }
        if (nextRaid == 0) nextRaid = now + BotConfig.RAID_INTERVAL.get() * 600L;
        if (now >= nextRaid && soldiers.size() >= Math.min(4, BotConfig.ARMY_SIZE.get())) {
            nextRaid = now + 1200;
            chooseRaid(level);
        }
    }

    @Nullable
    public BotEntity recruit(ServerLevel level) {
        BlockPos at = musterPoint();
        BotEntity b = home.spawnBot(level, at);
        if (b == null) return null;
        b.setRole(Role.SOLDIER);
        b.setArcher(soldiers.size() % 3 == 2);
        soldiers.add(b.getUUID());
        b.setTier(BotEntity.STONE_TIER);
        b.readyWeapon();
        return b;
    }

    /** The ore the miners bring home ends up here. */
    private void upgradeOne(ServerLevel level) {
        if (!home.has(BuildType.SMITHY)) return;
        for (BotEntity b : loaded(level)) {
            if (b.tier() < BotEntity.IRON_TIER && home.iron >= 8) {
                home.iron -= 8;
                b.setTier(BotEntity.IRON_TIER);
                b.readyWeapon();
                b.say("Iron armor! Now I feel like a real soldier.");
                return;
            }
            if (b.tier() == BotEntity.IRON_TIER && home.diamonds >= 4) {
                home.diamonds -= 4;
                b.setTier(BotEntity.DIAMOND_TIER);
                b.readyWeapon();
                b.say("Diamond gear! Nobody can stop us now.");
                return;
            }
        }
    }

    // ---- raids ----

    private void chooseRaid(ServerLevel level) {
        VillageManager manager = VillageManager.get(level);
        double range = BotConfig.RAID_RANGE.get();
        ServerPlayer best = null;
        double bestSq = range * range;
        if (level.getDifficulty() != Difficulty.PEACEFUL) {
            for (ServerPlayer p : level.players()) {
                if (!fightable(p) || truces.getOrDefault(p.getUUID(), 0L) > level.getGameTime()) continue;
                if (reputation(p) >= (mode() == WarMode.AGGRESSIVE ? FRIEND : HATED + 1)) continue;
                boolean busy = manager.villages().stream().anyMatch(v -> v.army.raid != null && p.getUUID().equals(v.army.raid.player));
                double dx = p.getX() - home.center.getX(), dz = p.getZ() - home.center.getZ();
                double d = dx * dx + dz * dz;
                if (!busy && d < bestSq) {
                    best = p;
                    bestSq = d;
                }
            }
        }
        Village rival = mode() == WarMode.AGGRESSIVE && BotConfig.VILLAGE_WARS.get() ? rival(manager) : null;
        if (best != null && (rival == null || level.random.nextInt(3) > 0)) attack(level, best);
        else if (rival != null) attack(level, rival);
    }

    @Nullable
    private Village rival(VillageManager manager) {
        for (Village v : manager.villages()) {
            if (v != home && v.army.soldiers.size() >= 3 && v.army.raid == null && v.center.closerThan(home.center, 600)) return v;
        }
        return null;
    }

    public boolean attack(ServerLevel level, ServerPlayer p) {
        if (raid != null || loaded(level).isEmpty() || !fightable(p)) return false;
        String name = p.getName().getString();
        truces.remove(p.getUUID());
        raid = new Raid(p.getUUID(), 0, name, level.getGameTime(), loaded(level).size());
        tell(p, home.name + " has declared war on you! Their army of " + raid.size + " is gathering at "
                + home.center.getX() + ", " + home.center.getZ() + ".", ChatFormatting.RED);
        level.playSound(null, p.blockPosition(), SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 2F, 0.6F);
        home.addNews("we are at war with " + name);
        loaded(level).get(0).say("To arms! We march on " + name + "!");
        return true;
    }

    private void attack(ServerLevel level, Village v) {
        List<BotEntity> army = loaded(level);
        if (army.isEmpty()) return;
        raid = new Raid(null, v.id, v.name, level.getGameTime(), army.size());
        for (ServerPlayer p : level.players()) {
            tell(p, home.name + " has declared war on " + v.name + "!", ChatFormatting.GOLD);
        }
        home.addNews("we are at war with " + v.name);
        v.addNews(home.name + " declared war on us");
        army.get(0).say("To arms! We march on " + v.name + "!");
    }

    private void tickRaid(ServerLevel level, long now) {
        List<BotEntity> army = loaded(level);
        if (army.isEmpty() || army.size() * 4 <= raid.size && raid.size > 1) {
            nextRaid = now + BotConfig.RAID_INTERVAL.get() * 1800L;
            end(level, "The army of " + home.name + " has been beaten!");
            return;
        }
        if (now - raid.start > RAID_TICKS) {
            end(level, "The army of " + home.name + " gives up and goes home.");
            return;
        }
        if (!raid.marching) {
            BlockPos m = musterPoint();
            boolean ready = army.stream().allMatch(b -> b.blockPosition().closerThan(m, 10));
            if (now - raid.start > MUSTER_TICKS || ready && now - raid.start > 200) {
                raid.marching = true;
                army.get(0).say("CHAAARGE!");
            }
            return;
        }
        if (raid.player != null) {
            Player p = level.getPlayerByUUID(raid.player);
            if (p == null) end(level, null);
            else if (!p.isAlive()) playerDied(level, p.getUUID());
            else if (!fightable(p)) end(level, home.name + " calls off the attack.");
            return;
        }
        Village enemy = VillageManager.get(level).byId(raid.village);
        if (enemy == null || enemy.army.soldiers.isEmpty()) {
            if (enemy != null) {
                int wood = enemy.wood / 3, stone = enemy.stone / 3, food = enemy.food / 3, iron = enemy.iron / 3;
                enemy.wood -= wood;
                enemy.stone -= stone;
                enemy.food -= food;
                enemy.iron -= iron;
                home.wood += wood;
                home.stone += stone;
                home.food += food;
                home.iron += iron;
                enemy.addNews(home.name + " beat us and took our supplies");
            }
            home.addNews("we won the war against " + raid.name);
            for (ServerPlayer p : level.players()) {
                tell(p, home.name + " won the war against " + raid.name + "!", ChatFormatting.GOLD);
            }
            end(level, null);
        }
    }

    /** Also called from the death event, so instant respawn counts too. */
    public void playerDied(ServerLevel level, UUID player) {
        if (raid == null || !player.equals(raid.player)) return;
        home.addNews("we defeated " + raid.name);
        for (BotEntity b : loaded(level)) {
            b.say("Victory! " + home.name + " wins!");
            break;
        }
        anger.remove(player);
        end(level, home.name + " has defeated you. Their army goes home.");
    }

    private void end(ServerLevel level, @Nullable String message) {
        if (raid == null) return;
        if (message != null && raid.player != null && level.getPlayerByUUID(raid.player) instanceof ServerPlayer p) {
            tell(p, message, ChatFormatting.YELLOW);
        }
        raid = null;
        nextRaid = Math.max(nextRaid, level.getGameTime() + BotConfig.RAID_INTERVAL.get() * 1200L);
    }

    /** Where the army should be right now. Null if the target can't be found. */
    @Nullable
    public BlockPos destination(ServerLevel level) {
        if (raid == null || !raid.marching) return musterPoint();
        if (raid.player != null) {
            Player p = level.getPlayerByUUID(raid.player);
            return p == null ? null : p.blockPosition();
        }
        Village enemy = VillageManager.get(level).byId(raid.village);
        return enemy == null ? null : enemy.army.musterPoint();
    }

    private static void tell(ServerPlayer p, String text, ChatFormatting color) {
        p.sendSystemMessage(Component.literal(text).withStyle(color));
    }

    // ---- saving ----

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        CompoundTag s = new CompoundTag();
        for (UUID u : soldiers) s.putBoolean(u.toString(), true);
        t.put("Soldiers", s);
        CompoundTag r = new CompoundTag();
        reputation.forEach((u, n) -> r.putInt(u.toString(), n));
        t.put("Reputation", r);
        CompoundTag p = new CompoundTag();
        truces.forEach((u, n) -> p.putLong(u.toString(), n));
        t.put("Truces", p);
        t.putLong("NextRaid", nextRaid);
        return t;
    }

    void load(CompoundTag t) {
        for (String k : t.getCompound("Soldiers").getAllKeys()) soldiers.add(UUID.fromString(k));
        CompoundTag r = t.getCompound("Reputation");
        for (String k : r.getAllKeys()) reputation.put(UUID.fromString(k), r.getInt(k));
        CompoundTag p = t.getCompound("Truces");
        for (String k : p.getAllKeys()) truces.put(UUID.fromString(k), p.getLong(k));
        nextRaid = t.getLong("NextRaid");
    }
}
