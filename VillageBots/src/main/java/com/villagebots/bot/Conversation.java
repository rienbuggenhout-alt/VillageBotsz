package com.villagebots.bot;

import com.villagebots.BotConfig;
import com.villagebots.village.Village;
import java.util.List;

/** Two bots taking turns. The one who started it drives the timing. */
public class Conversation {
    /** first: spoken by the bot who started the conversation. effect: runs when the line is spoken. */
    public record Line(boolean first, String text, Runnable effect) {
        public Line(boolean first, String text) {
            this(first, text, () -> {});
        }
    }

    private final BotEntity a, b;
    private final List<Line> lines;
    private int index;
    private int wait = 10;

    private Conversation(BotEntity a, BotEntity b, List<Line> lines) {
        this.a = a;
        this.b = b;
        this.lines = lines;
    }

    public static void start(BotEntity a, BotEntity b, Village village) {
        Conversation c = new Conversation(a, b, Chatter.conversation(a, b, village));
        a.conversation = c;
        b.conversation = c;
    }

    public BotEntity owner() {
        return a;
    }

    public BotEntity other(BotEntity self) {
        return self == a ? b : a;
    }

    void tick() {
        if (!valid(a) || !valid(b) || a.distanceToSqr(b) > 144) {
            end();
            return;
        }
        if (--wait > 0) return;
        if (index >= lines.size()) {
            int chemistry = 2 + a.trait().harmony(b.trait());
            a.befriend(b, chemistry);
            b.befriend(a, chemistry);
            end();
            return;
        }
        Line line = lines.get(index++);
        (line.first ? a : b).say(line.text);
        line.effect.run();
        wait = BotEntity.readingTime(line.text);
    }

    private static boolean valid(BotEntity bot) {
        return bot.isAlive() && !bot.isRemoved() && !bot.isSleeping() && bot.getTarget() == null && bot.followedPlayer() == null
                && bot.mind().job() != Job.RAID;
    }

    private void end() {
        for (BotEntity bot : new BotEntity[]{a, b}) {
            if (bot.conversation == this) bot.conversation = null;
            double calm = Math.max(0.1, BotConfig.CHATTINESS.get());
            bot.chatCooldown = (int) ((500 + bot.getRandom().nextInt(900)) / calm);
        }
    }
}
