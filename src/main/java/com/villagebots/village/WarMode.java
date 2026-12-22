package com.villagebots.village;

public enum WarMode {
    /** Bots never fight players or each other. */
    PEACEFUL,
    /** Bots fight back, and raid players who have hurt them badly. */
    DEFENSIVE,
    /** Armies raid any player who isn't their friend, and other villages. */
    AGGRESSIVE
}
