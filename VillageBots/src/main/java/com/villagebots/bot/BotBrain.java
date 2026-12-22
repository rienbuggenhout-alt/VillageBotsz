package com.villagebots.bot;

import com.villagebots.BotConfig;
import com.villagebots.sim.Person;
import com.villagebots.sim.Tech;
import com.villagebots.sim.Trait;
import com.villagebots.village.Blueprint;
import com.villagebots.village.BuildType;
import com.villagebots.village.Building;
import com.villagebots.village.Terrain;
import com.villagebots.village.Village;
import com.villagebots.village.VillageManager;
import java.util.*;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.Tags;

/** Decides what a bot does all day. Fighting and fleeing are separate goals that interrupt this one. */
public class BotBrain extends Goal {
    private static final int MAX_CARRY_WOOD = 96;
    private static final int MAX_CARRY_STONE = 160;
    /** Length of the level gallery at the bottom of a mine. */
    private static final int GALLERY = 160;

    private final BotEntity bot;
    private Job job = Job.IDLE;
    @Nullable private BlockPos target;
    private final Deque<BlockPos> logs = new ArrayDeque<>();
    @Nullable private BlockState sapling;
    private int work;
    private int jobTicks;
    private int failedSearches;
    @Nullable private BlockPos claimed;
    @Nullable private BlockPos cracking;
    @Nullable private Animal prey;

    private int moveTicks;
    private int stuck;
    @Nullable private Vec3 lastPos;

