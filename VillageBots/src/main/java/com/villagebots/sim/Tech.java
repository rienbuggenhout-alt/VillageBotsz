package com.villagebots.sim;

public enum Tech {
    AGRICULTURE("agriculture", "25% more food per level"),
    ARCHITECTURE("architecture", "faster building; bigger stages of the village"),
    MINING("mining", "faster digging and more ore"),
    METALLURGY("metallurgy", "level 1: iron gear, level 2: diamond gear"),
    MILITARY("military", "stronger soldiers and a bigger army"),
    TRADE("trade", "better deals with other villages"),
    ENGINEERING("engineering", "stronger defenses, faster woodcutting");

    public static final int MAX = 3;
    public final String label, effect;

    Tech(String label, String effect) {
        this.label = label;
        this.effect = effect;
    }
}
