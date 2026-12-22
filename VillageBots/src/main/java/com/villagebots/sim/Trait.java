package com.villagebots.sim;

import com.villagebots.bot.Role;

/** Drives real decisions: jobs, courage, votes, politics and diplomacy. */
public enum Trait {
    AMBITIOUS("ambitious", "to lead this village one day"),
    COWARDLY("careful", "a long and quiet life"),
    BRAVE("brave", "to become a famous warrior"),
    GREEDY("greedy", "to get rich"),
    CURIOUS("curious", "to discover something nobody has ever seen"),
    LOYAL("loyal", "to keep everybody here safe");

    public final String label, dream;

    Trait(String label, String dream) {
        this.label = label;
        this.dream = dream;
    }

    /** How gladly somebody takes a job, from -3 to 3. */
    public int likes(Role role) {
        return switch (this) {
            case BRAVE -> role == Role.SOLDIER ? 3 : role == Role.GUARD ? 2 : 0;
            case LOYAL -> role == Role.GUARD ? 3 : role == Role.SOLDIER ? 2 : role == Role.FARMER ? 1 : 0;
            case COWARDLY -> role == Role.SOLDIER ? -3 : role == Role.GUARD ? -2 : role == Role.FARMER ? 2 : 1;
            case GREEDY -> role == Role.MINER ? 3 : role == Role.SOLDIER ? -1 : 0;
            case CURIOUS -> role == Role.MINER ? 1 : role == Role.LUMBERJACK ? 2 : 0;
            case AMBITIOUS -> role == Role.BUILDER ? 2 : role == Role.SOLDIER ? 1 : 0;
        };
    }

    /** How well two people get along by nature. */
    public int harmony(Trait o) {
        if (this == o) return this == AMBITIOUS || this == GREEDY ? -2 : 2;
        if (pair(o, AMBITIOUS, LOYAL) || pair(o, BRAVE, LOYAL) || pair(o, CURIOUS, BRAVE) || pair(o, COWARDLY, LOYAL)) return 1;
        if (pair(o, GREEDY, LOYAL) || pair(o, BRAVE, COWARDLY) || pair(o, AMBITIOUS, GREEDY)) return -1;
        return 0;
    }

    private boolean pair(Trait o, Trait a, Trait b) {
        return this == a && o == b || this == b && o == a;
    }

    public boolean hawkish() {
        return this == AMBITIOUS || this == BRAVE || this == GREEDY;
    }
}
