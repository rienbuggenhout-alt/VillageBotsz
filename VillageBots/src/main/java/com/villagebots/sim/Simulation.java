package com.villagebots.sim;

import com.villagebots.bot.Role;
import com.villagebots.village.BuildType;
import java.util.*;
import javax.annotation.Nullable;

/**
 * One day in the life of every village. Runs once per Minecraft day whether or not anybody is near.
 * Work that loaded bots did for real is not counted again: see {@link Polity#away}.
 */
public final class Simulation {
    /** What the simulation needs from the game. */
    public interface Host {
        boolean peaceful();

        boolean villageWars();

        int maxPopulation();

        int maxVillages();

        /** Founds a village somewhere near the parent. Settlers have already been chosen. */
        void colony(Polity parent, List<Person> settlers, boolean rebels);

        /** Moves a loaded bot to another village. False if there is no loaded bot. */
        boolean relocate(Person p, Polity from, Polity to);

        /** True while soldiers of these villages are fighting for real. */
        boolean fighting(Polity a, Polity b);
    }

    private static final int CONTACT_DISTANCE = 1500;

    private final Collection<? extends Polity> all;
    private final Map<Long, Relation> relations;
    private final Chronicle chronicle;
    private final Host host;
    private final Random rand;
    private int day;

    public Simulation(Collection<? extends Polity> all, Map<Long, Relation> relations, Chronicle chronicle, Host host, Random rand) {
        this.all = all;
        this.relations = relations;
        this.chronicle = chronicle;
        this.host = host;
        this.rand = rand;
    }

    public void runDay(int day) {
        this.day = day;
        for (Polity p : living()) {
            age(p);
            economy(p);
            misfortune(p);
            construction(p);
            social(p);
            politics(p);
            assignJobs(p);
            research(p);
            mood(p);
            population(p);
            develop(p);
        }
        diplomacy();
    }

    private List<Polity> living() {
        List<Polity> out = new ArrayList<>();
        for (Polity p : all) {
            if (p.abandoned) continue;
            if (p.people.isEmpty()) {
                p.abandoned = true;
                chronicle.add(day, p, "", 3, p.name() + " was abandoned", "only empty houses remain");
                for (Relation r : relations.values()) if (r.involves(p.id())) r.war = false;
            } else out.add(p);
        }
        return out;
    }

    private boolean chance(double c) {
        return rand.nextDouble() < c;
    }

    /** Rounds up or down at random so small amounts still add up over time. */
    private int roll(double v) {
        int n = (int) Math.floor(v);
        return n + (chance(v - n) ? 1 : 0);
    }

    private <T> T pick(List<T> l) {
        return l.get(rand.nextInt(l.size()));
    }

    private List<Person> adults(Polity v) {
        List<Person> out = new ArrayList<>();
        for (Person p : v.people.values()) if (p.adult(day)) out.add(p);
        return out;
    }

    // ---- daily life ----

    private void age(Polity v) {
        for (Person p : new ArrayList<>(v.people.values())) {
            if (p.age(day) > p.lifespan() && chance(0.2)) {
                boolean led = p.id.equals(v.leader);
                v.bury(p.id, day, "died of old age");
                chronicle.add(day, v, "", led ? 2 : 1, (led ? v.government.title + " " : "") + p.name + " died of old age, " + p.age(day) + " days old",
                        led ? v.name() + " needs a new leader" : "friends and family mourn");
            } else if (p.age(day) == Person.ADULT && p.role == Role.CHILD) {
                p.role = Role.civilian(rand.nextInt(4));
                p.remember(day, "I grew up in " + v.name(), 5);
            }
            if (p.fear > 0) p.fear--;
        }
    }

    private void economy(Polity v) {
        double f = v.away;
        int cap = v.storage();
        double spirit = 0.6 + 0.4 * v.happiness / 100;
        if (f > 0) {
            double wood = 0, stone = 0, food = 0, iron = 0, coal = 0, gold = 0, diamonds = 0;
            int fields = v.built(BuildType.FARM) * 3;
            boolean mine = v.built(BuildType.MINE) > 0;
            for (Person p : adults(v)) {
                // Small settlements live off the land: berries, fish and game for everyone.
                if (v.stage == Stage.SETTLEMENT) food += 5;
                switch (p.role) {
                    case LUMBERJACK -> wood += 90 * (1 + 0.2 * v.level(Tech.ENGINEERING));
                    case MINER -> {
                        double m = mine ? 1 + 0.3 * v.level(Tech.MINING) : 0.2;
                        stone += 80 * m;
                        coal += 5 * m;
                        iron += 4 * m;
                        gold += 0.8 * m;
                        diamonds += 0.25 * m;
                    }
                    case FARMER -> {
                        if (fields-- > 0) food += 26 * (1 + 0.25 * v.level(Tech.AGRICULTURE));
                        else food += 7;
                    }
                    case BUILDER -> wood += 15;
                    case SOLDIER -> {}
                    default -> food += 3;
                }
            }
            v.wood = add(v.wood, wood * f * spirit, cap);
            v.stone = add(v.stone, stone * f * spirit, cap);
            v.iron = add(v.iron, iron * f * spirit, cap / 2);
            v.coal = add(v.coal, coal * f * spirit, cap / 2);
            v.gold = add(v.gold, gold * f * spirit, cap / 4);
            v.diamonds = add(v.diamonds, diamonds * f * spirit, cap / 8);
            v.food = add(v.food, food * f * spirit, cap);
            v.food = Math.max(0, v.food - roll(v.population() * 5 * f));
        }
        if (v.built(BuildType.SMITHY) > 0 && v.level(Tech.METALLURGY) > 0) {
            for (int i = 0; i < 2 && v.arms < v.soldiers() + 2 && v.iron >= 6 && v.coal >= 2; i++) {
                v.iron -= 6;
                v.coal -= 2;
                v.arms++;
            }
        }
        if (v.built(BuildType.MARKET) > 0) v.coins += roll(v.population() * 0.3 * (1 + 0.3 * v.level(Tech.TRADE)));

        if (v.food <= 0) {
            v.hungryDays++;
            if (v.hungryDays == 2) {
                chronicle.add(day, v, "", 2, "a famine began in " + v.name(), "people are leaving");
                v.witness(day, "the famine", 8, -8);
            }
            if (v.hungryDays > 3 && v.population() > 2 && chance(0.4)) {
                Person gone = pick(new ArrayList<>(v.people.values()));
                v.bury(gone.id, day, "left because of the hunger");
            }
        } else if (v.food > v.population() * 2) {
            if (v.hungryDays >= 2) chronicle.add(day, v, "", 2, "the famine in " + v.name() + " is over", "the granaries fill up again");
            v.hungryDays = 0;
        }
    }

