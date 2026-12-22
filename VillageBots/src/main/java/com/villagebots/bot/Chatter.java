package com.villagebots.bot;

import com.villagebots.bot.Conversation.Line;
import com.villagebots.village.BuildType;
import com.villagebots.village.Building;
import com.villagebots.sim.Person;
import com.villagebots.village.Village;
import com.villagebots.village.VillageManager;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;

/** Everything bots say. Lines are picked from what is really going on in the village. */
public final class Chatter {
    private Chatter() {}

    private static String pick(RandomSource r, String... options) {
        return options[r.nextInt(options.length)];
    }

    // ---- bot to bot ----

    static List<Line> conversation(BotEntity a, BotEntity b, Village v) {
        ServerLevel level = (ServerLevel) a.level();
        RandomSource r = a.getRandom();
        List<Line> out = new ArrayList<>();
        greet(out, a, b, r);

        List<Runnable> topics = new ArrayList<>();
        long time = level.getDayTime() % 24000;
        if (time > 12500 && time < 23400) {
            topics.add(() -> campfire(out, a, b, r));
            topics.add(() -> campfire(out, a, b, r));
        }
        if (level.isRaining()) topics.add(() -> rain(out, a, b, r));
        if (!v.news.isEmpty()) {
            topics.add(() -> news(out, a, b, v, r));
            topics.add(() -> news(out, a, b, v, r));
        }
        Building project = null;
        for (Building x : v.buildings) if (!x.done) project = x;
        final Building current = project;
        if (current != null) {
            topics.add(() -> project(out, a, b, v, current, r));
            topics.add(() -> project(out, a, b, v, current, r));
        }
        if (v.missingExtras().size() > 1 && v.wish == null && v.houses() > 1) {
            topics.add(() -> debate(out, a, b, v, r));
            topics.add(() -> debate(out, a, b, v, r));
        }
        if (v.food < 8) topics.add(() -> hungry(out, a, b, v, r));
        Player p = level.getNearestPlayer(a, 14);
        if (p != null && !p.isSpectator()) topics.add(() -> aboutPlayer(out, a, b, p, r));
        if (!v.army.soldiers.isEmpty()) topics.add(() -> war(out, a, b, v, r));
        Person me = a.person(), other = b.person();
        if (me != null && other != null) {
            if (!me.memories.isEmpty()) {
                topics.add(() -> memory(out, a, b, me, other, r));
                topics.add(() -> memory(out, a, b, me, other, r));
            }
            if (v.leaderPerson() != null) {
                topics.add(() -> leader(out, a, b, v, me, other, r));
                if (v.stability < 45) topics.add(() -> leader(out, a, b, v, me, other, r));
            }
            topics.add(() -> dream(out, a, b, me, other, r));
        }
        topics.add(() -> work(out, a, b, r));
        topics.add(() -> smallTalk(out, a, b, v, r));
        topics.add(() -> joke(out, a, b, r));

        topics.get(r.nextInt(topics.size())).run();
        if (r.nextInt(3) == 0) {
            out.add(new Line(true, pick(r, "Anyway, back to work!", "See you later, " + b.botName() + "!", "Right, things to do!")));
            if (r.nextBoolean()) out.add(new Line(false, pick(r, "Bye!", "See you, " + a.botName() + "!", "Later!")));
        }
        return out;
    }

