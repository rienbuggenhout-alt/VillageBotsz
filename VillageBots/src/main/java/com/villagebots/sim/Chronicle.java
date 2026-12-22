package com.villagebots.sim;

import java.util.ArrayList;
import java.util.List;

/** The history of the world. Important events are never pushed out by small ones. */
public final class Chronicle {
    private static final int MAX = 400;

    /** weight: 1 daily life, 2 important, 3 changes the world. */
    public record Event(int day, int x, int z, String villages, String text, String consequence, int weight) {}

    public final List<Event> events = new ArrayList<>();

    public void add(int day, Polity where, String others, int weight, String text, String consequence) {
        events.add(new Event(day, where.x(), where.z(), others.isEmpty() ? where.name() : where.name() + ", " + others, text, consequence, weight));
        where.heard(text);
        if (events.size() > MAX) {
            for (int w = 1; w <= 3; w++) {
                for (int i = 0; i < events.size(); i++) {
                    if (events.get(i).weight == w) {
                        events.remove(i);
                        return;
                    }
                }
            }
        }
    }
}
