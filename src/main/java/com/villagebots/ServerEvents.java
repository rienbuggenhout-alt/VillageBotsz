package com.villagebots;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.villagebots.bot.BotEntity;
import com.villagebots.village.Building;
import com.villagebots.village.Terrain;
import com.villagebots.village.Village;
import com.villagebots.village.VillageManager;
import com.villagebots.village.WarMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Zombie;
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
        if (event.phase == TickEvent.Phase.END && event.level instanceof ServerLevel level && level.getGameTime() % 20 == 0) {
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
            Building project = v.buildings.stream().filter(b -> !b.done).findFirst().orElse(null);
            long done = v.buildings.stream().filter(b -> b.done).count();
            String text = v.name + " (" + v.center.getX() + ", " + v.center.getY() + ", " + v.center.getZ() + ")\n"
                    + "  Bots: " + v.population() + " - " + String.join(", ", v.members.values()) + "\n"
                    + "  Army: " + v.army.soldiers.size() + " soldiers"
                    + (v.army.raid() == null ? "" : ", at war with " + v.army.raid().targetName()) + "\n"
                    + "  Buildings: " + done + (project == null ? "" : ", now building " + project.type.withArticle()
                    + " (" + project.progress * 100 / Math.max(1, project.steps().size()) + "%)") + "\n"
                    + "  Stock: " + v.wood + " planks, " + v.stone + " stone, " + v.food + " food, " + v.iron + " iron, "
                    + v.coal + " coal, " + v.diamonds + " diamonds";
            source.sendSuccess(() -> Component.literal(text), false);
        }
        return m.villages().size();
    }

    private static int speed(CommandSourceStack source, int value) {
        BotConfig.SPEED.set(value);
        BotConfig.SPEED.save();
        source.sendSuccess(() -> Component.literal("Bot work speed is now " + value), true);
        return value;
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