    public BotBrain(BotEntity bot) {
        this.bot = bot;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    public Job job() {
        return job;
    }

    private ServerLevel level() {
        return (ServerLevel) bot.level();
    }

    private RandomSource random() {
        return bot.getRandom();
    }

    @Override
    public boolean canUse() {
        return bot.isAlive() && bot.level() instanceof ServerLevel;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void stop() {
        bot.getNavigation().stop();
        clearCrack();
    }

    private void setJob(Job next) {
        clearCrack();
        release();
        job = next;
        target = null;
        prey = null;
        sapling = null;
        logs.clear();
        work = 0;
        jobTicks = 0;
        stuck = 0;
        lastPos = null;
        moveTicks = 0;
    }

    /** Forgets everything about the current job, for example when moving to another village. */
    public void reset() {
        setJob(Job.IDLE);
    }

    /** Frees the tree, bed or crop this bot had reserved. */
    public void release() {
        if (claimed != null) {
            Village v = bot.village();
            if (v != null) v.claims.remove(claimed, bot.getUUID());
            claimed = null;
        }
    }

    private boolean claim(Village v, BlockPos pos) {
        UUID owner = v.claims.get(pos);
        if (owner != null && !owner.equals(bot.getUUID())) return false;
        release();
        claimed = pos.immutable();
        v.claims.put(claimed, bot.getUUID());
        return true;
    }

    // ---- main loop ----

    @Override
    public void tick() {
        Village v = bot.village();
        if (v == null) {
            if (bot.tickCount % 40 == 0) joinOrFound();
            return;
        }
        long time = level().getDayTime() % 24000;
        boolean night = time > 12700 && time < 23400;

        if (bot.isSleeping()) {
            if (!night) {
                bot.stopSleeping();
                setJob(Job.IDLE);
                if (random().nextInt(3) == 0) bot.say(Chatter.goodMorning(bot));
            }
            return;
        }
        if (bot.role() == Role.SOLDIER && v.army.raid() != null) {
            goToWar(v);
            return;
        }
        if (job == Job.RAID) setJob(Job.IDLE);
        if (bot.conversation != null) {
            bot.getNavigation().stop();
            bot.getLookControl().setLookAt(bot.conversation.other(bot), 30F, 30F);
            return;
        }
        Player leader = bot.followedPlayer();
        if (leader != null) {
            follow(leader);
            return;
        }
        if (bot.tickCount % 40 == 0) maybeChat(v);
        if (bot.conversation != null) return;

        if (night && job != Job.SLEEP && !bot.isFighter()) {
            setJob(Job.SLEEP);
        } else if (night && bot.isFighter() && job != Job.PATROL && job != Job.TRAIN) {
            setJob(Job.PATROL);
        } else if (!night && job == Job.SLEEP) {
            setJob(Job.IDLE);
        }
        // Evenings and festivals are for each other.
        boolean party = v.lastFestival > 0 && v.lastFestival == VillageManager.get(level()).day() && time > 9000;
        if (!night && !bot.isFighter() && (time > 11300 || party) && job != Job.GATHER && carriedTotal() == 0) setJob(Job.GATHER);
        // A job that takes longer than eight minutes is stuck; think again.
        if (++jobTicks > 9600 && job != Job.SLEEP) setJob(Job.IDLE);

        switch (job) {
            case IDLE -> {
                if (jobTicks >= 20) chooseJob(v);
            }
            case CHOP -> chop(v);
            case MINE -> mine(v);
            case BUILD -> build(v);
            case PATH -> layPath(v);
            case FARM -> farm(v);
            case DEPOSIT -> deposit(v);
            case SLEEP -> sleep(v);
            case GATHER -> gather(v);
            case HUNT -> hunt(v);
            case TRAIN -> train(v);
            case RAID -> setJob(Job.IDLE);
            case PATROL -> wander(v, 34, 900);
            case STROLL -> wander(v, 12, 300);
        }
    }

    private void joinOrFound() {
        VillageManager m = VillageManager.get(level());
        Village near = m.nearest(bot.blockPosition(), 72);
        boolean ruins = near != null && near.abandoned;
        if (near != null) {
            bot.joinVillage(near);
            m.setDirty();
            bot.say(ruins ? "Nobody lives here anymore... Let's bring " + near.name + " back to life!"
                    : "Is this " + near.name + "? I'd love to live here!");
            return;
        }
        BlockPos site = m.findSite(level(), bot.blockPosition(), 48);
        if (site == null) {
            if (random().nextInt(12) == 0) bot.say("I can't find a nice flat spot for a village here...");
            BlockPos p = bot.blockPosition().offset(random().nextInt(41) - 20, 0, random().nextInt(41) - 20);
            if (Terrain.loaded(level(), p)) {
                BlockPos to = Terrain.surface(level(), p.getX(), p.getZ());
                bot.getNavigation().moveTo(to.getX(), to.getY(), to.getZ(), 1.0);
            }
            return;
        }
        Village v = m.found(level(), site);
        bot.joinVillage(v);
        v.addNews(bot.botName() + " founded " + v.name);
        bot.say("This is the perfect spot! I'm calling it " + v.name + ".");
    }

    private void follow(Player leader) {
        if (job != Job.IDLE) setJob(Job.IDLE);
        jobTicks = 0;
        bot.getLookControl().setLookAt(leader, 30F, 30F);
        double d = bot.distanceToSqr(leader);
        if (d > 32 * 32) teleportNear(leader.blockPosition());
        else if (d < 9) bot.getNavigation().stop();
        else if (bot.tickCount % 10 == 0) bot.getNavigation().moveTo(leader, 1.25);
    }

    private void maybeChat(Village v) {
        double chance = 0.35 * BotConfig.CHATTINESS.get();
        if (bot.chatCooldown > 0 || random().nextDouble() >= chance) return;
        List<BotEntity> near = level().getEntitiesOfClass(BotEntity.class, bot.getBoundingBox().inflate(7, 3, 7),
                b -> b != bot && b.isAlive() && b.conversation == null && b.chatCooldown <= 0
                        && !b.isSleeping() && b.getTarget() == null && b.followedPlayer() == null && b.village() != null);
        if (near.isEmpty()) return;
        // Friends find each other more often.
        near.sort(Comparator.comparingInt((BotEntity b) -> -bot.friendshipWith(b)));
        Conversation.start(bot, near.get(random().nextInt(3) > 0 ? 0 : random().nextInt(near.size())), v);
    }

    private void chooseJob(Village v) {
        if (carriedTotal() > 0) {
            setJob(Job.DEPOSIT);
            return;
        }
        if (bot.role() == Role.SOLDIER) {
            setJob(random().nextInt(3) == 0 ? Job.PATROL : Job.TRAIN);
            return;
        }
        if (!v.pathQueue.isEmpty() && random().nextInt(3) == 0) {
            setJob(Job.PATH);
            return;
        }
        Building project = v.project(level());
        int needWood = 40, needStone = 40;
        if (project != null) {
            needWood += project.remainingWood();
            needStone += project.remainingStone();
        }
        boolean lowWood = v.wood < needWood;
        boolean lowStone = v.stone < needStone && v.activeMine() != null;
        boolean canBuild = project != null && canAffordNext(v, project);
        boolean ripe = v.has(BuildType.FARM) && findCrop(v) != null;

        List<Job> options = new ArrayList<>();
        if (canBuild) add(options, Job.BUILD, bot.role() == Role.BUILDER ? 12 : 3);
        if (lowWood) add(options, Job.CHOP, bot.role() == Role.LUMBERJACK ? 12 : canBuild ? 2 : 6);
        if (lowStone) add(options, Job.MINE, bot.role() == Role.MINER ? 12 : canBuild ? 2 : 6);
        if (ripe) add(options, Job.FARM, bot.role() == Role.FARMER ? 14 : v.food < 10 ? 8 : 1);
        if (bot.role() == Role.GUARD) add(options, Job.PATROL, 3);
        // Grinding never really stops: fill the stockpile, and keep digging for iron and diamonds.
        int goal = Math.min(BotConfig.STOCKPILE.get(), v.storage());
        if (v.wood < goal) add(options, Job.CHOP, bot.role() == Role.LUMBERJACK ? 8 : 3);
        if (v.activeMine() != null) add(options, Job.MINE, bot.role() == Role.MINER ? 10 : bot.trait() == Trait.GREEDY ? 7 : v.stone < goal ? 5 : 3);
        if (v.food < 300) add(options, Job.HUNT, v.food < 40 ? 6 : bot.role() == Role.FARMER || bot.role() == Role.GUARD ? 4 : 1);
        add(options, Job.STROLL, 1);
        setJob(options.get(random().nextInt(options.size())));
    }

    private static void add(List<Job> options, Job job, int weight) {
        for (int i = 0; i < weight; i++) options.add(job);
    }

    private int carriedTotal() {
        return bot.carryWood + bot.carryStone + bot.carryFood + bot.carryIron + bot.carryCoal + bot.carryDiamonds;
    }

    // ---- wood ----

    private void chop(Village v) {
        if (target == null) {
            if (jobTicks % 20 != 1) return;
            if (!findTree(v)) return;
        }
        if (logs.isEmpty() && sapling == null) {
            if (!level().getBlockState(target).is(BlockTags.LOGS)) {
                setJob(Job.IDLE);
                return;
            }
            if (!goTo(target, 2.6, 1.0)) return;
            collectLogs(v, target);
            sapling = saplingFor(level().getBlockState(target));
        }
        bot.hold(BotEntity.Tool.AXE);
        if (!logs.isEmpty()) {
            BlockPos log = logs.peek();
            if (!level().getBlockState(log).is(BlockTags.LOGS)) {
                logs.poll();
                return;
            }
            if (hit(log, 18.0 / (1 + bot.tier()) / (1 + 0.2 * v.level(Tech.ENGINEERING)))) {
                logs.poll();
                bot.carryWood += 4;
            }
            return;
        }
        // Replant, so the forest survives the village.
        if (sapling != null && level().getBlockState(target).isAir() && sapling.canSurvive(level(), target)) {
            level().setBlock(target, sapling, 3);
        }
        sapling = null;
        setJob(bot.carryWood >= MAX_CARRY_WOOD ? Job.DEPOSIT : Job.CHOP);
        if (job == Job.CHOP && v.wood + bot.carryWood > BotConfig.STOCKPILE.get()) setJob(Job.DEPOSIT);
    }

    private boolean findTree(Village v) {
        int spread = 10 + failedSearches * 10;
        BlockPos around = failedSearches == 0 && bot.blockPosition().closerThan(v.center, 48) ? bot.blockPosition()
                : v.center.offset(random().nextInt(spread * 2 + 1) - spread, 0, random().nextInt(spread * 2 + 1) - spread);
        if (Terrain.loaded(level(), around)) {
            around = Terrain.surface(level(), around.getX(), around.getZ());
            Optional<BlockPos> tree = BlockPos.findClosestMatch(around, 20, 8, p -> Terrain.isTreeBase(level(), p)
                    && !v.claims.containsKey(p) && !v.insideBuilding(p, 0));
            if (tree.isPresent()) {
                target = tree.get().immutable();
                claim(v, target);
                failedSearches = 0;
                return true;
            }
        }
        if (++failedSearches >= 6) {
            // Treeless area: trade instead of standing around forever.
            failedSearches = 2;
            v.wood += 32;
            bot.say("No trees anywhere... luckily a trader sold me some planks.");
            setJob(Job.STROLL);
        }
        return false;
    }

    private void collectLogs(Village v, BlockPos base) {
        logs.clear();
        Set<BlockPos> seen = new HashSet<>();
        Deque<BlockPos> open = new ArrayDeque<>();
        open.add(base);
        seen.add(base);
        List<BlockPos> found = new ArrayList<>();
        while (!open.isEmpty() && found.size() < 80) {
            BlockPos p = open.poll();
            found.add(p);
            for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, 0, -1), p.offset(1, 1, 1))) {
                if (Math.abs(q.getX() - base.getX()) > 6 || Math.abs(q.getZ() - base.getZ()) > 6 || !Terrain.loaded(level(), q)) continue;
                BlockPos i = q.immutable();
                if (level().getBlockState(i).is(BlockTags.LOGS) && !v.insideBuilding(i, 0) && seen.add(i)) open.add(i);
            }
        }
        found.sort(Comparator.comparingInt(BlockPos::getY));
        logs.addAll(found);
    }

    private static BlockState saplingFor(BlockState log) {
        Block b = Blocks.OAK_SAPLING;
        if (log.is(BlockTags.BIRCH_LOGS)) b = Blocks.BIRCH_SAPLING;
        else if (log.is(BlockTags.SPRUCE_LOGS)) b = Blocks.SPRUCE_SAPLING;
        else if (log.is(BlockTags.JUNGLE_LOGS)) b = Blocks.JUNGLE_SAPLING;
        else if (log.is(BlockTags.ACACIA_LOGS)) b = Blocks.ACACIA_SAPLING;
        else if (log.is(BlockTags.CHERRY_LOGS)) b = Blocks.CHERRY_SAPLING;
        return b.defaultBlockState();
    }

    // ---- stone ----

    /** Feet position in the middle of tunnel step i: a staircase down, then a straight gallery. */
    private static BlockPos tunnel(Building mine, int i, int side, int up) {
        return mine.toWorld(side, 1 - Math.min(i, mine.descent) + up, -i);
    }

    /** How far into this mine the bot is, or -1 if it isn't inside. */
    private int depthIn(Building m) {
        int rx = bot.getBlockX() - m.origin.getX(), rz = bot.getBlockZ() - m.origin.getZ();
        Direction f = m.front();
        int along = -(rx * f.getStepX() + rz * f.getStepZ());
        int across = Math.abs(rx * f.getStepZ() - rz * f.getStepX());
        if (along < 0 || along > m.tunnel + 1 || across > 2) return -1;
        return Math.abs(bot.getBlockY() - tunnel(m, along, 0, 0).getY()) <= 3 ? along : -1;
    }

    /** Walks into the mine through the entrance and along the tunnel. */
    private boolean goDown(Building m, int step) {
        int at = depthIn(m);
        if (at < 0) {
            walk(m.toWorld(0, 1, 0), 0.8, 1.0);
            return false;
        }
        if (Math.abs(step - at) <= 14) return walk(tunnel(m, step, 0, 0), 2.2, 1.0);
        walk(tunnel(m, at + Integer.signum(step - at) * 12, 0, 0), 0.5, 1.0);
        return false;
    }

    private void mine(Village v) {
        Building m = v.activeMine();
        if (m == null || bot.carryStone >= MAX_CARRY_STONE) {
            setJob(carriedTotal() > 0 ? Job.DEPOSIT : Job.IDLE);
            return;
        }
        int step = m.tunnel;
        BlockPos middle = tunnel(m, step, 0, 0);
        if (!Terrain.loaded(level(), middle)) {
            setJob(Job.STROLL);
            return;
        }
        if (step >= m.descent + GALLERY || middle.getY() < level().getMinBuildHeight() + 8) {
            closeMine(v, m);
            return;
        }
        if (!goDown(m, Math.max(0, step - 1))) return;

        BlockPos cell = null;
        for (int up = 3; up >= 0 && cell == null; up--) {
            for (int side = -1; side <= 1; side++) {
                BlockPos p = tunnel(m, step, side, up);
                BlockState st = level().getBlockState(p);
                if (st.isAir() || st.getBlock() instanceof TorchBlock) continue;
                if (!st.getFluidState().isEmpty()) {
                    level().setBlock(p, Blocks.COBBLESTONE.defaultBlockState(), 3);
                    return;
                }
                if (!Terrain.natural(st) && !st.is(Blocks.COBBLESTONE)) {
                    // Somebody's basement or a mineshaft: leave it alone.
                    closeMine(v, m);
                    return;
                }
                cell = p;
                break;
            }
        }
        // Ore in the walls is too good to leave behind.
        for (int up = 0; up <= 3 && cell == null; up++) {
            for (int side = -4; side <= 4; side++) {
                BlockPos p = tunnel(m, step, side, up);
                if (level().getBlockState(p).is(Tags.Blocks.ORES)) cell = p;
            }
        }
        if (cell == null) {
            for (int side = -1; side <= 1; side++) {
                BlockPos floor = tunnel(m, step, side, -1);
                if (Terrain.passable(level(), floor) || !level().getFluidState(floor).isEmpty()) {
                    level().setBlock(floor, Blocks.COBBLESTONE.defaultBlockState(), 3);
                }
            }
            if (step % 6 == 3) {
                BlockPos t = tunnel(m, step, 1, 0);
                BlockState torch = Blocks.TORCH.defaultBlockState();
                if (torch.canSurvive(level(), t)) level().setBlock(t, torch, 3);
            }
            m.tunnel++;
            return;
        }
        BlockState st = level().getBlockState(cell);
        boolean soft = st.is(BlockTags.MINEABLE_WITH_SHOVEL);
        bot.hold(soft ? BotEntity.Tool.SHOVEL : BotEntity.Tool.PICKAXE);
        sealFluids(cell);
        if (!hit(cell, (soft ? 14.0 : 26.0) / (1 + bot.tier()) / (1 + 0.3 * v.level(Tech.MINING)))) return;
        collect(v, st);
    }

    private void collect(Village v, BlockState st) {
        if (st.is(BlockTags.DIAMOND_ORES)) {
            bot.carryDiamonds++;
            bot.say("DIAMONDS! I FOUND DIAMONDS!");
            Person me = bot.person();
            int day = VillageManager.get(level()).day();
            if (me != null) me.influence += 5;
            if (me != null && me.memories.stream().noneMatch(m -> m.text().equals("I found diamonds"))) {
                me.remember(day, "I found diamonds", 9);
                VillageManager.get(level()).chronicle().add(day, v, "", 1, bot.botName() + " found diamonds", v.name + " gets richer");
            }
        } else if (st.is(BlockTags.IRON_ORES)) {
            bot.carryIron++;
            if (random().nextInt(4) == 0) bot.say("Ooh, iron!");
        } else if (st.is(BlockTags.GOLD_ORES)) {
            v.gold++;
        } else if (st.is(BlockTags.COAL_ORES)) {
            bot.carryCoal++;
        } else if (st.is(BlockTags.BASE_STONE_OVERWORLD) || st.is(Blocks.COBBLESTONE) || st.is(Blocks.SANDSTONE)
                || st.is(Tags.Blocks.ORES)) {
            bot.carryStone++;
        }
    }

    /** Plugs water and lava next to a block that is about to be dug out. */
    private void sealFluids(BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if (Terrain.loaded(level(), n) && !level().getFluidState(n).isEmpty()
                    && level().getBlockState(n).canBeReplaced()) {
                level().setBlock(n, Blocks.COBBLESTONE.defaultBlockState(), 3);
            }
        }
    }

    private void closeMine(Village v, Building m) {
        m.exhausted = true;
        VillageManager.get(level()).setDirty();
        bot.say("This mine is done. We should dig a new one.");
        setJob(carriedTotal() > 0 ? Job.DEPOSIT : Job.IDLE);
    }

    // ---- building ----

    private boolean canAffordNext(Village v, Building b) {
        int wood = 0, stone = 0;
        for (int i = b.progress; i < b.steps().size() && i < b.progress + 24; i++) {
            Blueprint.Step s = b.steps().get(i);
            wood += Blueprint.woodCost(s.state());
            if (!s.fill()) stone += Blueprint.stoneCost(s.state());
        }
        return v.wood >= wood && v.stone >= stone;
    }

    private void build(Village v) {
        Building b = null;
        for (Building c : v.buildings) if (!c.done && c.prepaid == 0) {
            b = c;
            break;
        }
        if (b == null || !Terrain.loaded(level(), b.origin)) {
            setJob(Job.IDLE);
            return;
        }
        List<Blueprint.Step> steps = b.steps();
        // Skip everything that is already the way it should be.
        for (int i = 0; i < 128 && b.progress < steps.size() && satisfied(b, steps.get(b.progress)); i++) b.progress++;
        if (b.progress >= steps.size()) {
            v.finish(level(), b);
            bot.say(Chatter.finished(bot, b.type));
            Person me = bot.person();
            if (me != null) {
                me.influence += 2;
                me.remember(VillageManager.get(level()).day(), "we built the " + b.type.label, 4);
            }
            setJob(Job.IDLE);
            return;
        }
        Blueprint.Step s = steps.get(b.progress);
        BlockPos pos = b.toWorld(s.pos());
        BlockState state = b.toWorld(s.state());
        int wood = Blueprint.woodCost(state);
        int stone = s.fill() ? 0 : Blueprint.stoneCost(state);
        if (v.wood < wood || v.stone < stone) {
            setJob(Job.IDLE);
            return;
        }
        BlockPos stand = standFor(b, pos);
        if (!goTo(stand, 2.5, 1.0)) return;
        bot.getLookControl().setLookAt(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 30F, 30F);

        BlockState old = level().getBlockState(pos);
        if (state.isAir()) {
            bot.hold(old.is(BlockTags.LOGS) || old.is(BlockTags.LEAVES) ? BotEntity.Tool.AXE : BotEntity.Tool.SHOVEL);
            if (++work < BotConfig.ticks(old.getCollisionShape(level(), pos).isEmpty() ? 1 : 4)) return;
            work = 0;
            bot.swing(InteractionHand.MAIN_HAND);
            if (old.is(BlockTags.LOGS)) v.wood += 4;
            level().destroyBlock(pos, false, bot);
            b.progress++;
            return;
        }
        Item item = state.getBlock().asItem();
        if (item != Items.AIR) bot.hold(item);
        if (++work < BotConfig.ticks(6 / (1 + 0.25 * v.level(Tech.ARCHITECTURE)))) return;
        if (!state.getCollisionShape(level(), pos).isEmpty() && !makeRoom(pos, stand)) return;
        work = 0;

        // Never overwrite containers or anything else with contents.
        if (!old.isAir() && old.hasBlockEntity()) {
            b.progress++;
            return;
        }
        if (s.paired() && b.progress + 1 < steps.size()) {
            // Doors and beds are two blocks that can't exist without each other.
            Blueprint.Step second = steps.get(b.progress + 1);
            BlockPos pos2 = b.toWorld(second.pos());
            if (!level().getBlockState(pos2).hasBlockEntity()) {
                level().setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                level().setBlock(pos2, b.toWorld(second.state()), Block.UPDATE_ALL);
            }
            b.progress += 2;
        } else {
            if (state.canSurvive(level(), pos)) {
                BlockState shaped = Block.updateFromNeighbourShapes(state, level(), pos);
                if (!shaped.isAir()) level().setBlock(pos, shaped, Block.UPDATE_ALL);
            }
            b.progress++;
        }
        v.wood -= wood;
        v.stone -= stone;
        bot.swing(InteractionHand.MAIN_HAND);
        level().playSound(null, pos, state.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 1F, 0.8F);
    }

    private boolean satisfied(Building b, Blueprint.Step s) {
        BlockPos pos = b.toWorld(s.pos());
        BlockState now = level().getBlockState(pos);
        if (s.fill()) return !Terrain.passable(level(), pos) && now.getFluidState().isEmpty();
        if (s.state().isAir()) return now.isAir() || now.hasBlockEntity();
        return now.is(s.state().getBlock());
    }

    /** Nearest spot outside the walls from which this block can be reached. */
    private BlockPos standFor(Building b, BlockPos pos) {
        int r = b.type.half;
        int dx = pos.getX() - b.origin.getX(), dz = pos.getZ() - b.origin.getZ();
        if (Math.abs(dx) > Math.abs(dz)) dx = dx < 0 ? -r : r;
        else if (dz != 0) dz = dz < 0 ? -r : r;
        else {
            dx = b.front().getStepX() * r;
            dz = b.front().getStepZ() * r;
        }
        int x = b.origin.getX() + dx, z = b.origin.getZ() + dz;
        if (!Terrain.loaded(level(), new BlockPos(x, 64, z))) return b.origin.above();
        return Terrain.surface(level(), x, z);
    }

    /** Moves mobs out of the way; waits politely for players. */
    private boolean makeRoom(BlockPos pos, BlockPos stand) {
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, new AABB(pos))) {
            if (e instanceof Player p) {
                if (p.isSpectator()) continue;
                if (work % 100 == 40) bot.say("Excuse me, " + p.getName().getString() + ", you're standing in our "
                        + "building site!");
                return false;
            }
            e.teleportTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
        }
        return true;
    }

    // ---- paths ----

    private void layPath(Village v) {
        if (target == null) {
            target = v.pathQueue.poll();
            if (target == null || jobTicks > 1200) {
                if (target != null) v.pathQueue.addFirst(target);
                setJob(Job.IDLE);
                return;
            }
            if (!Terrain.loaded(level(), target) || v.insideBuilding(target, -1)) {
                target = null;
                return;
            }
            target = Terrain.surface(level(), target.getX(), target.getZ());
        }
        if (!goTo(target, 2.5, 1.0)) return;
        bot.hold(BotEntity.Tool.SHOVEL);
        if (++work < BotConfig.ticks(5)) return;
        work = 0;
        BlockPos ground = target.below();
        BlockState st = level().getBlockState(ground);
        BlockState above = level().getBlockState(target);
        if (st.is(BlockTags.DIRT) && Terrain.natural(above) && above.getFluidState().isEmpty()) {
            if (!above.isAir()) level().destroyBlock(target, false, bot);
            level().setBlock(ground, Blocks.DIRT_PATH.defaultBlockState(), 3);
            level().playSound(null, ground, Blocks.GRAVEL.defaultBlockState().getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.8F, 1F);
            bot.swing(InteractionHand.MAIN_HAND);
        }
        if (Math.floorMod(target.getX() + target.getZ(), 9) == 0) placeLamp(v, target);
        target = null;
    }

    private void placeLamp(Village v, BlockPos near) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos p = near.relative(d);
            if (!Terrain.loaded(level(), p)) continue;
            boolean onPath = v.pathQueue.contains(p.atY(0)) || level().getBlockState(p.below()).is(Blocks.DIRT_PATH);
            if (onPath || v.insideBuilding(p, 0) || !level().getBlockState(p).isAir() || !level().getBlockState(p.above()).isAir()
                    || !level().getBlockState(p.below()).is(BlockTags.DIRT)) continue;
            for (BlockPos q : BlockPos.betweenClosed(p.offset(-4, -2, -4), p.offset(4, 2, 4))) {
                if (Terrain.loaded(level(), q) && level().getBlockState(q).getBlock() instanceof FenceBlock) return;
            }
            level().setBlock(p, v.style.fence.defaultBlockState(), 3);
            level().setBlock(p.above(), Blocks.TORCH.defaultBlockState(), 3);
            return;
        }
    }

    // ---- food ----

    @Nullable
    private BlockPos findCrop(Village v) {
        for (Building b : v.buildings) {
            if (b.type != BuildType.FARM || !b.done || !Terrain.loaded(level(), b.origin)) continue;
            for (BlockPos p : BlockPos.betweenClosed(b.origin.offset(-3, 1, -3), b.origin.offset(3, 1, 3))) {
                BlockState st = level().getBlockState(p);
                if (st.getBlock() instanceof CropBlock crop && crop.isMaxAge(st) && !v.claims.containsKey(p)) return p.immutable();
            }
        }
        return null;
    }

    private void farm(Village v) {
        if (target == null) {
            target = findCrop(v);
            if (target == null || bot.carryFood >= 32) {
                setJob(carriedTotal() > 0 ? Job.DEPOSIT : Job.IDLE);
                return;
            }
            claim(v, target);
        }
        if (!goTo(target, 2.2, 0.9)) return;
        bot.hold(BotEntity.Tool.HOE);
        bot.getLookControl().setLookAt(target.getX() + 0.5, target.getY(), target.getZ() + 0.5, 30F, 30F);
        if (++work < BotConfig.ticks(8)) return;
        work = 0;
        BlockState st = level().getBlockState(target);
        if (st.getBlock() instanceof CropBlock crop && crop.isMaxAge(st)) {
            level().destroyBlock(target, false, bot);
            level().setBlock(target, crop.getStateForAge(0), 3);
            bot.swing(InteractionHand.MAIN_HAND);
            bot.carryFood += 2 + (random().nextInt(4) < 2 * v.level(Tech.AGRICULTURE) ? 1 : 0);
        }
        release();
        target = null;
    }

    private void hunt(Village v) {
        if (prey == null) {
            if (jobTicks % 40 != 1) return;
            List<Animal> near = level().getEntitiesOfClass(Animal.class, bot.getBoundingBox().inflate(48, 12, 48), this::huntable);
            if (near.size() < 3 || jobTicks > 200) {
                setJob(carriedTotal() > 0 ? Job.DEPOSIT : Job.STROLL);
                return;
            }
            near.sort(Comparator.comparingDouble(bot::distanceToSqr));
            prey = near.get(0);
        }
        if (!prey.isAlive() || prey.isRemoved()) {
            prey = null;
            bot.carryFood += 6;
            setJob(bot.carryFood >= 30 ? Job.DEPOSIT : Job.HUNT);
            return;
        }
        bot.hold(BotEntity.Tool.SWORD);
        bot.getLookControl().setLookAt(prey, 30F, 30F);
        if (bot.distanceToSqr(prey) > 5) {
            goTo(prey.blockPosition(), 1.2, 1.25);
            return;
        }
        if (work > 0) work--;
        else {
            work = 14;
            bot.swing(InteractionHand.MAIN_HAND);
            bot.doHurtTarget(prey);
        }
    }

    /** Wild adult animals only: nothing named, leashed or fenced in. */
    private boolean huntable(Animal a) {
        if (!(a instanceof Cow || a instanceof Pig || a instanceof Sheep || a instanceof Chicken) || a instanceof MushroomCow) return false;
        if (!a.isAlive() || a.isBaby() || a.hasCustomName() || a.isLeashed()) return false;
        BlockPos at = a.blockPosition();
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-6, -1, -6), at.offset(6, 1, 6))) {
            if (!Terrain.loaded(level(), p)) continue;
            BlockState st = level().getBlockState(p);
            if (st.is(BlockTags.FENCES) || st.is(BlockTags.FENCE_GATES) || st.is(BlockTags.WALLS)) return false;
        }
        return true;
    }

    // ---- war ----

    private void goToWar(Village v) {
        if (job != Job.RAID) {
            setJob(Job.RAID);
            bot.stopFollowing();
        }
        bot.readyWeapon();
        BlockPos to = v.army.destination(level());
        if (to == null) return;
        boolean marching = v.army.raid().marching();
        if (goTo(to, marching ? 2.5 : 5, marching ? 1.2 : 1.0) && !marching && bot.tickCount % 30 == 0) {
            bot.swing(InteractionHand.MAIN_HAND);
        }
    }

    private void train(Village v) {
        if (jobTicks > 900) {
            setJob(Job.IDLE);
            return;
        }
        bot.readyWeapon();
        if (target == null) target = v.army.musterPoint().offset(random().nextInt(7) - 3, 0, random().nextInt(5) - 2);
        if (goTo(target, 2, 0.9)) {
            if (++work % 16 == 0) bot.swing(InteractionHand.MAIN_HAND);
            if (work > 160) {
                work = 0;
                target = null;
            }
        }
    }

    // ---- storage and tools ----

    private void deposit(Village v) {
        if (!goTo(v.dropOff(), 3.5, 1.0)) return;
        v.wood += bot.carryWood;
        v.stone += bot.carryStone;
        v.food += bot.carryFood;
        v.iron += bot.carryIron;
        v.coal += bot.carryCoal;
        v.diamonds += bot.carryDiamonds;
        bot.carryWood = bot.carryStone = bot.carryFood = bot.carryIron = bot.carryCoal = bot.carryDiamonds = 0;
        bot.swing(InteractionHand.MAIN_HAND);
        VillageManager.get(level()).setDirty();
        upgradeTools(v);
        setJob(Job.IDLE);
    }

    private void upgradeTools(Village v) {
        if (bot.tier() == BotEntity.WOOD_TIER && v.stone >= 30) {
            v.stone -= 8;
            bot.setTier(BotEntity.STONE_TIER);
            bot.say("Stone tools! No more wooden sticks for me.");
        } else if (bot.tier() == BotEntity.STONE_TIER && v.iron >= 6 && v.has(BuildType.SMITHY) && v.level(Tech.METALLURGY) >= 1) {
            v.iron -= 6;
            bot.setTier(BotEntity.IRON_TIER);
            bot.say("Fresh from the smithy: iron tools and armor!");
        } else if (bot.tier() == BotEntity.IRON_TIER && v.diamonds >= 3 && v.has(BuildType.SMITHY) && v.level(Tech.METALLURGY) >= 2) {
            v.diamonds -= 3;
            bot.setTier(BotEntity.DIAMOND_TIER);
            bot.say("Look at me! DIAMOND gear!");
            v.addNews(bot.botName() + " got diamond gear");
        }
    }

    // ---- night and leisure ----

    private void sleep(Village v) {
        if (target == null && jobTicks % 100 == 1) {
            BlockPos bed = findBed(v);
            if (bed != null && claim(v, bed)) target = bed;
        }
        if (target == null) {
            // No bed free: sit by the campfire and talk.
            goTo(v.center.offset(2, 1, 2), 3, 0.9);
            return;
        }
        if (!goTo(target, 1.9, 1.0)) return;
        BlockState st = level().getBlockState(target);
        if (st.getBlock() instanceof BedBlock && !st.getValue(BedBlock.OCCUPIED)) {
            bot.getNavigation().stop();
            bot.startSleeping(target);
        } else {
            release();
            target = null;
        }
    }

    @Nullable
    private BlockPos findBed(Village v) {
        for (Building b : v.buildings) {
            if (!b.done || b.type.beds() == 0 || !Terrain.loaded(level(), b.origin)) continue;
            for (Blueprint.Step s : b.steps()) {
                if (!(s.state().getBlock() instanceof BedBlock) || s.state().getValue(BedBlock.PART) != BedPart.HEAD) continue;
                BlockPos p = b.toWorld(s.pos());
                BlockState st = level().getBlockState(p);
                if (st.getBlock() instanceof BedBlock && !st.getValue(BedBlock.OCCUPIED) && !v.claims.containsKey(p)) return p;
            }
        }
        return null;
    }

    private void gather(Village v) {
        long time = level().getDayTime() % 24000;
        if (time < 9000) {
            setJob(Job.IDLE);
            return;
        }
        if (target == null) {
            Building tavern = v.find(BuildType.TAVERN);
            // Half of them prefer the campfire.
            BlockPos at = tavern != null && Math.floorMod(bot.getUUID().hashCode(), 2) == 0 ? tavern.toWorld(random().nextInt(5) - 2, 1, 1)
                    : v.center.offset(random().nextInt(7) - 3, 1, random().nextBoolean() ? 3 : -3);
            if (Terrain.loaded(level(), at)) target = at;
            return;
        }
        if (goTo(target, 1.8, 0.85) && ++work > 160 + random().nextInt(200)) {
            work = 0;
            target = null;
        }
    }

    private void wander(Village v, int radius, int duration) {
        if (jobTicks > duration) {
            setJob(Job.IDLE);
            return;
        }
        if (work > 0) {
            work--;
            return;
        }
        if (target == null) {
            BlockPos p = v.center.offset(random().nextInt(radius * 2 + 1) - radius, 0, random().nextInt(radius * 2 + 1) - radius);
            if (!Terrain.loaded(level(), p) || v.insideBuilding(p, 0)) return;
            target = Terrain.surface(level(), p.getX(), p.getZ());
            if (!level().getFluidState(target.below()).isEmpty()) {
                target = null;
                return;
            }
            if (job == Job.PATROL) bot.hold(BotEntity.Tool.SWORD);
        }
        if (goTo(target, 2, 0.8)) {
            target = null;
            work = 40 + random().nextInt(60);
        }
    }

    // ---- low level actions ----

    /** Swings at a block for the given time. True once it breaks. */
    private boolean hit(BlockPos pos, double baseTicks) {
        int total = BotConfig.ticks(baseTicks);
        if (!pos.equals(cracking)) {
            clearCrack();
            cracking = pos.immutable();
            work = 0;
        }
        bot.getLookControl().setLookAt(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 30F, 30F);
        if (work % 6 == 0) bot.swing(InteractionHand.MAIN_HAND);
        level().destroyBlockProgress(bot.getId(), pos, work * 10 / total);
        if (++work < total) return false;
        clearCrack();
        work = 0;
        level().destroyBlock(pos, false, bot);
        return true;
    }

    private void clearCrack() {
        if (cracking != null && bot.level() instanceof ServerLevel sl) sl.destroyBlockProgress(bot.getId(), cracking, -1);
        cracking = null;
    }

    /** Walks towards a position, leaving the mine through its entrance first. True once close enough. */
    private boolean goTo(BlockPos pos, double reach, double speed) {
        Village v = bot.village();
        if (v != null) {
            for (Building b : v.buildings) {
                if (b.type != BuildType.MINE) continue;
                int at = depthIn(b);
                if (at > 3) {
                    walk(tunnel(b, Math.max(0, at - 12), 0, 0), 0.5, speed);
                    return false;
                }
            }
        }
        return walk(pos, reach, speed);
    }

    private boolean walk(BlockPos pos, double reach, double speed) {
        double dx = pos.getX() + 0.5 - bot.getX(), dz = pos.getZ() + 0.5 - bot.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        if (flat <= reach && Math.abs(bot.getY() - pos.getY()) <= Math.max(3, reach)) {
            bot.getNavigation().stop();
            stuck = 0;
            lastPos = null;
            moveTicks = 0;
            return true;
        }
        if (moveTicks % 20 == 0) {
            BlockPos step = pos;
            if (flat > 28) {
                // Long trips go in stages; pathfinding only sees so far.
                int x = (int) Math.floor(bot.getX() + dx / flat * 20), z = (int) Math.floor(bot.getZ() + dz / flat * 20);
                if (!Terrain.loaded(level(), new BlockPos(x, 64, z))) return false;
                step = Terrain.surface(level(), x, z);
            }
            bot.getNavigation().moveTo(step.getX() + 0.5, step.getY(), step.getZ() + 0.5, speed);
        }
        if (++moveTicks % 80 == 0) {
            if (lastPos != null && bot.position().distanceToSqr(lastPos) < 2.5) stuck++;
            else stuck = 0;
            lastPos = bot.position();
            // Besieging soldiers don't cheat their way into your base.
            if (stuck >= 3 && job == Job.RAID && flat <= 48) stuck = 0;
            if (stuck >= 3) {
                stuck = 0;
                if (flat <= 48 && Terrain.loaded(level(), pos)) {
                    teleportNear(pos);
                } else {
                    BlockPos hop = BlockPos.containing(bot.getX() + dx / flat * 12, 64, bot.getZ() + dz / flat * 12);
                    if (Terrain.loaded(level(), hop)) teleportNear(Terrain.surface(level(), hop.getX(), hop.getZ()));
                }
            }
        }
        return false;
    }

    /** Last resort for bots that got stuck: puts them on solid ground close to a position. */
    public void teleportNear(BlockPos pos) {
        for (int r = 0; r <= 4; r++) {
            for (int dy = 0; dy <= 3; dy++) {
                for (int sign = 1; sign >= -1; sign -= 2) {
                    for (int dx = -r; dx <= r; dx++) {
                        for (int dz = -r; dz <= r; dz++) {
                            if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                            BlockPos p = pos.offset(dx, dy * sign, dz);
                            if (Terrain.loaded(level(), p) && Terrain.passable(level(), p) && Terrain.passable(level(), p.above())
                                    && !level().getBlockState(p.below()).getCollisionShape(level(), p.below()).isEmpty()
                                    && !level().getBlockState(p.below()).is(BlockTags.FENCES)) {
                                bot.teleportTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
                                bot.getNavigation().stop();
                                return;
                            }
                        }
                    }
                }
            }
        }
        if (Terrain.loaded(level(), pos)) {
            BlockPos s = Terrain.surface(level(), pos.getX(), pos.getZ());
            bot.teleportTo(s.getX() + 0.5, s.getY(), s.getZ() + 0.5);
        }
    }
}
