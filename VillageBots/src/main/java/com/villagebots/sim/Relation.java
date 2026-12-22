package com.villagebots.sim;

/** What two villages think of each other. */
public final class Relation {
    public enum Treaty { NONE, NON_AGGRESSION, TRADE, ALLIANCE }

    public final int a, b;
    public int score;
    public Treaty treaty = Treaty.NONE;
    public boolean war;
    /** One was founded peacefully by the other. */
    public boolean kin;
    public int warStart, truceUntil;
    public String motive = "";
    /** Which side started the war. */
    public int aggressor;
    /** Resources exchanged so far. */
    public int traded;

    public Relation(int a, int b) {
        this.a = Math.min(a, b);
        this.b = Math.max(a, b);
    }

    public boolean involves(int id) {
        return a == id || b == id;
    }

    public int other(int id) {
        return a == id ? b : a;
    }

    public void change(int d) {
        score = Math.max(-100, Math.min(100, score + d));
    }

    public String status() {
        if (war) return "at war";
        if (treaty == Treaty.ALLIANCE) return "allied";
        return score >= 25 ? "friendly" : score > -15 ? "neutral" : score > -45 ? "suspicious" : "hostile";
    }
}
