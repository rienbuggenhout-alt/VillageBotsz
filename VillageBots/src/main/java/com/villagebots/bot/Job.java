package com.villagebots.bot;

public enum Job {
    IDLE("looking for something to do"),
    CHOP("chopping wood"),
    MINE("mining"),
    BUILD("building"),
    PATH("laying a path"),
    FARM("harvesting crops"),
    DEPOSIT("bringing supplies back"),
    HUNT("hunting"),
    TRAIN("training"),
    RAID("off to war"),
    GATHER("spending the evening with friends"),
    SLEEP("going to bed"),
    PATROL("patrolling"),
    STROLL("taking a walk");

    public final String label;

    Job(String label) {
        this.label = label;
    }
}