    private static void greet(List<Line> out, BotEntity a, BotEntity b, RandomSource r) {
        int f = a.friendshipWith(b);
        if (f < -30) {
            out.add(new Line(true, pick(r, "Oh. It's you, " + b.botName() + ".", "Watch where you're going, " + b.botName() + ".", "I was hoping to avoid you.")));
            out.add(new Line(false, byMood(b, "Can't we just be nice to each other?", "The feeling is mutual.", "Your aura is very grey today.",
                    "Still mad about the thing with the bucket?", "Say that again, I dare you!", "Let's keep this short.")));
        } else if (f == 0) {
            out.add(new Line(true, "Hey, I don't think we've met. I'm " + a.botName() + ", " + aRole(a) + "."));
            out.add(new Line(false, "Nice to meet you! I'm " + b.botName() + ", " + aRole(b) + "."));
        } else if (f > 40) {
            out.add(new Line(true, pick(r, b.botName() + "! My favorite person!", "There you are, " + b.botName() + "!", "Hey, best friend!")));
            out.add(new Line(false, byMood(b, "Yay, " + a.botName() + "!", "Oh, it's you. Good.", "I was just daydreaming about you showing up!",
                    "Quick, act like we're working!", "Ready for our next adventure?", "Good timing, " + a.botName() + ".")));
        } else {
            out.add(new Line(true, pick(r, "Hi " + b.botName() + "!", "Hey " + b.botName() + ", got a minute?", "Morning, " + b.botName() + ". Or whatever time it is.")));
            out.add(new Line(false, byMood(b, "Hi " + a.botName() + "! Lovely to see you!", "What do you want, " + a.botName() + "?",
                    "Oh! Sorry, I was somewhere else.", "Hi! I didn't do it!", "Hey! Seen any monsters?", "Hey. Make it quick, I'm busy.")));
        }
    }

    private static String aRole(BotEntity b) {
        return "the " + b.role().label;
    }

    private static void news(List<Line> out, BotEntity a, BotEntity b, Village v, RandomSource r) {
        List<String> list = new ArrayList<>(v.news);
        String n = list.get(r.nextInt(list.size()));
        out.add(new Line(true, pick(r, "Did you hear? ", "Big news: ", "Have you heard already? ") + n + "!"));
        if (n.endsWith(" died")) {
            out.add(new Line(false, byMood(b, "Oh no... that's terrible.", "This world is dangerous. I keep saying it.", "I hope there are nice clouds up there.",
                    "I don't even have a joke for that.", "We'll make those monsters pay!", "We need more torches and a watchtower.")));
            out.add(new Line(true, "Let's stay close together at night."));
        } else if (n.contains("diamonds")) {
            out.add(new Line(false, byMood(b, "Diamonds?! That's amazing!", "And I got a pocket full of gravel. Typical.", "Imagine a castle made of diamonds...",
                    "Did they dig straight down? Never dig straight down.", "Diamond sword! I want a diamond sword!", "Three of those make a full set of gear at the smithy.")));
        } else {
            out.add(new Line(false, byMood(b, "Oh, that's wonderful!", "Hmpf. Nobody tells me anything.", v.name + " is turning into something special.",
                    "And I missed it, because I was fighting a chicken.", "We're getting stronger every day!", "Good. That was on my list.")));
        }
    }

    private static void project(List<Line> out, BotEntity a, BotEntity b, Village v, Building p, RandomSource r) {
        int percent = p.steps().isEmpty() ? 0 : p.progress * 100 / p.steps().size();
        out.add(new Line(true, pick(r, "How's the " + p.type.label + " coming along?", "What's happening with the " + p.type.label + "?")));
        if (percent < 10) out.add(new Line(false, "Just getting started. We're building it because " + v.reasonFor(p.type) + "."));
        else out.add(new Line(false, "About " + percent + "% done!" + (percent > 75 ? " Almost there!" : "")));
        if (v.wood < p.remainingWood()) {
            out.add(new Line(true, "We're still short on wood. Only " + v.wood + " planks left."));
            out.add(new Line(false, b.role() == Role.LUMBERJACK ? "On it. Those trees won't know what hit them." : "Someone should grab an axe, then."));
        } else if (v.stone < p.remainingStone()) {
            out.add(new Line(true, "We need more stone though, we have " + v.stone + "."));
            out.add(new Line(false, b.role() == Role.MINER ? "Back into the mine I go!" : "The mine is that way. After you!"));
        } else {
            out.add(new Line(true, byMood(a, "It's going to be so pretty!", "It'd better not collapse.", "I can already see it finished in my head.",
                    "Can we add a slide?", "Let's finish it today!", "And we have all the materials. Perfect.")));
        }
    }