    /** Bad luck keeps big villages from growing fat and lazy. */
    private void misfortune(Polity v) {
        if (!v.stage.atLeast(Stage.VILLAGE)) return;
        if (v.built(BuildType.FARM) > 0 && chance(0.012)) {
            v.food /= 8;
            v.witness(day, "the failed harvest", 6, -3);
            chronicle.add(day, v, "", 2, "the harvest failed in " + v.name(), "most of the food is lost");
        }
        if (v.population() > 14 && chance(0.0005 * v.population() * (v.built(BuildType.WELL) > 0 ? 0.5 : 1))) {
            int dead = 0;
            for (Person p : new ArrayList<>(v.people.values())) {
                if (chance(p.age(day) > 50 ? 0.35 : 0.12)) {
                    v.bury(p.id, day, "died of the sickness");
                    dead++;
                }
            }
            if (dead > 0) {
                v.witness(day, "the sickness", 9, -4);
                v.happiness = Math.max(0, v.happiness - 25);
                chronicle.add(day, v, "", 3, "a sickness struck " + v.name(), dead + " people died");
            }
        }
        if (chance(0.006)) {
            v.damage(1);
            chronicle.add(day, v, "", 1, "a fire damaged a building in " + v.name(), "builders are repairing it");
        }
    }

    private int add(int stock, double amount, int cap) {
        return stock >= cap ? stock : Math.min(cap, stock + roll(amount));
    }

    private void construction(Polity v) {
        if (v.away <= 0) return;
        int builders = 0;
        for (Person p : adults(v)) builders += p.role == Role.BUILDER ? 3 : p.role == Role.SOLDIER || p.role == Role.GUARD ? 0 : 1;
        v.constructAway(roll(builders * 300 * v.away * (1 + 0.25 * v.level(Tech.ARCHITECTURE))));
    }

    // ---- people ----

    private void social(Polity v) {
        List<Person> adults = adults(v);
        if (adults.size() < 2) return;
        for (Person p : adults) {
            Person o = pick(adults);
            if (rand.nextInt(3) > 0) {
                // People seek out those they already like, above all their partner.
                for (int i = 0; i < 3; i++) {
                    Person c = pick(adults);
                    if (c != p && p.opinion(c.id) > p.opinion(o.id)) o = c;
                }
            }
            if (o == p) continue;
            int d = rand.nextInt(8) - 2 + p.trait.harmony(o.trait) * 2 + (v.happiness - 50) / 25;
            int before = p.opinion(o.id);
            p.feel(o.id, d);
            o.feel(p.id, d + rand.nextInt(3) - 1);
            int now = p.opinion(o.id);
            if (before < 40 && now >= 40) {
                p.remember(day, "I became good friends with " + o.name, 5);
                o.remember(day, p.name + " and I became good friends", 5);
            } else if (now < -40 && chance(0.15)) {
                p.remember(day, "I had a huge fight with " + o.name, 5);
                o.remember(day, p.name + " picked a fight with me", 5);
                chronicle.add(day, v, "", 1, p.name + " and " + o.name + " had a fight", "they won't speak to each other");
            }
            if (p.partner == null && o.partner == null && now >= 45 && o.opinion(p.id) >= 45 && !related(p, o) && chance(0.3)) {
                p.partner = o.id;
                o.partner = p.id;
                p.remember(day, "I married " + o.name, 9);
                o.remember(day, "I married " + p.name, 9);
                chronicle.add(day, v, "", 1, p.name + " and " + o.name + " got married", "the whole village celebrated");
            }
            if (p.trait == Trait.AMBITIOUS || chance(0.15)) p.influence++;
        }
        Person l = v.leaderPerson();
        if (l != null) l.influence++;
    }

    private static boolean related(Person a, Person b) {
        return !a.parents.isEmpty() && (a.parents.equals(b.parents) || a.parents.contains(b.name)) || b.parents.contains(a.name);
    }

