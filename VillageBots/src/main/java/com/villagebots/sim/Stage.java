package com.villagebots.sim;

/** maxPopulation: people the village can support. people: needed to reach this stage. tech: total research levels needed. */
public enum Stage {
    SETTLEMENT("settlement", 7, 0, 0),
    HAMLET("hamlet", 11, 5, 0),
    VILLAGE("village", 15, 8, 1),
    DEVELOPED("developed village", 20, 12, 3),
    TOWN("town", 27, 16, 6),
    CITY("city", 40, 22, 10);

    public final String label;
    public final int maxPopulation, people, tech;

    Stage(String label, int maxPopulation, int people, int tech) {
        this.label = label;
        this.maxPopulation = maxPopulation;
        this.people = people;
        this.tech = tech;
    }

    public boolean atLeast(Stage o) {
        return ordinal() >= o.ordinal();
    }
}
