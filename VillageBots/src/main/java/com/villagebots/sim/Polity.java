package com.villagebots.sim;

import com.villagebots.bot.Role;
import com.villagebots.village.BuildType;
import java.util.*;
import javax.annotation.Nullable;

/** Everything about a village that doesn't need a loaded world. */
public abstract class Polity {
    public int wood = 48, stone = 48, food = 24, iron, coal, diamonds, gold, coins;
    /** Finished weapons and armor from the smithy, waiting for a soldier. */
    public int arms;
    public final Map<UUID, Person> people = new LinkedHashMap<>();
    public final Map<Tech, Integer> tech = new EnumMap<>(Tech.class);
    @Nullable public Tech research;
    public int researchDone;
    public Stage stage = Stage.SETTLEMENT;
    public Government government = Government.TRIBAL;
    @Nullable public UUID leader;
    public int leaderSince, nextElection;
    public int happiness = 60, stability = 60;
    public int hungryDays, unrestDays, lastFestival, lastColony, lastWar = -100;
    public boolean abandoned;
    /** What people talked each other into building next. */
    @Nullable public BuildType wish;
    /** Types there is currently no space for. */
    public final Set<BuildType> noRoom = EnumSet.noneOf(BuildType.class);
    /** Part of the last day (0-1) that nobody was near, so bots couldn't work for real. */
    public double away = 1;

    public abstract int id();

    public abstract String name();

    public abstract int x();

    public abstract int z();

    /** Buildings that exist, are being built, or were built while nobody was looking. */
    public abstract int count(BuildType type);

    /** Finished ones only. */
    public abstract int built(BuildType type);

    public abstract boolean needsMine();

    /** Spends building effort while unloaded. Returns true when a building was completed. */
    protected abstract boolean constructAway(int effort);

    /** War or riots wreck part of this many buildings; builders have to repair them. */
    protected abstract void damage(int buildings);

    protected abstract void heard(String news);

    // ---- people ----

    public int population() {
        return people.size();
    }

    public int count(Role role) {
        int n = 0;
        for (Person p : people.values()) if (p.role == role) n++;
        return n;
    }

    public int soldiers() {
        return count(Role.SOLDIER);
    }

    public int civilians() {
        return population() - soldiers();
    }

    @Nullable
    public Person leaderPerson() {
        return leader == null ? null : people.get(leader);
    }

    @Nullable
    public Trait leaderTrait() {
        Person p = leaderPerson();
        return p == null ? null : p.trait;
    }

    public int approval() {
        Person l = leaderPerson();
        if (l == null) return 30;
        int sum = 0, n = 0;
        for (Person p : people.values()) {
            if (p == l) continue;
            sum += p.opinion(l.id);
            n++;
        }
        int v = 50 + (n == 0 ? 20 : sum / n) + (happiness - 50) / 2 - Math.min(30, hungryDays * 6);
        return Math.max(0, Math.min(100, v));
    }

    /** Everybody lives through this together. mood changes what they think of their leader. */
    public void witness(int day, String text, int weight, int mood) {
        for (Person p : people.values()) {
            p.remember(day, text, weight);
            if (leader != null && !p.id.equals(leader) && mood != 0) p.feel(leader, mood);
        }
    }

    /** Removes somebody for good, with everything that hangs on them. */
    public void bury(UUID id, int day, String cause) {
        Person dead = people.remove(id);
        if (dead == null) return;
        for (Person p : people.values()) {
            int op = p.opinion(id);
            if (id.equals(p.partner)) {
                p.partner = null;
                p.remember(day, "I lost my partner " + dead.name + ", who " + cause, 9);
            } else if (op >= 40) p.remember(day, "my friend " + dead.name + " " + cause, 7);
            if (op >= 40 || cause.contains("killed")) p.fear = Math.min(100, p.fear + (p.trait == Trait.BRAVE ? 3 : 10));
            p.opinions.remove(id);
        }
    }

    // ---- development ----

    public int level(Tech t) {
        return tech.getOrDefault(t, 0);
    }

    public int techTotal() {
        int n = 0;
        for (int v : tech.values()) n += v;
        return n;
    }

    public int beds() {
        return built(BuildType.COTTAGE) * 2 + built(BuildType.LONGHOUSE) * 3 + built(BuildType.BARRACKS) * 6;
    }