    /** They disagree, one of them wins, and the village really builds it. */
    private static void debate(List<Line> out, BotEntity a, BotEntity b, Village v, RandomSource r) {
        List<BuildType> options = v.missingExtras();
        BuildType x = options.remove(r.nextInt(options.size()));
        BuildType y = options.get(r.nextInt(options.size()));
        out.add(new Line(true, "I think we should build " + x.withArticle() + " next. " + cap(v.reasonFor(x)) + "."));
        out.add(new Line(false, "Really? I'd rather have " + y.withArticle() + ". " + cap(v.reasonFor(y)) + "."));
        if (r.nextBoolean()) {
            out.add(new Line(true, byMood(a, "Pretty please?", "My idea is better and you know it.", "But picture it at sunset!",
                    "Rock, paper, scissors? ... Ha! I win!", "I'll defend my idea to the end!", "I already made a drawing.")));
            out.add(new Line(false, "Okay, okay. " + cap(x.withArticle()) + " it is!", () -> v.wish = x));
        } else {
            out.add(new Line(true, byMood(a, "Ooh, that's actually a great idea!", "Fine. But I'm not carrying the bricks.", "Hmm, I like how you think.",
                    "You had me at '" + y.label + "'.", "Deal! Let's do it!", "That does make more sense."), () -> v.wish = y));
            out.add(new Line(false, "Great, " + y.withArticle() + " then!"));
        }
    }

    private static void work(List<Line> out, BotEntity a, BotEntity b, RandomSource r) {
        out.add(new Line(true, "What are you up to?"));
        out.add(new Line(false, "I'm " + b.mind().job().label + ". " + byMood(b, "I love it!", "My back hurts.", "It gives me time to think.",
                "Living the dream.", "It keeps me strong!", "It has to be done.")));
        switch (r.nextInt(3)) {
            case 0 -> {
                out.add(new Line(true, "Being " + aRole(b) + " suits you."));
                out.add(new Line(false, byMood(b, "Aww, thank you!", "Don't get sentimental.", "I always felt it was destiny.", "It's the haircut.", "Somebody has to!", "I know.")));
            }
            case 1 -> out.add(new Line(true, "Better you than me. I'm sticking with being " + aRole(a) + "."));
            default -> {
                out.add(new Line(true, "Need a hand?"));
                out.add(new Line(false, "I've got it, but thanks for asking!"));
            }
        }
    }

    private static void smallTalk(List<Line> out, BotEntity a, BotEntity b, Village v, RandomSource r) {
        switch (r.nextInt(6)) {
            case 0 -> {
                out.add(new Line(true, "Do you ever wonder why everything is made of cubes?"));
                out.add(new Line(false, byMood(b, "Cubes are cute!", "No.", "All the time. What if there are... spheres?", "Speak for yourself, I'm all curves.",
                        "Cubes are easier to hit.", "They stack well.")));
            }
            case 1 -> {
                out.add(new Line(true, "How do you like living in " + v.name + "?"));
                out.add(new Line(false, byMood(b, "Best place in the world!", "It was quieter when there were fewer of us.", "Someday songs will be sung about it.",
                        "The rent is great.", "I'd defend it with my life.", v.population() + " people, " + v.beds() + " beds. Not bad.")));
            }
            case 2 -> {
                out.add(new Line(true, "I saw a sheep staring at me this morning."));
                out.add(new Line(false, "What did it want?"));
                out.add(new Line(true, "I don't know. It just stared. For an hour."));
                out.add(new Line(false, byMood(b, "Maybe it likes you!", "I'd have stared back.", "Maybe it knows something we don't.", "Sounds baaad.", "Never show fear.", "Did it have wool? We need beds.")));
            }
            case 3 -> {
                out.add(new Line(true, "If you could go anywhere, where would you go?"));
                out.add(new Line(false, byMood(b, "Right here is fine!", "Somewhere without people.", "Over the ocean, to see where the sun sleeps.",
                        "The Nether. I hear it's warm.", "The End. I want to see a dragon.", "To the storehouse. I forgot my shovel.")));
                out.add(new Line(true, "Ha, I should have guessed."));
            }
            case 4 -> {
                out.add(new Line(true, "Did you replant those trees?"));
                out.add(new Line(false, "Always. One down, one planted."));
                out.add(new Line(true, "Good. I like the view."));
            }
            default -> {
                out.add(new Line(true, "Something hissed behind me yesterday."));
                out.add(new Line(false, "What did you do?!"));
                out.add(new Line(true, byMood(a, "I waved at it!", "I told it to go away.", "I thought it was the wind singing.", "I said 'bless you'.", "I hissed back.", "I ran. Obviously.")));
            }
        }
    }

