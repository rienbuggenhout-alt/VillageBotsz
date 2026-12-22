package com.villagebots;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.villagebots.bot.BotEntity;
import com.villagebots.sim.*;
import com.villagebots.village.Building;
import com.villagebots.village.Terrain;
import com.villagebots.village.Village;
import com.villagebots.village.VillageManager;
import com.villagebots.village.WarMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.monster.ZombifiedPiglin;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = VillageBots.MODID)
public final class ServerEvents {
    private ServerEvents() {}

    @SubscribeEvent
    public static void levelTick(TickEvent.LevelTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.level instanceof ServerLevel level) {
            VillageManager.get(level).tick(level);
        }
    }

    /** Zombies see bots as players. */
    @SubscribeEvent
    public static void mobJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof Zombie z && !(z instanceof ZombifiedPiglin)) {
            z.targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(z, BotEntity.class, true));
        }
    }

    /** The bot whose name you say answers. Otherwise the closest one, if it is right next to you. */
    @SubscribeEvent
    public static void chat(ServerChatEvent event) {
        ServerPlayer player = event.getPlayer();
        String text = event.getRawText();
        player.server.execute(() -> {
            List<BotEntity> bots = new ArrayList<>(player.serverLevel().getEntitiesOfClass(BotEntity.class,
                    player.getBoundingBox().inflate(32), b -> b.isAlive() && !b.isSleeping()));
            bots.sort(Comparator.comparingDouble(b -> b.distanceToSqr(player)));
            BotEntity chosen = null;
            String lower = text.toLowerCase();
            for (BotEntity b : bots) {
                if (!b.botName().isEmpty() && lower.matches(".*\\b" + b.botName().toLowerCase() + "\\b.*")) {
                    chosen = b;
                    break;
                }
            }
            if (chosen == null && !bots.isEmpty() && bots.get(0).distanceToSqr(player) < 36) chosen = bots.get(0);
            if (chosen == null) return;
            chosen.hear(player, text);
        });
    }

    @SubscribeEvent
    public static void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && p.level() instanceof ServerLevel level) {
            for (Village v : VillageManager.get(level).villages()) v.army.playerDied(level, p.getUUID());
        }
    }

    // ---- /bots ----

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> war = Commands.literal("war").requires(s -> s.hasPermission(2));
        for (WarMode mode : WarMode.values()) {
            war.then(Commands.literal(mode.name().toLowerCase(Locale.ROOT)).executes(c -> warMode(c.getSource(), mode)));
        }
        event.getDispatcher().register(Commands.literal("bots")
                .then(Commands.literal("info").executes(c -> info(c.getSource())))
                .then(Commands.literal("spawn").requires(s -> s.hasPermission(2))
                        .executes(c -> spawn(c.getSource(), 4))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 20))
                                .executes(c -> spawn(c.getSource(), IntegerArgumentType.getInteger(c, "count")))))
                .then(Commands.literal("speed").requires(s -> s.hasPermission(2))
                        .then(Commands.argument("value", IntegerArgumentType.integer(1, 10))
                                .executes(c -> speed(c.getSource(), IntegerArgumentType.getInteger(c, "value")))))
                .then(war)
                .then(report("list", ServerEvents::people))
                .then(report("village", ServerEvents::overview))
                .then(report("economy", ServerEvents::economy))
                .then(report("technology", ServerEvents::technology))
                .then(report("leader", ServerEvents::leader))
                .then(report("diplomacy", ServerEvents::diplomacy))
                .then(Commands.literal("history").executes(c -> history(c.getSource(), 12))
                        .then(Commands.argument("events", IntegerArgumentType.integer(1, 100))
                                .executes(c -> history(c.getSource(), IntegerArgumentType.getInteger(c, "events")))))
                .then(Commands.literal("chronicle").executes(c -> chronicle(c.getSource())))
                .then(Commands.literal("debug").requires(s -> s.hasPermission(2)).executes(c -> debug(c.getSource()))
                        .then(Commands.literal("days").then(Commands.argument("days", IntegerArgumentType.integer(1, 50))
                                .executes(c -> skip(c.getSource(), IntegerArgumentType.getInteger(c, "days"))))))
                .then(Commands.literal("army").requires(s -> s.hasPermission(2)).executes(c -> army(c.getSource())))
                .then(Commands.literal("attack").requires(s -> s.hasPermission(2)).executes(c -> attack(c.getSource())))
                .then(Commands.literal("peace").requires(s -> s.hasPermission(2)).executes(c -> peace(c.getSource())))
                .then(Commands.literal("supply").requires(s -> s.hasPermission(2)).executes(c -> supply(c.getSource())))
                .then(Commands.literal("clear").requires(s -> s.hasPermission(2)).executes(c -> clear(c.getSource()))));
    }

    private static int spawn(CommandSourceStack source, int count) {
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        int made = 0;
        for (int i = 0; i < count; i++) {
            BotEntity bot = VillageBots.BOT.get().create(level);
            if (bot == null) continue;
            BlockPos col = at.offset(level.random.nextInt(7) - 3, 0, level.random.nextInt(7) - 3);
            BlockPos p = Terrain.loaded(level, col) ? Terrain.surface(level, col.getX(), col.getZ()) : at;
            bot.moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, level.random.nextFloat() * 360F, 0F);
            bot.ensureIdentity();
            if (level.addFreshEntity(bot)) made++;
        }
        final int n = made;
        source.sendSuccess(() -> Component.literal("Spawned " + n + " bots. They'll look for a flat spot and start a village."), true);
        return made;
    }

    private static int info(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        VillageManager m = VillageManager.get(level);
        if (m.villages().isEmpty()) {
            source.sendSuccess(() -> Component.literal("There are no bot villages yet. Try /bots spawn"), false);
            return 0;
        }
        for (Village v : m.villages()) {
            source.sendSuccess(() -> Component.literal(v.name + (v.abandoned ? " - ruins" : " - " + v.stage.label + ", " + v.population() + " people")
                    + " (" + v.center.getX() + ", " + v.center.getY() + ", " + v.center.getZ() + ")"), false);
        }
        return m.villages().size();
    }

    private static int speed(CommandSourceStack source, int value) {
        BotConfig.SPEED.set(value);
        BotConfig.SPEED.save();
        source.sendSuccess(() -> Component.literal("Bot work speed is now " + value), true);
        return value;
    }

    // ---- reports ----

    private interface Report {
        String of(VillageManager m, Village v);
    }

    /** "/bots x" is about the nearest village, "/bots x Name" about a specific one. */
    private static LiteralArgumentBuilder<CommandSourceStack> report(String name, Report report) {
        return Commands.literal(name).executes(c -> show(c.getSource(), nearest(c.getSource()), report))
                .then(Commands.argument("village", StringArgumentType.word()).executes(c -> {
                    Village v = VillageManager.get(c.getSource().getLevel()).byName(StringArgumentType.getString(c, "village"));
                    if (v == null) c.getSource().sendFailure(Component.literal("No village with that name. Try /bots info"));
                    return show(c.getSource(), v, report);
                }));
    }

    private static int show(CommandSourceStack source, Village v, Report report) {
        if (v == null) return 0;
        String text = report.of(VillageManager.get(source.getLevel()), v);
        source.sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static String overview(VillageManager m, Village v) {
        if (v.abandoned) return v.name + " is abandoned.";
        Building project = v.buildings.stream().filter(b -> !b.done).findFirst().orElse(null);
        Person l = v.leaderPerson();
        return v.name + " - " + v.stage.label + ", " + v.government.label + (l == null ? "" : " led by " + l.name) + "\n"
                + "  People: " + v.population() + "/" + v.stage.maxPopulation + ", beds: " + v.beds() + ", soldiers: " + v.soldiers() + "\n"
                + "  Happiness: " + v.happiness + ", stability: " + v.stability + "\n"
                + "  Buildings: " + v.buildings.stream().filter(b -> b.done).count()
                + (project == null ? "" : ", working on " + project.type.withArticle() + " (" + project.progress * 100 / Math.max(1, project.steps().size()) + "%)")
                + (v.army.raid() == null ? "" : "\n  The army is fighting " + v.army.raid().targetName()) + "\n"
                + "  News: " + (v.news.isEmpty() ? "nothing special" : String.join("; ", v.news));
    }

    private static String people(VillageManager m, Village v) {
        StringBuilder s = new StringBuilder("People of " + v.name + ":");
        for (Person p : v.people.values()) {
            Person o = p.partner == null ? null : v.people.get(p.partner);
            s.append("\n  ").append(p.name).append(", ").append(p.role.label).append(", ").append(p.trait.label).append(", ")
                    .append(p.age(m.day())).append(" days old").append(o == null ? "" : ", married to " + o.name)
                    .append(p.id.equals(v.leader) ? " [" + v.government.title + "]" : "");
        }
        return s.toString();
    }

    private static String economy(VillageManager m, Village v) {
        return "Economy of " + v.name + " (storage " + v.storage() + ")\n  Food " + v.food + " (eats about " + v.population() * 5 + " per day)"
                + (v.hungryDays > 0 ? " - FAMINE" : "") + "\n  Wood " + v.wood + ", stone " + v.stone + ", coal " + v.coal + "\n  Iron " + v.iron + ", gold "
                + v.gold + ", diamonds " + v.diamonds + "\n  Weapons and armor in stock " + v.arms + "\n  Coins " + v.coins;
    }

    private static String technology(VillageManager m, Village v) {
        StringBuilder s = new StringBuilder("Knowledge of " + v.name + ":");
        for (Tech t : Tech.values()) s.append("\n  ").append(t.label).append(" ").append(v.level(t)).append("/").append(Tech.MAX).append(" - ").append(t.effect);
        s.append(v.research == null ? "\n  Not researching anything" : "\n  Researching " + v.research.label + " " + (v.level(v.research) + 1) + " ("
                + v.researchDone * 100 / Math.max(1, Simulation.researchCost(v)) + "%)");
        return s.toString();
    }

    private static String leader(VillageManager m, Village v) {
        Person l = v.leaderPerson();
        if (l == null) return v.name + " has no leader yet. One is chosen at the start of the next day.";
        return l.name + ", " + v.government.title + " of " + v.name + " (" + v.government.label + ")\n  " + l.trait.label + ", " + l.age(m.day())
                + " days old, in power for " + (m.day() - v.leaderSince) + " days\n  Approval: " + v.approval() + "%, stability: " + v.stability
                + (v.government == Government.DEMOCRACY || v.government == Government.COUNCIL ? "\n  Next election in " + Math.max(0, v.nextElection - m.day()) + " days" : "")
                + "\n  Wants " + l.trait.dream;
    }

    private static String diplomacy(VillageManager m, Village v) {
        StringBuilder s = new StringBuilder("Relations of " + v.name + ":");
        for (Village o : m.villages()) {
            if (o == v || o.abandoned) continue;
            Relation r = m.relation(v, o);
            s.append("\n  ").append(o.name).append(": ").append(r.status()).append(" (").append(r.score).append(")")
                    .append(r.treaty == Relation.Treaty.NONE ? "" : ", " + r.treaty.name().toLowerCase(Locale.ROOT).replace('_', ' '))
                    .append(r.war ? ", because of " + r.motive : "");
        }
        return s.toString();
    }

    private static int history(CommandSourceStack source, int n) {
        List<Chronicle.Event> all = VillageManager.get(source.getLevel()).chronicle().events;
        if (all.isEmpty()) source.sendSuccess(() -> Component.literal("Nothing worth writing down has happened yet."), false);
        for (Chronicle.Event e : all.subList(Math.max(0, all.size() - n), all.size())) {
            source.sendSuccess(() -> Component.literal("Day " + e.day() + ": ").withStyle(ChatFormatting.GOLD)
                    .append(Component.literal(e.text() + (e.consequence().isEmpty() ? "" : " - " + e.consequence())).withStyle(ChatFormatting.WHITE)), false);
        }
        return all.size();
    }

    /** The important part of history as a real book. */
    private static int chronicle(CommandSourceStack source) {
        ServerPlayer p = source.getPlayer();
        if (p == null) return 0;
        List<Chronicle.Event> events = new ArrayList<>(VillageManager.get(source.getLevel()).chronicle().events);
        events.removeIf(e -> e.weight() < 2);
        if (events.isEmpty()) {
            source.sendFailure(Component.literal("There is no history yet. Give the villages a few days."));
            return 0;
        }
        ListTag pages = new ListTag();
        StringBuilder page = new StringBuilder();
        for (Chronicle.Event e : events.subList(Math.max(0, events.size() - 180), events.size())) {
            String entry = "Day " + e.day() + ": " + e.text() + ".\n\n";
            if (page.length() + entry.length() > 210 && page.length() > 0) {
                pages.add(StringTag.valueOf(Component.Serializer.toJson(Component.literal(page.toString()))));
                page.setLength(0);
            }
            page.append(entry);
        }
        pages.add(StringTag.valueOf(Component.Serializer.toJson(Component.literal(page.toString()))));
        while (pages.size() > 95) pages.remove(0);
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        CompoundTag tag = book.getOrCreateTag();
        tag.putString("title", "World Chronicle");
        tag.putString("author", "The villagers");
        tag.put("pages", pages);
        if (!p.getInventory().add(book)) p.drop(book, false);
        return 1;
    }

    private static int debug(CommandSourceStack source) {
        VillageManager m = VillageManager.get(source.getLevel());
        source.sendSuccess(() -> Component.literal("Simulation day " + m.day()), false);
        for (Village v : m.villages()) {
            source.sendSuccess(() -> Component.literal(v.name + ": " + v.people.values().stream().filter(p -> p.embodied).count() + " bodies, "
                    + v.loadedBots(source.getLevel()).size() + " loaded, center " + (Terrain.loaded(source.getLevel(), v.center) ? "loaded" : "unloaded")
                    + ", away " + Math.round(v.away * 100) + "%"), false);
        }
        return 1;
    }

    private static int skip(CommandSourceStack source, int days) {
        VillageManager m = VillageManager.get(source.getLevel());
        for (int i = 0; i < days; i++) m.newDay(source.getLevel(), source.getLevel().getGameTime(), false);
        source.sendSuccess(() -> Component.literal("Simulated " + days + " days for every village. See /bots history"), true);
        return days;
    }

    private static int warMode(CommandSourceStack source, WarMode mode) {
        BotConfig.WAR_MODE.set(mode);
        BotConfig.WAR_MODE.save();
        source.sendSuccess(() -> Component.literal("Bot war mode is now " + mode.name().toLowerCase(Locale.ROOT)), true);
        return 1;
    }

    private static Village nearest(CommandSourceStack source) {
        Village v = VillageManager.get(source.getLevel()).nearest(BlockPos.containing(source.getPosition()), 1000);
        if (v == null) source.sendFailure(Component.literal("There is no bot village within 1000 blocks."));
        return v;
    }

    private static int army(CommandSourceStack source) {
        Village v = nearest(source);
        if (v == null) return 0;
        int n = 0;
        while (v.army.soldiers.size() < BotConfig.ARMY_SIZE.get() && v.army.recruit(source.getLevel()) != null) n++;
        final int made = n;
        source.sendSuccess(() -> Component.literal(v.name + " got " + made + " new soldiers."), true);
        return n;
    }

    private static int attack(CommandSourceStack source) {
        Village v = nearest(source);
        if (v == null) return 0;
        ServerPlayer p = source.getPlayer();
        if (p == null || !v.army.attack(source.getLevel(), p)) {
            source.sendFailure(Component.literal("They can't attack. They need soldiers (/bots army), and you must be in survival mode."));
            return 0;
        }
        return 1;
    }

    private static int peace(CommandSourceStack source) {
        ServerPlayer p = source.getPlayer();
        if (p == null) return 0;
        for (Village v : VillageManager.get(source.getLevel()).villages()) v.army.makePeace(source.getLevel(), p, true);
        source.sendSuccess(() -> Component.literal("All villages leave you alone for three days."), true);
        return 1;
    }

    private static int supply(CommandSourceStack source) {
        VillageManager m = VillageManager.get(source.getLevel());
        Village v = m.nearest(BlockPos.containing(source.getPosition()), 200);
        if (v == null) {
            source.sendFailure(Component.literal("There is no bot village within 200 blocks."));
            return 0;
        }
        v.wood += 1000;
        v.stone += 1000;
        v.food += 200;
        m.setDirty();
        source.sendSuccess(() -> Component.literal("Gave " + v.name + " 1000 planks, 1000 stone and 200 food."), true);
        return 1;
    }

    private static int clear(CommandSourceStack source) {
        List<BotEntity> bots = new ArrayList<>();
        source.getLevel().getAllEntities().forEach(e -> {
            if (e instanceof BotEntity b) bots.add(b);
        });
        bots.forEach(BotEntity::discard);
        source.sendSuccess(() -> Component.literal("Removed " + bots.size() + " bots. Their buildings stay."), true);
        return bots.size();
    }
}