    public int houses() {
        return count(BuildType.COTTAGE) + count(BuildType.LONGHOUSE);
    }

    public int storage() {
        return 400 + (built(BuildType.STOREHOUSE) > 0 ? 1100 : 0) + stage.ordinal() * 300;
    }

    public boolean unlocked(BuildType t) {
        return switch (t) {
            case STOREHOUSE, WELL -> stage.atLeast(Stage.HAMLET) || built(BuildType.COTTAGE) >= 2;
            case BARRACKS, TAVERN, SMITHY -> stage.atLeast(Stage.HAMLET);
            case MARKET, WATCHTOWER, LIBRARY -> stage.atLeast(Stage.VILLAGE);
            case HALL -> stage.atLeast(Stage.DEVELOPED);
            default -> true;
        };
    }

    public List<BuildType> missingExtras() {
        List<BuildType> out = new ArrayList<>();
        for (BuildType t : new BuildType[]{BuildType.TAVERN, BuildType.SMITHY, BuildType.LIBRARY, BuildType.MARKET, BuildType.WATCHTOWER, BuildType.HALL}) {
            if (count(t) == 0 && unlocked(t)) out.add(t);
        }
        // The leader's taste decides what comes first.
        Trait t = leaderTrait();
        BuildType first = t == null ? null : switch (t) {
            case GREEDY -> BuildType.MARKET;
            case CURIOUS -> BuildType.LIBRARY;
            case BRAVE -> BuildType.SMITHY;
            case COWARDLY -> BuildType.WATCHTOWER;
            case AMBITIOUS -> BuildType.HALL;
            case LOYAL -> BuildType.TAVERN;
        };
        if (first != null && out.remove(first)) out.add(0, first);
        return out;
    }

    /** What the village needs most right now. Null when there is nothing useful to build. */
    @Nullable
    public BuildType nextType(boolean peaceful, int maxPopulation) {
        int houses = count(BuildType.COTTAGE) + count(BuildType.LONGHOUSE);
        BuildType house = houses % 3 == 2 ? BuildType.LONGHOUSE : BuildType.COTTAGE;
        List<BuildType> wanted = new ArrayList<>();
        if (count(BuildType.PLAZA) == 0) wanted.add(BuildType.PLAZA);
        if (needsMine()) wanted.add(BuildType.MINE);
        if (houses == 0) wanted.add(house);
        if (count(BuildType.FARM) == 0) wanted.add(BuildType.FARM);
        if (beds() < population()) wanted.add(house);
        if (count(BuildType.FARM) * 7 < population()) wanted.add(BuildType.FARM);
        for (BuildType t : new BuildType[]{BuildType.STOREHOUSE, BuildType.WELL}) if (count(t) == 0 && unlocked(t)) wanted.add(t);
        if (count(BuildType.BARRACKS) == 0 && !peaceful && unlocked(BuildType.BARRACKS)) wanted.add(BuildType.BARRACKS);
        if (wish != null && count(wish) == 0 && unlocked(wish)) wanted.add(wish);
        List<BuildType> extras = missingExtras();
        if (!extras.isEmpty()) wanted.add(extras.get(0));
        if (beds() < Math.min(population() + 3, Math.min(stage.maxPopulation, maxPopulation))) wanted.add(house);
        wanted.addAll(extras);
        for (BuildType t : wanted) if (!noRoom.contains(t)) return t;
        return null;
    }

    /** Fighting power, with or without the advantage of defending. */
    public int strength(boolean defending) {
        double s = 0;
        int n = 0;
        for (Person p : people.values()) {
            if (p.role == Role.SOLDIER) {
                s += p.trait == Trait.BRAVE ? 14 : p.trait == Trait.COWARDLY ? 7 : 10;
                n++;
            } else if (defending && p.role == Role.GUARD) s += 6;
            else if (defending && p.trait == Trait.LOYAL) s += 2;
        }
        s += Math.min(n, arms + level(Tech.METALLURGY) * 2) * 6;
        s *= 1 + 0.2 * level(Tech.MILITARY);
        if (defending) s *= 1 + 0.1 * level(Tech.ENGINEERING) + (built(BuildType.WATCHTOWER) > 0 ? 0.15 : 0);
        return (int) Math.round(s);
    }

    public double distanceTo(Polity o) {
        return Math.hypot(x() - o.x(), z() - o.z());
    }
}
