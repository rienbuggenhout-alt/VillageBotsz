package com.villagebots.village;

/** Everything the bots know how to build. "half" is the protected radius around the building's centre. */
public enum BuildType {
    PLAZA("village square", 4),
    MINE("mine", 3),
    COTTAGE("cottage", 5),
    LONGHOUSE("longhouse", 5),
    FARM("farm", 5),
    WELL("well", 3),
    STOREHOUSE("storehouse", 5),
    SMITHY("smithy", 5),
    WATCHTOWER("watchtower", 4),
    LIBRARY("library", 5),
    HALL("town hall", 6),
    BARRACKS("barracks", 5),
    MARKET("market", 5),
    TAVERN("tavern", 5);

    public final String label;
    public final int half;

    BuildType(String label, int half) {
        this.label = label;
        this.half = half;
    }

    public int beds() {
        return this == COTTAGE ? 2 : this == LONGHOUSE ? 3 : 0;
    }

    public String withArticle() {
        if (this == BARRACKS) return label;
        return ("aeiou".indexOf(label.charAt(0)) >= 0 ? "an " : "a ") + label;
    }
}
