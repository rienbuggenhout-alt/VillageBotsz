package com.villagebots.bot;

public enum Role {
    BUILDER("builder"), LUMBERJACK("lumberjack"), MINER("miner"), FARMER("farmer"), GUARD("guard"),
    /** Never handed out automatically; recruited by the barracks. */
    SOLDIER("soldier"),
    CHILD("child");

    public final String label;

    private static final Role[] CIVILIANS = {BUILDER, LUMBERJACK, MINER, FARMER, GUARD};

    public static Role civilian(int number) {
        return CIVILIANS[number % CIVILIANS.length];
    }

    Role(String label) {
        this.label = label;
    }
}
