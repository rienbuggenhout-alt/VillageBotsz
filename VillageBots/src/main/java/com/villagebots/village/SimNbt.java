package com.villagebots.village;

import com.villagebots.bot.Role;
import com.villagebots.sim.*;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** Saves and loads the simulation, which itself knows nothing about Minecraft. */
final class SimNbt {
    private SimNbt() {}

    static CompoundTag person(Person p) {
        CompoundTag t = new CompoundTag();
        t.putUUID("Id", p.id);
        t.putString("Name", p.name);
        t.putString("Trait", p.trait.name());
        t.putString("Role", p.role.name());
        t.putInt("Born", p.born);
        if (p.partner != null) t.putUUID("Partner", p.partner);
        t.putString("Parents", p.parents);
        t.putInt("Influence", p.influence);
        t.putInt("Fear", p.fear);
        t.putBoolean("Embodied", p.embodied);
        ListTag ml = new ListTag();
        for (Person.Memory m : p.memories) {
            CompoundTag c = new CompoundTag();
            c.putInt("Day", m.day());
            c.putString("Text", m.text());
            c.putInt("Weight", m.weight());
            ml.add(c);
        }
        t.put("Memories", ml);
        CompoundTag o = new CompoundTag();
        p.opinions.forEach((u, n) -> o.putInt(u.toString(), n));
        t.put("Opinions", o);
        return t;
    }

    static Person person(CompoundTag t) {
        Person p = new Person(t.getUUID("Id"), t.getString("Name"), Trait.valueOf(t.getString("Trait")),
                Role.valueOf(t.getString("Role")), t.getInt("Born"));
        if (t.contains("Partner")) p.partner = t.getUUID("Partner");
        p.parents = t.getString("Parents");
        p.influence = t.getInt("Influence");
        p.fear = t.getInt("Fear");
        p.embodied = t.getBoolean("Embodied");
        ListTag ml = t.getList("Memories", Tag.TAG_COMPOUND);
        for (int i = 0; i < ml.size(); i++) {
            CompoundTag c = ml.getCompound(i);
            p.memories.add(new Person.Memory(c.getInt("Day"), c.getString("Text"), c.getInt("Weight")));
        }
        CompoundTag o = t.getCompound("Opinions");
        for (String k : o.getAllKeys()) p.opinions.put(UUID.fromString(k), o.getInt(k));
        return p;
    }

    static CompoundTag polity(Polity v) {
        CompoundTag t = new CompoundTag();
        ListTag people = new ListTag();
        for (Person p : v.people.values()) people.add(person(p));
        t.put("People", people);
        CompoundTag tech = new CompoundTag();
        v.tech.forEach((k, n) -> tech.putInt(k.name(), n));
        t.put("Tech", tech);
        if (v.research != null) t.putString("Research", v.research.name());
        t.putInt("ResearchDone", v.researchDone);
        t.putString("Stage", v.stage.name());
        t.putString("Government", v.government.name());
        if (v.leader != null) t.putUUID("Leader", v.leader);
        t.putIntArray("Numbers", new int[]{v.gold, v.coins, v.arms, v.leaderSince, v.nextElection, v.happiness, v.stability,
                v.hungryDays, v.unrestDays, v.lastFestival, v.lastColony, v.lastWar});
        t.putBoolean("Abandoned", v.abandoned);
        return t;
    }

    static void polity(Polity v, CompoundTag t) {
        ListTag people = t.getList("People", Tag.TAG_COMPOUND);
        for (int i = 0; i < people.size(); i++) {
            Person p = person(people.getCompound(i));
            v.people.put(p.id, p);
        }
        CompoundTag tech = t.getCompound("Tech");
        for (String k : tech.getAllKeys()) v.tech.put(Tech.valueOf(k), tech.getInt(k));
        if (t.contains("Research")) v.research = Tech.valueOf(t.getString("Research"));
        v.researchDone = t.getInt("ResearchDone");
        v.stage = Stage.valueOf(t.getString("Stage"));
        v.government = Government.valueOf(t.getString("Government"));
        if (t.contains("Leader")) v.leader = t.getUUID("Leader");
        int[] n = t.getIntArray("Numbers");
        if (n.length == 12) {
            v.gold = n[0];
            v.coins = n[1];
            v.arms = n[2];
            v.leaderSince = n[3];
            v.nextElection = n[4];
            v.happiness = n[5];
            v.stability = n[6];
            v.hungryDays = n[7];
            v.unrestDays = n[8];
            v.lastFestival = n[9];
            v.lastColony = n[10];
            v.lastWar = n[11];
        }
        v.abandoned = t.getBoolean("Abandoned");
    }

    static ListTag relations(Map<Long, Relation> relations) {
        ListTag l = new ListTag();
        for (Relation r : relations.values()) {
            CompoundTag t = new CompoundTag();
            t.putIntArray("Numbers", new int[]{r.a, r.b, r.score, r.treaty.ordinal(), r.war ? 1 : 0, r.warStart, r.truceUntil,
                    r.aggressor, r.traded, r.kin ? 1 : 0});
            t.putString("Motive", r.motive);
            l.add(t);
        }
        return l;
    }

    static void relations(Map<Long, Relation> out, ListTag l) {
        for (int i = 0; i < l.size(); i++) {
            int[] n = l.getCompound(i).getIntArray("Numbers");
            if (n.length != 10) continue;
            Relation r = new Relation(n[0], n[1]);
            r.score = n[2];
            r.treaty = Relation.Treaty.values()[n[3]];
            r.war = n[4] == 1;
            r.warStart = n[5];
            r.truceUntil = n[6];
            r.aggressor = n[7];
            r.traded = n[8];
            r.kin = n[9] == 1;
            r.motive = l.getCompound(i).getString("Motive");
            out.put(Simulation.key(r.a, r.b), r);
        }
    }

    static ListTag chronicle(Chronicle c) {
        ListTag l = new ListTag();
        for (Chronicle.Event e : c.events) {
            CompoundTag t = new CompoundTag();
            t.putIntArray("Numbers", new int[]{e.day(), e.x(), e.z(), e.weight()});
            t.putString("Villages", e.villages());
            t.putString("Text", e.text());
            t.putString("Consequence", e.consequence());
            l.add(t);
        }
        return l;
    }

    static void chronicle(Chronicle c, ListTag l) {
        for (int i = 0; i < l.size(); i++) {
            CompoundTag t = l.getCompound(i);
            int[] n = t.getIntArray("Numbers");
            if (n.length == 4) c.events.add(new Chronicle.Event(n[0], n[1], n[2], t.getString("Villages"), t.getString("Text"), t.getString("Consequence"), n[3]));
        }
    }
}
