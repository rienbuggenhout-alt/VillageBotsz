package com.villagebots.bot;

import com.villagebots.BotConfig;
import com.villagebots.sim.Names;
import com.villagebots.sim.Person;
import com.villagebots.sim.Trait;
import com.villagebots.village.Village;
import com.villagebots.village.VillageManager;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

public class BotEntity extends PathfinderMob implements RangedAttackMob {
    public static final int SKINS = 9;
    private static final EntityDataAccessor<String> SPEECH = SynchedEntityData.defineId(BotEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> SKIN = SynchedEntityData.defineId(BotEntity.class, EntityDataSerializers.INT);

    public static final int WOOD_TIER = 0, STONE_TIER = 1, IRON_TIER = 2, DIAMOND_TIER = 3;

    private String botName = "";
    private Role role = Role.BUILDER;
    private Personality personality = Personality.CHEERFUL;
    private int villageId;
    private int tier;
    private boolean archer;
    private String deathCause = "went away";
    public int carryWood, carryStone, carryFood, carryIron, carryCoal, carryDiamonds;

    @Nullable public Conversation conversation;
    public int chatCooldown = 200;
    private int speechTicks;
    @Nullable private UUID heardFrom;
    private String heardText = "";
    private int replyDelay;
    private int buriedTicks;
    /** A player this bot is walking with. Not saved. */
    @Nullable private UUID following;
    private BotBrain brainGoal;

    public BotEntity(EntityType<? extends BotEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        setCustomNameVisible(true);
        if (getNavigation() instanceof GroundPathNavigation nav) {
            nav.setCanOpenDoors(true);
            nav.setCanFloat(true);
        }
        for (EquipmentSlot slot : EquipmentSlot.values()) setDropChance(slot, 0F);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20)
                .add(Attributes.MOVEMENT_SPEED, 0.28)
                .add(Attributes.ATTACK_DAMAGE, 1)
                .add(Attributes.FOLLOW_RANGE, 40);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(SPEECH, "");
        entityData.define(SKIN, 0);
    }