    private void population(Polity v) {
        int cap = Math.min(v.stage.maxPopulation, host.maxPopulation());
        for (Person p : adults(v)) {
            if (p.partner == null || p.id.compareTo(p.partner) > 0 || p.age(day) > 60) continue;
            Person o = v.people.get(p.partner);
            if (o == null) {
                p.partner = null;
                continue;
            }
            if (v.population() < cap && v.beds() > v.population() && v.food > v.population() * 4 && chance(0.15)) {
                Person child = new Person(new UUID(rand.nextLong(), rand.nextLong()), Names.fresh(rand, v.people.values()),
                        chance(0.6) ? (rand.nextBoolean() ? p : o).trait : Trait.values()[rand.nextInt(6)], Role.CHILD, day);
                child.parents = p.name + " and " + o.name;
                child.feel(p.id, 60);
                child.feel(o.id, 60);
                v.people.put(child.id, child);
                p.remember(day, "our child " + child.name + " was born", 9);
                o.remember(day, "our child " + child.name + " was born", 9);
                chronicle.add(day, v, "", 1, child.name + " was born, child of " + child.parents, v.name() + " grows");
            }
        }
        // Newcomers from far away, if the village is worth moving to.
        for (int i = 0; i < 2; i++) {
            if (v.population() >= cap || v.beds() <= v.population() || v.food <= v.population() * 4 || v.happiness < 45 || !chance(0.6)) break;
            Person p = new Person(new UUID(rand.nextLong(), rand.nextLong()), Names.fresh(rand, v.people.values()),
                    Trait.values()[rand.nextInt(6)], Role.civilian(rand.nextInt(4)), day - 15 - rand.nextInt(25));
            p.remember(day, "I moved to " + v.name(), 6);
            v.people.put(p.id, p);
            v.heard(p.name + " moved in");
        }
        // A full and confident village sends out settlers.
        Trait t = v.leaderTrait();
        boolean eager = t == Trait.AMBITIOUS || t == Trait.CURIOUS;
        if (v.stage.atLeast(Stage.VILLAGE) && v.population() >= cap * (eager ? 0.75 : 0.95) && v.happiness > 50 && v.food > 60
                && v.wood > 100 && day - v.lastColony > (eager ? 10 : 20) && living().size() < host.maxVillages() && chance(0.3)) {
            List<Person> go = settlers(v, Math.max(3, v.population() / 5), false);
            if (go.size() >= 3) {
                v.lastColony = day;
                v.food -= 30;
                v.wood -= 60;
                host.colony(v, go, false);
            }
        }
    }

    private List<Person> settlers(Polity v, int n, boolean rebels) {
        List<Person> l = adults(v);
        l.removeIf(p -> p.id.equals(v.leader) || p.role == Role.SOLDIER && !rebels || rebels && v.leader != null && p.opinion(v.leader) > 20);
        Collections.shuffle(l, rand);
        l.sort(Comparator.comparingInt(p -> (p.trait == Trait.CURIOUS || p.trait == Trait.AMBITIOUS ? -40 : 0)
                + (v.leader == null ? 0 : p.opinion(v.leader))));
        return new ArrayList<>(l.subList(0, Math.min(n, l.size())));
    }

    /** Two or so people change jobs per day, towards whatever is short. */
    private void assignJobs(Polity v) {
        List<Person> workers = adults(v);
        int n = workers.size();
        if (n == 0) return;
        Map<Role, Double> want = new EnumMap<>(Role.class);
        boolean war = atWar(v);
        double soldiers = 0;
        if (v.built(BuildType.BARRACKS) > 0 && !host.peaceful() && v.hungryDays == 0) {
            double share = v.government == Government.MILITARY ? 0.35 : war ? 0.35 : v.leaderTrait() == Trait.BRAVE ? 0.27 : 0.2;
            soldiers = Math.floor(n * (share + 0.03 * v.level(Tech.MILITARY)));
        }
        want.put(Role.SOLDIER, soldiers);
        want.put(Role.GUARD, Math.floor(n / 8.0));
        double farmers = Math.ceil(v.population() * 5 / (20.0 * (1 + 0.25 * v.level(Tech.AGRICULTURE)))) + (v.food < v.population() * 5 ? 1 : 0);
        want.put(Role.FARMER, Math.min(farmers, Math.max(1, v.count(BuildType.FARM) * 3)));
        want.put(Role.BUILDER, 1.0 + n / 8.0);
        double left = Math.max(1, n - want.values().stream().mapToDouble(d -> d).sum());
        double woodNeed = 1.0 / (1 + v.wood / 150.0), stoneNeed = 1.2 / (1 + v.stone / 150.0) + (v.iron < 20 ? 0.3 : 0.1);
        want.put(Role.LUMBERJACK, left * woodNeed / (woodNeed + stoneNeed));
        want.put(Role.MINER, left * stoneNeed / (woodNeed + stoneNeed));
        for (int i = 0; i < 1 + n / 8; i++) {
            Role over = null, under = null;
            double most = 0.6, least = -0.6;
            for (var e : want.entrySet()) {
                double d = v.count(e.getKey()) - e.getValue();
                if (d > most) {
                    most = d;
                    over = e.getKey();
                }
                if (d < least) {
                    least = d;
                    under = e.getKey();
                }
            }
            if (over == null || under == null) return;
            final Role from = over, to = under;
            workers.stream().filter(p -> p.role == from)
                    .max(Comparator.comparingInt(p -> p.trait.likes(to) * 10 - p.trait.likes(from) * 5 - (to == Role.SOLDIER ? p.fear / 4 : 0)))
                    .ifPresent(p -> {
                        p.role = to;
                        if (to == Role.SOLDIER) p.remember(day, "I joined the army of " + v.name(), 5);
                    });
        }
    }