    private static void joke(List<Line> out, BotEntity a, BotEntity b, RandomSource r) {
        String[][] jokes = {
                {"Why did the creeper cross the road?", "To get to the other ssssside."},
                {"What's a skeleton's favorite instrument?", "The trom-bone."},
                {"Why don't endermen play hide and seek?", "Because nobody dares to look for them."},
                {"What do you call a miner without a torch?", "Lost."},
                {"What's a zombie's favorite food?", "I didn't stay long enough to ask."}};
        String[] j = jokes[r.nextInt(jokes.length)];
        out.add(new Line(true, "Want to hear a joke? " + j[0]));
        out.add(new Line(false, pick(r, "I don't know, tell me.", "Oh no. Go on then.", "Is this the same one as last week?")));
        out.add(new Line(true, j[1]));
        out.add(new Line(false, byMood(b, "Hahaha! Another one!", "...I want that minute of my life back.", "Heh. I like that one.", "I'm stealing that.",
                "HA! Good one!", "That was statistically your best one yet.")));
    }

    private static void rain(List<Line> out, BotEntity a, BotEntity b, RandomSource r) {
        out.add(new Line(true, pick(r, "This rain, huh.", "I'm soaked.")));
        out.add(new Line(false, byMood(b, "The crops will love it!", "I hate rain.", "Listen to it... so peaceful.", "Free shower!", "A bit of water never hurt anyone.",
                "At least it puts out fires.")));
    }

    private static void campfire(List<Line> out, BotEntity a, BotEntity b, RandomSource r) {
        if (r.nextBoolean()) {
            out.add(new Line(true, "Look at all those stars."));
            out.add(new Line(false, byMood(b, "So pretty!", "I'd rather be looking at the inside of my eyelids.", "I think they're villages, very far away.",
                    "I count four. No, five. I lost count.", "And under them: monsters.", "A clear sky. Good weather tomorrow.")));
            out.add(new Line(true, "Mmm. Maybe somebody up there is looking at us."));
        } else {
            out.add(new Line(true, "Want to hear a scary story?"));
            out.add(new Line(false, "At night? Outside? ...Okay."));
            out.add(new Line(true, "It was dark. There was one torch left. And then... it said 'ssss'."));
            out.add(new Line(false, byMood(b, "Eek! Stop it!", "That's just a normal Tuesday.", "I'm going to dream about that.", "Did it at least say hello first?",
                    "I'd have punched it.", "That's why you bring two torches.")));
        }
    }

    private static void war(List<Line> out, BotEntity a, BotEntity b, Village v, RandomSource r) {
        if (v.army.raid() != null) {
            out.add(new Line(true, "Our army is fighting " + v.army.raid().targetName() + " right now."));
            out.add(new Line(false, byMood(b, "They'll all come home safe, I know it!", "War. Always so noisy.", "I wish we could just be friends.",
                    "I offered to go. They laughed.", "I should be out there with them!", "We need to keep the supplies coming.")));
            return;
        }
        int n = v.army.soldiers.size();
        out.add(new Line(true, "We have " + n + (n == 1 ? " soldier" : " soldiers") + " now. Do you think that's enough?"));
        out.add(new Line(false, byMood(b, "I feel very safe!", "It's never enough.", "I dream of a world without swords.", "Depends. Are we fighting chickens?",
                "Give me a sword and it's one more!", "With " + v.iron + " iron in stock? They need better gear first.")));
        if (r.nextBoolean()) out.add(new Line(true, "Then we'd better keep grinding."));
    }

    /** Prefers what made the biggest impression. */
    private static Person.Memory memorable(Person p, RandomSource r) {
        Person.Memory best = p.memories.get(r.nextInt(p.memories.size()));
        for (int i = 0; i < 2; i++) {
            Person.Memory m = p.memories.get(r.nextInt(p.memories.size()));
            if (m.weight() > best.weight()) best = m;
        }
        return best;
    }

    private static String ago(int days) {
        return days <= 0 ? "today" : days == 1 ? "yesterday" : days + " days ago";
    }