    @Override
    protected void registerGoals() {
        // registerGoals runs from the super constructor, so the brain is created here.
        brainGoal = new BotBrain(this);
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new OpenDoorGoal(this, true));
        goalSelector.addGoal(2, new AvoidEntityGoal<>(this, Creeper.class, 7F, 1.1, 1.3) {
            @Override
            public boolean canUse() {
                return !isSleeping() && super.canUse();
            }
        });
        goalSelector.addGoal(2, new AvoidEntityGoal<>(this, Monster.class, 9F, 1.1, 1.3) {
            @Override
            public boolean canUse() {
                return !isSleeping() && timid() && super.canUse();
            }
        });
        goalSelector.addGoal(3, new MeleeAttackGoal(this, 1.15, true) {
            @Override
            public boolean canUse() {
                return !usesBow() && super.canUse();
            }

            @Override
            public void start() {
                super.start();
                hold(Tool.SWORD);
            }
        });
        goalSelector.addGoal(3, new RangedBowAttackGoal<>(this, 1.0, 25, 15F) {
            @Override
            public boolean canUse() {
                if (!usesBow() || getTarget() == null) return false;
                readyWeapon();
                return super.canUse();
            }
        });
        goalSelector.addGoal(5, brainGoal);
        targetSelector.addGoal(1, new HurtByTargetGoal(this, BotEntity.class, Player.class).setAlertOthers());
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false, this::isWarTarget));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, BotEntity.class, 10, true, false,
                e -> isWarTarget(e) && e instanceof BotEntity b && b.isFighter()));
        targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(this, Monster.class, 10, true, false,
                e -> !(e instanceof Creeper) && !(e instanceof EnderMan) && e.distanceToSqr(this) < (role == Role.GUARD ? 400 : 100)) {
            @Override
            public boolean canUse() {
                return !isSleeping() && getHealth() > 6F && !timid() && super.canUse();
            }
        });
    }

    // ---- identity ----

    public void ensureIdentity() {
        if (!botName.isEmpty()) return;
        botName = Names.ALL[random.nextInt(Names.ALL.length)];
        personality = Personality.values()[random.nextInt(Personality.values().length)];
        entityData.set(SKIN, random.nextInt(SKINS));
        setCustomName(Component.literal(botName));
    }

    public String botName() {
        return botName;
    }

    public Personality personality() {
        return personality;
    }

    public Role role() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }

    public void setArcher(boolean archer) {
        this.archer = archer;
    }

    public boolean usesBow() {
        return archer && role == Role.SOLDIER;
    }

    public boolean isFighter() {
        return role == Role.SOLDIER || role == Role.GUARD;
    }

    /** Somebody our village is at war with. Farmers and builders stay out of it. */
    private boolean isWarTarget(LivingEntity e) {
        if (!isFighter() || isSleeping()) return false;
        Village v = village();
        return v != null && v.army.isEnemy(e);
    }

    public void readyWeapon() {
        if (usesBow()) hold(Items.BOW);
        else hold(Tool.SWORD);
    }

    @Override
    public void performRangedAttack(LivingEntity target, float power) {
        AbstractArrow arrow = ProjectileUtil.getMobArrow(this, new ItemStack(Items.ARROW), power);
        double dx = target.getX() - getX();
        double dy = target.getY(0.3333333333333333) - arrow.getY();
        double dz = target.getZ() - getZ();
        arrow.shoot(dx, dy + Math.sqrt(dx * dx + dz * dz) * 0.2, dz, 1.6F, 6F);
        level().addFreshEntity(arrow);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!(level() instanceof ServerLevel sl) || !(source.getEntity() instanceof LivingEntity attacker) || attacker == this) {
            return super.hurt(source, amount);
        }
        Village v = village();
        // No friendly fire.
        if (attacker instanceof BotEntity && (v == null || !v.army.isEnemy(attacker))) return false;
        boolean hit = super.hurt(source, amount);
        if (hit && v != null && (attacker instanceof Player || attacker instanceof BotEntity)) v.army.onAttacked(sl, this, attacker);
        return hit;
    }

    public int tier() {
        return tier;
    }

    public void setTier(int tier) {
        this.tier = tier;
        if (role == Role.SOLDIER) {
            setItemSlot(EquipmentSlot.HEAD, new ItemStack(tier == DIAMOND_TIER ? Items.DIAMOND_HELMET
                    : tier == IRON_TIER ? Items.IRON_HELMET : Items.LEATHER_HELMET));
            if (tier < IRON_TIER) setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.LEATHER_CHESTPLATE));
            else if (!archer) setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        }
        if (tier >= IRON_TIER) {
            boolean diamond = tier == DIAMOND_TIER;
            setItemSlot(EquipmentSlot.CHEST, new ItemStack(diamond ? Items.DIAMOND_CHESTPLATE : Items.IRON_CHESTPLATE));
            setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
            setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
        }
    }

    public int skin() {
        return entityData.get(SKIN);
    }

    public int friendshipWith(BotEntity other) {
        Person p = person();
        return p == null ? 0 : p.opinion(other.getUUID());
    }

    public void befriend(BotEntity other, int amount) {
        Person p = person();
        if (p != null) p.feel(other.getUUID(), amount);
    }

    /** This bot's life story. Null until it belongs to a village. */
    @Nullable
    public Person person() {
        Village v = village();
        return v == null ? null : v.people.get(getUUID());
    }

    public Trait trait() {
        Person p = person();
        return p == null ? Trait.CURIOUS : p.trait;
    }

    /** Runs from monsters instead of fighting them. */
    public boolean timid() {
        Person p = person();
        return p != null && role != Role.SOLDIER && (p.trait == Trait.COWARDLY || p.fear > 60);
    }

    // ---- village ----

    public int villageId() {
        return villageId;
    }

    @Nullable
    public Village village() {
        return villageId != 0 && level() instanceof ServerLevel sl ? VillageManager.get(sl).byId(villageId) : null;
    }

    /** Joins as a new member, with a life of its own from now on. */
    public void joinVillage(Village v) {
        ensureIdentity();
        int day = VillageManager.get((ServerLevel) level()).day();
        Person p = new Person(getUUID(), botName, Trait.values()[random.nextInt(6)], Role.civilian(v.population()), day - 10 - random.nextInt(20));
        p.embodied = true;
        p.remember(day, "I came to " + v.name, 6);
        v.people.put(p.id, p);
        v.abandoned = false;
        embody(v, p);
    }

    /** Becomes the body of somebody who already exists in the village. */
    public void embody(Village v, Person p) {
        if (brainGoal != null) brainGoal.reset();
        villageId = v.id;
        if (!p.name.equals(botName)) {
            ensureIdentity();
            botName = p.name;
            setCustomName(Component.literal(botName));
        }
        takeRole(p.role);
    }

    private void takeRole(Role next) {
        boolean enlisted = next == Role.SOLDIER && role != Role.SOLDIER;
        role = next;
        if (enlisted) {
            archer = Math.floorMod(getUUID().hashCode(), 3) == 0;
            setTier(Math.max(STONE_TIER, tier));
            readyWeapon();
        }
    }

    @Override
    public void die(DamageSource source) {
        if (level() instanceof ServerLevel sl && !isRemoved() && !dead) {
            Village v = village();
            if (v != null) {
                String how = source.getEntity() == null ? "died in an accident" : "was killed by " + source.getEntity().getName().getString();
                Person me = person();
                boolean important = me != null && (me.id.equals(v.leader) || me.influence > 30);
                VillageManager m = VillageManager.get(sl);
                m.chronicle().add(m.day(), v, "", important ? 2 : 1, botName + " " + how, important ? v.name + " lost an important person" : "the village mourns");
                deathCause = source.getEntity() == null ? "died in an accident" : "was killed";
                if (source.getEntity() instanceof Player p) v.army.addReputation(p, -20);
                for (BotEntity b : v.loadedBots(sl)) {
                    if (b != this && !b.isSleeping() && b.distanceToSqr(this) < 48 * 48) {
                        b.say(Chatter.mourn(b, this));
                        break;
                    }
                }
            }
        }
        super.die(source);
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!level().isClientSide && brainGoal != null) brainGoal.release();
        if (reason.shouldDestroy() && !level().isClientSide) {
            Village v = village();
            if (v != null) {
                v.untrack(getUUID());
                v.bury(getUUID(), VillageManager.get((ServerLevel) level()).day(), deathCause);
            }
        }
        super.remove(reason);
    }

    // ---- ticking ----

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        ensureIdentity();
        if (tickCount % 20 == 0) {
            Village v = village();
            if (v == null) villageId = 0;
            else {
                Person me = person();
                if (me == null) {
                    // Moved, died or was replaced while this chunk was unloaded.
                    discard();
                    return;
                }
                if (me.role != role) takeRole(me.role);
                v.track(getUUID(), new ChunkPos(blockPosition()));
                LivingEntity t = getTarget();
                // The war is over, or the player switched to creative.
                if ((t instanceof Player || t instanceof BotEntity) && !v.army.isEnemy(t)) setTarget(null);
            }
        }
        if (speechTicks > 0 && --speechTicks == 0) entityData.set(SPEECH, "");
        if (chatCooldown > 0) chatCooldown--;
        if (conversation != null) {
            if (conversation.owner() == this) conversation.tick();
            else if (conversation.owner().isRemoved()) conversation = null;
        }
        if (heardFrom != null && --replyDelay <= 0) {
            Player speaker = level().getPlayerByUUID(heardFrom);
            heardFrom = null;
            if (speaker != null) {
                getLookControl().setLookAt(speaker);
                Chatter.reply(this, speaker, heardText);
            }
        }
        if (tickCount % 80 == 0 && getHealth() < getMaxHealth()) {
            Village v = village();
            if (v == null || v.food > 0) heal(1F);
            if (v != null && v.food > 0 && random.nextInt(4) == 0) v.food--;
        }
        // Never stay stuck inside a wall that was built around us.
        buriedTicks = isInWall() && !isSleeping() ? buriedTicks + 1 : 0;
        if (buriedTicks > 30) {
            buriedTicks = 0;
            brainGoal.teleportNear(blockPosition());
        }
    }

    @Override
    public void aiStep() {
        updateSwingTime();
        super.aiStep();
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return source.is(DamageTypes.IN_WALL) || super.isInvulnerableTo(source);
    }

    // ---- talking ----

    public String speech() {
        return entityData.get(SPEECH);
    }

    public void say(String text) {
        if (!(level() instanceof ServerLevel sl)) return;
        entityData.set(SPEECH, text);
        speechTicks = readingTime(text) + 20;
        if (!BotConfig.CHAT_IN_CHATBOX.get()) return;
        double r = BotConfig.CHAT_RADIUS.get();
        Component line = Component.literal("<" + botName + "> ").withStyle(ChatFormatting.AQUA)
                .append(Component.literal(text).withStyle(ChatFormatting.WHITE));
        for (ServerPlayer p : sl.players()) {
            if (p.distanceToSqr(this) <= r * r) p.sendSystemMessage(line);
        }
    }

    /** Answers a player after a short, natural pause. */
    public void hear(Player player, String text) {
        heardFrom = player.getUUID();
        heardText = text;
        replyDelay = 20;
    }

    public static int readingTime(String text) {
        return 30 + text.length();
    }

    // ---- players ----

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        Village v = village();
        ItemStack stack = player.getItemInHand(hand);
        if (v != null && !stack.isEmpty() && donate(v, player, stack)) return InteractionResult.CONSUME;
        if (player.isShiftKeyDown()) {
            toggleFollow(player);
        } else if (isSleeping()) {
            say("Zzz... five more minutes...");
        } else if (v != null && v.army.isEnemy(player)) {
            say("You've got some nerve coming here!");
        } else {
            getLookControl().setLookAt(player);
            swing(InteractionHand.MAIN_HAND);
            say(Chatter.status(this, v));
        }
        return InteractionResult.CONSUME;
    }

    private boolean donate(Village v, Player player, ItemStack stack) {
        int n = stack.getCount();
        if (stack.is(ItemTags.LOGS)) v.wood += n * 4;
        else if (stack.is(ItemTags.PLANKS)) v.wood += n;
        else if (stack.is(ItemTags.STONE_CRAFTING_MATERIALS) || stack.is(Items.STONE)) v.stone += n;
        else if (stack.is(Items.IRON_INGOT) || stack.is(Items.RAW_IRON)) v.iron += n;
        else if (stack.is(Items.DIAMOND)) v.diamonds += n;
        else if (stack.isEdible()) v.food += n * 2;
        else return false;
        v.army.addReputation(player, 1 + n / 6);
        Person me = person();
        if (me != null) {
            me.feel(player.getUUID(), 5 + n / 4);
            me.remember(VillageManager.get((ServerLevel) level()).day(), player.getName().getString() + " gave us " + stack.getHoverName().getString().toLowerCase(), 5);
        }
        String what = stack.getHoverName().getString().toLowerCase();
        if (!player.getAbilities().instabuild) stack.shrink(n);
        say("Wow, " + n + " " + what + "! Thank you, " + player.getName().getString() + "!");
        v.addNews(player.getName().getString() + " gave us " + n + " " + what);
        return true;
    }

    public void toggleFollow(Player player) {
        if (player.getUUID().equals(following)) {
            following = null;
            say("Alright, back to work!");
        } else {
            following = player.getUUID();
            say("Lead the way, " + player.getName().getString() + "!");
        }
    }

    public void stopFollowing() {
        following = null;
    }

    @Nullable
    public Player followedPlayer() {
        if (following == null) return null;
        Player p = level().getPlayerByUUID(following);
        if (p == null || !p.isAlive()) following = null;
        return following == null ? null : p;
    }

    public BotBrain mind() {
        return brainGoal;
    }

    // ---- tools ----

    public enum Tool {
        AXE(Items.WOODEN_AXE, Items.STONE_AXE, Items.IRON_AXE, Items.DIAMOND_AXE),
        PICKAXE(Items.WOODEN_PICKAXE, Items.STONE_PICKAXE, Items.IRON_PICKAXE, Items.DIAMOND_PICKAXE),
        SHOVEL(Items.WOODEN_SHOVEL, Items.STONE_SHOVEL, Items.IRON_SHOVEL, Items.DIAMOND_SHOVEL),
        HOE(Items.WOODEN_HOE, Items.STONE_HOE, Items.IRON_HOE, Items.DIAMOND_HOE),
        SWORD(Items.WOODEN_SWORD, Items.STONE_SWORD, Items.IRON_SWORD, Items.DIAMOND_SWORD);

        final Item[] items;

        Tool(Item... items) {
            this.items = items;
        }
    }

    public void hold(Tool tool) {
        hold(tool.items[tier]);
    }

    public void hold(Item item) {
        if (!getMainHandItem().is(item)) setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(item));
    }

    // ---- entity settings ----

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public boolean canBeLeashed(Player player) {
        return false;
    }

    @Override
    protected float getStandingEyeHeight(Pose pose, EntityDimensions size) {
        return pose == Pose.SLEEPING ? 0.2F : 1.62F;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag t) {
        super.addAdditionalSaveData(t);
        t.putString("BotName", botName);
        t.putString("Role", role.name());
        t.putString("Personality", personality.name());
        t.putInt("Skin", skin());
        t.putInt("Village", villageId);
        t.putInt("Tier", tier);
        t.putBoolean("Archer", archer);
        t.putIntArray("Carry", new int[]{carryWood, carryStone, carryFood, carryIron, carryCoal, carryDiamonds});
    }

    @Override
    public void readAdditionalSaveData(CompoundTag t) {
        super.readAdditionalSaveData(t);
        botName = t.getString("BotName");
        if (botName.isEmpty()) return;
        role = Role.valueOf(t.getString("Role"));
        personality = Personality.valueOf(t.getString("Personality"));
        entityData.set(SKIN, t.getInt("Skin"));
        villageId = t.getInt("Village");
        tier = Math.max(0, Math.min(DIAMOND_TIER, t.getInt("Tier")));
        archer = t.getBoolean("Archer");
        int[] c = t.getIntArray("Carry");
        if (c.length == 6) {
            carryWood = c[0];
            carryStone = c[1];
            carryFood = c[2];
            carryIron = c[3];
            carryCoal = c[4];
            carryDiamonds = c[5];
        }
    }

}