    // ---- politics ----

    private void politics(Polity v) {
        List<Person> adults = adults(v);
        if (adults.isEmpty()) return;
        if (v.leaderPerson() == null) succeed(v, adults);
        Person leader = v.leaderPerson();
        if (leader == null) return;
        if (v.government == Government.TRIBAL && v.stage.atLeast(Stage.VILLAGE)) {
            v.government = switch (leader.trait) {
                case AMBITIOUS, GREEDY -> Government.MONARCHY;
                case BRAVE -> host.peaceful() ? Government.MONARCHY : Government.MILITARY;
                case CURIOUS, COWARDLY -> Government.COUNCIL;
                case LOYAL -> Government.DEMOCRACY;
            };
            v.nextElection = day + 8;
            chronicle.add(day, v, "", 2, v.name() + " became a " + v.government.label.replace("military rule", "military state"),
                    leader.name + " is now " + v.government.title);
        }
        if ((v.government == Government.DEMOCRACY || v.government == Government.COUNCIL) && day >= v.nextElection) {
            v.nextElection = day + (v.government == Government.DEMOCRACY ? 10 : 6);
            Person won = vote(v, adults);
            if (won != leader) {
                install(v, won);
                chronicle.add(day, v, "", 2, won.name + " won the election in " + v.name() + " from " + leader.name, "a new course for the village");
            } else {
                v.stability = Math.min(100, v.stability + 5);
                chronicle.add(day, v, "", 1, leader.name + " was re-elected in " + v.name(), "nothing changes");
            }
            return;
        }
        int approval = v.approval();
        if (approval < 45) {
            for (Person p : adults) {
                if (p.trait != Trait.AMBITIOUS || p == leader || p.influence * 2 < leader.influence || !chance(0.15)) continue;
                boolean wins = rand.nextInt(100) > approval + 20;
                if (wins) install(v, p);
                else p.influence /= 2;
                p.remember(day, "I challenged " + leader.name + " for the leadership and " + (wins ? "won" : "lost"), 8);
                leader.feel(p.id, -40);
                chronicle.add(day, v, "", 2, p.name + " challenged " + leader.name + " for the leadership of " + v.name(),
                        wins ? p.name + " took over" : leader.name + " held on to power");
                return;
            }
        }
        v.unrestDays = v.stability < 25 ? v.unrestDays + 1 : Math.max(0, v.unrestDays - 1);
        if (v.unrestDays >= 4 && adults.size() >= 5) rebellion(v, adults, leader);
    }

    private void succeed(Polity v, List<Person> adults) {
        Person next;
        if (v.government == Government.DEMOCRACY || v.government == Government.COUNCIL) next = vote(v, adults);
        else if (v.government == Government.MILITARY) {
            next = adults.stream().max(Comparator.comparingInt(p -> (p.role == Role.SOLDIER ? 50 : 0) + p.influence)).orElseThrow();
        } else next = adults.stream().max(Comparator.comparingInt(p -> p.influence + (p.trait == Trait.AMBITIOUS ? 10 : 0))).orElseThrow();
        install(v, next);
        chronicle.add(day, v, "", 2, next.name + " became " + v.government.title + " of " + v.name(), "a new chapter begins");
    }

    private Person vote(Polity v, List<Person> adults) {
        Map<Person, Integer> votes = new HashMap<>();
        List<Person> candidates = new ArrayList<>(adults);
        candidates.sort(Comparator.comparingInt((Person p) -> -p.influence - (p.trait == Trait.AMBITIOUS ? 10 : 0)));
        candidates = candidates.subList(0, Math.min(3, candidates.size()));
        Person leader = v.leaderPerson();
        if (leader != null && !candidates.contains(leader)) {
            candidates = new ArrayList<>(candidates);
            candidates.add(leader);
        }
        for (Person p : adults) {
            Person best = null;
            int bestScore = Integer.MIN_VALUE;
            for (Person c : candidates) {
                int s = (c == p ? 60 : p.opinion(c.id)) + p.trait.harmony(c.trait) * 8 + c.influence / 3 + rand.nextInt(20)
                        + (c == leader ? (v.happiness - 50) / 3 - (day - v.leaderSince) / 2 : 0);
                if (s > bestScore) {
                    bestScore = s;
                    best = c;
                }
            }
            votes.merge(best, 1, Integer::sum);
        }
        return Collections.max(votes.entrySet(), Map.Entry.comparingByValue()).getKey();
    }

    private void install(Polity v, Person p) {
        v.leader = p.id;
        v.leaderSince = day;
        v.stability = Math.max(45, v.stability);
        v.unrestDays = 0;
        p.influence += 10;
        p.remember(day, "I became " + v.government.title + " of " + v.name(), 10);
    }

