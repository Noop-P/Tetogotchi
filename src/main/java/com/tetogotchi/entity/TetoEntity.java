package com.tetogotchi.entity;

import com.tetogotchi.TetogotchiConfig;
import com.tetogotchi.entity.ai.TetoAttackGoal;
import com.tetogotchi.entity.ai.TetoChoreGoal;
import com.tetogotchi.entity.ai.TetoCuriosityGoal;
import com.tetogotchi.entity.ai.TetoDeliverGoal;
import com.tetogotchi.entity.ai.TetoFleeGoal;
import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import com.tetogotchi.entity.ai.TetoFollowOwnerGoal;
import com.tetogotchi.entity.ai.TetoWanderGoal;
import com.tetogotchi.progression.ProgressNode;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import com.tetogotchi.progression.TetogotchiData;
import com.tetogotchi.registry.TetogotchiTags;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CropBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LazyEntityReference;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.ai.goal.ActiveTargetGoal;
import net.minecraft.entity.ai.goal.LookAroundGoal;
import net.minecraft.entity.ai.goal.LookAtEntityGoal;
import net.minecraft.entity.ai.goal.RevengeGoal;
import net.minecraft.entity.ai.pathing.MobNavigation;
import net.minecraft.entity.ai.pathing.PathNodeType;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import com.tetogotchi.registry.TetoSound;
import net.minecraft.sound.SoundEvents;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Kasane Teto companion. Everything that changes stats, inventory, progression, damage, sleep or
 * ownership is evaluated on the logical server. The client only reads synced trackers for rendering.
 */
public class TetoEntity extends TameableEntity {
    public static final int MODE_FOLLOW = 0;
    public static final int MODE_STAY = 1;
    public static final int MODE_WANDER = 2;

    public static final Identifier MAX_HEALTH_BONUS_ID = Identifier.of("tetogotchi", "combat_health");
    public static final Identifier ATTACK_BONUS_ID = Identifier.of("tetogotchi", "combat_attack");
    public static final Identifier SPEED_BONUS_ID = Identifier.of("tetogotchi", "mining_speed");
    public static final Identifier COMBAT_SPEED_BONUS_ID = Identifier.of("tetogotchi", "combat_speed");
    public static final Identifier KNOCKBACK_BONUS_ID = Identifier.of("tetogotchi", "combat_knockback");
    public static final Identifier SLEEPY_SPEED_ID = Identifier.of("tetogotchi", "sleepy_speed");
    public static final Identifier HUNGER_WEAK_SPEED_ID = Identifier.of("tetogotchi", "hunger_weak_speed");
    public static final Identifier TIRED_SPEED_ID = Identifier.of("tetogotchi", "tired_speed");

    /** Player-like hunger scale: 20 is full, 3 or less makes Teto too weak to run, 0 starves. */
    public static final int MAX_HUNGER = 20;
    public static final int LOW_HUNGER = 3;
    static final int START_HUNGER = MAX_HUNGER;
    static final int HUNGER_ASK_THRESHOLD = 8;
    /** One hunger point is spent per minute, so a full companion lasts a long adventure. */
    static final int HUNGER_TICK_INTERVAL = 1200;
    /** No hunger drain or hungry complaints during the first four minutes after spawning. */
    static final int HUNGER_GRACE_TICKS = 4800;
    static final int HUNGER_SPAM_INTERVAL = 80;
    static final int STARVATION_DAMAGE_INTERVAL = 80;
    static final float STARVATION_DAMAGE = 1.0F;
    static final float MIN_STARVATION_HEALTH = 1.0F;
    static final int FLOWER_COOLDOWN_TICKS = 12;