    private static void memory(List<Line> out, BotEntity a, BotEntity b, Person me, Person other, RandomSource r) {
        int day = VillageManager.get((ServerLevel) a.level()).day();
        Person.Memory m = memorable(me, r);
        out.add(new Line(true, "I keep thinking about " + ago(day - m.day()) + ": " + m.text() + "."));
        boolean shared = other.memories.stream().anyMatch(x -> x.day() == m.day() && x.text().equals(m.text()));
        if (shared) {
            out.add(new Line(false, byMood(b, "Me too! We went through that together.", "Don't remind me.", "I still see it when I close my eyes.",
                    "I remember. You were hiding behind a barrel.", "We came out stronger.", "I was there. We should learn from it.")));
        } else {
            out.add(new Line(false, byMood(b, "Thank you for telling me!", "And? Life goes on.", "That sounds like the start of a song.",
                    "Things like that never happen to me.", "That takes courage to talk about.", "Good to know.")));
            if (!other.memories.isEmpty() && r.nextBoolean()) {
                Person.Memory n = memorable(other, r);
                out.add(new Line(false, "For me it was " + ago(day - n.day()) + ": " + n.text() + "."));
            }
        }
    }

    private static void leader(List<Line> out, BotEntity a, BotEntity b, Village v, Person me, Person other, RandomSource r) {
        Person l = v.leaderPerson();
        String title = v.government.title + " " + l.name;
        if (l == me || l == other) {
            boolean first = l == me;
            int op = (first ? other : me).opinion(l.id);
            out.add(new Line(!first, op > 15 ? "You're doing a great job as " + v.government.title + "." : op < -15 ? "People aren't happy with you, you know."
                    : "How is it, being " + v.government.title + "?"));
            out.add(new Line(first, v.approval() > 55 ? "Thank you. " + v.name + " deserves the best." : "It's a heavy job. I know not everybody agrees with me."));
            return;
        }
        int x = me.opinion(l.id), y = other.opinion(l.id);
        out.add(new Line(true, x > 15 ? "I'm glad we have " + title + "." : x < -15 ? title + " is ruining this village." : "What do you think of " + title + "?"));
        out.add(new Line(false, y > 15 ? "I'd follow " + l.name + " anywhere." : y < -15 ? "We need somebody new. Soon." : "Could be better, could be worse."));
        if (x > 15 && y < -15 || x < -15 && y > 15) {
            out.add(new Line(true, "We'll never agree on that.", () -> {
                a.befriend(b, -4);
                b.befriend(a, -4);
            }));
        } else if (x < -15 && y < -15) {
            out.add(new Line(true, "Careful who hears you say that.", () -> v.stability = Math.max(0, v.stability - 1)));
        }
    }

    private static void dream(List<Line> out, BotEntity a, BotEntity b, Person me, Person other, RandomSource r) {
        out.add(new Line(true, "What do you want most in life?"));
        out.add(new Line(false, "Me? I want " + other.trait.dream + "."));
        int h = me.trait.harmony(other.trait);
        out.add(new Line(true, h > 0 ? "I like that. I want " + me.trait.dream + "." : h < 0 ? "Hm. I don't think we're very alike." : "Everybody needs a dream."));
    }

    private static void hungry(List<Line> out, BotEntity a, BotEntity b, Village v, RandomSource r) {
        out.add(new Line(true, "My stomach is growling. How much food is left?"));
        out.add(new Line(false, v.food <= 0 ? "Nothing. Not a crumb." : "Enough for " + v.food + " small bites."));
        out.add(new Line(true, v.has(BuildType.FARM) ? "Come on, wheat, grow faster!" : "We really need a farm."));
    }

    private static void aboutPlayer(List<Line> out, BotEntity a, BotEntity b, Player p, RandomSource r) {
        String name = p.getName().getString();
        out.add(new Line(true, "Psst... " + name + " is watching us."));
        out.add(new Line(false, byMood(b, "Hi " + name + "! *waves*", "Tell them to pick up a shovel.", "I wonder what their world is like.",
                "Act natural. ACT NATURAL.", "They look strong. Good to have around.", "Maybe they brought wood. We can always use wood.")));
        if (r.nextBoolean()) out.add(new Line(true, "I like having " + name + " here. It feels safer."));
    }

