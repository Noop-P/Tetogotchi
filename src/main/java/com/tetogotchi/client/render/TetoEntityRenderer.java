package com.tetogotchi.client.render;

import com.tetogotchi.Tetogotchi;
import com.tetogotchi.entity.TetoAction;
import com.tetogotchi.entity.TetoEntity;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.BipedEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.EquipmentModelData;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.state.CameraRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemDisplayContext;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Arm;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

/** Renders the procedural Teto model; textures are replaceable per {@code assets/tetogotchi/textures/entity/}. */
public class TetoEntityRenderer extends MobEntityRenderer<TetoEntity, TetoEntityRenderState, TetoEntityModel> {
    public static final Identifier TEXTURE = Tetogotchi.id("textures/entity/teto.png");
    public static final Identifier SONIC_TEXTURE = Tetogotchi.id("textures/entity/teto_sonic.png");
    private static final Identifier[] NORMAL = {TEXTURE, Tetogotchi.id("textures/entity/teto_half.png"),
            Tetogotchi.id("textures/entity/teto_closed.png")};
    private static final Identifier[] PINK = {Tetogotchi.id("textures/entity/teto_pink.png"),
            Tetogotchi.id("textures/entity/teto_pink_half.png"), Tetogotchi.id("textures/entity/teto_pink_closed.png")};
    private static final Identifier[] SONIC = {SONIC_TEXTURE, Tetogotchi.id("textures/entity/teto_sonic_half.png"),
            Tetogotchi.id("textures/entity/teto_sonic_closed.png")};
    private static final Identifier[] NORMAL_BLUSH = faces(NORMAL, "_blush.png");
    private static final Identifier[] PINK_BLUSH = faces(PINK, "_blush.png");
    private static final Identifier[] SONIC_BLUSH = faces(SONIC, "_blush.png");
    private static final Identifier[] NORMAL_SHY = faces(NORMAL, "_shy.png");
    private static final Identifier[] PINK_SHY = faces(PINK, "_shy.png");
    private static final Identifier[] SONIC_SHY = faces(SONIC, "_shy.png");
    private static final Identifier[] SURPRISED = faces(new Identifier[]{TEXTURE, PINK[0], SONIC_TEXTURE}, "_surprised.png");
    private static final Identifier[] NORMAL_TEARS = faces(NORMAL, "_tears.png");
    private static final Identifier[] PINK_TEARS = faces(PINK, "_tears.png");
    private static final Identifier[] SONIC_TEARS = faces(SONIC, "_tears.png");
    private static final Identifier[] NORMAL_SCARED = faces(NORMAL, "_scared.png");
    private static final Identifier[] PINK_SCARED = faces(PINK, "_scared.png");
    private static final Identifier[] SONIC_SCARED = faces(SONIC, "_scared.png");
    private static final Identifier[] NORMAL_COLD = faces(NORMAL, "_cold.png");
    private static final Identifier[] PINK_COLD = faces(PINK, "_cold.png");
    private static final Identifier[] SONIC_COLD = faces(SONIC, "_cold.png");
    public static final float BASE_SCALE = 0.9375F;

    private static Identifier[] faces(Identifier[] frames, String suffix) {
        return java.util.Arrays.stream(frames).map(id -> id.withPath(id.getPath().replace(".png", suffix)))
                .toArray(Identifier[]::new);
    }
    private static final Text SLEEPY_TEXT = Text.literal("Zzz").formatted(net.minecraft.util.Formatting.AQUA);
    private final java.util.Map<TetoEntity, TetoPoseAnimator.History> histories = new java.util.WeakHashMap<>();
    private final java.util.Map<TetoEntity, CapMotion> hats = new java.util.WeakHashMap<>();
    private record SpectatorChart(long seed, int tempo, com.tetogotchi.entity.RhythmGame game) {}
    private final java.util.Map<TetoEntity, SpectatorChart> spectatorCharts = new java.util.WeakHashMap<>();