    private void rebellion(Polity v, List<Person> adults, Person leader) {
        v.unrestDays = 0;
        v.damage(1);
        if (v.population() >= 12 && living().size() < host.maxVillages() && rand.nextBoolean()) {
            List<Person> rebels = settlers(v, v.population() / 3, true);
            if (rebels.size() >= 3) {
                chronicle.add(day, v, "", 3, rebels.get(0).name + " and " + (rebels.size() - 1) + " others broke away from " + v.name(),
                        "they are founding an independent village");
                v.witness(day, "the split of " + v.name(), 8, 0);
                v.stability = 50;
                host.colony(v, rebels, true);
                return;
            }
        }
        Person rebel = adults.stream().filter(p -> p != leader).min(Comparator.comparingInt((Person p) -> p.opinion(leader.id) - p.influence)).orElse(null);
        if (rebel == null) return;
        v.government = host.peaceful() || rebel.trait == Trait.LOYAL || rebel.trait == Trait.CURIOUS ? Government.DEMOCRACY : Government.MILITARY;
        v.nextElection = day + 10;
        install(v, rebel);
        leader.influence = 0;
        v.stability = 55;
        v.witness(day, "the rebellion against " + leader.name, 8, 10);
        chronicle.add(day, v, "", 3, "a rebellion in " + v.name() + " overthrew " + leader.name,
                rebel.name + " leads a new " + v.government.label);
    }

    // ---- development ----

    private void research(Polity v) {
        boolean library = v.built(BuildType.LIBRARY) > 0;
        int max = library ? Tech.MAX : 1;
        if (v.research == null) {
            Tech best = null;
            double bestScore = 0;
            for (Tech t : Tech.values()) {
                int l = v.level(t);
                if (l >= max) continue;
                double s = 2.0 - l + rand.nextDouble();
                if (t == Tech.AGRICULTURE && v.food < v.population() * 6) s += 2;
                if (t == Tech.MILITARY && host.peaceful()) continue;
                if (t == Tech.MILITARY && atWar(v)) s += 2;
                if (t == Tech.METALLURGY && v.soldiers() > 0) s += 1;
                Trait lt = v.leaderTrait();
                if (lt == Trait.GREEDY && (t == Tech.TRADE || t == Tech.MINING) || lt == Trait.BRAVE && t == Tech.MILITARY
                        || lt == Trait.AMBITIOUS && t == Tech.ARCHITECTURE || lt == Trait.COWARDLY && t == Tech.ENGINEERING) s += 1;
                if (s > bestScore) {
                    bestScore = s;
                    best = t;
                }
            }
            if (best == null) return;
            int cost = 25 * (v.level(best) + 1);
            if (v.wood < cost + 30 || v.stone < cost + 30) return;
            v.wood -= cost;
            v.stone -= cost;
            v.research = best;
            v.researchDone = 0;
        }
        v.researchDone += 2 + v.population() / 6 + (library ? 4 : 0) + (v.leaderTrait() == Trait.CURIOUS ? 2 : 0);
        int needed = researchCost(v);
        if (v.researchDone >= needed) {
            int l = v.level(v.research) + 1;
            v.tech.put(v.research, l);
            chronicle.add(day, v, "", l > 1 ? 2 : 1, v.name() + " mastered " + v.research.label + " " + l, v.research.effect);
            v.research = null;
            v.researchDone = 0;
        }
    }

    public static int researchCost(Polity v) {
        return v.research == null ? 0 : 24 * (v.level(v.research) + 1);
    }

    private void mood(Polity v) {
        int target = 45;
        target += v.food > v.population() * 6 ? 12 : v.food <= 0 ? -30 : 0;
        target -= 4 * Math.max(0, v.population() - v.beds());
        if (v.built(BuildType.WELL) > 0) target += 4;
        if (v.built(BuildType.TAVERN) > 0) target += 9;
        if (v.built(BuildType.LIBRARY) > 0) target += 4;
        if (v.built(BuildType.MARKET) > 0) target += 5;
        if (v.built(BuildType.HALL) > 0) target += 5;
        if (atWar(v)) target -= 15;
        if (v.government == Government.MILITARY) target -= 6;
        Trait t = v.leaderTrait();
        if (t == Trait.LOYAL) target += 6;
        if (t == Trait.GREEDY) target -= 8;
        target = Math.max(0, Math.min(100, target));
        v.happiness += Math.round((target - v.happiness) * 0.25f);
        if (v.leader != null) {
            // Opinions settle where character and good or bad times put them; the shine wears off over time.
            Trait lt = v.leaderTrait();
            int tired = Math.min(35, (day - v.leaderSince) / 2);
            for (Person p : v.people.values()) {
                if (p.id.equals(v.leader) || lt == null) continue;
                int rest = p.trait.harmony(lt) * 15 + (v.happiness - 55) + (p.trait == Trait.LOYAL ? 15 : 0) - tired;
                p.feel(v.leader, Integer.signum(rest - p.opinion(v.leader)) * (1 + rand.nextInt(2)));
            }
        }
        int goal = (v.approval() * 3 + v.happiness * 2) / 5;
        v.stability += Math.round((goal - v.stability) * 0.2f);
        if (day - v.lastFestival >= 10 && v.food > v.population() * 8 && v.stage.atLeast(Stage.HAMLET) && !atWar(v)) {
            v.lastFestival = day;
            v.food -= v.population() * 2;
            v.happiness = Math.min(100, v.happiness + 10);
            v.witness(day, "the festival in " + v.name(), 3, 3);
            chronicle.add(day, v, "", 1, v.name() + " held a festival", "everybody is in a good mood");
        }
    }

