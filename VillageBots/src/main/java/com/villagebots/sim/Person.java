package com.villagebots.sim;

import com.villagebots.bot.Role;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;

/** Somebody's life. Lives in the village data, so it goes on while the bot itself is unloaded. */
public final class Person {
    public static final int ADULT = 4;
    private static final int MAX_MEMORIES = 14;

    public record Memory(int day, String text, int weight) {}

    public UUID id;
    public final String name;
    public final Trait trait;
    public Role role;
    public final int born;
    @Nullable public UUID partner;
    /** Names, so that family history survives the people in it. */
    public String parents = "";
    public int influence;
    public int fear;
    /** True once a bot entity exists for this person, loaded or not. Prevents duplicates. */
    public boolean embodied;
    public final List<Memory> memories = new ArrayList<>();
    public final Map<UUID, Integer> opinions = new HashMap<>();

    public Person(UUID id, String name, Trait trait, Role role, int born) {
        this.id = id;
        this.name = name;
        this.trait = trait;
        this.role = role;
        this.born = born;
    }

    public int age(int day) {
        return day - born;
    }

    public boolean adult(int day) {
        return age(day) >= ADULT;
    }

    public int lifespan() {
        return 70 + Math.floorMod(name.hashCode() * 31 + born, 50);
    }

    public int opinion(UUID of) {
        return opinions.getOrDefault(of, 0);
    }

    public void feel(UUID about, int change) {
        opinions.merge(about, change, (a, b) -> Math.max(-100, Math.min(100, a + b)));
    }

    public void remember(int day, String text, int weight) {
        memories.add(new Memory(day, text, weight));
        if (memories.size() > MAX_MEMORIES) {
            // Small things fade first, and old things before recent ones.
            Memory weakest = memories.get(0);
            for (Memory m : memories) if (m.weight * 10 + m.day < weakest.weight * 10 + weakest.day) weakest = m;
            memories.remove(weakest);
        }
    }
}