    /** Order: cheerful, grumpy, dreamer, joker, brave, practical. */
    private static String byMood(BotEntity b, String cheerful, String grumpy, String dreamer, String joker, String brave, String practical) {
        return switch (b.personality()) {
            case CHEERFUL -> cheerful;
            case GRUMPY -> grumpy;
            case DREAMER -> dreamer;
            case JOKER -> joker;
            case BRAVE -> brave;
            case PRACTICAL -> practical;
        };
    }

    private static String cap(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ---- single lines ----

    static String goodMorning(BotEntity b) {
        return byMood(b, "Good morning, everyone!", "Morning already? Ugh.", "I had the strangest dream...", "I slept like a block.",
                "Up! There's work to do!", "Good morning. Slept eight hours exactly.");
    }

    static String finished(BotEntity b, BuildType type) {
        return byMood(b, "Yay! The " + type.label + " is finished!", "There. The " + type.label + " is done. You're welcome.",
                "The " + type.label + "... just like I imagined it.", "One " + type.label + ", hardly any blocks left over!",
                "Another victory: the " + type.label + " stands!", "The " + type.label + " is done. Next!");
    }

    static String mourn(BotEntity b, BotEntity dead) {
        return b.friendshipWith(dead) >= 40 ? "No! " + dead.botName() + "! You were my best friend..."
                : pick(b.getRandom(), "Oh no, " + dead.botName() + "!", "We'll miss you, " + dead.botName() + ".", dead.botName() + "... rest well.");
    }

    static String status(BotEntity b, @Nullable Village v) {
        if (v == null) return "Hi! I'm " + b.botName() + ". I'm looking for a place to start a village.";
        return "Hi! I'm " + b.botName() + ", " + aRole(b) + " of " + v.name + ". Right now I'm " + b.mind().job().label + ".";
    }

    // ---- replies to players ----

    public static void reply(BotEntity b, Player p, String message) {
        String m = " " + message.toLowerCase().replaceAll("[^\\p{L}\\p{N}' ]", " ") + " ";
        Village v = b.village();
        RandomSource r = b.getRandom();
        String name = p.getName().getString();
        Person me = b.person();
        if (me != null) {
            int day = VillageManager.get((ServerLevel) b.level()).day();
            int op = me.opinion(p.getUUID());
            if (op < -40 && has(m, "follow", "help", " hi ", " hello ", " hey ")) {
                Person.Memory why = me.memories.stream().filter(x -> x.text().contains(name)).reduce((x, y) -> y).orElse(null);
                b.say(why == null ? "I don't trust you, " + name + "." : "I haven't forgotten, " + name + ". " + why.text().replace(name, "You") + ".");
                return;
            }
            for (Person o : v.people.values()) {
                if (o == me || !m.contains(" " + o.name.toLowerCase() + " ") || !has(m, "think", "know", "about", "like")) continue;
                int f = me.opinion(o.id);
                b.say(o.id.equals(me.partner) ? o.name + "? The love of my life." : f >= 40 ? o.name + " is a good friend of mine." : f <= -40 ? "I can't stand " + o.name + "."
                        : f > 10 ? o.name + "? Nice, a bit " + o.trait.label + "." : f < -10 ? "We don't really get along." : "We don't talk that much.");
                return;
            }
            if (has(m, "remember", "history", "your past", "your story", "memor")) {
                if (me.memories.isEmpty()) b.say("Nothing much has happened to me yet.");
                else {
                    Person.Memory x = memorable(me, r);
                    b.say("I'm " + me.age(day) + " days old. What I remember best was " + ago(day - x.day()) + ": " + x.text() + ".");
                }
                return;
            }
            if (has(m, "leader", "chief", "mayor", "king", "queen", "boss", "in charge")) {
                Person l = v.leaderPerson();
                b.say(l == null ? "Nobody is in charge right now." : l == me ? "That's me. I'm the " + v.government.title + " of " + v.name + "."
                        : l.name + " is our " + v.government.title + ". " + (me.opinion(l.id) > 15 ? "I'm happy about that." : me.opinion(l.id) < -15 ? "Sadly." : "It's fine, I guess."));
                return;
            }
            if (has(m, "family", "married", "partner", "wife", "husband", "parents", "children")) {
                Person x = me.partner == null ? null : v.people.get(me.partner);
                b.say((x == null ? "I'm not married." : "I'm married to " + x.name + ".") + (me.parents.isEmpty() ? "" : " My parents are " + me.parents + "."));
                return;
            }
            if (has(m, "dream", "want", "goal", "ambition")) {
                b.say("I want " + me.trait.dream + ".");
                return;
            }
            if (has(m, "your village", "about the village", "about this village", "this place")) {
                b.say(v.name + " is a " + v.stage.label + " with " + v.population() + " people. " + (v.happiness > 60 ? "Life is good here." : v.happiness < 40 ? "Things are hard right now." : "We get by."));
                return;
            }
        }
        if (has(m, "follow", "come with", "come here", "volg")) {
            if (!p.equals(b.followedPlayer())) b.toggleFollow(p);
            else b.say("I'm right behind you!");
        } else if (v != null && has(m, "peace", "truce", "surrender", "vrede")) {
            if (v.army.makePeace((ServerLevel) b.level(), p, false)) b.say("Alright, " + name + ". " + v.name + " will leave you alone for three days.");
            else b.say("After what you did? Bring us some supplies first, then we'll talk.");
        } else if (v != null && has(m, "army", "soldier", " war ")) {
            b.say(v.army.raid() != null ? "We're at war with " + v.army.raid().targetName() + "!"
                    : v.army.soldiers.isEmpty() ? "We don't have an army yet." : "We have " + v.army.soldiers.size() + " soldiers, so behave.");
        } else if (has(m, "stop", "stay", "go back", "back to work")) {
            b.stopFollowing();
            b.say("Okay, back to work!");
        } else if (v != null && has(m, " build")) {
            BuildType wanted = null;
            for (BuildType t : v.missingExtras()) if (m.contains(t.label) || m.contains(t.label.replace("town ", " "))) wanted = t;
            if (wanted != null) {
                v.wish = wanted;
                b.say("Good idea, " + name + "! We'll build " + wanted.withArticle() + " as soon as we can.");
            } else {
                Building cur = null;
                for (Building x : v.buildings) if (!x.done) cur = x;
                b.say(cur == null ? "Nothing right now. Any ideas? A library, a smithy, a watchtower, a town hall?"
                        : "We're building " + cur.type.withArticle() + ", because " + v.reasonFor(cur.type) + ".");
            }
        } else if (v != null && has(m, "need", "help", "supplies", "resources")) {
            b.say("We have " + v.wood + " planks, " + v.stone + " stone and " + v.food + " food. Right-click me with anything you can spare!");
        } else if (v != null && has(m, "news", "happen", "what's up", "whats up")) {
            b.say(v.news.isEmpty() ? "It's been quiet lately." : "Well, " + v.news.peekFirst() + "!");
        } else if (has(m, "doing", "who are you", "your name", "job")) {
            b.say(status(b, v));
        } else if (has(m, "thank", "good job", "nice", "beautiful", "love")) {
            b.say(byMood(b, "Aww, thank you, " + name + "!", "Hmpf. Thanks, I guess.", "That means a lot to me.", "Stop it, I'm blushing!", "We're just getting started!",
                    "Thanks. We work hard."));
        } else if (has(m, " hi ", " hello ", " hey ", " hoi ", " hallo ", " yo ")) {
            b.say(byMood(b, "Hi " + name + "! Welcome!", "Oh. Hello.", "Hello, traveler...", "Hey! You owe me five emeralds. Just kidding!", "Hail, " + name + "!", "Hello " + name + ". What do you need?"));
        } else if (m.contains("joke")) {
            b.say("Why did the creeper cross the road? To get to the other ssssside!");
        } else {
            b.say(pick(r, "Hmm, I'll have to think about that.", "Interesting! Tell me more later, I'm " + b.mind().job().label + ".",
                    "I'm just a simple " + b.role().label + ", " + name + ".", "Ask me about news, supplies, or what we're building!"));
        }
    }

    private static boolean has(String message, String... words) {
        for (String w : words) if (message.contains(w)) return true;
        return false;
    }
}