    private void develop(Polity v) {
        Stage next = v.stage.ordinal() + 1 < Stage.values().length ? Stage.values()[v.stage.ordinal() + 1] : null;
        if (next != null && v.population() >= next.people && v.techTotal() >= next.tech && buildingsFor(v, next)) {
            v.stage = next;
            v.stability = Math.min(100, v.stability + 8);
            v.witness(day, "the day " + v.name() + " became a " + next.label, 6, 6);
            chronicle.add(day, v, "", next.atLeast(Stage.TOWN) ? 3 : 2, v.name() + " grew into a " + next.label, "new buildings and more people are possible");
        } else if (v.stage != Stage.SETTLEMENT && v.population() < v.stage.people * 0.6) {
            v.stage = Stage.values()[v.stage.ordinal() - 1];
            chronicle.add(day, v, "", 2, v.name() + " shrank to a " + v.stage.label, "houses stand empty");
        }
    }

    private static boolean buildingsFor(Polity v, Stage s) {
        return switch (s) {
            case SETTLEMENT -> true;
            case HAMLET -> v.built(BuildType.FARM) > 0;
            case VILLAGE -> v.built(BuildType.STOREHOUSE) > 0 && v.built(BuildType.WELL) > 0;
            case DEVELOPED -> v.built(BuildType.SMITHY) > 0 && v.built(BuildType.LIBRARY) > 0;
            case TOWN -> v.built(BuildType.HALL) > 0 && v.built(BuildType.MARKET) > 0;
            case CITY -> v.built(BuildType.TAVERN) > 0 && v.level(Tech.ARCHITECTURE) >= 2;
        };
    }

    // ---- diplomacy ----

    public static long key(int a, int b) {
        return (long) Math.min(a, b) << 32 | Math.max(a, b);
    }

    public static Relation relation(Map<Long, Relation> relations, Polity a, Polity b) {
        return relations.computeIfAbsent(key(a.id(), b.id()), k -> new Relation(a.id(), b.id()));
    }

    public boolean atWar(Polity v) {
        for (Relation r : relations.values()) if (r.war && r.involves(v.id())) return true;
        return false;
    }

    private void diplomacy() {
        List<Polity> l = living();
        for (int i = 0; i < l.size(); i++) {
            for (int j = i + 1; j < l.size(); j++) {
                Polity a = l.get(i), b = l.get(j);
                if (a.abandoned || b.abandoned || a.people.isEmpty() || b.people.isEmpty() || a.distanceTo(b) > CONTACT_DISTANCE) continue;
                Relation r = relation(relations, a, b);
                if (r.war) war(r, a, b);
                else peace(r, a, b);
            }
        }
    }

    private void peace(Relation r, Polity a, Polity b) {
        Trait ta = a.leaderTrait(), tb = b.leaderTrait();
        // Relations drift towards what circumstances suggest; events push them away from it.
        int rest = ta == null || tb == null ? 0 : ta.harmony(tb) * 12 + (ta.hawkish() && tb.hawkish() ? -8 : !ta.hawkish() && !tb.hawkish() ? 10 : 0);
        if (a.distanceTo(b) < 260 && a.stage.atLeast(Stage.VILLAGE) && b.stage.atLeast(Stage.VILLAGE)) rest -= 26;
        if (r.treaty.ordinal() >= Relation.Treaty.TRADE.ordinal()) rest += 30;
        if (r.kin) rest += 25;
        if (chance(0.5)) r.change(Integer.signum(rest - r.score));
        if (r.score > -15) {
            trade(r, a, b);
            trade(r, b, a);
        }
        if (r.treaty == Relation.Treaty.ALLIANCE && r.score < 20 || r.treaty == Relation.Treaty.TRADE && r.score < 0) {
            chronicle.add(day, a, b.name(), 2, a.name() + " and " + b.name() + " ended their " + (r.treaty == Relation.Treaty.TRADE ? "trade agreement" : "alliance"), "trust is gone");
            r.treaty = Relation.Treaty.NONE;
        }
        if (r.treaty != Relation.Treaty.ALLIANCE && r.score >= 42 && chance(0.2)) {
            r.treaty = Relation.Treaty.ALLIANCE;
            chronicle.add(day, a, b.name(), 3, a.name() + " and " + b.name() + " formed an alliance", "they will defend each other");
            b.heard("we are now allies of " + a.name());
        } else if (r.treaty.ordinal() < Relation.Treaty.TRADE.ordinal() && r.score >= 25 && r.traded > 0 && chance(0.3)) {
            r.treaty = Relation.Treaty.TRADE;
            chronicle.add(day, a, b.name(), 2, a.name() + " and " + b.name() + " opened a trade route", "goods flow both ways");
        } else if (r.treaty == Relation.Treaty.NONE && r.score < -10 && r.score > -45 && chance(0.02)) {
            r.treaty = Relation.Treaty.NON_AGGRESSION;
            r.truceUntil = Math.max(r.truceUntil, day + 15);
            chronicle.add(day, a, b.name(), 2, a.name() + " and " + b.name() + " signed a non-aggression pact", "no war for 15 days");
        }
        if (host.peaceful() || !host.villageWars() || day < r.truceUntil || r.treaty == Relation.Treaty.ALLIANCE) return;
        if (!pressure(r, a, b)) pressure(r, b, a);
    }