    public TetoEntityRenderer(EntityRendererFactory.Context context) {
        super(context, new TetoEntityModel(context.getPart(TetogotchiModelLayers.TETO)), 0.5F);
        EquipmentModelData<PlayerEntityModel> armorModels = EquipmentModelData.mapToEntityModel(
                EntityModelLayers.PLAYER_EQUIPMENT, context.getEntityModels(), TetoArmorPoseModel::new);
        this.addFeature(new TetoHeldItemFeatureRenderer(this));
        this.addFeature(new TetoArmorFeatureRenderer(this, armorModels, context.getEquipmentRenderer()));
        this.addFeature(new SonicBoostFeatureRenderer(this));
        this.addFeature(new WinterClothes(this));
    }

    @Override
    public TetoEntityRenderState createRenderState() {
        return new TetoPoseAnimator.Frame();
    }

    static boolean showsWorkItem(TetoAction action, int total, int left) {
        return switch (action) {
            case SNOW_THROW -> total - left < 14;
            case SNOW_SCOOP -> left<=22 && left>9;
            case SNOW_RUN_THROW -> left>8;
            case RINK_SHOVEL, RINK_POUR, RINK_BUILD, LANTERN_WELCOME -> left > 1;
            case PACK_LUNCH -> total - left < 27;
            case BOUQUET, FISH_CAST, FISH_WAIT, FISH_REEL, FISH_MISS, TEND_FLOWER, PICNIC -> true;
            case SIP_TEA, FEED_SPOON, COOL_CLOTH, SHARE_COCOA -> left > 2;
            case PICK_SOUVENIR -> total - left >= Math.round(total * action.contact());
            case TAKE_FLOWERS -> total - left >= 13;
            case BIRTHDAY_CAKE, TRIM_TREE, NEW_YEAR_GIFT -> total - left < Math.round(total * action.contact());
            case SHARE_MEAL -> total != 42 || total - left < Math.round(total * action.contact());
            default -> action.isWork();
        };
    }

