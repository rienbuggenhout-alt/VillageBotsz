package com.villagebots.sim;

public enum Government {
    TRIBAL("tribe", "chief"),
    MONARCHY("monarchy", "monarch"),
    DEMOCRACY("democracy", "mayor"),
    COUNCIL("council", "council head"),
    MILITARY("military rule", "general");

    public final String label, title;

    Government(String label, String title) {
        this.label = label;
        this.title = title;
    }
}