    /** Sells what "from" has too much of and "to" is short of. */
    private void trade(Relation r, Polity from, Polity to) {
        boolean route = r.treaty.ordinal() >= Relation.Treaty.TRADE.ordinal();
        if (from.built(BuildType.MARKET) + to.built(BuildType.MARKET) == 0 && !route || !chance(route ? 0.8 : 0.3)) return;
        int[] have = {from.food - from.population() * 10, from.wood - 200, from.stone - 200, from.iron - 40};
        int[] need = {to.population() * 8 - to.food, 150 - to.wood, 150 - to.stone, 30 - to.iron};
        double[] base = {0.3, 0.1, 0.1, 1};
        for (int i = 0; i < 4; i++) {
            int amount = Math.min(Math.min(have[i], need[i]), 40 + 20 * from.level(Tech.TRADE));
            if (amount < 5) continue;
            // Scarce goods are expensive goods.
            double price = base[i] * (1 + Math.min(2.0, need[i] / 60.0)) * (route ? 0.8 : 1);
            int cost = (int) Math.ceil(amount * price);
            if (cost > to.coins) {
                amount = (int) (to.coins / price);
                cost = to.coins;
            }
            if (amount < 5) continue;
            to.coins -= cost;
            from.coins += cost;
            switch (i) {
                case 0 -> { from.food -= amount; to.food += amount; }
                case 1 -> { from.wood -= amount; to.wood += amount; }
                case 2 -> { from.stone -= amount; to.stone += amount; }
                default -> { from.iron -= amount; to.iron += amount; }
            }
            r.traded += amount;
            r.change(3);
            return;
        }
        if (chance(0.25)) r.change(1);
    }

    /** Demands and declarations of war. Always for a reason. */
    private boolean pressure(Relation r, Polity a, Polity b) {
        Trait t = a.leaderTrait();
        if (t == null || a.soldiers() < 3 || a.unrestDays > 0 || atWar(a) || atWar(b) || day - a.lastWar < 15) return false;
        double ratio = a.strength(false) / (double) Math.max(1, b.strength(true));
        if (t.hawkish() && ratio > 1.5 && r.score < 20 && chance(0.05)) {
            Trait tb = b.leaderTrait();
            int food = b.food / 4, wood = b.wood / 4, coins = b.coins / 3;
            if (tb == Trait.COWARDLY || ratio > 3 && tb != Trait.BRAVE) {
                b.food -= food;
                b.wood -= wood;
                b.coins -= coins;
                a.food += food;
                a.wood += wood;
                a.coins += coins;
                r.change(-15);
                b.witness(day, "the tribute we had to pay to " + a.name(), 6, -8);
                chronicle.add(day, a, b.name(), 2, b.name() + " paid tribute to " + a.name(), "the humiliation won't be forgotten");
            } else {
                r.change(-30);
                chronicle.add(day, a, b.name(), 2, b.name() + " refused to pay tribute to " + a.name(), "tension rises");
                if (chance(0.4)) declare(r, a, b, "the refused tribute");
            }
            r.truceUntil = Math.max(r.truceUntil, day + 8);
            return true;
        }
        if (a.hungryDays > 0 && b.food > 80 && r.score < 10 && ratio > 0.8 && chance(0.25)) {
            declare(r, a, b, "food, because " + a.name() + " is starving");
            return true;
        }
        if (r.score <= -38 && ratio > (t.hawkish() ? 1.0 : 1.4) && a.food > a.population() * 2 && chance(t.hawkish() ? 0.25 : 0.08)) {
            declare(r, a, b, a.distanceTo(b) < 260 ? "the disputed border" : "years of bad blood");
            return true;
        }
        return false;
    }

    private void declare(Relation r, Polity a, Polity b, String motive) {
        r.war = true;
        r.warStart = day;
        a.lastWar = day;
        b.lastWar = day;
        r.motive = motive;
        r.aggressor = a.id();
        r.treaty = Relation.Treaty.NONE;
        r.change(-30);
        a.witness(day, "the war against " + b.name(), 7, 0);
        b.witness(day, "the attack by " + a.name(), 8, 4);
        b.heard(a.name() + " declared war on us");
        chronicle.add(day, a, b.name(), 3, a.name() + " declared war on " + b.name(), "the reason: " + motive);
        for (Polity c : living()) {
            if (c == a || c == b || atWar(c)) continue;
            Relation friend = relations.get(key(c.id(), b.id()));
            if (friend == null || friend.treaty != Relation.Treaty.ALLIANCE || c.soldiers() < 2) continue;
            Relation enemy = relation(relations, c, a);
            if (enemy.treaty == Relation.Treaty.ALLIANCE || enemy.war) continue;
            enemy.war = true;
            enemy.warStart = day;
            c.lastWar = day;
            enemy.motive = "defending " + b.name();
            enemy.aggressor = c.id();
            enemy.treaty = Relation.Treaty.NONE;
            enemy.change(-30);
            chronicle.add(day, c, a.name(), 3, c.name() + " joined the war against " + a.name(), "to defend its ally " + b.name());
        }
    }