    @Override
    public void updateRenderState(TetoEntity entity, TetoEntityRenderState state, float tickProgress) {
        super.updateRenderState(entity, state, tickProgress);
        state.breathId = entity.getId();
        BipedEntityRenderer.updateBipedRenderState(entity, state, tickProgress, this.itemModelResolver);
        state.rightArmPose = entity.getStackInArm(Arm.RIGHT).isEmpty() ? BipedEntityModel.ArmPose.EMPTY : BipedEntityModel.ArmPose.ITEM;
        state.leftArmPose = entity.getStackInArm(Arm.LEFT).isEmpty() ? BipedEntityModel.ArmPose.EMPTY : BipedEntityModel.ArmPose.ITEM;

        state.boosting = entity.isBoosting();
        state.pink = entity.isPink();
        state.rackRemaining = entity.fireworkRack();
        state.fuseHand = entity.fuseHand();
        state.speech = com.tetogotchi.client.CountdownMouth.opening(entity);
        state.burnHand = entity.burnHand();
        state.fireworkScene = entity.fireworkScene();
        boolean launching = state.fireworkScene || entity.visualAction() == TetoAction.FIREWORK_KISS;
        state.partyHat = entity.partyHat() && !launching;
        state.winter = launching ? entity.fireworkCoat() : com.tetogotchi.client.WinterEffects.snowy() && !entity.isBoosting();
        state.coatLent = entity.coatLent();
        state.festiveCap = state.winter && com.tetogotchi.client.WinterEffects.festiveCap();
        state.capMotion = state.festiveCap ? hats.computeIfAbsent(entity, ignored -> new CapMotion()) : null;
        state.capPosition = state.festiveCap ? entity.getLerpedPos(tickProgress) : null;
        state.diaryBlush = !entity.isSleeping() && entity.diaryBlush();
        state.coldAppearance = entity.coldAppearance();
        state.sleepy = entity.isSleepy() || state.coldAppearance != 0;
        state.dreamTicks = entity.dreamTicks();
        state.embraceSide = 0;
        if (entity.isSleeping() && entity.sleepPartner() != 0 && entity.getOwner() instanceof net.minecraft.entity.player.PlayerEntity owner
                && owner.getId() == entity.sleepPartner() && owner.isSleeping()) {
            state.embraceSide = SleepEmbrace.side(entity, owner);
        }
        state.boostTier = entity.boostTier();
        int boostTotal = entity.boostTotalTicks();
        int boostLeft = entity.boostTicks();
        state.boostTotal = boostTotal;
        state.boostProgress = Math.max(0.0F, boostLeft - tickProgress);
        state.boostElapsed = Math.max(0.0F, boostTotal - boostLeft + tickProgress);
        int actionTotal = entity.actionTotalTicks();
        int actionLeft = entity.actionTicks();
        state.action = actionLeft > 0 ? entity.visualAction() : TetoAction.IDLE;
        state.standingOnSkates = com.tetogotchi.entity.WinterGames.followingSkater(entity)
                && entity.getVelocity().horizontalLengthSquared()<.0004;
        state.treeHeight = 0;
        boolean faceOwner = switch (state.action) {
            case NEW_YEAR_GIFT, PACK_LUNCH, LANTERN_WELCOME, SHARE_COCOA, SNOW_THROW, SNOW_SCOOP, SNOW_RUN_THROW, SNOW_DODGE,
                    BURN_WASH, BURN_WRAP, BURN_CHEER, LEND_COAT, RETURN_COAT -> true;
            default -> false;
        };
        if (state.action == TetoAction.TRIM_TREE || faceOwner && entity.getOwner() != null) {
            var focus = state.action == TetoAction.TRIM_TREE ? net.minecraft.util.math.Vec3d.ofBottomCenter(entity.trimTarget())
                    : entity.getOwner().getLerpedPos(tickProgress);
            var delta = focus.subtract(entity.getLerpedPos(tickProgress));
            float turn = TetoPoseAnimator.smooth((actionTotal - actionLeft + tickProgress) / 13F);
            if (state.action==TetoAction.BURN_WRAP && state.fireworkScene) turn *= TetoPoseAnimator.smooth((actionLeft-tickProgress)/13F);
            if (state.action.isWinterActivity()) turn *= TetoPoseAnimator.smooth((actionLeft - tickProgress) / 8F);
            state.treeHeight = MathHelper.clamp((float) delta.y, 0, 1);
            state.bodyYaw = MathHelper.lerpAngleDegrees(turn, state.bodyYaw, (float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
            state.relativeHeadYaw *= 1 - turn;
            state.pitch *= 1 - turn;
            state.handSwingProgress = state.limbSwingAmplitude = 0;
        }
        if (state.fireworkScene && !faceOwner) {
            float turn = state.action == TetoAction.LIGHT_FIREWORKS
                    ? TetoPoseAnimator.smooth((actionTotal - actionLeft + tickProgress) / 12F) : 1;
            state.bodyYaw = MathHelper.lerpAngleDegrees(turn, state.bodyYaw, entity.fireworkYaw());
            state.relativeHeadYaw = state.pitch = state.handSwingProgress = state.limbSwingAmplitude = 0;
        }
        if (state.fireworkScene) {
            if (state.action==TetoAction.BURN_RETURN && entity.getOwner()!=null) {
                state.handDelta=entity.getOwner().getLerpedPos(tickProgress).subtract(entity.getLerpedPos(tickProgress));
            } else state.handDelta=null;
            var rack = entity.fireworkPad().subtract(entity.getLerpedPos(tickProgress));
            double yaw = Math.toRadians(state.bodyYaw);
            state.rackX = (float)(rack.x*Math.cos(yaw)+rack.z*Math.sin(yaw))/BASE_SCALE;
            state.rackY = (float)-rack.y/BASE_SCALE;
            state.rackZ = (float)(rack.x*Math.sin(yaw)-rack.z*Math.cos(yaw))/BASE_SCALE;
            state.rackTurn = entity.fireworkYaw() - state.bodyYaw;
        }
        boolean paired = switch (state.action) {
            case RECEIVE_KISS, GAMES_KISS, FIREWORK_KISS, LONG_KISS, REUNION_KISS, MAKE_UP_KISS, MAKE_UP_HUG, GOODNIGHT_CHEEK, GOODNIGHT_LIPS, BACK_HUG,
                    WALTZ, QUICK_STEP, SLOW_SWAY, UNDERARM_TURN, DANCE_KISS,
                    FIX_HELMET, PICNIC_KISS, CONSOLE_HUG, TOUCH_SHOULDER -> true;
            default -> false;
        };
        if (paired && entity.getOwner() instanceof net.minecraft.entity.player.PlayerEntity partner) {
            var delta = partner.getLerpedPos(tickProgress).subtract(entity.getLerpedPos(tickProgress));
            state.partnerDistance = (float) delta.horizontalLength();
            if (state.action == TetoAction.REUNION_KISS || state.action == TetoAction.RECEIVE_KISS) {
                state.reunionHeight = ReunionKiss.height(partner, delta.y);
                float elapsed = actionTotal - actionLeft + tickProgress;
                float turn = state.action == TetoAction.RECEIVE_KISS ? TetoPoseAnimator.window(elapsed, 0, 5, 20, 25)
                        : TetoPoseAnimator.window(elapsed, 0, 12, 91, ReunionKiss.TICKS);
                state.bodyYaw = MathHelper.lerpAngleDegrees(turn, state.bodyYaw, (float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
                state.relativeHeadYaw *= 1 - turn;
                state.pitch *= 1 - turn;
                state.handSwingProgress *= 1 - turn;
                state.limbSwingAmplitude *= 1 - turn;
            } else if (state.action == TetoAction.GAMES_KISS || state.action == TetoAction.FIREWORK_KISS || state.action.isPairDance()) {
                state.bodyYaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
                state.relativeHeadYaw = 0;
                state.pitch = 0;
                state.handSwingProgress = 0;
                state.limbSwingAmplitude = 0;
            }
            if (state.action == TetoAction.TOUCH_SHOULDER && state instanceof TetoPoseAnimator.Frame frame) {
                double yaw = Math.toRadians(state.bodyYaw);
                double side = delta.x * Math.cos(yaw) + delta.z * Math.sin(yaw);
                double forward = delta.z * Math.cos(yaw) - delta.x * Math.sin(yaw);
                frame.shoulderAngle = (float) Math.atan2(-side, Math.max(.01, forward));
            }
        } else {
            state.partnerDistance = 1.25F;
            state.reunionHeight = 0;
        }
        if (entity.rhythmTempo() != 0 && state.action == TetoAction.IDLE) state.action = TetoAction.RHYTHM_READY;
        if (state.action == TetoAction.ANGRY || state.action == TetoAction.KISS || state.action == TetoAction.HUG
                || state.action.isGesture() && state.action != TetoAction.CUT && state.action != TetoAction.GUARDIAN) {
            state.rightHandItem = state.leftHandItem = ItemStack.EMPTY;
            state.leftHandItemState.clear();
            state.rightHandItemState.clear();
            state.rightArmPose = state.leftArmPose = BipedEntityModel.ArmPose.EMPTY;
        }
        if (showsWorkItem(state.action, actionTotal, actionLeft)) {
            state.rightHandItem = entity.workItem();
            // A consumed gift may arrive as a visual action without a synchronized stack.
            if (state.rightHandItem.isEmpty()) {
                state.rightHandItem = switch (state.action) {
                    case TAKE_FLOWERS -> new ItemStack(net.minecraft.item.Items.POPPY);
                    case FISH_CAST, FISH_WAIT, FISH_REEL, FISH_MISS -> new ItemStack(net.minecraft.item.Items.FISHING_ROD);
                    default -> ItemStack.EMPTY;
                };
            }
            state.leftHandItem = ItemStack.EMPTY;
            state.leftHandItemState.clear();
            this.itemModelResolver.updateForLivingEntity(state.rightHandItemState, state.rightHandItem,
                    ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, entity);
            state.rightArmPose = state.rightHandItem.isEmpty() || state.action == TetoAction.TAKE_FLOWERS
                    || state.action.isDailyGesture() || state.action.isWinterActivity()
                    ? BipedEntityModel.ArmPose.EMPTY : BipedEntityModel.ArmPose.ITEM;
            state.leftArmPose = BipedEntityModel.ArmPose.EMPTY;
            if (state.action == TetoAction.WRITE_DIARY || state.action == TetoAction.SKETCH) {
                state.leftHandItem = new ItemStack(state.action == TetoAction.SKETCH
                        ? net.minecraft.item.Items.PAPER : net.minecraft.item.Items.BOOK);
                this.itemModelResolver.updateForLivingEntity(state.leftHandItemState, state.leftHandItem,
                        ItemDisplayContext.THIRD_PERSON_LEFT_HAND, entity);
                state.leftArmPose = BipedEntityModel.ArmPose.ITEM;
            }
        }
        state.actionProgress = actionTotal > 0 && actionLeft > 0
                ? MathHelper.clamp((actionTotal - actionLeft + tickProgress) / actionTotal, 0.0F, 1.0F)
                : 0.0F;
        state.sleepAnimation.setRunning(entity.isSleeping(), entity.age);
        if (state instanceof TetoPoseAnimator.Frame frame) {
            histories.computeIfAbsent(entity, e -> new TetoPoseAnimator.History())
                    .prepare(frame, entity.age, tickProgress, actionTotal, actionLeft);
        }
        var client = net.minecraft.client.MinecraftClient.getInstance();
        state.chart = null;
        if (state.action.isRhythm() && client.currentScreen instanceof com.tetogotchi.client.screen.RhythmScreen screen
                && client.player != null && entity.isOwner(client.player)) {
            state.chart = screen.chart();
            state.chartMillis = screen.elapsedMillis();
        } else if (state.action.isRhythm() && entity.rhythmTempo() != 0) {
            int tempo = entity.rhythmTempo();
            var chart = spectatorCharts.get(entity);
            if (chart == null || chart.seed() != entity.rhythmSeed() || chart.tempo() != tempo) {
                chart = new SpectatorChart(entity.rhythmSeed(), tempo,
                        new com.tetogotchi.entity.RhythmGame(entity.rhythmSeed(), tempo / 10, 1500, tempo % 10));
                spectatorCharts.put(entity, chart);
            }
            state.chart = chart.game();
            state.chartMillis = entity.getEntityWorld().getTime() * 50 + Math.round(tickProgress * 50)
                    - entity.rhythmStart() + 1500;
        } else spectatorCharts.remove(entity);
        state.eyelids = TetoBlink.frame(entity.getId(), entity.age + tickProgress, entity.isSleeping(), state.sleepy,
                state.action, state.actionProgress);
        state.idleAnimation.setRunning(!entity.isSleeping() && !entity.isBoosting() && !entity.isBusyWithAction(), entity.age);
        state.walkAnimation.setRunning(entity.limbAnimator.getSpeed() > 0.05F && !entity.isBoosting() && !entity.isSleeping(), entity.age);
        state.runAnimation.setRunning(entity.limbAnimator.getSpeed() > 0.22F && !entity.isBoosting(), entity.age);
        state.attackAnimation.setRunning(entity.handSwinging, entity.age);
        state.petAnimation.setRunning(entity.visualAction() == TetoAction.PET && entity.isBusyWithAction(), entity.age);
        state.feedAnimation.setRunning(entity.visualAction() == TetoAction.FEED && entity.isBusyWithAction(), entity.age);
        state.sonicAnimation.setRunning(entity.isBoosting() && entity.boostTier() < 2, entity.age);
        state.sonicTier2Animation.setRunning(entity.isBoosting() && entity.boostTier() >= 2, entity.age);
        state.kissAnimation.setRunning(entity.visualAction() == TetoAction.KISS && entity.isBusyWithAction(), entity.age);
        state.hugAnimation.setRunning(entity.visualAction() == TetoAction.HUG && entity.isBusyWithAction(), entity.age);
        state.meltAnimation.setRunning(entity.visualAction() == TetoAction.MELT && entity.isBusyWithAction(), entity.age);
        state.weddingAnimation.setRunning(entity.visualAction() == TetoAction.WEDDING && entity.isBusyWithAction(), entity.age);
        state.restAnimation.setRunning(entity.visualAction() == TetoAction.REST && entity.isBusyWithAction(), entity.age);
        state.angryAnimation.setRunning(entity.visualAction() == TetoAction.ANGRY && entity.isBusyWithAction(), entity.age);
    }

    @Override
    public Identifier getTexture(TetoEntityRenderState state) {
        return faceTexture(state);
    }

    static Identifier faceTexture(TetoEntityRenderState state) {
        if (state.action == TetoAction.SCARED || state.action == TetoAction.TOUCH_SHOULDER)
            return (state.boosting ? SONIC_SCARED : state.pink ? PINK_SCARED : NORMAL_SCARED)[state.eyelids];
        if (state.action == TetoAction.CRY || state.action == TetoAction.BURN_FLINCH || state.action == TetoAction.HAPPY_TEARS
                && state.actionProgress >= .18F && state.actionProgress < .85F)
            return (state.boosting ? SONIC_TEARS : state.pink ? PINK_TEARS : NORMAL_TEARS)[state.eyelids];
        if (state.action == TetoAction.RECEIVE_KISS && state.actionProgress >= state.action.contact())
            return SURPRISED[state.boosting ? 2 : state.pink ? 1 : 0];
        if (state.action == TetoAction.BASHFUL
                || state.action == TetoAction.REUNION_KISS && ReunionKiss.blushing(state.actionProgress))
            return (state.boosting ? SONIC_SHY : state.pink ? PINK_SHY : NORMAL_SHY)[state.eyelids];
        if (state.action == TetoAction.ANGRY || state.diaryBlush && state.action != TetoAction.RECEIVE_KISS)
            return (state.boosting ? SONIC_BLUSH : state.pink ? PINK_BLUSH : NORMAL_BLUSH)[state.eyelids];
        if (state.coldAppearance != 0) return (state.boosting ? SONIC_COLD : state.pink ? PINK_COLD : NORMAL_COLD)[state.eyelids];
        return (state.boosting ? SONIC : state.pink ? PINK : NORMAL)[state.eyelids];
    }

    @Override
    public void render(TetoEntityRenderState state, MatrixStack matrices, OrderedRenderCommandQueue queue,
                       CameraRenderState cameraState) {
        BreathPose.begin(state, matrices);
        super.render(state, matrices, queue, cameraState);
    }

    @Override
    protected void scale(TetoEntityRenderState state, MatrixStack matrices) {
        matrices.scale(BASE_SCALE, BASE_SCALE, BASE_SCALE);
    }

    @Override
    protected void renderLabelIfPresent(TetoEntityRenderState state, MatrixStack matrices, OrderedRenderCommandQueue queue,
                                        CameraRenderState cameraState) {
        super.renderLabelIfPresent(state, matrices, queue, cameraState);
        if (state.sleepy && state.nameLabelPos != null) {
            queue.submitLabel(matrices, state.nameLabelPos.add(0.0D, 0.32D, 0.0D), 0, SLEEPY_TEXT, false,
                    state.light, state.squaredDistanceToCamera, cameraState);
        }
    }
}
