package com.villagebots;

import com.villagebots.village.WarMode;
import net.minecraftforge.common.ForgeConfigSpec;

public final class BotConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.IntValue SPEED;
    public static final ForgeConfigSpec.IntValue MAX_POPULATION;
    public static final ForgeConfigSpec.IntValue MAX_VILLAGES;
    public static final ForgeConfigSpec.IntValue VILLAGE_DISTANCE;
    public static final ForgeConfigSpec.IntValue CHAT_RADIUS;
    public static final ForgeConfigSpec.DoubleValue CHATTINESS;
    public static final ForgeConfigSpec.BooleanValue CHAT_IN_CHATBOX;

    public static final ForgeConfigSpec.IntValue CHUNK_RADIUS;
    public static final ForgeConfigSpec.IntValue STOCKPILE;
    public static final ForgeConfigSpec.EnumValue<WarMode> WAR_MODE;
    public static final ForgeConfigSpec.IntValue ARMY_SIZE;
    public static final ForgeConfigSpec.IntValue RAID_INTERVAL;
    public static final ForgeConfigSpec.IntValue RAID_RANGE;
    public static final ForgeConfigSpec.BooleanValue VILLAGE_WARS;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        SPEED = b.comment("How fast bots build, chop and mine. 1 = relaxed, 10 = very fast.")
                .defineInRange("workSpeed", 3, 1, 10);
        MAX_POPULATION = b.comment("Hard limit on people per village. Villages have to grow into towns and cities to get there.")
                .defineInRange("populationLimit", 40, 4, 80);
        MAX_VILLAGES = b.comment("Bots stop founding new villages once a dimension has this many.")
                .defineInRange("maxVillages", 6, 1, 50);
        VILLAGE_DISTANCE = b.comment("Distance in blocks between a village and the new one its settlers found.")
                .defineInRange("villageDistance", 170, 80, 1000);
        CHAT_RADIUS = b.comment("How close a player must be to see bot messages in the chat box.")
                .defineInRange("chatRadius", 24, 0, 256);
        CHATTINESS = b.comment("How often bots start conversations. 0 = never, 1 = normal, 3 = never shut up.")
                .defineInRange("chattiness", 1.0, 0.0, 3.0);
        CHAT_IN_CHATBOX = b.comment("Also print bot speech in the chat box, not only above their heads.")
                .define("showInChatBox", true);
        CHUNK_RADIUS = b.comment("Villages develop without loaded chunks, so this is normally 0.",
                        "Set it to 4 to keep every bot physically active everywhere. That costs a lot of performance.")
                .defineInRange("alwaysLoadedRadius", 0, 0, 8);
        STOCKPILE = b.comment("Bots keep grinding wood and stone until the village has this much of each. They never stop looking for ore.")
                .defineInRange("stockpile", 1500, 100, 100000);
        WAR_MODE = b.comment("PEACEFUL: bots never fight players. DEFENSIVE: they fight back. AGGRESSIVE: their armies come for you.")
                .defineEnum("warMode", WarMode.AGGRESSIVE);
        ARMY_SIZE = b.comment("Number of soldiers that /bots army fills an army up to.")
                .defineInRange("armyCommandSize", 8, 1, 40);
        RAID_INTERVAL = b.comment("Minutes between raids of one village.")
                .defineInRange("raidIntervalMinutes", 20, 1, 600);
        RAID_RANGE = b.comment("Armies attack players up to this many blocks away.")
                .defineInRange("raidRange", 400, 32, 5000);
        VILLAGE_WARS = b.comment("Can villages also go to war with each other?")
                .define("villageWars", true);
        SPEC = b.build();
    }

    private BotConfig() {}

    /** Scales a duration in ticks by the configured work speed (3 is the baseline). */
    public static int ticks(double base) {
        return Math.max(1, (int) Math.round(base * 3.0 / SPEED.get()));
    }
}