    private void war(Relation r, Polity a, Polity b) {
        if (host.peaceful() || !host.villageWars()) {
            makePeace(r, a, b);
            return;
        }
        boolean live = host.fighting(a, b) || a.away < 1 || b.away < 1;
        Polity attacker = r.aggressor == a.id() ? a : b, defender = attacker == a ? b : a;
        if (!live && chance(0.6)) {
            double pa = attacker.strength(false) * (0.6 + rand.nextDouble() * 0.8);
            double pd = defender.strength(true) * (0.6 + rand.nextDouble() * 0.8);
            int la = casualties(attacker, pd / Math.max(1, pa)), ld = casualties(defender, pa / Math.max(1, pd));
            if (la + ld > 0) {
                chronicle.add(day, defender, attacker.name(), 2, "battle between " + attacker.name() + " and " + defender.name(),
                        attacker.name() + " lost " + la + ", " + defender.name() + " lost " + ld);
            }
        }
        int days = day - r.warStart;
        if (defender.soldiers() == 0 && attacker.soldiers() > 0 && days > 0) victory(r, attacker, defender);
        else if (attacker.soldiers() == 0 && days > 0) {
            if (defender.soldiers() > 0) victory(r, defender, attacker);
            else makePeace(r, a, b);
        } else if (days > 12) makePeace(r, a, b);
    }

    private int casualties(Polity v, double pressure) {
        int lost = 0;
        for (Person p : new ArrayList<>(v.people.values())) {
            if (p.role != Role.SOLDIER || !chance(Math.min(0.6, 0.22 * pressure))) continue;
            v.bury(p.id, day, "was killed in battle");
            if (v.arms > 0 && rand.nextBoolean()) v.arms--;
            lost++;
        }
        for (Person p : v.people.values()) {
            if (p.role == Role.SOLDIER && chance(0.3)) {
                p.influence += 3;
                p.remember(day, "I survived a battle for " + v.name(), 7);
            }
        }
        return lost;
    }

    private void makePeace(Relation r, Polity a, Polity b) {
        r.war = false;
        r.truceUntil = day + 28;
        r.score = Math.max(r.score, -30);
        a.lastWar = day;
        b.lastWar = day;
        chronicle.add(day, a, b.name(), 3, a.name() + " and " + b.name() + " signed a peace treaty", "both sides are exhausted");
    }

    /** Also called when a war is decided by real fighting. */
    public void victory(int today, Polity winner, Polity loser) {
        day = today;
        Relation r = relation(relations, winner, loser);
        if (r.war) victory(r, winner, loser);
    }

    private void victory(Relation r, Polity w, Polity l) {
        r.war = false;
        r.truceUntil = day + 28;
        r.score = Math.min(r.score, -35);
        w.lastWar = day;
        l.lastWar = day;
        for (Polity c : living()) {
            // Neighbours fear the winner and pity the loser.
            if (c == w || c == l || c.distanceTo(w) > CONTACT_DISTANCE) continue;
            relation(relations, c, l).change(8);
            relation(relations, c, w).change(-6);
        }
        int food = l.food / 3, wood = l.wood / 3, stone = l.stone / 3, iron = l.iron / 3, coins = l.coins / 2;
        l.food -= food;
        l.wood -= wood;
        l.stone -= stone;
        l.iron -= iron;
        l.coins -= coins;
        w.food += food;
        w.wood += wood;
        w.stone += stone;
        w.iron += iron;
        w.coins += coins;
        l.damage(2);
        l.stability = Math.max(0, l.stability - 25);
        w.stability = Math.min(100, w.stability + 10);
        w.witness(day, "our victory over " + l.name(), 7, 10);
        l.witness(day, "our defeat against " + w.name(), 9, -15);
        Trait t = w.leaderTrait();
        if (l.population() <= 4 && (t == Trait.AMBITIOUS || w.government == Government.MILITARY)) {
            for (Person p : new ArrayList<>(l.people.values())) transfer(p, l, w);
            l.abandoned = true;
            chronicle.add(day, w, l.name(), 3, w.name() + " conquered " + l.name(), "its people now live in " + w.name());
            return;
        }
        chronicle.add(day, w, l.name(), 3, w.name() + " won the war against " + l.name(), l.name() + " lost a third of its supplies");
        // Refugees look for the friendliest place they know.
        Polity haven = null;
        for (Polity c : living()) {
            if (c == w || c == l) continue;
            if (haven == null || relation(relations, c, l).score > relation(relations, haven, l).score) haven = c;
        }
        int flee = haven == null || relation(relations, haven, l).score < -10 ? 0 : l.population() / 5;
        List<Person> list = settlers(l, flee, false);
        for (Person p : list) {
            p.remember(day, "I fled from " + l.name(), 9);
            transfer(p, l, haven);
        }
        if (!list.isEmpty()) chronicle.add(day, haven, l.name(), 2, list.size() + " refugees from " + l.name() + " arrived in " + haven.name(), haven.name() + " took them in");
    }

    /** Moves somebody to another village without ever creating two of them. */
    public void transfer(Person p, Polity from, Polity to) {
        if (host.relocate(p, from, to)) return;
        from.people.remove(p.id);
        if (p.id.equals(from.leader)) from.leader = null;
        if (p.partner != null && !to.people.containsKey(p.partner)) {
            Person o = from.people.get(p.partner);
            if (o != null) o.partner = null;
            p.partner = null;
        }
        UUID old = p.id;
        if (p.embodied) {
            // The old bot sits in an unloaded chunk; it disappears there because its village no longer knows it.
            p.id = new UUID(rand.nextLong(), rand.nextLong());
            p.embodied = false;
            for (Person o : to.people.values()) {
                Integer op = o.opinions.remove(old);
                if (op != null) o.opinions.put(p.id, op);
                if (old.equals(o.partner)) o.partner = p.id;
            }
        }
        if (p.role == Role.SOLDIER) p.role = Role.GUARD;
        to.people.put(p.id, p);
    }
}