    static final TrackedData<Integer> MODE = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Integer> WINTER_GAME = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Long> OWNER_SLIP = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.LONG);
    static final TrackedData<Optional<BlockPos>> RINK_SITE = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.OPTIONAL_BLOCK_POS);
    static final TrackedData<Optional<BlockPos>> RINK_DECOR = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.OPTIONAL_BLOCK_POS);
    static final TrackedData<Integer> RINK_FACING = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Integer> ACTION = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Integer> ACTION_TICKS = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    /** Full length of the current visual action in ticks, so the client can time keyframe clips. */
    static final TrackedData<Integer> ACTION_TOTAL = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Long> RHYTHM_SEED = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.LONG);
    private static final TrackedData<Long> RHYTHM_START = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.LONG);
    private static final TrackedData<Integer> RHYTHM_TEMPO = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Integer> BOOST_TICKS = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Boolean> FLYING = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    /** Full duration of the current sonic boost in ticks, so launch and recovery can be animated. */
    static final TrackedData<Integer> BOOST_TOTAL = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Integer> BOOST_TIER = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Integer> BOOST_COOLDOWN = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Integer> SONIC_TIER = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<ItemStack> WEAPON_STACK = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.ITEM_STACK);
    static final TrackedData<Boolean> SLEEPY = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> PINK = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> DIARY_BLUSH = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    static final TrackedData<Integer> DREAM_TICKS = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Integer> COLD_APPEARANCE = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Float> FIREWORK_YAW = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.FLOAT);
    static final TrackedData<Boolean> FIREWORK_COAT = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    static final TrackedData<Integer> FIREWORK_RACK = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Integer> FUSE_HAND = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Integer> BURN_HAND = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<BlockPos> RACK_BLOCK = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.BLOCK_POS);
    static final TrackedData<org.joml.Vector3fc> RACK_LOCAL = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.VECTOR_3F);
    static final TrackedData<Boolean> FIREWORK_SCENE = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    static final TrackedData<Optional<BlockPos>> NEW_YEAR_TREE = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.OPTIONAL_BLOCK_POS);
    static final TrackedData<BlockPos> TRIM_TARGET = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.BLOCK_POS);
    static final TrackedData<Integer> SLEEP_PARTNER = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Integer> HUNGER = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Integer> SHYNESS = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Integer> DIABETES_TICKS = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.INTEGER);
    static final TrackedData<Optional<BlockPos>> LOCKED_DOOR = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.OPTIONAL_BLOCK_POS);
    static final TrackedData<Boolean> PARTY_HAT = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    static final TrackedData<Boolean> COAT_LENT = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.BOOLEAN);

    static final int PET_TICKS = 18;
    static final int FEED_TICKS = 24;
    static final int WEDDING_TICKS = 32;
    static final int KISS_TICKS = 30;
    static final int REST_REQUEST_TICKS = 600;
    /** Offense lasts 30 seconds (600 ticks), never forever. */
    static final int OFFENDED_TICKS = 600;
    static final int COOKIE_WINDOW_TICKS = 2400;
    static final int COOKIE_DIABETES_THRESHOLD = 4;
    static final int DIABETES_DURATION_TICKS = 6000;
    static final int REST_SPAM_WINDOW = 90;
    static final int KISS_ASK_TICKS = 120;
    static final int KISS_COOLDOWN_TICKS = 600;
    static final int KISS_SPAM_WINDOW_TICKS = 2400;
    static final int KISS_SPAM_WARN = 3;
    static final int KISS_SPAM_OFFEND = 5;
    static final int HUG_TICKS = 50;
    static final int HUG_COOLDOWN_TICKS = 240;
    static final int HUG_SPAM_WINDOW_TICKS = 1200;
    static final int HUG_SPAM_WARN = 3;
    static final int HUG_SPAM_OFFEND = 5;
    static final int MELT_TICKS = 60;
    static final int PROMISE_DURATION_TICKS = 6000;
    static final int WISH_DURATION_TICKS = 6000;
    static final int WISH_COOLDOWN_MIN_TICKS = 7200;
    static final int WISH_COOLDOWN_EXTRA_TICKS = 4801;
    static final int MEMORY_DURATION_TICKS = 20 * 60 * 20;
    static final int AFFECTION_ASK_TICKS = 7200;
    static final int REUNION_AWAY_TICKS = 1200;
    static final int DAY_TICKS = 24000;
    static final int BED_LOCK_TICKS = 40;
    static final int MAX_EMOTION = 100;
    private TetoPenGoal penGoal;
    TetoChoreGoal chores;
    private static final TrackedData<ItemStack> WORK_ITEM = DataTracker.registerData(TetoEntity.class, TrackedDataHandlerRegistry.ITEM_STACK);
    static final int COMBAT_ATTACK_TICKS = 200;
    static final int COMBAT_RETREAT_TICKS = 100;
    static final int SHADOW_PARTICLE_INTERVAL = 3;
    static final double TELEPORT_FOLLOW_DISTANCE = 64.0D;
    static final int STRONG_ANGER = 65;
    public static final int APOLOGY_ANGER = 40;
    static final double THREAT_RADIUS = 12.0D;
    static final int THREAT_SCAN_INTERVAL = 10;
    static final int BED_SEARCH_RADIUS = 8;
    static final double CHAT_RADIUS = 24.0D;
    static final int SAFE_WAKE_TICKS = 60;

    final TetoInventory inventory = new TetoInventory();
    final TetogotchiData progression = new TetogotchiData();
    final net.minecraft.inventory.InventoryChangedListener inventoryListener = changed -> this.syncWeaponState();
    final TetoMind mind = new TetoMind(this);
    final TetoAttention attention = new TetoAttention(this);
    final TetoPersonality personality = new TetoPersonality(this);
    final TetoDream dream = new TetoDream(this);
    final TetoCold cold = new TetoCold(this);
    final WinterCoat coat = new WinterCoat(this);
    final TetoBirthday birthday = new TetoBirthday(this);
    final TetoFireworks fireworks = new TetoFireworks(this);
    final TetoNewYear newYear = new TetoNewYear(this);
    final LastSurprise surprise = new LastSurprise(this);
    final TetoSupport support = new TetoSupport(this);
    final TetoRoutine routine = new TetoRoutine(this);
    final WinterGames winterGames = new WinterGames(this);
    final TetoOuting outing = new TetoOuting(this);
    final TetoMutualCare aid = new TetoMutualCare(this);
    final TetoAudio audio = new TetoAudio(this);
    final TetoDiary diary = new TetoDiary(this);
    final TetoDialogue dialogue = new TetoDialogue(this);
    final TetoFlirt flirt = new TetoFlirt(this);
    final TetoOutfit outfit = new TetoOutfit(this);
    final TetoKitchen kitchen = new TetoKitchen(this);
    final TetoLongKiss longKiss = new TetoLongKiss(this);
    final TetoCare care = new TetoCare(this);
    final TetoGuard guard = new TetoGuard(this);
    final TetoSolitude solitude = new TetoSolitude(this);
    final TetoBond bond = new TetoBond(this);
    final TetoJourney journey = new TetoJourney(this);
    final TetoPastimes pastimes = new TetoPastimes(this);
    final TetoLife life = new TetoLife(this);
    final TetoChatter chatter = new TetoChatter(this);
    final TetoFeeding feeding = new TetoFeeding(this);
    final TetoRomance romance = new TetoRomance(this);
    final TetoRest rest = new TetoRest(this);
    final TetoHome home = new TetoHome(this);
    final TetoTravel traveler = new TetoTravel(this);
    final TetoProgression progressionSystem = new TetoProgression(this);
    int petCooldown;
    int feedCooldown;
    int flowerCooldown;
    int recentCookies;
    int recentCookieAge = -100000;
    int diabetesTicks;
    int shyness;
    int boostCooldown;
    boolean bedSleep;
    boolean autoSleeping;
    boolean nightSleeping;
    boolean headingToBed;
    int nearbyHostiles;
    @Nullable
    LivingEntity nearestThreat;
    boolean frightened;
    int regroupTicks;
    int chatCooldown = 500;
    int distressChatCooldown;
    int combatChatCooldown;
    int safeTicks;
    int sleepyChatCooldown;
    int hungerChatCooldown;
    int fluidChatCooldown;
    String lastFluidChatKey = "";
    boolean fluidEscapeActive;

    int joy;
    int sadness;
    int offense;
    int anger;
    int emotionDecayTicks;
    int tiredTicks;
    int boostBudget = -1;
    boolean boostLowWarned;
    int dismountRequestTicks;
    boolean flightMode;
    boolean prevJumpHeld;
    boolean doubleJumpAvailable;
    int hyperChargeTicks;
    double flightDistanceCarry;
    int calledTicks;
    private boolean followClosely;

    public boolean followsClosely() { return followClosely; }

    /** Pick a supported path destination behind the player, leaving ordinary navigation as the fallback. */
    @Nullable
    public Vec3d trailingSpot(LivingEntity owner, Vec3d heading) {
        Vec3d origin=owner.getEntityPos(), ideal=origin.subtract(heading.multiply(1.6));
        Vec3d best=null;
        double score=Double.MAX_VALUE;
        for (BlockPos feet : BlockPos.iterateOutwards(owner.getBlockPos(),2,0,2)) {
            Vec3d center=feet.toBottomCenterPos();
            double distance=center.squaredDistanceTo(origin), cost=center.squaredDistanceTo(ideal);
            if (cost>=score || distance<1.21 || distance>4 || origin.subtract(center).dotProduct(heading)<.8
                    || !TetoRecovery.safe(this,feet)) continue;
            best=center;
            score=cost;
        }
        return best;
    }

    int restTicks;
    int restSpamCount;
    int lastRestClickAge = -1000;
    int offendedTicks;
    int avoidTicks;
    boolean disputeStarted;
    private boolean slapPending;
    private int slapContact = -1;
    private boolean boostDispute;
    private boolean hitReaction;
    private int flinchUntil, lastHitReply = -100;
    private PlayerEntity retreatFrom;
    private int retreatUntil;
    private int nextRetreatPath;
    private int nextCallPath;
    private int distantIdleTicks;
    boolean breadWhileOffended;
    int apologyCooldown;
    int kissAskTicks;
    int kissCooldown;
    int kissSpam;
    int kissSpamAge = -100000;
    int hugCooldown;
    int hugSpam;
    int hugSpamAge = -100000;
    boolean weddingPending;
    boolean ringGiven;
    int weddingOfferTicks;
    String promise = "";
    int promiseAge;
    int homeCheckCooldown;
    int houseHintCooldown;
    int bedLockTicks;
    int fatigue;
    int combatEngageTicks;
    boolean fearlessAnnounced;
    int curioCooldown = 300;
    int offeringCooldown = 2400;
    int attentionChatCooldown;
    int reunionCooldown;
    int affectionAge;
    int awayTicks;
    boolean attentionAsked;
    String wish = "";
    int wishAge;
    int wishCooldown = 1200;
    String memory = "";
    int memoryAge;
    int togetherTicks;
    int daysTogether;

    public TetoEntity(EntityType<? extends TameableEntity> entityType, World world) {
        super(entityType, world);
        this.setPersistent();
        this.setCanPickUpLoot(true);
        this.setEquipmentDropChance(EquipmentSlot.MAINHAND, 2.0F);
        this.inventory.addListener(this.inventoryListener);
        if (this.getNavigation() instanceof MobNavigation mobNavigation) {
            mobNavigation.setAvoidSunlight(false);
            mobNavigation.setCanSwim(true);
            this.goalSelector.add(2, new net.minecraft.entity.ai.goal.LongDoorInteractGoal(this, true) {
                @Override public boolean canStart() {
                    return isHeadingToBed() && super.canStart() && !isDoorOpen();
                }
            });
        }
        // Keep OPEN at vanilla cost so air above a walkable floor doesn't override WALKABLE.
        this.setPathfindingPenalty(PathNodeType.TRAPDOOR, 4.0F);
        this.setPathfindingPenalty(PathNodeType.DANGER_OTHER, 8.0F);
        this.setPathfindingPenalty(PathNodeType.DAMAGE_OTHER, -1.0F);
        this.setPathfindingPenalty(PathNodeType.LAVA, -1.0F);
        this.setPathfindingPenalty(PathNodeType.DANGER_FIRE, 8.0F);
        this.setPathfindingPenalty(PathNodeType.DAMAGE_FIRE, -1.0F);
        this.setPathfindingPenalty(PathNodeType.POWDER_SNOW, -1.0F);
        this.setPathfindingPenalty(PathNodeType.DANGER_POWDER_SNOW, 12.0F);
        this.setPathfindingPenalty(PathNodeType.DAMAGE_CAUTIOUS, 12.0F);
    }

    public static DefaultAttributeContainer.Builder createTetoAttributes() {
        return TameableEntity.createMobAttributes()
                .add(EntityAttributes.MAX_HEALTH, 34.0D)
                .add(EntityAttributes.MOVEMENT_SPEED, 0.31D)
                .add(EntityAttributes.ATTACK_DAMAGE, 3.0D)
                .add(EntityAttributes.FOLLOW_RANGE, 32.0D)
                .add(EntityAttributes.STEP_HEIGHT, 0.6D);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(MODE, MODE_FOLLOW);
        builder.add(WINTER_GAME, 0);
        builder.add(OWNER_SLIP, -100L);
        builder.add(RINK_SITE, Optional.empty());
        builder.add(RINK_DECOR, Optional.empty());
        builder.add(RINK_FACING, -1);
        builder.add(ACTION, TetoAction.IDLE.ordinal());
        builder.add(ACTION_TICKS, 0);
        builder.add(ACTION_TOTAL, 0);
        builder.add(RHYTHM_SEED, 0L);
        builder.add(RHYTHM_START, 0L);
        builder.add(RHYTHM_TEMPO, 0);
        builder.add(BOOST_TICKS, 0);
        builder.add(FLYING, false);
        builder.add(BOOST_TOTAL, 0);
        builder.add(BOOST_TIER, 0);
        builder.add(BOOST_COOLDOWN, 0);
        builder.add(SONIC_TIER, 0);
        builder.add(WEAPON_STACK, ItemStack.EMPTY);
        builder.add(WORK_ITEM, ItemStack.EMPTY);
        builder.add(SLEEPY, false);
        builder.add(PINK, false);
        builder.add(DIARY_BLUSH, false);
        builder.add(DREAM_TICKS, 0);
        builder.add(COLD_APPEARANCE, 0);
        builder.add(FIREWORK_YAW, 0F);
        builder.add(FIREWORK_COAT, false);
        builder.add(FIREWORK_RACK, 0);
        builder.add(FUSE_HAND, 0);
        builder.add(BURN_HAND, 0);
        builder.add(RACK_BLOCK, BlockPos.ORIGIN);
        builder.add(RACK_LOCAL, new org.joml.Vector3f());
        builder.add(FIREWORK_SCENE, false);
        builder.add(NEW_YEAR_TREE, Optional.empty());
        builder.add(TRIM_TARGET, BlockPos.ORIGIN);
        builder.add(SLEEP_PARTNER, 0);
        builder.add(HUNGER, START_HUNGER);
        builder.add(SHYNESS, 0);
        builder.add(DIABETES_TICKS, 0);
        builder.add(LOCKED_DOOR, Optional.empty());
        builder.add(PARTY_HAT, false);
        builder.add(COAT_LENT, false);
    }

    @Override
    protected void initGoals() {
        this.goalSelector.add(-1, new TetoFluidEscapeGoal(this));
        this.goalSelector.add(0, new TetoFleeGoal(this, 1.45D));
        this.goalSelector.add(1, new TetoAttackGoal(this, 1.35D, true));
        this.goalSelector.add(2, new TetoDeliverGoal(this, 3.2D));
        this.penGoal = new TetoPenGoal(this);
        this.goalSelector.add(3, this.penGoal);
        this.chores = new TetoChoreGoal(this, 1.1D);
        this.goalSelector.add(3, this.chores);
        this.goalSelector.add(4, new TetoFollowOwnerGoal(this, 1.1D, TetoFollowOwnerGoal.START_DISTANCE, 4.5F, false));
        this.goalSelector.add(5, new TetoCuriosityGoal(this));
        this.goalSelector.add(6, new TetoWanderGoal(this, 0.85D));
        this.goalSelector.add(7, new LookAtEntityGoal(this, PlayerEntity.class, 8.0F));
        this.goalSelector.add(8, new LookAroundGoal(this));
        this.targetSelector.add(1, new RevengeGoal(this));
        this.targetSelector.add(2, new ActiveTargetGoal<>(this, PathAwareEntity.class, 10, true, false,
                (entity, world) -> entity instanceof Monster && !(entity instanceof CreeperEntity)));
    }

    // ---------------------------------------------------------------------------------------------
    // Server tick
    // ---------------------------------------------------------------------------------------------

    @Override
    public void tick() {
        if (!getEntityWorld().isClient() && isSleeping() && TetoFluidEscapeGoal.needsRescue(this)) wakeUpFromBed();
        if (!this.getEntityWorld().isClient() && this.isSleeping()) {
            this.setVelocity(Vec3d.ZERO);
            this.setNoGravity(true);
            this.getNavigation().stop();
        }
        if (!this.getEntityWorld().isClient() && this.isBoosting() && !this.hasValidBoostRider()) {
            this.stopBoost();
        }
        super.tick();
        if (this.getEntityWorld().isClient()) {
            return;
        }
        if (age == 1 || age % 200 == 0) birthday.calendar(com.tetogotchi.WinterCalendar.now().toLocalDate());
        if (bond.leaving()) {
            winterGames.cancel();
            tickVisualAction();
            if (getOwner() instanceof ServerPlayerEntity owner && owner.isAlive() && !owner.isSpectator()) {
                bond.tick(owner);
                if (!isRemoved()) diary.tick(owner);
            }
            return;
        }
        this.tickTetoSystems();
        if (this.petCooldown > 0) {
            this.petCooldown--;
        }
        if (this.feedCooldown > 0) {
            this.feedCooldown--;
        }
        if (this.flowerCooldown > 0) {
            this.flowerCooldown--;
        }
        if (this.sleepyChatCooldown > 0) {
            this.sleepyChatCooldown--;
        }
        if (this.hungerChatCooldown > 0) {
            this.hungerChatCooldown--;
        }
        if (this.fluidChatCooldown > 0) {
            this.fluidChatCooldown--;
        }
        this.updateNightSleepiness();
        if (visualAction() == TetoAction.HUG || visualAction() == TetoAction.REUNION_KISS) {
            if (!(getOwner() instanceof ServerPlayerEntity owner) || !canHug(owner) || isFrightened() || isEscapingFluid()) {
                clearVisualAction();
            } else romance.faceHugPartner(owner);
        }
        this.longKiss.tick();
        this.romance.tickContact();
        this.audio.tick();
        tickVisualAction();
        this.dataTracker.set(BOOST_COOLDOWN, this.boostCooldown);
        this.dataTracker.set(SONIC_TIER, this.progression.sonicTier());
        if (this.boostCooldown > 0 && !this.isBoosting()) {
            this.boostCooldown--;
        }
        if (this.regroupTicks > 0) {
            this.regroupTicks--;
            if (this.regroupTicks == 0 && this.nearbyHostiles > 0 && !this.frightened && this.calledTicks == 0
                    && !this.isResting() && !this.isSleeping()) {
                this.sayChat("battle_cry");
            }
        }
        if (this.distressChatCooldown > 0) {
            this.distressChatCooldown--;
        }
        if (this.combatChatCooldown > 0) {
            this.combatChatCooldown--;
        }
        if (this.age % THREAT_SCAN_INTERVAL == 0) {
            this.updateMindState();
        }
        if (getEntityWorld() instanceof ServerWorld serverWorld) solitude.tick(serverWorld);
        if (this.getOwner() instanceof ServerPlayerEntity owner && owner.isAlive() && !owner.isSpectator()) {
            this.guard.tick(owner);
            this.care.tick(owner);
            this.life.tick(owner);
            cold.tick(owner);
            coat.tick(owner);
            dream.tick(owner);
            winterGames.tick(owner);
            fireworks.tick(owner);
            surprise.tick(owner);
            this.bond.tick(owner);
            newYear.tick(owner);
            if (solitude.cold()) personality.coldTick(owner);
            if (!bond.leaving() && !solitude.active() && !solitude.celebrating()) {
                support.tick(owner);
                aid.tick(owner);
                birthday.tick(owner);
                personality.tick(owner);
                this.outfit.tick(owner);
                this.kitchen.tick(owner);
                this.pastimes.tick(owner);
                this.journey.tick(owner);
                outing.tick(owner);
                routine.tick(owner);
                this.dialogue.tick(owner);
            }
            // Project exchanges written during this tick (including arrival and kitchen events) before a save.
            this.diary.tick(owner);
            if (bond.leaving()) return;
        } else {
            guard.cancel();
            coat.cancel();
            winterGames.cancel();
            routine.cancelHandoff();
            kitchen.cancel();
            pastimes.cancel();
            fireworks.cancel();
            surprise.cancel();
            newYear.cancel();
            outfit.cancel();
        }
        this.tickChatter();
        if (this.isSleeping()) {
            this.tickSleeping();
        } else {
            this.tickHungerAndRegeneration();
        }
        this.syncWeaponState();
        if (this.age % 10 == 0 && this.getOwner() instanceof ServerPlayerEntity owner) {
            if (!this.dialogue.busy() && !solitude.active() && !solitude.celebrating() && !support.busy() && !outing.busy() && !routine.busy()) {
                this.tickWish(owner);
                this.tickOffering(owner);
            }
            this.maintainProximity(owner);
            this.syncToOwner(owner);
        }
    }

    private void tickVisualAction() {
        int remaining = actionTicks();
        if (remaining > 0) this.dataTracker.set(ACTION_TICKS, remaining - 1);
        else if (visualAction() != TetoAction.IDLE || actionTotalTicks() != 0) clearVisualAction();
    }

    /** Server-side timers and autonomous behaviours that are independent of the goal selector. */
    void tickTetoSystems() {
        TetogotchiConfig config = TetogotchiConfig.get();
        if (this.boostBudget < 0) {
            this.boostBudget = config.sonicMaxBoostTicks;
        }
        this.bedLockTicks = Math.max(0, this.bedLockTicks - 1);
        if (this.apologyCooldown > 0) {
            this.apologyCooldown--;
        }
        if (this.kissCooldown > 0) {
            this.kissCooldown--;
        }
        if (this.hugCooldown > 0) {
            this.hugCooldown--;
        }
        if (!this.promise.isEmpty() && ++this.promiseAge > PROMISE_DURATION_TICKS) {
            this.clearPromise();
        }
        if (this.houseHintCooldown > 0) {
            this.houseHintCooldown--;
        }
        this.tickDiabetes();
        this.tickWeatherMood();
        if (this.restTicks > 0) {
            this.restTicks--;
            if (this.restTicks == 0) {
                this.restSpamCount = 0;
                this.fatigue = Math.max(0, this.fatigue - 45);
            }
        }
        if (this.age % 60 == 0 && this.fatigue > 0 && !this.isResting()) {
            this.fatigue--;
        }
        if (this.restSpamCount > 0 && this.age - this.lastRestClickAge > REST_SPAM_WINDOW) {
            this.restSpamCount = 0;
        }
        if (this.offendedTicks > 0) {
            this.offendedTicks--;
            if (this.offendedTicks == 0) {
                this.offense = Math.min(this.offense, 45);
                this.anger = Math.min(this.anger, STRONG_ANGER - 1);
                this.breadWhileOffended = false;
                this.disputeStarted = false;
                this.slapPending = false;
                this.slapContact = -1;
            }
        }
        if (this.avoidTicks > 0) {
            this.avoidTicks--;
        }
        if (!canApologize()) this.breadWhileOffended = false;
        if (this.emotionDecayTicks > 0) {
            this.emotionDecayTicks--;
        } else {
            this.emotionDecayTicks = 40;
            if (this.joy > 0) {
                this.joy--;
            }
            if (this.sadness > 0) {
                this.sadness--;
            }
            if (this.offendedTicks == 0) {
                if (this.offense > 0) {
                    this.offense--;
                }
                if (this.anger > 0 && this.anger < STRONG_ANGER) {
                    this.anger--;
                }
            }
        }
        if (this.progression.isRomanceUnlocked()) {
            if (this.homeCheckCooldown > 0) {
                this.homeCheckCooldown--;
            } else {
                this.homeCheckCooldown = 20;
                this.home.checkMilestone();
            }
        }
        if (this.weddingPending && !this.ringGiven && this.weddingOfferTicks > 0 && --this.weddingOfferTicks == 0) {
            this.weddingPending = false;
            this.ringGiven = false;
            if (this.getOwner() instanceof ServerPlayerEntity owner) {
                this.syncToOwner(owner);
            }
        }
        this.tickLivingMind();
        this.attention.tick();
        this.tickTiredness(config);
        this.tickDismountRequest();
        this.tickCalled();
        this.rest.tickGreeting();
        this.tickWeddingAndKiss();
        this.tickOffendedAvoidance();
        this.tickCombatCycle();
        this.tickSmartMovement();
        if (this.flightMode && (!this.progression.hasFlight() || !(this.getControllingPassenger() instanceof PlayerEntity))) {
            this.stopFlight();
        }
    }

    /** Weather and daylight slowly nudge her mood so she feels alive even while idle. */
    void tickWeatherMood() {
        if (this.age % 200 != 0 || this.isSleeping() || this.isOffended() || this.isFrightened()
                || !(this.getEntityWorld() instanceof ServerWorld world)) {
            return;
        }
        if (!world.isSkyVisible(this.getBlockPos().up())) {
            return;
        }
        if (world.isThundering()) {
            this.addEmotion(-2, 2, 0, 0);
            this.addShyness(1);
            if (this.random.nextFloat() < 0.2F) {
                this.sayChat("weather_thunder");
            }
        } else if (world.isRaining()) {
            this.addEmotion(-1, 1, 0, 0);
            if (this.random.nextFloat() < 0.08F) {
                this.sayChat("weather_rain");
            }
        } else if (world.isDay()) {
            this.addEmotion(1, -1, 0, 0);
        } else {
            this.addEmotion(1, 0, 0, 0);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Living mind: wishes, emotional memory, loneliness/reunion, little offerings and shared days
    // ---------------------------------------------------------------------------------------------

    void tickLivingMind() {
        this.mind.tickLivingMind();
    }

    void tickLoneliness() {
        this.mind.tickLoneliness();
    }

    void tickMoodAura() {
        this.mind.tickMoodAura();
    }

    void tickWish(ServerPlayerEntity owner) {
        this.mind.tickWish(owner);
    }

    String chooseWishType() {
        return this.mind.chooseWishType();
    }

    void startWish(String type, @Nullable ServerPlayerEntity owner) {
        this.mind.startWish(type, owner);
    }

    static String wishRememberKey(String type) {
        return TetoMind.wishRememberKey(type);
    }

    void fulfillWish(String type, ServerPlayerEntity player) {
        this.mind.fulfillWish(type, player);
    }

    void tickOffering(ServerPlayerEntity owner) {
        this.mind.tickOffering(owner);
    }

    void onDayTogether() {
        this.mind.onDayTogether();
    }

    void remember(String key) {
        this.mind.remember(key);
    }

    void clearMemory() {
        this.mind.clearMemory();
    }

    void noteAffection() {
        this.mind.noteAffection();
    }

    public String currentWish() {
        return this.mind.currentWish();
    }

    public int daysTogether() {
        return this.mind.daysTogether();
    }

    // ---------------------------------------------------------------------------------------------
    // Curiosity: Teto inspects interesting nearby blocks while her owner lingers nearby
    // ---------------------------------------------------------------------------------------------

    public boolean canStartCuriosity() {
        return !followClosely && this.mind.canStartCuriosity();
    }

    @Nullable
    public BlockPos favoriteVisitTarget() {
        return this.life.visitTarget();
    }

    public boolean canContinueCuriosity() {
        return !followClosely && this.mind.canContinueCuriosity();
    }

    public void noCuriosityFound() {
        this.mind.noCuriosityFound();
    }

    public void abandonCuriosity() {
        this.mind.abandonCuriosity();
    }

    /** Finds a nearby open block that catches her eye; avoids wandering too far from the owner. */
    @Nullable
    public BlockPos findCuriosityTarget() {
        return this.mind.findCuriosityTarget();
    }

    @Nullable
    public String curiosityKind(BlockState state) {
        return this.mind.curiosityKind(state);
    }

    String curioKey(String kind, boolean first) {
        return this.mind.curioKey(kind, first);
    }

    public void completeCuriosity(BlockPos pos, String kind) {
        this.mind.completeCuriosity(pos, kind);
    }

    /** Temporary diabetes from too many cookies: rising shyness and a slow natural recovery. */
    void tickDiabetes() {
        if (this.diabetesTicks > 0) {
            this.diabetesTicks--;
            this.dataTracker.set(DIABETES_TICKS, this.diabetesTicks);
            if (this.age % 80 == 0 && this.shyness < MAX_EMOTION) {
                this.setShyness(this.shyness + 1);
            }
            if (this.diabetesTicks == 0) {
                this.remember("cured");
                this.sayChat("diabetes_cured_natural");
                if (this.getOwner() instanceof ServerPlayerEntity owner) {
                    owner.sendMessage(Text.translatable("message.tetogotchi.diabetes_over").formatted(Formatting.GREEN), true);
                }
            }
        } else if (this.age % 100 == 0 && this.shyness > 0) {
            this.setShyness(this.shyness - 1);
        }
        if (this.diabetesTicks > 0 && this.age % 140 == 0 && this.random.nextFloat() < 0.10F) {
            String[] lines = {"diabetes_1", "diabetes_2", "diabetes_3"};
            this.sayChat(lines[this.random.nextInt(lines.length)]);
        }
    }

    void tickTiredness(TetogotchiConfig config) {
        if (this.tiredTicks > 0) {
            this.tiredTicks--;
            if (this.tiredTicks == 0) {
                this.boostBudget = config.sonicMaxBoostTicks;
                this.applySkillAttributes();
                this.sayChat("tired_recovered");
                if (this.getOwner() instanceof ServerPlayerEntity owner) {
                    this.syncToOwner(owner);
                }
            }
        } else if (this.boostBudget > config.sonicMaxBoostTicks) {
            this.boostBudget = config.sonicMaxBoostTicks;
        }
    }

    void tickDismountRequest() {
        if (this.dismountRequestTicks <= 0) {
            return;
        }
        if (!(this.getControllingPassenger() instanceof ServerPlayerEntity rider)) {
            this.dismountRequestTicks = 0;
            return;
        }
        this.dismountRequestTicks--;
        if (this.dismountRequestTicks > 0) {
            return;
        }
        if (!isOnGround() || isFlightMode() || isOnFire() || isTouchingWater() || isEscapingFluid()
                || isFrightened() || nearbyHostiles() > 0 || !rider.isAlive() || rider.isSpectator()) {
            dismountRequestTicks = 1;
            return;
        }
        rider.stopRiding();
        boostDispute = true;
        rider.sendMessage(Text.translatable("message.tetogotchi.sonic_forced_dismount").formatted(Formatting.RED), true);
        this.addEmotion(-20, 10, 30, 35);
        respondToPlayer(rider);
    }

    void tickCalled() {
        if (this.calledTicks <= 0) {
            return;
        }
        if (isOffended()) {
            this.calledTicks = 0;
            if (!isFrightened() && !isEscapingFluid()) getNavigation().stop();
            return;
        }
        LivingEntity owner = this.getOwner();
        if (owner == null || !owner.isAlive() || owner.getEntityWorld() != this.getEntityWorld()) {
            this.calledTicks = 0;
            return;
        }
        if (this.isFrightened() || this.isEscapingFluid() || TetoFluidEscapeGoal.needsRescue(this)) return;
        if (this.isSleeping()) {
            this.wakeUpFromBed();
        }
        this.calledTicks--;
        if (this.squaredDistanceTo(owner) <= 4.0D) {
            this.calledTicks = 0;
            this.getNavigation().stop();
            this.sayChat("called_arrived");
            this.addEmotion(5, 0, 0, 0);
            return;
        }
        if (this.hasPassengers() || this.isBoosting() || this.flightMode) {
            return;
        }
        if (this.age >= nextCallPath || this.getNavigation().isIdle() && this.age + 4 >= nextCallPath) {
            nextCallPath = age + 6;
            this.getNavigation().startMovingTo(owner, this.isTired() ? 0.8D : 1.45D);
            this.getLookControl().lookAt(owner, 30.0F, 30.0F);
        }
        if (this.horizontalCollision && this.isOnGround() && this.age % 8 == 0) {
            Vec3d velocity = this.getVelocity();
            this.setVelocity(velocity.x, 0.42D, velocity.z);
            this.velocityDirty = true;
        }
    }

    void tickWeddingAndKiss() {
        this.romance.tickWeddingAndKiss();
    }

    public void requestKiss(ServerPlayerEntity player) {
        if (!dialogue.kissFirst(player)) romance.requestKiss(player);
    }

    public void requestLongKiss(ServerPlayerEntity player) {
        if (!dialogue.kissFirst(player)) longKiss.request(player);
    }
    public void requestCooking(ServerPlayerEntity player) { kitchen.menu(player, false); }

    void registerKissSpam(ServerPlayerEntity player) {
        this.romance.registerKissSpam(player);
    }

    void performKiss(ServerPlayerEntity owner) {
        this.romance.performKiss(owner);
    }

    boolean canHug(ServerPlayerEntity player) {
        return player.isAlive() && !player.isSpectator() && player.getEntityWorld() == getEntityWorld()
                && squaredDistanceTo(player) <= 2.25 && canSee(player);
    }

    public void requestHug(ServerPlayerEntity player) {
        this.romance.requestHug(player);
    }

    public void flirt(ServerPlayerEntity player) { this.flirt.button(player); }
    public int love() { return bond.value(); }
    public boolean isLeaving() { return bond.leaving(); }
    public void farewellAction(ServerPlayerEntity owner, String choice) { bond.respond(owner, choice); }

    public boolean isPink() { return dataTracker.get(PINK); }
    public boolean diaryBlush() { return dataTracker.get(DIARY_BLUSH); }
    public boolean partyHat() { return dataTracker.get(PARTY_HAT); }
    void setDiaryBlush(boolean value) { dataTracker.set(DIARY_BLUSH, value); }
    void setPink(boolean pink) { dataTracker.set(PINK, pink); }

    boolean sharedSafe(ServerPlayerEntity owner) {
        return sharedSafe(owner, 10);
    }

    boolean sharedSafe(ServerPlayerEntity owner, int range) {
        return isAlive() && isOwner(owner) && owner.isAlive() && !owner.isSpectator() && !owner.isSleeping()
                && !owner.hasVehicle() && owner.getEntityWorld() == getEntityWorld() && squaredDistanceTo(owner) <= range*range
                && !isOffended() && !isSleeping() && !isResting() && !isHeadingToBed() && !isCalled() && !hasPassengers()
                && !hasVehicle() && !isBoosting() && !isFrightened() && !isEscapingFluid() && !TetoFluidEscapeGoal.needsRescue(this)
                && getTarget() == null && nearbyHostiles() == 0 && !buildingPen() && !weddingPending && !life.dating()
                && !outfit.busy() && !guard.busy() && !diary.waiting() && kissAskTicks == 0;
    }

    public void beginRhythm(long seed, RhythmGame chart) {
        dataTracker.set(RHYTHM_SEED, seed);
        dataTracker.set(RHYTHM_START, getEntityWorld().getTime() * 50 + chart.beatMillis(0));
        dataTracker.set(RHYTHM_TEMPO, chart.bpm() * 10 + chart.rounds());
    }

    public void endRhythm() { dataTracker.set(RHYTHM_TEMPO, 0); }
    public int rhythmTempo() { return dataTracker.get(RHYTHM_TEMPO); }
    public long rhythmSeed() { return dataTracker.get(RHYTHM_SEED); }
    public long rhythmStart() { return dataTracker.get(RHYTHM_START); }

    public void rhythmBeat(int lane, boolean responding, int duration) {
        if (!pastimes.busy()) return;
        var action = responding ? TetoAction.RHYTHM_CLAP : switch (lane) {
            case 0 -> TetoAction.BEAT_LEFT;
            case 1 -> TetoAction.BEAT_DOWN;
            case 2 -> TetoAction.BEAT_UP;
            case 3 -> TetoAction.BEAT_RIGHT;
            default -> throw new IllegalArgumentException("Invalid lane");
        };
        setVisualAction(action, duration + 3);
    }

    public void rhythmResult(ServerPlayerEntity owner, boolean won, int hits, int total) {
        pastimes.result(owner, won, hits, total);
    }

    void registerHugSpam(ServerPlayerEntity player) {
        this.romance.registerHugSpam(player);
    }

    /** 10 seconds of attacking followed by a 5 second retreat; re-engaging resets the attack timer. */
    void tickCombatCycle() {
        LivingEntity target = this.getTarget();
        if (target == null) {
            this.combatEngageTicks = 0;
            return;
        }
        if (this.isSleeping() || this.isFrightened() || this.isCalled() || this.hasPassengers() || this.isOffended()) {
            return;
        }
        if (this.combatEngageTicks <= 0) {
            this.combatEngageTicks = COMBAT_ATTACK_TICKS;
        }
        this.combatEngageTicks--;
        if (this.combatEngageTicks <= 0) {
            this.combatEngageTicks = 0;
            super.setTarget(null);
            this.regroupTicks = COMBAT_RETREAT_TICKS;
            this.getNavigation().stop();
        }
    }

    private void respondToPlayer(PlayerEntity player) {
        if (disputeStarted || !(getEntityWorld() instanceof ServerWorld)) return;
        disputeStarted = true;
        breadWhileOffended = false;
        slapPending = true;
        slapContact = -1;
        offendedTicks = OFFENDED_TICKS;
        avoidTicks = OFFENDED_TICKS;
        calledTicks = regroupTicks = restTicks = 0;
        rest.cancelRoute();
        retreatFrom = player;
        retreatUntil = age + 60;
        nextRetreatPath = age;
        setVisualAction(TetoAction.ANGRY, 50);
        if (getTarget() != null) super.setTarget(null);
        if (isFrightened() || isEscapingFluid() || TetoFluidEscapeGoal.needsRescue(this)) return;
        getNavigation().stop();
        trySlap(player);
    }

    private void trySlap(PlayerEntity player) {
        if (slapContact < 0 && hitReaction && age < flinchUntil) return;
        if (!(getEntityWorld() instanceof ServerWorld world) || isSleeping() || hasPassengers() || hasVehicle()
                || isOnFire() || player.isOnFire() || player.hasVehicle() || nearbyHostiles() > 0
                || !player.isAlive() || player.isSpectator() || player.isInCreativeMode() || player.getEntityWorld() != world
                || player.getHealth() < 2 || squaredDistanceTo(player) > 4 || !canSee(player)) {
            if (slapContact >= 0) cancelSlap();
            return;
        }
        getLookControl().lookAt(player, 60, 45);
        if (slapContact < 0) {
            getNavigation().stop();
            setVisualAction(TetoAction.SLAP, 18);
            slapContact = age + 8;
            return;
        }
        if (visualAction() != TetoAction.SLAP) { cancelSlap(); return; }
        if (age < slapContact) return;
        slapPending = false;
        slapContact = -1;
        // Vanilla suppresses mob damage on Peaceful. Keep the gesture, sound and response visible there.
        boolean landed = player.damage(world, world.getDamageSources().mobAttack(this), 0.5F);
        if (player instanceof ServerPlayerEntity target && (landed || world.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL)) {
            if (boostDispute) {
                sayChat("tired_hit");
                diary.exchange("push_boost", "chat.tetogotchi.tired_hit");
            }
            com.tetogotchi.network.SlapPayload.send(target, getEntityPos());
            if (!isSilent() && target.networkHandler != null) playSound(net.minecraft.sound.SoundEvents.ENTITY_PLAYER_ATTACK_STRONG, 0.52F, 1.33F);
        }
    }

    private void cancelSlap() {
        slapPending = false;
        slapContact = -1;
        if (visualAction() == TetoAction.SLAP) clearVisualAction();
    }

    void tickOffendedAvoidance() {
        if (solitude.active()) return;
        if (hitReaction && age >= flinchUntil && (visualAction() == TetoAction.FLINCH
                || !slapPending && (visualAction() != TetoAction.SLAP || actionTicks() <= 1))) {
            if (!breadWhileOffended && isOffended() && !isSleeping() && !isFrightened() && !isEscapingFluid()) {
                setVisualAction(TetoAction.ANGRY, 90);
            }
            if (!slapPending) hitReaction = false;
        }
        if (boostDispute && !slapPending && (visualAction() != TetoAction.SLAP || actionTicks() <= 1)) {
            boostDispute = false;
            if (isOffended() && !isSleeping() && !isFrightened() && !isEscapingFluid() && !breadWhileOffended) {
                getNavigation().stop();
                setVisualAction(TetoAction.ANGRY, 90);
            }
        }
        if (!disputeStarted && anger >= STRONG_ANGER && getOwner() instanceof PlayerEntity player) respondToPlayer(player);
        if (retreatFrom != null && (age >= retreatUntil || !retreatFrom.isAlive() || retreatFrom.getEntityWorld() != getEntityWorld())) {
            retreatFrom = null;
            cancelSlap();
        }
        if (slapPending && retreatFrom != null && !breadWhileOffended && !isFrightened() && !isEscapingFluid()
                && !TetoFluidEscapeGoal.needsRescue(this)) trySlap(retreatFrom);
        else if (slapContact >= 0) cancelSlap();
        if (slapContact >= 0 || hitReaction && age < flinchUntil) return;
        if (boostDispute || visualAction() == TetoAction.ANGRY && actionTicks() > 0 && isTired()) return;
        if (!isOffended() || isSleeping() || hasPassengers() || hasVehicle() || isBoosting() || isResting()
                || isEscapingFluid() || isFrightened() || TetoFluidEscapeGoal.needsRescue(this) || mode() == TetoMode.STAY) return;
        LivingEntity owner = retreatFrom != null ? retreatFrom : getOwner();
        if (owner == null || !owner.isAlive() || owner.getEntityWorld() != getEntityWorld() || age < nextRetreatPath
                || squaredDistanceTo(owner) >= 9 || !getNavigation().isIdle() || breadWhileOffended) return;
        nextRetreatPath = age + 30;
        Vec3d away = this.getEntityPos().subtract(owner.getEntityPos());
        away = new Vec3d(away.x, 0.0D, away.z);
        if (away.lengthSquared() < 0.01D) {
            away = Vec3d.fromPolar(0.0F, this.getYaw() + 180.0F);
        }
        Vec3d target = owner.getEntityPos().add(away.normalize().multiply(4.5D));
        this.getNavigation().startMovingTo(target.x, getY(), target.z, 1.05D);
    }

    private final TetoRecovery recovery = new TetoRecovery();

    /** Obstacle hops on land only. The escape goal controls the entire swim and landing. */
    void tickSmartMovement() {
        recovery.tick(this);
        if (this.isSleeping() || this.hasPassengers() || this.isBoosting() || this.flightMode
                || this.isEscapingFluid() || this.isTouchingWater() || this.isInLava()) {
            return;
        }
        // Bed routes use the door goal and the navigator's own step decisions, never a second jump controller.
        if (!isHeadingToBed() && this.isOnGround() && !this.getNavigation().isIdle() && !this.isResting() && !this.isOffended()
                && !this.isCalled()) {
            // Stuck against a ledge, tall grass or crops while pathing: hop over it, stronger once
            // the double jump is unlocked.
            boolean blocked = this.horizontalCollision && this.age % 14 == 0;
            if (blocked) {
                Vec3d velocity = this.getVelocity();
                double jump = this.progression.hasDoubleJump() ? 0.55D : 0.42D;
                this.setVelocity(velocity.x, Math.max(velocity.y, jump), velocity.z);
                this.velocityDirty = true;
            }
        }
    }

    boolean canDefineRomanceHome() {
        return this.romance.canDefineRomanceHome();
    }

    public void markRomanceHome(ServerPlayerEntity player) {
        this.home.mark(player, false);
    }

    public void markRoom(ServerPlayerEntity player) { this.home.mark(player, true); }
    public void commandHome(ServerPlayerEntity player) { this.home.go(player); }
    public boolean hasHome() { return this.home.defined(); }

    void completeRomanceHome(ServerWorld world, BlockPos bedPos) {
        this.romance.completeRomanceHome(world, bedPos);
    }

    void addEmotion(int joyDelta, int sadnessDelta, int offenseDelta, int angerDelta) {
        this.joy = Math.clamp(this.joy + joyDelta, 0, MAX_EMOTION);
        this.sadness = Math.clamp(this.sadness + sadnessDelta, 0, MAX_EMOTION);
        this.offense = Math.clamp(this.offense + offenseDelta, 0, MAX_EMOTION);
        this.anger = Math.clamp(this.anger + angerDelta, 0, MAX_EMOTION);
    }

    void setShyness(int value) {
        this.shyness = Math.clamp(value, 0, MAX_EMOTION);
        this.dataTracker.set(SHYNESS, this.shyness);
    }

    void addShyness(int delta) {
        this.setShyness(this.shyness + delta);
    }

    public int emotionJoy() {
        return this.joy;
    }

    public int emotionSadness() {
        return this.sadness;
    }

    public int emotionOffense() {
        return isOffended() ? Math.max(60, this.offense) : this.offense;
    }

    public int emotionAnger() {
        return this.anger;
    }

    public int emotionShyness() {
        return this.shyness;
    }

    public boolean isDiabetic() {
        return this.diabetesTicks > 0;
    }

    public int diabetesTicks() {
        return this.diabetesTicks;
    }

    /** Remaining Sonic boost budget in ticks (synced to the HUD). */
    public int boostBudget() {
        return Math.max(0, this.boostBudget);
    }

    public int maxBoostBudget() {
        return TetogotchiConfig.get().sonicMaxBoostTicks;
    }

    public boolean isSingle() {
        return !this.progression.isMarried();
    }

    public int tiredTicks() {
        return this.tiredTicks;
    }

    public int restTicks() {
        return this.restTicks;
    }

    public boolean isResting() {
        return this.restTicks > 0;
    }

    public boolean isOffended() {
        return solitude.active() || this.offendedTicks > 0 || this.avoidTicks > 0 || this.diary.offended() || this.outfit.angry()
                || this.anger >= STRONG_ANGER || this.offense >= 60;
    }

    boolean canApologize() {
        return isOffended() || anger >= APOLOGY_ANGER;
    }

    public boolean dayOff() { return this.life.relaxing(); }
    public boolean personalBook(ItemStack stack) { return this.diary.owns(stack); }

    public boolean isCalled() {
        return this.calledTicks > 0;
    }

    public boolean isWeddingPending() {
        return this.weddingPending;
    }

    public boolean isRingGiven() {
        return this.ringGiven;
    }

    void setPromise(String id) {
        this.promise = id;
        this.promiseAge = 0;
    }

    void clearPromise() {
        this.promise = "";
        this.promiseAge = 0;
    }

    public boolean isBedLocked() {
        return this.bedLockTicks > 0;
    }

    public boolean isFlightMode() {
        return this.getEntityWorld().isClient() ? dataTracker.get(FLYING) : flightMode;
    }

    // Vanilla runs travelControlled on just one side. The server owns special movement;
    // vanilla's local rider still controls normal travel and jumping.
    @Override public boolean isControlledByPlayer() {
        return super.isControlledByPlayer() && !isBoosting() && !isFlightMode();
    }

    @Override protected boolean isControlledByMainPlayer() {
        return super.isControlledByMainPlayer() && !isBoosting() && !isFlightMode();
    }

    public boolean isTired() {
        return this.tiredTicks > 0 || cold.resting();
    }

    public boolean isFearless() {
        return this.combatLevel() >= SkillBranch.MAX_LEVEL;
    }

    /** In FOLLOW mode a companion left far behind catches up next to the owner (only while not riding/boosting). */
    void maintainProximity(ServerPlayerEntity owner) {
        if (this.mode() != TetoMode.FOLLOW || fireworks.active() || outing.busy() || support.needsSpace() || aid.busy() || this.isSleeping() || this.isBoosting() || this.hasPassengers()
                || owner.isSpectator() || owner.getVehicle() == this || isOffended() || isFrightened() || isEscapingFluid()
                || TetoFluidEscapeGoal.needsRescue(this) || isResting() || getTarget() != null || isHeadingToBed()) {
            distantIdleTicks = 0;
            return;
        }
        if (this.getEntityWorld() != owner.getEntityWorld()) {
            TetoCompanionManager.recallCompanion(owner, this, false);
            return;
        }
        if (this.squaredDistanceTo(owner) <= TELEPORT_FOLLOW_DISTANCE * TELEPORT_FOLLOW_DISTANCE || !getNavigation().isIdle()) {
            distantIdleTicks = 0;
        } else if ((distantIdleTicks += 10) >= 100) {
            distantIdleTicks = 0;
            TetoCompanionManager.recallCompanion(owner, this, false);
        }
    }

    void syncWeaponState() {
        ItemStack weapon = this.inventory.getWeapon();
        ItemStack tracked = this.dataTracker.get(WEAPON_STACK);
        if (!ItemStack.areItemsAndComponentsEqual(tracked, weapon) || tracked.getCount() != weapon.getCount()) {
            this.dataTracker.set(WEAPON_STACK, weapon.copy());
        }
        ItemStack equipped = super.getEquippedStack(EquipmentSlot.MAINHAND);
        if (!ItemStack.areItemsAndComponentsEqual(equipped, weapon) || equipped.getCount() != weapon.getCount()) {
            super.equipStack(EquipmentSlot.MAINHAND, weapon.copy());
        }
    }

    /** Night-time drowsiness: slower movement, Zzz above the head and a chat line when it starts. */
    void updateNightSleepiness() {
        boolean night = this.getEntityWorld() instanceof ServerWorld world && world.isNight();
        boolean sleepy = night && !this.isBoosting();
        if (this.dataTracker.get(SLEEPY) == sleepy) {
            return;
        }
        this.dataTracker.set(SLEEPY, sleepy);
        this.applySkillAttributes();
        if (sleepy && !this.isSleeping() && this.sleepyChatCooldown <= 0 && !this.dialogue.busy()) {
            this.sleepyChatCooldown = 4800;
            this.dialogue.pause();
            this.sayChat("sleepy");
        }
    }

    public boolean isSleepy() {
        return this.dataTracker.get(SLEEPY);
    }

    /** True while Teto is walking to a bed she picked for the night; other movement goals back off. */
    public boolean isHeadingToBed() {
        return this.headingToBed;
    }

    public int dreamTicks() { return dataTracker.get(DREAM_TICKS); }
    public int coldAppearance() { return dataTracker.get(COLD_APPEARANCE); }
    public boolean coatLent() { return dataTracker.get(COAT_LENT); }
    public float fireworkYaw() { return dataTracker.get(FIREWORK_YAW); }
    public boolean fireworkCoat() { return dataTracker.get(FIREWORK_COAT); }
    public int fireworkRack() { return dataTracker.get(FIREWORK_RACK); }
    public boolean fireworkScene() { return dataTracker.get(FIREWORK_SCENE); }
    public Vec3d fireworkPad() {
        var offset = dataTracker.get(RACK_LOCAL);
        return Vec3d.of(dataTracker.get(RACK_BLOCK)).add(offset.x(), offset.y(), offset.z());
    }
    public int fuseHand() { return dataTracker.get(FUSE_HAND); }
    public BurnHand burnHand() { return BurnHand.decode(dataTracker.get(BURN_HAND)); }
    public Optional<BlockPos> newYearTree() { return dataTracker.get(NEW_YEAR_TREE); }
    public BlockPos trimTarget() { return dataTracker.get(TRIM_TARGET); }
    void dreamTicks(int value) { dataTracker.set(DREAM_TICKS, value); }
    public int sleepPartner() { return this.dataTracker.get(SLEEP_PARTNER); }

    void tickSleeping() {
        Optional<BlockPos> sleepingPos = this.getSleepingPosition();
        if (sleepingPos.isEmpty()) {
            return;
        }
        if (this.nightSleeping && (!(this.getEntityWorld() instanceof ServerWorld serverWorld) || !serverWorld.isNight())) {
            this.wakeUpFromBed();
            if (!dream.afterNightmare()) this.sayChat("wake_morning");
            return;
        }
        BlockPos pos = sleepingPos.get();
        if (!this.bedSleep || !rest.valid(pos, false) || !getEntityWorld().getBlockState(pos).get(BedBlock.OCCUPIED)) {
            rest.slept = 0;
            wakeUpFromBed();
            return;
        }
        dataTracker.set(SLEEP_PARTNER, rest.bedtime.partner(pos));
        if (!autoSleeping && ++rest.slept >= REST_REQUEST_TICKS && !nightSleeping) {
            wakeUpFromBed();
            return;
        }
        if (this.age % 40 == 0) {
            this.heal(1.0F);
        }
    }

    void tickHungerAndRegeneration() {
        if (!this.isAlive()) {
            return;
        }
        int hunger = this.companionHunger();
        if (this.age % 20 == 0 && this.isWeakFromHunger() && this.isSprinting()) {
            this.setSprinting(false);
        }
        if (this.age % 60 == 0) {
            int friendship = this.progression.getLevel(SkillBranch.FRIENDSHIP);
            if (friendship >= 2 && hunger >= 16) {
                this.heal(0.5F + friendship * 0.1F);
            }
        }
        // Newly spawned companions get a quiet grace period: no hunger drain and no hungry lines.
        if (this.age < HUNGER_GRACE_TICKS) {
            return;
        }
        if (age % HUNGER_TICK_INTERVAL == 0 && getOwner() instanceof ServerPlayerEntity owner) {
            care.hungry(owner);
            if (companionHunger() > hunger) return;
        }
        if (hunger <= 0) {
            if (this.age % HUNGER_SPAM_INTERVAL == 0) {
                this.sayChat(this.age % (HUNGER_SPAM_INTERVAL * 2) == 0 ? "starving" : "starving_hurt");
            }
            if (this.age % STARVATION_DAMAGE_INTERVAL == 0 && this.getHealth() > MIN_STARVATION_HEALTH
                    && this.getEntityWorld() instanceof ServerWorld serverWorld) {
                this.damage(serverWorld, serverWorld.getDamageSources().starve(), STARVATION_DAMAGE);
            }
            return;
        }
        if (this.age % HUNGER_TICK_INTERVAL != 0) {
            return;
        }
        boolean wasWeak = this.isWeakFromHunger();
        this.setCompanionHunger(hunger - 1);
        if (wasWeak != this.isWeakFromHunger()) {
            this.applySkillAttributes();
        }
        hunger = this.companionHunger();
        if (hunger > 0 && hunger <= HUNGER_ASK_THRESHOLD && this.hungerChatCooldown <= 0 && !this.dialogue.busy()) {
            this.hungerChatCooldown = 4800;
            this.dialogue.pause();
            this.sayChat(hunger <= LOW_HUNGER ? "hungry_weak" : "hungry");
        }
    }

    /** At 3 hunger points or less Teto is too weak to run. */
    public boolean isWeakFromHunger() {
        return this.companionHunger() <= LOW_HUNGER;
    }

    // ---------------------------------------------------------------------------------------------
    // Companionship mind: monster fear, hit-and-run tactics, hiding in beds and chat lines
    // ---------------------------------------------------------------------------------------------

    void updateMindState() {
        if (!(this.getEntityWorld() instanceof ServerWorld world)) {
            return;
        }
        boolean seekBed = !dream.waitingForOwner() && rest.shouldSeek(world.isNight())
                && this.mode() != TetoMode.STAY && !this.isCalled() && !isOffended() && !isBedLocked() && !isResting()
                && !isOnFire() && !hasVehicle() && !life.dating() && !isBusyWithAction()
                && !this.isSleeping() && !this.hasPassengers() && !this.isBoosting() && !this.isEscapingFluid()
                && !this.isRegrouping() && this.getTarget() == null;
        if (!seekBed && this.headingToBed && !rest.greeting()) rest.cancelRoute();
        Box threatBox = this.getBoundingBox().expand(THREAT_RADIUS, 6.0D, THREAT_RADIUS);
        List<LivingEntity> hostiles = world.getEntitiesByClass(LivingEntity.class, threatBox,
                entity -> entity.isAlive() && entity instanceof Monster
                        && entity.squaredDistanceTo(this) <= THREAT_RADIUS * THREAT_RADIUS);
        this.nearbyHostiles = hostiles.size();
        LivingEntity closest = null;
        CreeperEntity danger = null;
        double closestDistance = Double.MAX_VALUE;
        for (LivingEntity hostile : hostiles) {
            double distance = hostile.squaredDistanceTo(this);
            // Keep clear of a nearby or primed creeper even when confident in melee.
            if (hostile instanceof CreeperEntity creeper && (distance <= 36.0D || creeper.getFuseSpeed() > 0 || creeper.isIgnited())
                    && (danger == null || distance < danger.squaredDistanceTo(this))) {
                danger = creeper;
            }
            if (distance < closestDistance) {
                closestDistance = distance;
                closest = hostile;
            }
        }
        this.nearestThreat = danger != null ? danger : closest;
        int combat = this.combatLevel();
        int threshold = this.fearThreshold();
        boolean lowHealth = this.getHealth() < this.getMaxHealth() * 0.35F;
        if (this.isSleeping() && danger != null) this.wakeUpFromBed();
        if (this.isSleeping()) {
            if (this.autoSleeping) {
                if (this.nearbyHostiles == 0) {
                    this.safeTicks += THREAT_SCAN_INTERVAL;
                    if (this.safeTicks >= SAFE_WAKE_TICKS) {
                        this.frightened = false;
                        this.wakeUpFromBed();
                        this.sayChat("wake_safe");
                    }
                } else {
                    this.safeTicks = 0;
                }
                return;
            }
            if (this.nearbyHostiles == 0) {
                this.frightened = false;
            } else if (this.nearbyHostiles >= threshold) {
                this.wakeUpFromBed();
            }
            return;
        }
        if (this.hasPassengers() || this.isBoosting()) {
            this.frightened = false;
            return;
        }
        boolean fearless = this.isFearless();
        if (fearless && !this.fearlessAnnounced) {
            this.fearlessAnnounced = true;
            this.requestDistressChat("fearless");
        }
        boolean shouldFear = danger != null || !fearless && (this.nearbyHostiles >= threshold
                || (lowHealth && this.nearbyHostiles > 0 && combat < 6));
        if (shouldFear) {
            rest.cancelRoute();
            if (this.isResting()) {
                this.restTicks = 0;
                if (this.visualAction() == TetoAction.REST) this.clearVisualAction();
            }
            if (!this.frightened) {
                if (!this.frightened) dream.stress(50);
                this.frightened = true;
                if (!solitude.active() && !solitude.celebrating() && !busyPose() && getOwner() instanceof ServerPlayerEntity witness) {
                    boolean close = personality.trust() >= 65 && squaredDistanceTo(witness) <= 2.25 && canSee(witness);
                    setVisualAction(close ? TetoAction.TOUCH_SHOULDER : TetoAction.SCARED, 44);
                    diary.exchange("fear", close ? "diary.tetogotchi.shoulder" : "diary.tetogotchi.fright");
                }
                this.regroupTicks = 0;
                if (this.getTarget() != null) {
                    super.setTarget(null);
                }
                if (!this.isEscapingFluid()) this.getNavigation().stop();
                this.requestDistressChat(danger != null || this.nearbyHostiles >= threshold ? "scared" : "hurt_fear");
            }
        } else if (this.frightened) {
            this.frightened = false;
            this.requestDistressChat("calm_down");
        }
        if (!this.frightened && seekBed && hostiles.isEmpty()) {
            this.rest.seek(false);
        }
    }

    boolean canReachBed(BlockPos head) {
        if (!head.isWithinDistance(this.getEntityPos(), 2.0D)) return false;
        var hit = this.getEntityWorld().raycast(new RaycastContext(this.getEyePos(), Vec3d.ofCenter(head),
                RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, this));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(head);
    }

    /** The retreat goal owns movement, including the approach to a safe bed. */
    public boolean tryHideInBed(double speed) {
        if (!this.isFrightened() || this.isCalled() || this.mode() == TetoMode.STAY || this.nearestThreat == null
                || this.nearestThreat instanceof CreeperEntity || this.squaredDistanceTo(this.nearestThreat) < 16.0D) return false;
        Optional<BlockPos> bedHead = this.findBedHeadNear(this.getBlockPos(), BED_SEARCH_RADIUS);
        if (bedHead.isEmpty()) return false;
        BlockPos headPos = bedHead.get();
        double clearance = this.nearestThreat.squaredDistanceTo(Vec3d.ofCenter(headPos));
        if (clearance < 64.0D || clearance < this.squaredDistanceTo(this.nearestThreat)) return false;
        if (!this.canReachBed(headPos)) {
            var path = this.getNavigation().findPathTo(headPos, 1);
            return path != null && path.reachesTarget() && this.getNavigation().startMovingAlong(path, speed);
        }
        if (!this.layInBed(headPos)) return false;
        this.autoSleeping = true;
        this.safeTicks = 0;
        this.sayChat("sleep_scared");
        return true;
    }

    void requestDistressChat(String key) {
        this.chatter.requestDistressChat(key);
    }

    void tickChatter() {
        this.chatter.tickChatter();
    }

    boolean tickContextChat(LivingEntity owner) {
        return this.chatter.tickContextChat(owner);
    }

    String pickRandom(String... keys) {
        return this.chatter.pickRandom(keys);
    }

    void sayRandom(String... keys) {
        this.chatter.sayRandom(keys);
    }

    public void sayChat(String key, Object... args) {
        if (this.life.dating() && TetoMind.wishDoneKey("kiss").equals(key)) return;
        this.chatter.sayChat(key, args);
    }

    public boolean isFrightened() {
        return this.frightened;
    }

    public boolean isEscapingFluid() {
        return this.fluidEscapeActive;
    }

    public void setEscapingFluid(boolean escaping) {
        this.fluidEscapeActive = escaping;
    }

    /** Chat line for the liquid survival goals; repeats are rate-limited, switching danger (water -> lava) speaks at once. */
    public void requestFluidChat(String key) {
        if (this.fluidChatCooldown > 0 && key.equals(this.lastFluidChatKey)) {
            return;
        }
        this.fluidChatCooldown = 100;
        this.lastFluidChatKey = key;
        this.sayChat(key);
    }

    public boolean isRegrouping() {
        return this.regroupTicks > 0;
    }

    public int combatLevel() {
        return this.progression.getLevel(SkillBranch.COMBAT);
    }

    /** Hostile count that overwhelms Teto: 4 at Combat 0, quickly growing with every combat level. */
    public int fearThreshold() {
        return Math.min(24, 4 + this.combatLevel() * 2);
    }

    public int nearbyHostiles() {
        return this.nearbyHostiles;
    }

    @Nullable
    public LivingEntity nearestThreat() {
        return this.nearestThreat;
    }

    // ---------------------------------------------------------------------------------------------
    // Interaction: mode, bread, weapon, petting, safe resting
    // ---------------------------------------------------------------------------------------------

    @Override
    public ActionResult interactMob(PlayerEntity player, Hand hand) {
        if (bond.leaving()) return ActionResult.FAIL;
        if (solitude.celebrating()) return ActionResult.FAIL;
        if (player instanceof ServerPlayerEntity owner && isOwner(owner) && !solitude.active()
                && (coat.takeBack(owner, player.getStackInHand(hand)) || fireworks.aid.offer(owner, hand))) return ActionResult.SUCCESS;
        if (solitude.active() && player instanceof ServerPlayerEntity owner && isOwner(owner) && !diary.owns(player.getStackInHand(hand))) {
            if (solitude.offer(owner, player.getStackInHand(hand))) return ActionResult.SUCCESS;
            solitude.askForSpace(owner);
            return ActionResult.FAIL;
        }
        if (player instanceof ServerPlayerEntity owner && isOwner(owner) && !solitude.active()
                && (player.getStackInHand(hand).isEmpty() && dream.reassure(owner) || cold.offer(owner, player.getStackInHand(hand)) || routine.offer(owner, player.getStackInHand(hand)))) return ActionResult.SUCCESS;
        return this.feeding.interactMob(player, hand);
    }

    ActionResult feedDislikedFood(ServerPlayerEntity player, ItemStack held) {
        return this.feeding.feedDislikedFood(player, held);
    }

    ActionResult feedFarmerDelight(ServerPlayerEntity player, ItemStack held) {
        return this.feeding.feedFarmerDelight(player, held);
    }

    ActionResult feedGoldenApple(ServerPlayerEntity player, ItemStack held) {
        return this.feeding.feedGoldenApple(player, held);
    }

    void cureDiabetes() {
        this.feeding.cureDiabetes();
    }

    ActionResult giveSweetsWhileDiabetic(ServerPlayerEntity player, ItemStack held) {
        return this.feeding.giveSweetsWhileDiabetic(player, held);
    }

    ActionResult feedVegetable(ServerPlayerEntity player, ItemStack held) {
        return this.feeding.feedVegetable(player, held);
    }

    ActionResult giveRomanticTreat(ServerPlayerEntity player, ItemStack held) {
        return this.feeding.giveRomanticTreat(player, held);
    }

    String giftLineFor(ItemStack held) {
        return this.feeding.giftLineFor(held);
    }

    void trackCookie(ServerPlayerEntity player) {
        this.feeding.trackCookie(player);
    }

    ActionResult feedPlainCookie(ServerPlayerEntity player, ItemStack held) {
        return this.feeding.feedPlainCookie(player, held);
    }

    ActionResult emptyHandInteract(ServerPlayerEntity player) {
        return this.feeding.emptyHandInteract(player);
    }

    public boolean needsRest() {
        return this.feeding.needsRest();
    }

    public int fatigue() {
        return this.feeding.fatigue();
    }

    ActionResult startRest(ServerPlayerEntity player) {
        this.restTicks = REST_REQUEST_TICKS;
        this.restSpamCount = 0;
        this.lastRestClickAge = this.age;
        this.getNavigation().stop();
        if (this.getTarget() != null) {
            super.setTarget(null);
        }
        this.setVisualAction(TetoAction.REST, REST_REQUEST_TICKS);
        this.progression.addSkillXp(SkillBranch.FRIENDSHIP, 15);
        this.addEmotion(5, -8, -2, -2);
        this.fatigue = Math.max(0, this.fatigue - 25);
        this.sayChat("rest_ok");
        player.sendMessage(Text.translatable("message.tetogotchi.rest_started").formatted(Formatting.GRAY), true);
        this.refreshProgressTree();
        return ActionResult.SUCCESS;
    }

    /** Repeated clicks during a rest: 5th gets an angry refusal, 10th makes Teto offended for a minute. */
    ActionResult handleRestSpam(ServerPlayerEntity player) {
        if (this.age - this.lastRestClickAge > REST_SPAM_WINDOW) {
            this.restSpamCount = 0;
        }
        this.lastRestClickAge = this.age;
        this.restSpamCount++;
        if (this.restSpamCount >= 10) {
            this.restTicks = 0;
            this.restSpamCount = 0;
            this.offendedTicks = OFFENDED_TICKS;
            this.avoidTicks = 1200;
            this.breadWhileOffended = false;
            this.addEmotion(-30, 20, 90, 90);
            this.clearVisualAction();
            this.setVisualAction(TetoAction.ANGRY, 60);
            this.getNavigation().stop();
            this.sayChat("rest_yell_10");
            this.sayChat("offended_leave");
            player.sendMessage(Text.translatable("message.tetogotchi.rest_spam_10").formatted(Formatting.RED), true);
            this.syncToOwner(player);
            return ActionResult.SUCCESS;
        }
        if (this.restSpamCount >= 5) {
            this.addEmotion(-10, 8, 20, 15);
            this.sayChat("rest_spam_5");
            player.sendMessage(Text.translatable("message.tetogotchi.rest_spam_5").formatted(Formatting.RED), true);
            this.syncToOwner(player);
            return ActionResult.SUCCESS;
        }
        player.sendMessage(Text.translatable("message.tetogotchi.rest_started").formatted(Formatting.GRAY), true);
        return ActionResult.SUCCESS;
    }

    /** A call overrides normal activity and resumes once immediate danger has passed. */
    public void commandCall(ServerPlayerEntity player) {
        if (isOwner(player)) support.returnToOwner();
        if (!this.isOwner(player) || !this.isAlive() || this.isBoosting() || this.hasPassengers() || isOffended()) {
            return;
        }
        cancelActivities();
        if (this.isSleeping()) {
            this.wakeUpFromBed();
        }
        this.restTicks = 0;
        this.clearVisualAction();
        // Arrival ends the approach and its one-shot greeting. The owner's order survives it.
        this.setMode(TetoMode.FOLLOW);
        followClosely = true;
        this.calledTicks = 600;
        this.nextCallPath = age;
        this.rest.cancelRoute();
        this.regroupTicks = 0;
        if (!this.isFrightened() && !this.isEscapingFluid()) this.getNavigation().stop();
        if (this.getTarget() != null) {
            super.setTarget(null);
        }
        boolean callPromise = "call".equals(this.promise);
        if (callPromise) {
            // She promised "if you get lost, shout, I'll come running" and keeps her word.
            this.clearPromise();
            this.progression.addSkillXp(SkillBranch.FRIENDSHIP, 14);
            if (this.progression.isRomanceUnlocked()) {
                this.addProgressionStat(StatType.ROMANCE_MOMENTS, 1);
            }
        }
        this.addEmotion(callPromise ? 14 : 4, 0, -2, -4);
        this.sayChat(callPromise ? "promise_call" : "called");
        if (callPromise) {
            this.remember("promise");
        }
        this.noteAffection();
        if (callPromise && this.getEntityWorld() instanceof ServerWorld world) {
            world.spawnParticles(ParticleTypes.HEART, this.getX(), this.getY() + 1.4D, this.getZ(),
                    6, 0.3D, 0.3D, 0.3D, 0.02D);
        }
        player.sendMessage(Text.translatable(callPromise ? "message.tetogotchi.promise_call" : "message.tetogotchi.called")
                .formatted(Formatting.GOLD), true);
        this.syncToOwner(player);
    }

    /** Command "stop": Teto stays in place and waits until told otherwise. */
    public void commandStop(ServerPlayerEntity player) {
        if (solitude.active() && isOwner(player)) { solitude.askForSpace(player); return; }
        if (!this.isOwner(player) || !this.isAlive()) {
            return;
        }
        romance.stopCelebration();
        kissAskTicks = 0;
        this.calledTicks = 0;
        this.restTicks = 0;
        this.setMode(TetoMode.STAY);
        this.sayChat("stop_ack");
        this.diary.exchange("stop", "chat.tetogotchi.stop_ack");
        player.sendMessage(Text.translatable("message.tetogotchi.stopped").formatted(Formatting.GOLD), true);
        this.syncToOwner(player);
    }

    /** Apology button: requires Teto to be offended, the owner nearby and bread given while she is offended. */
    public void commandApologize(ServerPlayerEntity player) {
        if (!this.isOwner(player) || this.apologyCooldown > 0) {
            return;
        }
        if (solitude.active()) {
            if (!solitude.chat(player, "прости меня")) solitude.askForSpace(player);
            return;
        }
        if (outfit.apologize(player)) return;
        if (!canApologize()) {
            player.sendMessage(Text.translatable("message.tetogotchi.apologize_not_offended").formatted(Formatting.GRAY), true);
            return;
        }
        this.apologyCooldown = 20;
        player.sendMessage(Text.translatable("message.tetogotchi.apologize_sent").formatted(Formatting.GOLD), true);
        if (player.squaredDistanceTo(this) > 36.0D) {
            this.sayChat("apology_not_ready");
            this.diary.exchange("apologize", "chat.tetogotchi.apology_not_ready");
            return;
        }
        if (this.diary.offended()) {
            if (!this.diary.apologize()) {
                TetoDialogue.tell(player, "return");
                return;
            }
        } else if (!this.breadWhileOffended) {
            this.sayChat("apology_need_bread");
            this.diary.exchange("apologize", "chat.tetogotchi.apology_need_bread");
            player.sendMessage(Text.translatable("message.tetogotchi.apologize_need_bread").formatted(Formatting.GRAY), true);
            return;
        }
        clearDispute();
        this.addEmotion(22, -12, -30, -30);
        this.noteAffection();
        this.addProgressionStat(StatType.APOLOGIES, 1);
        boolean leveled = this.progression.addSkillXp(SkillBranch.FRIENDSHIP, 18);
        this.sayChat("apology_accepted");
        this.diary.exchange("apologize", "chat.tetogotchi.apology_accepted");
        // "Hug me or something" is a promise: the next hug gets a special payoff.
        this.setPromise("hug");
        this.getLookControl().lookAt(player, 30.0F, 30.0F);
        if (this.getEntityWorld() instanceof ServerWorld serverWorld) {
            serverWorld.spawnParticles(ParticleTypes.HEART, this.getX(), this.getY() + 1.4D, this.getZ(),
                    6, 0.3D, 0.3D, 0.3D, 0.01D);
        }
        this.audio.soft(TetoSound.GIFT);
        if (leveled) {
            this.sayChat("level_up", SkillBranch.FRIENDSHIP.displayName());
        }
        this.refreshProgressTree();
        this.syncToOwner(player);
    }

    void clearDispute() {
        if (solitude.active()) return;
        hitReaction = false;
        boostDispute = false;
        offendedTicks = avoidTicks = offense = anger = 0;
        disputeStarted = breadWhileOffended = false;
        retreatFrom = null;
        cancelSlap();
        if (!isFrightened() && !isEscapingFluid()) getNavigation().stop();
        if (visualAction() == TetoAction.ANGRY || visualAction() == TetoAction.FLINCH) clearVisualAction();
    }

    public void buildPen(ServerPlayerEntity player) {
        if (this.isOwner(player) && this.isAlive() && this.getEntityWorld() instanceof ServerWorld world) {
            this.penGoal.request(world, player);
        }
    }

    public boolean buildingPen() {
        return this.penGoal.pending();
    }

    public boolean paired(net.minecraft.entity.passive.AnimalEntity animal) {
        return this.attention.paired(animal);
    }

    public void watchBreeding(net.minecraft.entity.passive.AnimalEntity animal, net.minecraft.entity.passive.AnimalEntity mate) {
        this.attention.watchBreeding(animal, mate);
    }

    public void showWork(TetoAction action, int ticks, ItemStack item) {
        this.setVisualAction(action, ticks);
        this.dataTracker.set(WORK_ITEM, item.copyWithCount(1));
    }

    public ItemStack workItem() {
        return this.dataTracker.get(WORK_ITEM);
    }

    public void endWork() {
        if (this.visualAction().isWork()) this.clearVisualAction();
    }

    ActionResult depositHeldItem(ServerPlayerEntity player, ItemStack held) {
        int before = held.getCount();
        ItemStack remainder = this.inventory.insertBackpack(held.copy());
        int moved = before - remainder.getCount();
        if (moved <= 0) {
            player.sendMessage(Text.translatable("message.tetogotchi.backpack_full").formatted(Formatting.RED), true);
            return ActionResult.FAIL;
        }
        Text itemName = held.getName();
        ItemStack storedType = held.copy();
        if (!player.isCreative()) {
            held.decrement(moved);
        }
        this.onItemsStored(storedType, moved);
        player.sendMessage(Text.translatable("message.tetogotchi.deposited", moved, itemName).formatted(Formatting.GREEN), true);
        this.playSound(SoundEvents.ENTITY_ITEM_PICKUP, 0.5F, 1.0F);
        return ActionResult.SUCCESS;
    }

    public ActionResult cycleMode(ServerPlayerEntity player) {
        TetoMode next = this.mode().next();
        this.setMode(next);
        this.calledTicks = 0;
        this.restTicks = 0;
        player.sendMessage(Text.translatable("message.tetogotchi.mode", next.displayName()).formatted(Formatting.GOLD), true);
        this.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.4F, 1.4F);
        return ActionResult.SUCCESS;
    }

    ActionResult pet(ServerPlayerEntity player) {
        if (this.petCooldown > 0 || kitchen.busy() || longKiss.busy() || journey.celebrating()
                || visualAction() == TetoAction.REUNION_KISS || visualAction() == TetoAction.CRY) {
            return ActionResult.FAIL;
        }
        TetogotchiConfig config = TetogotchiConfig.get();
        this.petCooldown = config.petCooldownTicks;
        this.setVisualAction(TetoAction.PET, PET_TICKS);
        this.addProgressionStat(StatType.PET_COMPANION, 1);
        this.progression.addSkillXp(SkillBranch.FRIENDSHIP, 6);
        if (this.progression.isRomanceUnlocked()) {
            this.addProgressionStat(StatType.ROMANCE_MOMENTS, 1);
        }
        this.setCompanionHunger(this.companionHunger() + 1);
        this.addEmotion(8, -4, -3, -2);
        this.applySkillAttributes();
        ServerWorld serverWorld = player.getEntityWorld();
        serverWorld.spawnParticles(ParticleTypes.HEART, this.getX(), this.getY() + 1.4D, this.getZ(),
                3, 0.25D, 0.25D, 0.25D, 0.01D);
        this.getLookControl().lookAt(player, 30.0F, 30.0F);
        this.getNavigation().stop();
        if (this.sadness >= 45 && this.sadness >= this.joy && this.random.nextFloat() < 0.5F) {
            this.sayChat("pet_sad");
        } else if (this.random.nextFloat() < 0.35F) {
            this.sayChat("pet");
        }
        this.fulfillWish("pet", player);
        this.noteAffection();
        this.care.affection();
        this.refreshProgressTree();
        return ActionResult.SUCCESS;
    }

    ActionResult feedBread(ServerPlayerEntity player, ItemStack held) {
        return this.feeding.feedBread(player, held);
    }

    ActionResult giveWeapon(ServerPlayerEntity player, ItemStack held) {
        ItemStack previous = this.inventory.getWeapon();
        if (!previous.isEmpty() && !player.giveItemStack(previous.copy())) {
            player.sendMessage(Text.translatable("message.tetogotchi.inventory_full").formatted(Formatting.RED), true);
            return ActionResult.FAIL;
        }
        ItemStack weapon = held.copyWithCount(1);
        this.inventory.setWeapon(weapon);
        if (!player.isCreative()) {
            held.decrement(1);
        }
        super.equipStack(EquipmentSlot.MAINHAND, weapon.copy());
        this.dataTracker.set(WEAPON_STACK, weapon.copy());
        this.playSound(SoundEvents.ITEM_ARMOR_EQUIP_GENERIC.value(), 0.8F, 1.1F);
        player.sendMessage(Text.translatable("message.tetogotchi.weapon_given", weapon.getName()).formatted(Formatting.GOLD), true);
        return ActionResult.SUCCESS;
    }

    /** Equips a piece of armor directly from the owner's hand, returning the replaced piece. */
    ActionResult equipArmor(ServerPlayerEntity player, ItemStack held, EquipmentSlot slot) {
        ItemStack previous = this.inventory.getArmor(slot).copy();
        ItemStack equipped = held.copyWithCount(1);
        this.equipStack(slot, equipped);
        if (!player.isCreative()) {
            held.decrement(1);
        }
        if (!previous.isEmpty() && !player.giveItemStack(previous)) {
            ServerWorld world = player.getEntityWorld();
            world.spawnEntity(new ItemEntity(world, this.getX(), this.getY() + 1.0D, this.getZ(), previous));
        }
        this.playSound(SoundEvents.ITEM_ARMOR_EQUIP_GENERIC.value(), 0.8F, 1.1F);
        player.sendMessage(Text.translatable("message.tetogotchi.armor_equipped", equipped.getName()).formatted(Formatting.GOLD), true);
        return ActionResult.SUCCESS;
    }

    ActionResult giveFlower(ServerPlayerEntity player, ItemStack held) {
        return this.romance.giveFlower(player, held);
    }

    void startWeddingOffer(ServerPlayerEntity player, ServerWorld world) {
        this.romance.startWeddingOffer(player, world);
    }

    ActionResult giveWeddingRing(ServerPlayerEntity player, ItemStack held) {
        return this.romance.giveWeddingRing(player, held);
    }

    public void offerRingFromInventory(ServerPlayerEntity player) {
        this.romance.offerRingFromInventory(player);
    }

    public void signWedding(ServerPlayerEntity player) {
        this.romance.remind(player);
    }

    void celebrateWedding(ServerPlayerEntity player, @Nullable ServerWorld world) {
        this.romance.celebrateWedding(player, world);
    }

    Optional<BlockPos> findBedHeadNear(BlockPos origin, int radius) {
        return this.rest.findBedHeadNear(origin, radius);
    }

    boolean layInBed(BlockPos headPos) {
        return this.rest.layInBed(headPos);
    }

    public void wakeUpFromBed() {
        this.rest.wakeUpFromBed();
    }

    @Override
    public void wakeUp() {
        this.rest.wakeUp();
    }

    // ---------------------------------------------------------------------------------------------
    // Mounted movement and stylized Mach 2 boost
    // ---------------------------------------------------------------------------------------------

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return this.traveler.canAddPassenger(passenger);
    }

    public boolean mountPlayer(ServerPlayerEntity player) {
        return this.traveler.mountPlayer(player);
    }

    @Nullable
    @Override
    public LivingEntity getControllingPassenger() {
        return this.traveler.getControllingPassenger();
    }

    @Override
    protected void tickControlled(PlayerEntity controllingPlayer, Vec3d movementInput) {
        this.traveler.tickControlled(controllingPlayer, movementInput);
    }

    @Override
    protected Vec3d getControlledMovementInput(PlayerEntity controllingPlayer, Vec3d movementInput) {
        return this.traveler.getControlledMovementInput(controllingPlayer, movementInput);
    }

    @Override
    protected float getSaddledSpeed(PlayerEntity controllingPlayer) {
        return this.traveler.getSaddledSpeed(controllingPlayer);
    }

    void tickMountJumps(PlayerEntity controllingPlayer) {
        this.traveler.tickMountJumps(controllingPlayer);
    }

    void mountJump(double velocityY, boolean regular) {
        this.traveler.mountJump(velocityY, regular);
    }

    public void toggleFlight(ServerPlayerEntity player) {
        this.traveler.toggleFlight(player);
    }

    void stopFlight() {
        this.traveler.stopFlight();
    }

    public void tryActivateBooster(ServerPlayerEntity player) {
        this.traveler.tryActivateBooster(player);
    }

    void startTiredness(@Nullable ServerPlayerEntity rider) {
        this.traveler.startTiredness(rider);
    }

    public boolean isBoosting() {
        return this.traveler.isBoosting();
    }

    public int tier() {
        return this.traveler.tier();
    }

    public int boostTicks() {
        return this.traveler.boostTicks();
    }

    public int boostTotalTicks() {
        return this.dataTracker.get(BOOST_TOTAL);
    }

    public int boostTier() {
        return this.traveler.boostTier();
    }

    public int boostCooldown() {
        return this.traveler.boostCooldown();
    }

    public int syncedSonicTier() {
        return this.traveler.syncedSonicTier();
    }

    @Override
    public void move(MovementType type, Vec3d movement) {
        if (type == MovementType.SELF && this.getEntityWorld() instanceof ServerWorld && !this.hasPassengers()
                && !this.hasVehicle() && !this.flightMode && !this.isBoosting() && !this.isInLava()) {
            movement = this.traveler.avoidHazards(movement);
        }
        super.move(type, movement);
    }

    @Override
    public void travel(Vec3d movementInput) {
        if (getEntityWorld() instanceof ServerWorld && fireworks.movingRecoil()) return;
        this.traveler.travel(movementInput);
    }

    void travelFlight(Vec3d movementInput) {
        this.traveler.travelFlight(movementInput);
    }

    void trackFlightDistance(double moved) {
        this.traveler.trackFlightDistance(moved);
    }

    void travelBoosted(Vec3d movementInput) {
        this.traveler.travelBoosted(movementInput);
    }

    public void stopBoost() {
        this.traveler.stopBoost();
    }

    boolean hasValidBoostRider() {
        return this.traveler.hasValidBoostRider();
    }

    static boolean isFinite(Vec3d vec) {
        return TetoTravel.isFinite(vec);
    }

    @Override
    public boolean handleFallDamage(double fallDistance, float damageMultiplier, DamageSource damageSource) {
        return this.traveler.handleFallDamage(fallDistance, damageMultiplier, damageSource);
    }

    @Override
    public boolean damage(ServerWorld world, DamageSource source, float amount) {
        if (bond.leaving()) return false;
        if ((this.isBoosting() || this.flightMode) && (source.isIn(DamageTypeTags.IS_FALL)
                || source.isOf(net.minecraft.entity.damage.DamageTypes.IN_WALL)
                || source.isOf(net.minecraft.entity.damage.DamageTypes.FLY_INTO_WALL))) {
            return false;
        }
        boolean damaged = super.damage(world, source, amount);
        if (damaged && this.isAlive()) {
            if (this.isSleeping()) {
                this.wakeUpFromBed();
            }
            if (this.restTicks > 0) {
                this.restTicks = 0;
                this.clearVisualAction();
            }
            if (source.getAttacker() instanceof PlayerEntity attacker) {
                boolean direct = source.getSource() == attacker && (source.isOf(net.minecraft.entity.damage.DamageTypes.PLAYER_ATTACK)
                        || source.isOf(net.minecraft.entity.damage.DamageTypes.MACE_SMASH));
                if (solitude.active() || solitude.celebrating()) {
                    if (direct && attacker instanceof ServerPlayerEntity owner && isOwner(owner)) {
                        bond.lose(2);
                        solitude.hit(owner);
                    }
                    return true;
                }
                boolean again = disputeStarted;
                cancelActivities();
                romance.stopCelebration();
                kissAskTicks = 0;
                breadWhileOffended = false;
                offendedTicks = avoidTicks = OFFENDED_TICKS;
                this.addEmotion(-12, 12, 20, 15);
                this.remember(isOwner(attacker) ? "betrayed" : "hurt");
                if (direct && isOwner(attacker)) bond.lose(2);
                if (direct && attacker instanceof ServerPlayerEntity owner && isOwner(owner) && solitude.hit(owner)) {
                    boostDispute = hitReaction = false;
                    retreatFrom = null;
                    cancelSlap();
                    return true;
                }
                if (!again || age - lastHitReply >= 20) {
                    String key = !isOwner(attacker) ? "hit_stranger" : again ? "hit_again" : "hit_player";
                    sayChat(key);
                    diary.exchange("hit", "chat.tetogotchi." + key);
                    lastHitReply = age;
                }
                hitReaction = true;
                flinchUntil = age + 9;
                respondToPlayer(attacker);
                if (slapContact < 0 && !isFrightened() && !isEscapingFluid()) setVisualAction(TetoAction.FLINCH, 9);
            } else {
                this.addEmotion(-4, 5, 2, 3);
                this.remember("hurt");
                if (source.getAttacker() instanceof LivingEntity) {
                    this.fatigue = Math.min(100, this.fatigue + 6);
                }
            }
            if (source.getAttacker() instanceof LivingEntity attacker && attacker instanceof Monster
                    && !(attacker instanceof CreeperEntity)) {
                this.nearbyHostiles = Math.max(this.nearbyHostiles, 1);
                this.nearestThreat = attacker;
                if (this.distressChatCooldown <= 0 && this.random.nextFloat() < 0.35F) {
                    this.distressChatCooldown = 140;
                    this.sayChat("hurt");
                }
            }
        }
        return damaged;
    }

    @Override
    public boolean isPushable() {
        return !this.isSleeping() && super.isPushable();
    }

    @Override
    public void pushAwayFrom(Entity entity) {
        if (!this.isSleeping()) {
            super.pushAwayFrom(entity);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Progression, equipment and loot
    // ---------------------------------------------------------------------------------------------

    public void gatherFeed(ServerWorld world, ItemEntity item) {
        if (getEntityWorld() == world && canPickUpLoot() && item.isAlive() && !item.cannotPickup()
                && squaredDistanceTo(item) <= 1.96 && canSee(item) && !isBusyWithAction()
                && world.getGameRules().getValue(net.minecraft.world.rule.GameRules.DO_MOB_GRIEFING)) loot(world, item);
    }

    @Override
    protected void loot(ServerWorld world, ItemEntity item) {
        ItemStack stack = item.getStack();
        if (this.isSleeping() || stack.isEmpty() || !this.canGather(world, stack)) {
            return;
        }
        ItemStack remainder = this.inventory.insertBackpack(stack);
        int moved = stack.getCount() - remainder.getCount();
        if (moved <= 0) {
            return;
        }
        this.triggerItemPickedUpByEntityCriteria(item);
        this.sendPickup(item, moved);
        this.onItemsStored(stack, moved);
        stack.decrement(moved);
        if (stack.isEmpty()) {
            item.discard();
        }
        this.playSound(SoundEvents.ENTITY_ITEM_PICKUP, 0.3F, (this.random.nextFloat() - this.random.nextFloat()) * 0.2F + 1.0F);
    }

    void onItemsStored(ItemStack stack, int count) {
        if (stack.isIn(TetogotchiTags.HUSBANDRY_GOODS)) {
            this.addProgressionStat(StatType.COLLECT_HUSBANDRY, count);
            this.progression.addSkillXp(SkillBranch.HUSBANDRY, 5 * count);
        }
        if (stack.isIn(TetogotchiTags.GARDEN_GOODS)) {
            this.progression.addSkillXp(SkillBranch.GARDENING, 3 * count);
        }
        this.refreshProgressTree();
    }

    @Override
    public boolean canGather(ServerWorld world, ItemStack stack) {
        if (stack.isEmpty() || this.isSleeping() || this.hasPassengers()) {
            return false;
        }
        if (this.inventory.freeBackpackSlots() > 0) {
            return true;
        }
        for (int slot = TetoInventory.BACKPACK_START; slot < TetoInventory.SIZE; slot++) {
            ItemStack existing = this.inventory.getStack(slot);
            if (!existing.isEmpty() && ItemStack.areItemsAndComponentsEqual(existing, stack) && existing.getCount() < existing.getMaxCount()) {
                return true;
            }
        }
        return false;
    }

    void addProgressionStat(StatType type, int amount) {
        this.progressionSystem.addProgressionStat(type, amount);
    }

    public List<ProgressNode> refreshProgressTree() {
        return this.progressionSystem.refreshProgressTree();
    }

    void notifyQuestComplete(ProgressNode node) {
        this.progressionSystem.notifyQuestComplete(node);
    }

    public void claimNode(ServerPlayerEntity player, String nodeId) {
        this.progressionSystem.claimNode(player, nodeId);
    }

    void grantPlayerRewards(ServerPlayerEntity player, ProgressNode node) {
        this.progressionSystem.grantPlayerRewards(player, node);
    }

    public void devTriggerPhrase(ServerPlayerEntity player) {
        this.progressionSystem.devTriggerPhrase(player);
    }

    public void devReadyNextNode(ServerPlayerEntity player) {
        this.progressionSystem.devReadyNextNode(player);
    }

    public void devCompleteNextNode(ServerPlayerEntity player) {
        this.progressionSystem.devCompleteNextNode(player);
    }

    public void devGrantStats(ServerPlayerEntity player) {
        this.progressionSystem.devGrantStats(player);
    }

    public boolean addChoreProgress(@Nullable StatType statType, int statAmount, SkillBranch branch, int xp, String chatKey) {
        if (statAmount > 0) this.care.chore(branch);
        return this.progressionSystem.addChoreProgress(statType, statAmount, branch, xp, chatKey);
    }

    void grantNodeRewards(ProgressNode node) {
        this.progressionSystem.grantNodeRewards(node);
    }

    boolean tryEquipRewardWeapon(ItemStack reward) {
        return this.progressionSystem.tryEquipRewardWeapon(reward);
    }

    public void onOreUpgrade(SkillBranch branch, int xp, ServerPlayerEntity player) {
        this.progressionSystem.onOreUpgrade(branch, xp, player);
    }

    void applySkillAttributes() {
        this.progressionSystem.applySkillAttributes();
    }

    void applyModifier(RegistryEntry<EntityAttribute> attribute, Identifier id, double amount) {
        this.progressionSystem.applyModifier(attribute, id, amount);
    }

    void applyModifier(RegistryEntry<EntityAttribute> attribute, Identifier id, double amount, EntityAttributeModifier.Operation operation) {
        this.progressionSystem.applyModifier(attribute, id, amount, operation);
    }

    @Override
    public void setSprinting(boolean sprinting) {
        super.setSprinting(sprinting && !this.isWeakFromHunger());
    }

    @Override
    public boolean tryAttack(ServerWorld world, Entity target) {
        if (target instanceof PlayerEntity || this.isOnFire() || this.getFireTicks() > 0 || this.isResting() || this.isOffended()) {
            return false;
        }
        boolean attacked = super.tryAttack(world, target);
        if (attacked) {
            this.addEmotion(3, -2, 0, 0);
            if (this.combatChatCooldown <= 0) {
                this.combatChatCooldown = 260;
                this.sayChat(this.random.nextBoolean() ? "combat" : "strike");
            }
            this.refreshProgressTree();
        }
        return attacked;
    }

    @Override
    public void setTarget(@Nullable LivingEntity target) {
        boolean allowed = target != null && this.mode() != TetoMode.STAY && !this.isSleeping() && !this.frightened && !this.isEscapingFluid()
                && !this.isResting() && !this.isOffended() && !this.isCalled() && !this.isBedLocked()
                && !this.isOnFire() && this.getFireTicks() <= 0
                && !(target instanceof PlayerEntity) && target != this.getOwner() && !(target instanceof TetoEntity) && !(target instanceof CreeperEntity);
        if (allowed && target != this.getTarget()) {
            this.combatEngageTicks = COMBAT_ATTACK_TICKS;
        }
        super.setTarget(allowed ? target : null);
    }

    public void onOwnerDefeatedHostile(LivingEntity victim) {
        this.addProgressionStat(StatType.DEFEAT_HOSTILES, 1);
        if (this.progression.addSkillXp(SkillBranch.COMBAT, 10)) this.applySkillAttributes();
        if (this.combatChatCooldown <= 0) {
            this.combatChatCooldown = 260;
            this.sayChat("ally_victory");
        }
        this.refreshProgressTree();
    }

    public void onOwnerMinedBlock(BlockState state, ItemStack tool) {
        Block block = state.getBlock();
        if (state.isIn(BlockTags.DIAMOND_ORES) || state.isIn(BlockTags.IRON_ORES) || state.isIn(BlockTags.GOLD_ORES)
                || state.isIn(BlockTags.COAL_ORES) || state.isIn(BlockTags.COPPER_ORES) || state.isIn(BlockTags.REDSTONE_ORES)
                || state.isIn(BlockTags.LAPIS_ORES) || state.isIn(BlockTags.EMERALD_ORES)
                || state.isOf(net.minecraft.block.Blocks.ANCIENT_DEBRIS) || state.isOf(net.minecraft.block.Blocks.NETHER_QUARTZ_ORE)
                || state.isOf(net.minecraft.block.Blocks.NETHER_GOLD_ORE)) {
            this.addProgressionStat(StatType.ORES_MINED, 1);
            if (this.progression.addSkillXp(SkillBranch.MINING, 6)) this.applySkillAttributes();
        }
        if (block instanceof CropBlock crop && crop.isMature(state)) {
            this.addProgressionStat(StatType.HARVEST_CROPS, 1);
            this.progression.addSkillXp(SkillBranch.GARDENING, 8);
            this.setCompanionHunger(this.companionHunger() + 1);
            this.applySkillAttributes();
        }
        this.refreshProgressTree();
    }

    // ---------------------------------------------------------------------------------------------
    // State accessors, equipment bridge, persistence
    // ---------------------------------------------------------------------------------------------

    public TetoMode mode() {
        return TetoMode.byOrdinal(this.dataTracker.get(MODE));
    }

    private void cancelActivities() {
        romance.response.cancel();
        coat.cancel();
        winterGames.cancel();
        routine.cancelHandoff();
        fireworks.cancel();
        surprise.cancel();
        newYear.cancel();
        aid.cancel();
        outing.cancel();
        support.interrupt();
        journey.cancelCelebration();
        longKiss.cancel();
        guard.cancel();
        kitchen.cancel();
        pastimes.cancel();
        outfit.cancel();
    }

    public void setMode(TetoMode mode) {
        routine.modeChanged();
        if (mode != TetoMode.FOLLOW) followClosely = false;
        this.dataTracker.set(MODE, mode.ordinal());
        if (mode == TetoMode.STAY) {
            cancelActivities();
            this.rest.cancelRoute();
            this.calledTicks = 0;
            this.regroupTicks = 0;
            if (!this.isFrightened() && !this.isEscapingFluid()) this.getNavigation().stop();
            if (this.getTarget() != null) super.setTarget(null);
        }
    }

    public TetoAction visualAction() {
        return TetoAction.byOrdinal(this.dataTracker.get(ACTION));
    }

    public int actionTicks() {
        return this.dataTracker.get(ACTION_TICKS);
    }

    public int actionTotalTicks() {
        return this.dataTracker.get(ACTION_TOTAL);
    }

    public boolean isBusyWithAction() {
        if (winterGames.busy() || surprise.busy() || fireworkScene()) return true;
        return bond.leaving() || journey.celebrating() || solitude.active() || longKiss.busy() || guard.busy() || kitchen.busy() || pastimes.busy() || pastimes.finishingDay()
                || solitude.celebrating() || support.busy() || routine.busy() || outing.busy() || aid.busy()
                || outfit.busy() || romance.celebrating() || busyPose();
    }

    boolean busyPose() { return actionTicks() > 0 && !visualAction().isWork() && !visualAction().isAmbient(); }
    public boolean wantsSpace() { return support.needsSpace(); }

    public void setVisualAction(TetoAction action, int ticks) {
        if (ticks <= 0) {
            this.clearVisualAction();
            return;
        }
        if (!action.isWork()) this.dataTracker.set(WORK_ITEM, ItemStack.EMPTY);
        this.dataTracker.set(ACTION, action.ordinal());
        this.dataTracker.set(ACTION_TICKS, ticks);
        this.dataTracker.set(ACTION_TOTAL, ticks);
    }

    public void clearVisualAction() {
        this.dataTracker.set(WORK_ITEM, ItemStack.EMPTY);
        this.dataTracker.set(ACTION, TetoAction.IDLE.ordinal());
        this.dataTracker.set(ACTION_TICKS, 0);
        this.dataTracker.set(ACTION_TOTAL, 0);
    }

    public TetoInventory tetoInventory() {
        return this.inventory;
    }

    public TetogotchiData progression() {
        return this.progression;
    }

    /** Synced through DataTracker so the inventory screen always shows the real hunger value. */
    public int companionHunger() {
        return this.dataTracker.get(HUNGER);
    }

    void setCompanionHunger(int value) {
        this.dataTracker.set(HUNGER, Math.clamp(value, 0, MAX_HUNGER));
    }

    @Override
    public ItemStack getEquippedStack(EquipmentSlot slot) {
        if (slot == EquipmentSlot.MAINHAND) {
            return this.inventory.getWeapon();
        }
        if (TetoInventory.isArmorSlot(slot)) {
            return this.inventory.getArmor(slot);
        }
        return super.getEquippedStack(slot);
    }

    @Override
    public void equipStack(EquipmentSlot slot, ItemStack stack) {
        if (slot == EquipmentSlot.MAINHAND) {
            ItemStack sanitized = stack.isEmpty() || TetoInventory.isHoldable(stack) ? stack : ItemStack.EMPTY;
            this.inventory.setWeapon(sanitized.copy());
            super.equipStack(slot, sanitized.copy());
            this.dataTracker.set(WEAPON_STACK, sanitized.copy());
            return;
        }
        if (TetoInventory.isArmorSlot(slot)) {
            ItemStack sanitized = this.canEquip(stack, slot) ? stack : ItemStack.EMPTY;
            this.inventory.setArmor(slot, sanitized);
            return;
        }
        super.equipStack(slot, stack);
    }

    @Override
    public ItemStack getMainHandStack() {
        return this.inventory.getWeapon();
    }

    @Override
    public ItemStack getWeaponStack() {
        return this.inventory.getWeapon();
    }

    @Override
    public boolean isInvulnerableTo(ServerWorld world, DamageSource damageSource) {
        if (this.isSleeping() && (damageSource.isIn(DamageTypeTags.IS_FALL) || damageSource.isIn(DamageTypeTags.IS_FREEZING)
                || damageSource.isIn(DamageTypeTags.IS_DROWNING) || damageSource.isOf(net.minecraft.entity.damage.DamageTypes.IN_WALL)
                || damageSource.isOf(net.minecraft.entity.damage.DamageTypes.FLY_INTO_WALL))) {
            return true;
        }
        return super.isInvulnerableTo(world, damageSource);
    }

    @Override
    protected void dropEquipment(ServerWorld world, DamageSource source, boolean causedByPlayer) {
        for (int slot = 0; slot < this.inventory.size(); slot++) {
            ItemStack stack = this.inventory.getStack(slot);
            if (!stack.isEmpty()) {
                if (!this.personalBook(stack)) this.dropStack(world, stack.copy());
                this.inventory.setStack(slot, ItemStack.EMPTY);
            }
        }
        this.dataTracker.set(WEAPON_STACK, ItemStack.EMPTY);
        super.equipStack(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        super.dropEquipment(world, source, causedByPlayer);
    }

    @Override
    protected void writeCustomData(WriteView view) {
        super.writeCustomData(view);
        this.penGoal.write(view);
        this.writeRespawnData(view);
        view.putString("TetoMode", this.mode().id());
        view.putBoolean("FollowClosely", followClosely);
        view.putInt("CompanionHunger", this.companionHunger());
        view.putInt("TetoHungerScale", 2);
        view.putInt("TetoJoy", this.joy);
        view.putInt("TetoSadness", this.sadness);
        view.putInt("TetoOffense", this.offense);
        view.putInt("TetoAnger", this.anger);
        view.putInt("TetoShyness", this.shyness);
        view.putInt("TetoDiabetesTicks", this.diabetesTicks);
        view.putInt("TetoRecentCookies", this.recentCookies);
        view.putInt("TetoSweetAge", Math.clamp(age - recentCookieAge, 0, COOKIE_WINDOW_TICKS + 1));
        view.putInt("TetoFatigue", this.fatigue);
        if (bedSleep) {
            view.putInt("TetoBedTicks", rest.slept);
            view.putBoolean("TetoNightSleep", nightSleeping);
            view.putBoolean("TetoHideSleep", autoSleeping);
        }
        view.putInt("TetoTiredTicks", this.tiredTicks);
        view.putInt("TetoBoostBudget", this.boostBudget);
        view.put("TetoProgression", NbtCompound.CODEC, this.progression.toNbt());
        for (int slot = 0; slot < this.inventory.size(); slot++) {
            ItemStack stack = this.inventory.getStack(slot);
            if (!stack.isEmpty()) {
                view.put("TetoInventory_" + slot, ItemStack.CODEC, stack);
            }
        }
    }

    /** Personal history only. Progression has its own registry key and inventory drops on death. */
    public void writeRespawnData(WriteView view) {
        this.home.write(view);
        this.rest.bedtime.write(view);
        this.romance.write(view);
        this.attention.write(view);
        personality.write(view);
        birthday.write(view);
        winterGames.write(view);
        fireworks.write(view);
        newYear.write(view);
        cold.write(view);
        coat.write(view);
        dream.write(view);
        support.write(view);
        routine.write(view);
        outing.write(view);
        aid.write(view);
        this.life.write(view);
        this.diary.write(view);
        this.kitchen.write(view);
        this.longKiss.write(view);
        this.care.write(view);
        this.guard.write(view);
        this.solitude.write(view);
        this.bond.write(view);
        this.journey.write(view);
        this.outfit.write(view);
        this.pastimes.write(view);
        this.dialogue.write(view);
        view.putInt("TetoOffendedTicks", this.offendedTicks);
        view.putInt("TetoAvoidTicks", this.avoidTicks);
        view.putBoolean("TetoAnswered", this.disputeStarted);
        view.putString("TetoPromise", this.promise);
        view.putInt("TetoPromiseAge", this.promiseAge);
        view.putString("TetoWish", this.wish);
        view.putInt("TetoWishAge", this.wishAge);
        view.putInt("TetoWishCooldown", this.wishCooldown);
        view.putString("TetoMemory", this.memory);
        view.putInt("TetoMemoryAge", this.memoryAge);
        view.putInt("TetoAffectionAge", this.affectionAge);
        view.putInt("TetoAwayTicks", this.awayTicks);
        view.putInt("TetoAttentionAsked", this.attentionAsked ? 1 : 0);
        view.putInt("TetoTogetherTicks", this.togetherTicks);
        view.putInt("TetoDaysTogether", this.daysTogether);
        view.putInt("TetoOfferingCooldown", this.offeringCooldown);
        view.putInt("TetoCurioCooldown", this.curioCooldown);
    }

    @Override
    protected void readCustomData(ReadView view) {
        super.readCustomData(view);
        this.penGoal.read(view);
        // Vanilla's MobEntity reader overwrites these flags from NBT; companions always stay persistent and can carry loot.
        this.setPersistent();
        this.setCanPickUpLoot(true);
        view.getOptionalString("TetoMode").ifPresent(loadedMode -> {
            for (TetoMode candidate : TetoMode.values()) {
                if (candidate.id().equals(loadedMode)) {
                    this.setMode(candidate);
                }
            }
        });
        followClosely = mode() == TetoMode.FOLLOW && view.getBoolean("FollowClosely", false);
        int rawHunger = view.getInt("CompanionHunger", START_HUNGER);
        // Older saves stored hunger on a 0..100 scale; migrate them onto the player-like 0..20 scale.
        int migratedHunger = view.getInt("TetoHungerScale", 1) >= 2 ? rawHunger
                : (rawHunger > MAX_HUNGER ? Math.round(rawHunger / 5.0F) : rawHunger);
        this.setCompanionHunger(MathHelper.clamp(migratedHunger, 0, MAX_HUNGER));
        view.read("TetoProgression", NbtCompound.CODEC).ifPresent(progressTag -> {
            TetogotchiData parsed = TetogotchiData.fromNbt(progressTag);
            this.progression.resetForLoad();
            for (SkillBranch branch : SkillBranch.values()) {
                this.progression.setSkillXp(branch, parsed.getXp(branch));
            }
            for (StatType type : StatType.values()) {
                this.progression.setStat(type, parsed.getStat(type));
            }
            parsed.completedNodes().forEach(this.progression::complete);
            parsed.readyNodes().forEach(this.progression::markReady);
            parsed.unlocks().forEach(this.progression::addUnlock);
        });
        this.joy = Math.clamp(view.getInt("TetoJoy", 0), 0, MAX_EMOTION);
        this.sadness = Math.clamp(view.getInt("TetoSadness", 0), 0, MAX_EMOTION);
        this.offense = Math.clamp(view.getInt("TetoOffense", 0), 0, MAX_EMOTION);
        this.anger = Math.clamp(view.getInt("TetoAnger", 0), 0, MAX_EMOTION);
        this.setShyness(view.getInt("TetoShyness", 0));
        this.diabetesTicks = Math.max(0, view.getInt("TetoDiabetesTicks", 0));
        this.recentCookieAge = age - Math.clamp(view.getInt("TetoSweetAge", COOKIE_WINDOW_TICKS + 1), 0, COOKIE_WINDOW_TICKS + 1);
        this.recentCookies = Math.clamp(view.getInt("TetoRecentCookies", 0), 0, COOKIE_DIABETES_THRESHOLD);
        this.fatigue = Math.clamp(view.getInt("TetoFatigue", 0), 0, 100);
        this.dataTracker.set(DIABETES_TICKS, this.diabetesTicks);
        this.tiredTicks = Math.max(0, view.getInt("TetoTiredTicks", 0));
        this.boostBudget = view.getInt("TetoBoostBudget", -1);
        for (int slot = 0; slot < this.inventory.size(); slot++) {
            int slotIndex = slot;
            view.read("TetoInventory_" + slotIndex, ItemStack.CODEC)
                    .ifPresent(stack -> this.inventory.setStack(slotIndex, stack));
        }
        super.equipStack(EquipmentSlot.MAINHAND, this.inventory.getWeapon().copy());
        this.dataTracker.set(WEAPON_STACK, this.inventory.getWeapon().copy());
        this.dataTracker.set(SONIC_TIER, this.progression.sonicTier());
        if (this.isSleeping()) {
            this.bedSleep = this.getSleepingPosition()
                    .map(pos -> this.getEntityWorld().getBlockState(pos).getBlock() instanceof BedBlock)
                    .orElse(false);
            this.setNoGravity(true);
        }
        this.nightSleeping = this.bedSleep && view.getBoolean("TetoNightSleep", true);
        this.autoSleeping = this.bedSleep && view.getBoolean("TetoHideSleep", false);
        this.rest.slept = this.bedSleep ? Math.clamp(view.getInt("TetoBedTicks", 0), 0, REST_REQUEST_TICKS) : 0;
        this.readRespawnData(view);
        this.applySkillAttributes();
    }

    public void readRespawnData(ReadView view) {
        this.home.read(view);
        this.rest.bedtime.read(view);
        this.romance.read(view);
        this.attention.read(view);
        personality.read(view);
        birthday.read(view);
        winterGames.read(view);
        fireworks.read(view);
        newYear.read(view);
        cold.read(view);
        coat.read(view);
        dream.read(view);
        support.read(view);
        routine.read(view);
        outing.read(view);
        aid.read(view);
        this.life.read(view);
        this.diary.read(view);
        this.kitchen.read(view);
        this.longKiss.read(view);
        this.care.read(view);
        this.guard.read(view);
        this.solitude.read(view);
        this.bond.read(view);
        this.journey.read(view);
        this.outfit.read(view);
        this.pastimes.read(view);
        this.dialogue.read(view);
        this.offendedTicks = Math.max(0, view.getInt("TetoOffendedTicks", 0));
        this.avoidTicks = Math.max(0, view.getInt("TetoAvoidTicks", 0));
        this.disputeStarted = view.getBoolean("TetoAnswered", false);
        this.promise = view.getOptionalString("TetoPromise").orElse("");
        this.promiseAge = Math.max(0, view.getInt("TetoPromiseAge", 0));
        this.wish = view.getOptionalString("TetoWish").orElse("");
        if (!Set.of("pet", "hug", "flower", "food", "kiss").contains(this.wish)) {
            this.wish = "";
        }
        this.wishAge = Math.max(0, view.getInt("TetoWishAge", 0));
        this.wishCooldown = Math.max(0, view.getInt("TetoWishCooldown", 1200));
        this.memory = view.getOptionalString("TetoMemory").orElse("");
        // Earlier saves stored the latest event without the timed Experience list.
        if (!this.memory.isEmpty() && !this.attention.canMention(this.memory)
                && !Set.of("favorite", "cured", "sweets", "dislike", "flower", "wedding", "hurt", "betrayed", "promise",
                        "heartbreak", "bashful", "neglect", "trip", "spoiled").contains(this.memory)) {
            this.memory = "";
        }
        this.memoryAge = Math.max(0, view.getInt("TetoMemoryAge", 0));
        this.affectionAge = Math.max(0, view.getInt("TetoAffectionAge", 0));
        this.awayTicks = Math.max(0, view.getInt("TetoAwayTicks", 0));
        this.attentionAsked = view.getInt("TetoAttentionAsked", 0) > 0;
        this.togetherTicks = Math.max(0, view.getInt("TetoTogetherTicks", 0));
        this.daysTogether = Math.max(0, view.getInt("TetoDaysTogether", 0));
        this.offeringCooldown = Math.max(0, view.getInt("TetoOfferingCooldown", 2400));
        this.curioCooldown = Math.max(0, view.getInt("TetoCurioCooldown", 300));
    }

    @Override
    public boolean canImmediatelyDespawn(double distanceSquared) {
        return false;
    }

    @Override
    public boolean cannotDespawn() {
        return true;
    }

    @Override
    public boolean isBreedingItem(ItemStack stack) {
        return false;
    }

    @Nullable
    @Override
    public PassiveEntity createChild(ServerWorld world, PassiveEntity entity) {
        return null;
    }

    /** Returns the bound owner UUID without requiring the owner entity to be loaded. */
    @Nullable
    public UUID getOwnerUuid() {
        LazyEntityReference<LivingEntity> reference = this.getOwnerReference();
        return reference == null ? null : reference.getUuid();
    }

    /** Rebinds the companion to an owner UUID (used when restoring or migrating a companion). */
    public void setOwnerUuid(@Nullable UUID uuid) {
        this.setOwner(uuid == null ? null : LazyEntityReference.<LivingEntity>ofUUID(uuid));
        if (uuid != null) {
            this.setTamed(true, false);
        }
    }

    @Override
    public void onDeath(DamageSource damageSource) {
        if (!this.getEntityWorld().isClient()) {
            UUID ownerUuid = this.getOwnerUuid();
            if (ownerUuid != null) {
                TetoCompanionManager.onCompanionDeath(this, ownerUuid);
            }
        }
        if (this.isSleeping()) {
            this.clearSleepingPosition();
        }
        this.stopBoost();
        super.onDeath(damageSource);
    }

    @Override
    public void onTrackedDataSet(TrackedData<?> data) {
        super.onTrackedDataSet(data);
        // Vanilla has just snapped us to the pillow. A queued movement packet would apply
        // that same displacement a second time in PositionInterpolator.tick().
        if (getEntityWorld() != null && getEntityWorld().isClient() && isSleeping() && getInterpolator() != null) {
            getInterpolator().clear();
            resetPosition();
        }
    }

    /** Operator command helper: changes the sonic unlock tier on the server and refreshes attributes. */
    public void adminSetSonicTier(int tier) {
        this.progression.setSonicTier(MathHelper.clamp(tier, 0, 2));
        this.dataTracker.set(SONIC_TIER, this.progression.sonicTier());
        this.applySkillAttributes();
        this.refreshProgressTree();
    }

    /** Operator command helper: adds skill XP through the normal clamp path. */
    public void adminAddSkillXp(SkillBranch branch, int amount) {
        this.progression.addSkillXp(branch, Math.max(0, amount));
        this.applySkillAttributes();
        this.refreshProgressTree();
    }

    /** Replaces the whole progression payload (used when a companion is restored after death). */
    public void applyProgressionData(TetogotchiData source) {
        for (SkillBranch branch : SkillBranch.values()) {
            this.progression.setSkillXp(branch, source.getXp(branch));
        }
        for (StatType type : StatType.values()) {
            this.progression.setStat(type, source.getStat(type));
        }
        for (String node : source.completedNodes()) {
            this.progression.complete(node);
        }
        for (String node : source.readyNodes()) {
            this.progression.markReady(node);
        }
        for (String unlock : source.unlocks()) {
            this.progression.addUnlock(unlock);
        }
        this.dataTracker.set(SONIC_TIER, this.progression.sonicTier());
        this.applySkillAttributes();
        this.refreshProgressTree();
    }

    /** True when this companion is bound to the given owner UUID. */
    public boolean isOwnerUuid(UUID uuid) {
        UUID owner = this.getOwnerUuid();
        return owner != null && owner.equals(uuid) && this.isTamed();
    }

    @Override
    public boolean isPersistent() {
        return true;
    }

    @Override
    public void checkDespawn() {
        // Companions are managed by TetoCompanionManager and never despawn on their own.
    }

    /** Sends progression and state snapshots to the owning player only. */
    public void syncToOwner(ServerPlayerEntity player) {
        if (!this.getEntityWorld().isClient() && this.isOwner(player)) {
            com.tetogotchi.network.TetogotchiNetworking.sendData(player, this);
            com.tetogotchi.network.TetogotchiNetworking.sendState(player, this);
        }
    }

    /** Opens the server-authoritative companion inventory menu. */
    public void openInventoryScreen(ServerPlayerEntity player) {
        if (!this.isOwner(player)) {
            player.sendMessage(Text.translatable("message.tetogotchi.not_owner").formatted(Formatting.RED), true);
            return;
        }
        if (this.isSleeping()) {
            player.sendMessage(Text.translatable("message.tetogotchi.sleeping").formatted(Formatting.GRAY), true);
            return;
        }
        this.playSound(SoundEvents.BLOCK_ENCHANTMENT_TABLE_USE, 0.5F, 1.5F);
        player.openHandledScreen(new com.tetogotchi.screen.TetoInventoryFactory(this));
    }

    @Override
    protected float getSoundVolume() {
        return 0.4F;
    }

    // ---------------------------------------------------------------------------------------------
    // Subsystem bridges (package-private access for the extracted helper classes)
    // ---------------------------------------------------------------------------------------------

    DataTracker tracker() {
        return this.dataTracker;
    }

    void superSetTarget(@Nullable LivingEntity target) {
        super.setTarget(target);
    }

    void superTravel(Vec3d movementInput) {
        super.travel(movementInput);
    }

    boolean superHandleFallDamage(double fallDistance, float damageMultiplier, DamageSource damageSource) {
        return super.handleFallDamage(fallDistance, damageMultiplier, damageSource);
    }

    void superEquipStack(EquipmentSlot slot, ItemStack stack) {
        super.equipStack(slot, stack);
    }

    void applyRotation(float yaw, float pitch) {
        this.setRotation(yaw, pitch);
    }
}

