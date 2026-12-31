package com.tetogotchi.entity;

import com.tetogotchi.Tetogotchi;
import com.tetogotchi.TetogotchiConfig;
import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.PlayerInput;
import org.jetbrains.annotations.Nullable;

/**
 * Travel subsystem: mounting, flight, sonic boost, tiredness and boosted movement physics.
 * Server-side subsystem extracted from {@link TetoEntity}; all state lives on the entity.
 */
final class TetoTravel {
    private int nextProtest, tiredRequests;
    private final TetoEntity teto;
    private int lastRefusal = -200;
    private double boostDistanceCarry;
    private int refusals;

    TetoTravel(TetoEntity teto) {
        this.teto = teto;
    }

    boolean canAddPassenger(Entity passenger) {
        if (!(passenger instanceof PlayerEntity player) || !teto.isAlive() || teto.isSleeping() || teto.isBoosting()
                || teto.isOffended() || teto.isResting()) {
            return false;
        }
        return teto.getPassengerList().isEmpty() && teto.isOwner(player)
                && teto.progression.getLevel(SkillBranch.FRIENDSHIP) >= 3;
    }

    /**
     * Server-authoritative mount used by sneak + empty-hand click and by the mount keybind.
     * Vanilla's own {@code startRiding(entity, false, ...)} refuses sneaking players, so the
     * ownership/state checks above are performed explicitly and riding is forced afterwards.
     */
    boolean mountPlayer(ServerPlayerEntity player) {
        if (!teto.isOwner(player) || player.getVehicle() != null || player.isSpectator() || !player.isAlive()
                || !teto.isAlive() || player.getEntityWorld() != teto.getEntityWorld()) return false;
        if (teto.progression.getLevel(SkillBranch.FRIENDSHIP) < 3) {
            int gap = teto.age - lastRefusal;
            if (gap < 3) return false;
            if (gap > 100) refusals = 0;
            lastRefusal = teto.age;
            if (++refusals == 3) {
                teto.addEmotion(-4, 0, 6, 24);
                if (!teto.isSleeping() && !teto.isResting()) teto.setVisualAction(TetoAction.ANGRY, 45);
            }
            player.sendMessage(Text.translatable(refusals >= 3 ? "message.tetogotchi.ride_angry" : "message.tetogotchi.ride_locked")
                    .formatted(refusals >= 3 ? Formatting.RED : Formatting.GRAY), true);
            return false;
        }
        if (!teto.canAddPassenger(player)) return false;
        teto.prevJumpHeld = teto.doubleJumpAvailable = false;
        teto.hyperChargeTicks = 0;
        teto.getNavigation().stop();
        teto.calledTicks = 0;
        teto.restTicks = 0;
        if (teto.getTarget() != null) {
            teto.superSetTarget(null);
        }
        if (!player.startRiding(teto, true, true)) {
            return false;
        }
        teto.playSound(SoundEvents.ITEM_ARMOR_EQUIP_GENERIC.value(), 0.6F, 1.3F);
        player.sendMessage(Text.translatable("message.tetogotchi.mounted").formatted(Formatting.GOLD), true);
        return true;
    }

    LivingEntity getControllingPassenger() {
        if (teto.getPassengerList().isEmpty()) {
            return null;
        }
        return teto.getPassengerList().getFirst() instanceof PlayerEntity player ? player : null;
    }

    void tickControlled(PlayerEntity controllingPlayer, Vec3d movementInput) {
        // While riding, Teto always turns together with the rider's camera (yaw and pitch).
        teto.applyRotation(controllingPlayer.getYaw(), MathHelper.clamp(controllingPlayer.getPitch(), -45.0F, 45.0F));
        teto.lastYaw = teto.getYaw();
        teto.setBodyYaw(teto.getYaw());
        teto.setHeadYaw(teto.getYaw());
        if (!teto.isBoosting() && !teto.isFlightMode()) {
            teto.tickMountJumps(controllingPlayer);
        } else {
            teto.prevJumpHeld = false;
            teto.hyperChargeTicks = 0;
        }
    }

    Vec3d getControlledMovementInput(PlayerEntity controllingPlayer, Vec3d movementInput) {
        TetogotchiConfig config = TetogotchiConfig.get();
        if (teto.isBoosting()) {
            double control = config.sonicControlMultiplier;
            return new Vec3d(movementInput.x * 0.25D * control, 0.0D, Math.max(movementInput.z, 0.15D));
        }
        float control = (float) config.sonicControlMultiplier;
        float sideways = controllingPlayer.sidewaysSpeed * 0.5F * control;
        float forward = controllingPlayer.forwardSpeed * control;
        if (forward <= 0.0F) {
            forward *= 0.25F;
        }
        if (teto.isTired()) {
            forward *= 0.7F;
        }
        return new Vec3d(sideways, 0.0D, forward);
    }

    float getSaddledSpeed(PlayerEntity controllingPlayer) {
        TetogotchiConfig config = TetogotchiConfig.get();
        if (teto.isBoosting()) {
            return (float) Math.min(config.speedForTier(teto.tier()), config.absoluteMaxBoostBlocksPerTick);
        }
        return (float) teto.getAttributeValue(EntityAttributes.MOVEMENT_SPEED);
    }

    /** Mounted jumps: tap for a normal jump, press again in the air for a double jump, hold for a hyper jump. */
    void tickMountJumps(PlayerEntity controllingPlayer) {
        if (!(controllingPlayer instanceof ServerPlayerEntity rider)) {
            return;
        }
        TetogotchiConfig config = TetogotchiConfig.get();
        PlayerInput input = rider.getPlayerInput();
        boolean jumpHeld = input.jump();
        boolean onGround = teto.isOnGround();
        if (onGround) {
            teto.doubleJumpAvailable = teto.progression.hasDoubleJump();
        }
        if (jumpHeld && !teto.prevJumpHeld && onGround && !teto.progression.hasHyperJump()) {
            teto.mountJump(config.mountJumpVelocity, true);
        } else if (!jumpHeld && teto.prevJumpHeld && teto.hyperChargeTicks > 0) {
            // Released before the hyper jump finished charging: perform a regular jump instead.
            teto.hyperChargeTicks = 0;
            if (onGround) {
                teto.mountJump(config.mountJumpVelocity, true);
            }
        }
        if (jumpHeld && onGround && teto.progression.hasHyperJump() && (!teto.prevJumpHeld || teto.hyperChargeTicks > 0)) {
            teto.hyperChargeTicks++;
            if (teto.hyperChargeTicks >= config.hyperJumpChargeTicks) {
                teto.hyperChargeTicks = 0;
                teto.doubleJumpAvailable = false;
                teto.mountJump(config.hyperJumpVelocity, false);
                teto.addProgressionStat(StatType.HYPER_JUMPS, 1);
                teto.progression.addSkillXp(SkillBranch.SONIC, 8);
                teto.playSound(SoundEvents.ENTITY_WARDEN_SONIC_BOOM, 0.6F, 1.6F);
                if (teto.getEntityWorld() instanceof ServerWorld world) {
                    world.spawnParticles(ParticleTypes.GUST, teto.getX(), teto.getY() + 0.2D, teto.getZ(),
                            8, 0.3D, 0.1D, 0.3D, 0.02D);
                }
                teto.refreshProgressTree();
            }
        } else if (!jumpHeld || !onGround) {
            teto.hyperChargeTicks = 0;
        }
        if (jumpHeld && !teto.prevJumpHeld && !onGround && teto.doubleJumpAvailable && teto.progression.hasDoubleJump()) {
            teto.doubleJumpAvailable = false;
            teto.fallDistance = 0.0F;
            teto.mountJump(config.doubleJumpVelocity, false);
            teto.addProgressionStat(StatType.DOUBLE_JUMPS, 1);
            teto.progression.addSkillXp(SkillBranch.SONIC, 5);
            teto.playSound(SoundEvents.ENTITY_BREEZE_WIND_BURST.value(), 0.7F, 1.6F);
            if (teto.getEntityWorld() instanceof ServerWorld world) {
                world.spawnParticles(ParticleTypes.CLOUD, teto.getX(), teto.getY(), teto.getZ(),
                        6, 0.2D, 0.1D, 0.2D, 0.02D);
            }
            teto.refreshProgressTree();
        }
        teto.prevJumpHeld = jumpHeld;
    }

    void mountJump(double velocityY, boolean regular) {
        Vec3d velocity = teto.getVelocity();
        teto.setVelocity(velocity.x, velocityY, velocity.z);
        // travelControlled resets server velocity for a client-driven vehicle before the tracker runs.
        if (teto.getControllingPassenger() instanceof ServerPlayerEntity rider && rider.networkHandler != null) {
            rider.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(teto));
        }
        teto.fallDistance = 0.0F;
        if (regular) {
            teto.addProgressionStat(StatType.MOUNT_JUMPS, 1);
            teto.progression.addSkillXp(SkillBranch.SONIC, 3);
            teto.refreshProgressTree();
        }
    }

    /** Toggles the unlocked Sonic flight mode while the rider is mounted (key X by default). */
    void toggleFlight(ServerPlayerEntity player) {
        if (!teto.isOwner(player) || !teto.isAlive() || teto.isSleeping()) {
            return;
        }
        if (!teto.progression.hasFlight()) {
            player.sendMessage(Text.translatable("message.tetogotchi.flight_locked").formatted(Formatting.GRAY), true);
            return;
        }
        if (!TetogotchiConfig.get().allowSonicFlight) {
            player.sendMessage(Text.translatable("message.tetogotchi.flight_disabled_config").formatted(Formatting.GRAY), true);
            return;
        }
        if (!teto.flightMode && player.getVehicle() != teto) {
            player.sendMessage(Text.translatable("message.tetogotchi.need_ride").formatted(Formatting.GRAY), true);
            return;
        }
        teto.flightMode = !teto.flightMode;
        teto.tracker().set(TetoEntity.FLYING, teto.flightMode);
        teto.prevJumpHeld = false;
        teto.hyperChargeTicks = 0;
        if (teto.flightMode) {
            teto.stopBoost();
            teto.setVelocity(Vec3d.ZERO);
            teto.setNoGravity(true);
            player.sendMessage(Text.translatable("message.tetogotchi.flight_enabled").formatted(Formatting.AQUA), true);
        } else {
            teto.setNoGravity(false);
            player.sendMessage(Text.translatable("message.tetogotchi.flight_disabled").formatted(Formatting.GRAY), true);
        }
        teto.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.6F, teto.flightMode ? 1.6F : 1.2F);
        teto.syncToOwner(player);
    }

    void stopFlight() {
        if (!teto.flightMode) {
            return;
        }
        teto.flightMode = false;
        teto.tracker().set(TetoEntity.FLYING, false);
        teto.prevJumpHeld = false;
        teto.hyperChargeTicks = 0;
        if (!teto.isBoosting()) {
            teto.setNoGravity(false);
        }
    }

    /** Called by the client-side booster payload handler after ownership has been validated. */
    void tryActivateBooster(ServerPlayerEntity player) {
        if (!teto.isAlive() || teto.isSleeping() || !teto.isOwner(player) || player.getVehicle() != teto
                || teto.isOffended() || teto.isResting()) {
            return;
        }
        if (teto.getControllingPassenger() != player) {
            return;
        }
        int tier = teto.progression.sonicTier();
        if (tier <= 0) {
            player.sendMessage(Text.translatable("message.tetogotchi.sonic_locked").formatted(Formatting.GRAY), true);
            return;
        }
        TetogotchiConfig config = TetogotchiConfig.get();
        if (teto.boostBudget < 0) {
            teto.boostBudget = config.sonicMaxBoostTicks;
        }
        if (teto.tiredTicks > 0) {
            if (teto.age >= nextProtest) {
                nextProtest = teto.age + 30;
                boolean repeated = ++tiredRequests >= 2;
                teto.addEmotion(repeated ? -10 : -3, 2, repeated ? 10 : 3, repeated ? 21 : 6);
                String line = repeated ? "boost_forced" : "boost_rest";
                teto.sayChat(line);
                teto.diary.exchange("push_boost", "chat.tetogotchi." + line);
                if (repeated) teto.dismountRequestTicks = 1;
            }
            player.sendMessage(Text.translatable("message.tetogotchi.sonic_tired").formatted(Formatting.GRAY), true);
            return;
        }
        if (teto.boostBudget <= 0) {
            player.sendMessage(Text.translatable("message.tetogotchi.sonic_tired").formatted(Formatting.GRAY), true);
            teto.startTiredness(player);
            return;
        }
        if (teto.boostCooldown > 0) {
            player.sendMessage(Text.translatable("message.tetogotchi.sonic_cooldown", (teto.boostCooldown + 19) / 20).formatted(Formatting.GRAY), true);
            return;
        }
        if (!(teto.getEntityWorld() instanceof ServerWorld serverWorld)) {
            return;
        }
        BlockPos pos = teto.getBlockPos();
        if (!serverWorld.getChunkManager().isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
            player.sendMessage(Text.translatable("message.tetogotchi.sonic_unloaded").formatted(Formatting.RED), true);
            return;
        }
        if (teto.flightMode) {
            teto.stopFlight();
        }
        Vec3d direction = Vec3d.fromPolar(0.0F, teto.getYaw()).normalize();
        if (teto.getControllingPassenger() instanceof PlayerEntity rider) {
            Vec3d look = rider.getRotationVector();
            double horizontal = Math.sqrt(look.x * look.x + look.z * look.z);
            if (horizontal > 0.01D) {
                direction = new Vec3d(look.x, MathHelper.clamp(look.y, -0.55D, 0.55D), look.z).normalize();
            }
        }
        double speed = config.speedForTier(tier);
        if (!Double.isFinite(speed) || speed <= 0.0D || !Double.isFinite(direction.x) || !Double.isFinite(direction.y) || !Double.isFinite(direction.z)) {
            return;
        }
        int duration = Math.min(config.durationForTier(tier), teto.boostBudget);
        if (duration <= 0) {
            player.sendMessage(Text.translatable("message.tetogotchi.sonic_tired").formatted(Formatting.GRAY), true);
            return;
        }
        teto.setYaw((float) (MathHelper.atan2(direction.z, direction.x) * 180.0F / Math.PI) - 90.0F);
        teto.setPitch((float) (-Math.asin(MathHelper.clamp(direction.y, -1.0D, 1.0D)) * 180.0F / Math.PI));
        teto.setVelocity(direction.multiply(speed));
        teto.velocityDirty = true;
        teto.tracker().set(TetoEntity.BOOST_TICKS, duration);
        teto.tracker().set(TetoEntity.BOOST_TOTAL, duration);
        teto.tracker().set(TetoEntity.BOOST_TIER, tier);
        teto.boostCooldown = config.cooldownForTier(tier);
        teto.tracker().set(TetoEntity.BOOST_COOLDOWN, teto.boostCooldown);

        teto.addProgressionStat(StatType.SONIC_BOOSTS, 1);
        teto.progression.addSkillXp(SkillBranch.SONIC, tier >= 2 ? 20 : 12);
        teto.addEmotion(6, -2, 0, 0);

        serverWorld.spawnParticles(tier >= 2 ? ParticleTypes.SONIC_BOOM : ParticleTypes.GUST,
                teto.getX() + direction.x, teto.getY() + 1.1D, teto.getZ() + direction.z,
                tier >= 2 ? 1 : 6, 0.15D, 0.15D, 0.15D, 0.0D);
        serverWorld.spawnParticles(ParticleTypes.END_ROD, teto.getX(), teto.getY() + 0.8D, teto.getZ(),
                12, 0.2D, 0.3D, 0.2D, 0.05D);
        serverWorld.playSound(null, teto.getX(), teto.getY(), teto.getZ(),
                tier >= 2 ? SoundEvents.ENTITY_WARDEN_SONIC_BOOM : SoundEvents.ENTITY_BREEZE_WIND_BURST.value(),
                SoundCategory.NEUTRAL, 1.4F, tier >= 2 ? 1.25F : 1.6F);
        player.sendMessage(Text.translatable("message.tetogotchi.sonic_boost", tier).formatted(Formatting.AQUA), true);
        teto.refreshProgressTree();
    }

    /** 60-second boost budget is spent: Teto becomes exhausted, asks to dismount and slows down. */
    void startTiredness(@Nullable ServerPlayerEntity rider) {
        if (teto.tiredTicks > 0) {
            return;
        }
        TetogotchiConfig config = TetogotchiConfig.get();
        teto.tiredTicks = config.sonicTiredTicks;
        tiredRequests = nextProtest = 0;
        teto.boostBudget = 0;
        teto.boostLowWarned = false;
        teto.stopBoost();
        teto.applySkillAttributes();
        teto.addEmotion(-18, 16, 25, 25);
        teto.sayChat("tired");
        teto.sayChat("tired_request");
        teto.diary.exchange("boost", "chat.tetogotchi.tired_request");
        if (rider != null) {
            rider.sendMessage(Text.translatable("message.tetogotchi.sonic_tired_request").formatted(Formatting.RED), true);
            if (rider.getVehicle() == teto) {
                teto.dismountRequestTicks = config.sonicDismountGraceTicks;
            }
        }
        if (teto.getOwner() instanceof ServerPlayerEntity owner) {
            teto.syncToOwner(owner);
        }
    }

    boolean isBoosting() {
        return teto.tracker().get(TetoEntity.BOOST_TICKS) > 0;
    }

    int tier() {
        return MathHelper.clamp(teto.tracker().get(TetoEntity.BOOST_TIER), 0, 2);
    }

    int boostTicks() {
        return teto.tracker().get(TetoEntity.BOOST_TICKS);
    }

    int boostTier() {
        return teto.tier();
    }

    int boostCooldown() {
        return Math.max(0, teto.boostCooldown);
    }

    int syncedSonicTier() {
        return teto.tracker().get(TetoEntity.SONIC_TIER);
    }

    // Check the next footprint after vanilla acceleration, including inertia between path updates.
    Vec3d avoidHazards(Vec3d movement) {
        if (movement.horizontalLengthSquared() < 1.0E-8) return movement;
        Box current = teto.getBoundingBox().contract(0.001);
        Box next = current.offset(movement.x, 0, movement.z);
        var world = teto.getEntityWorld();
        int feet = MathHelper.floor(current.minY);
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int x = MathHelper.floor(next.minX); x <= MathHelper.floor(next.maxX); x++) {
            for (int z = MathHelper.floor(next.minZ); z <= MathHelper.floor(next.maxZ); z++) {
                if (current.intersects(x, current.minY, z, x + 1, current.maxY, z + 1)) continue;
                for (int y = feet + 1; y >= feet - 3; y--) {
                    pos.set(x, y, z);
                    var state = world.getBlockState(pos);
                    if (TetoFluidEscapeGoal.hazardous(state)) {
                        teto.getNavigation().stop();
                        teto.setVelocity(0, teto.getVelocity().y, 0);
                        return new Vec3d(0, movement.y, 0);
                    }
                    if (y < feet && !state.getCollisionShape(world, pos).isEmpty()) break;
                }
            }
        }
        return movement;
    }

    void travel(Vec3d movementInput) {
        if (teto.isSleeping()) {
            teto.setVelocity(Vec3d.ZERO);
            return;
        }
        if (teto.flightMode && teto.progression.hasFlight() && TetogotchiConfig.get().allowSonicFlight
                && teto.getEntityWorld() instanceof ServerWorld) {
            teto.travelFlight(movementInput);
            return;
        }
        if (teto.isBoosting() && teto.getEntityWorld() instanceof ServerWorld) {
            teto.travelBoosted(movementInput);
            return;
        }
        // Keep horizontal steering while floating just below the surface.
        if (teto.getEntityWorld() instanceof ServerWorld world && teto.isTouchingWater()
                && !teto.hasPassengers() && !teto.hasVehicle() && !teto.isEscapingFluid()
                && !TetoFluidEscapeGoal.needsRescue(teto)) {
            BlockPos feet = teto.getBlockPos();
            var water = world.getFluidState(feet);
            if (!water.isEmpty()) {
                double lift = !world.getFluidState(feet.up()).isEmpty() ? 0.14
                        : MathHelper.clamp(feet.getY() + water.getHeight(world, feet) - 0.2 - teto.getY(), -0.05, 0.14);
                var velocity = teto.getVelocity();
                if (velocity.y < 0.3) teto.setVelocity(velocity.x, lift, velocity.z);
            }
        }
        teto.superTravel(movementInput);
    }

    /** Sonic flight: hold jump to fly along the look direction, sneak descends, WASD steers. */
    void travelFlight(Vec3d movementInput) {
        if (!(teto.getControllingPassenger() instanceof ServerPlayerEntity rider)) {
            teto.stopFlight();
            teto.superTravel(movementInput);
            return;
        }
        TetogotchiConfig config = TetogotchiConfig.get();
        if (!config.allowSonicFlight) {
            teto.stopFlight();
            teto.superTravel(movementInput);
            return;
        }
        PlayerInput input = rider.getPlayerInput();
        Vec3d look = rider.getRotationVector();
        Vec3d desired = Vec3d.ZERO;
        if (input.jump()) {
            desired = new Vec3d(look.x, input.sneak() ? -Math.abs(look.y) - 0.1D : Math.max(look.y, 0.15D), look.z);
        } else if (input.forward()) {
            desired = look;
        } else if (input.backward()) {
            desired = new Vec3d(-look.x, look.y * 0.3D, -look.z);
        }
        if (input.sneak() && !input.jump()) {
            desired = new Vec3d(desired.x, -config.flightAscendSpeed * 2.0D, desired.z);
        }
        if (input.left() || input.right()) {
            Vec3d right = look.crossProduct(new Vec3d(0.0D, 1.0D, 0.0D));
            if (right.lengthSquared() > 1.0E-6D) {
                desired = desired.add(right.normalize().multiply(input.right() ? 1.0D : -1.0D));
            }
        }
        if (desired.lengthSquared() > 1.0E-6D) {
            desired = desired.normalize().multiply(config.flightSpeed);
            if (!input.jump() && !input.sneak()) {
                desired = desired.multiply(0.65D);
            }
        }
        Vec3d velocity = teto.getVelocity().lerp(desired, Math.min(0.9D, 0.35D * config.sonicControlMultiplier));
        if (velocity.lengthSquared() < 1.0E-5D) {
            velocity = Vec3d.ZERO;
        }
        teto.setVelocity(velocity);
        teto.setNoGravity(true);
        teto.velocityDirty = true;
        var next = teto.getEntityPos().add(velocity);
        if (TetoBoostPhysics.wouldEnterUnloadedChunk(teto.getEntityWorld(), next.x, next.z)
                || !TetoBoostPhysics.isWithinSafeBounds(teto.getEntityWorld(), next.x, next.y, next.z)) {
            teto.stopFlight();
            teto.setVelocity(Vec3d.ZERO);
            return;
        }
        var start = teto.getEntityPos();
        try {
            teto.move(net.minecraft.entity.MovementType.SELF, velocity);
        } catch (RuntimeException exception) {
            Tetogotchi.LOGGER.warn("Tetogotchi flight movement guard tripped; flight cancelled safely", exception);
            teto.stopFlight();
            teto.setVelocity(Vec3d.ZERO);
            return;
        }
        teto.fallDistance = 0.0F;
        if (teto.horizontalCollision || teto.verticalCollision) {
            Vec3d current = teto.getVelocity();
            teto.setVelocity(current.x * 0.4D, current.y * 0.4D, current.z * 0.4D);
        }
        teto.trackFlightDistance(teto.getEntityPos().distanceTo(start));
        if (teto.age % TetoEntity.SHADOW_PARTICLE_INTERVAL == 0) {
            ((ServerWorld) teto.getEntityWorld()).spawnParticles(ParticleTypes.CLOUD,
                    teto.getX(), teto.getY() + 0.6D, teto.getZ(), 2, 0.15D, 0.1D, 0.15D, 0.01D);
        }
    }

    void trackFlightDistance(double moved) {
        if (!(moved > 0.0D) || !Double.isFinite(moved)) {
            return;
        }
        teto.flightDistanceCarry += moved;
        if (teto.flightDistanceCarry >= 1.0D) {
            int whole = (int) teto.flightDistanceCarry;
            teto.flightDistanceCarry -= whole;
            teto.addProgressionStat(StatType.FLIGHT_DISTANCE, whole);
            teto.progression.addSkillXp(SkillBranch.SONIC, Math.max(1, whole));
            teto.refreshProgressTree();
        }
    }

    void travelBoosted(Vec3d movementInput) {
        int ticksLeft = teto.tracker().get(TetoEntity.BOOST_TICKS);
        int activeTier = teto.tier();
        TetogotchiConfig config = TetogotchiConfig.get();
        teto.tracker().set(TetoEntity.BOOST_TICKS, Math.max(0, ticksLeft - 1));
        teto.boostBudget = Math.max(0, teto.boostBudget - 1);
        if (!teto.boostLowWarned && teto.boostBudget <= 200) {
            teto.boostLowWarned = true;
            teto.sayChat("boost_low");
        }
        if (teto.boostBudget <= 0) {
            Vec3d current = teto.getVelocity();
            teto.stopBoost();
            teto.setVelocity(current.x * 0.5D, current.y * 0.5D, current.z * 0.5D);
            teto.startTiredness(teto.getControllingPassenger() instanceof ServerPlayerEntity rider ? rider : null);
            return;
        }
        Vec3d velocity = teto.getVelocity();
        if (!isFinite(velocity)) {
            teto.stopBoost();
            teto.setVelocity(Vec3d.ZERO);
            teto.superTravel(movementInput);
            return;
        }
        double maxSpeed = TetoBoostPhysics.cappedSpeed(activeTier, config);
        // Player steering during a boost: WASD curves the dash, jump/sneak slightly adjust altitude.
        if (maxSpeed > 0.0D && teto.getControllingPassenger() instanceof ServerPlayerEntity boostRider) {
            PlayerInput input = boostRider.getPlayerInput();
            double control = config.sonicControlMultiplier;
            Vec3d look = boostRider.getRotationVector();
            Vec3d flatLook = new Vec3d(look.x, 0.0D, look.z);
            if (flatLook.lengthSquared() > 1.0E-6D) {
                flatLook = flatLook.normalize();
                Vec3d flatVel = new Vec3d(velocity.x, 0.0D, velocity.z);
                double horizontalSpeed = flatVel.length();
                double strafe = (input.right() ? 1.0D : 0.0D) - (input.left() ? 1.0D : 0.0D);
                double forwardAxis = (input.forward() ? 1.0D : 0.0D) - (input.backward() ? 1.0D : 0.0D);
                if (horizontalSpeed > 1.0E-4D && (strafe != 0.0D || forwardAxis != 0.0D)) {
                    Vec3d dir = flatVel.multiply(1.0D / horizontalSpeed);
                    Vec3d targetDir = flatLook;
                    if (strafe != 0.0D) {
                        Vec3d right = new Vec3d(-flatLook.z, 0.0D, flatLook.x);
                        targetDir = targetDir.add(right.multiply(strafe * 0.9D));
                    }
                    if (forwardAxis < 0.0D) {
                        targetDir = targetDir.add(dir.multiply(-0.5D));
                    }
                    if (targetDir.lengthSquared() > 1.0E-6D) {
                        targetDir = targetDir.normalize();
                        double turn = Math.min(1.0D, 0.09D * control);
                        dir = dir.lerp(targetDir, turn);
                        if (dir.lengthSquared() > 1.0E-6D) {
                            dir = dir.normalize();
                            velocity = new Vec3d(dir.x * horizontalSpeed, velocity.y, dir.z * horizontalSpeed);
                        }
                    }
                }
                if (input.jump() && !input.sneak()) {
                    velocity = new Vec3d(velocity.x, Math.min(velocity.y + 0.035D * control, maxSpeed * 0.5D), velocity.z);
                } else if (input.sneak()) {
                    velocity = new Vec3d(velocity.x, Math.max(velocity.y - 0.06D * control, -maxSpeed * 0.5D), velocity.z);
                }
            }
        }
        if (maxSpeed <= 0.0D) {
            teto.stopBoost();
            teto.setVelocity(Vec3d.ZERO);
            return;
        }
        int elapsed = Math.max(0, teto.boostTotalTicks() - ticksLeft);
        double ramp = TetoBoostPhysics.rampFactor(elapsed);
        double cap = maxSpeed * ramp;
        if (elapsed < 3 && velocity.horizontalLength() > 1.0E-6) {
            double rampSpeed = cap / velocity.horizontalLength();
            velocity = velocity.multiply(rampSpeed, 1, rampSpeed);
        }
        double[] clampedHorizontal = TetoBoostPhysics.clampHorizontal(velocity.x, velocity.z, cap);
        double horizontalLength = Math.sqrt(clampedHorizontal[0] * clampedHorizontal[0] + clampedHorizontal[1] * clampedHorizontal[1]);
        velocity = new Vec3d(horizontalLength > 1.0E-9D ? clampedHorizontal[0] : velocity.x,
                velocity.y,
                horizontalLength > 1.0E-9D ? clampedHorizontal[1] : velocity.z);
        double verticalMax = Math.max(0.35D, cap * 0.5D);
        if (Math.abs(velocity.y) > verticalMax) {
            velocity = new Vec3d(velocity.x, MathHelper.clamp(velocity.y, -verticalMax, verticalMax), velocity.z);
        }
        teto.setVelocity(velocity);
        teto.setNoGravity(true);
        double proposedX = teto.getX() + velocity.x;
        double proposedZ = teto.getZ() + velocity.z;
        if (TetoBoostPhysics.wouldEnterUnloadedChunk(teto.getEntityWorld(), proposedX, proposedZ)
                || !TetoBoostPhysics.isWithinSafeBounds(teto.getEntityWorld(), proposedX, teto.getY() + velocity.y, proposedZ)) {
            teto.stopBoost();
            teto.setVelocity(velocity.multiply(0.2D, 0.0D, 0.2D));
            teto.verticalCollision = false;
            return;
        }
        var start = teto.getEntityPos();
        try {
            teto.move(net.minecraft.entity.MovementType.SELF, velocity);
        } catch (RuntimeException exception) {
            Tetogotchi.LOGGER.warn("Tetogotchi boost movement guard tripped; boost cancelled safely", exception);
            teto.stopBoost();
            teto.setVelocity(Vec3d.ZERO);
            return;
        }
        teto.fallDistance = 0.0F;
        double moved = teto.getEntityPos().distanceTo(start);
        if (Double.isFinite(moved) && moved > 0) {
            boostDistanceCarry += moved;
            int whole = (int) boostDistanceCarry;
            if (whole > 0) {
                boostDistanceCarry -= whole;
                teto.addProgressionStat(StatType.SONIC_DISTANCE, whole);
            }
        }
        if (teto.horizontalCollision || teto.verticalCollision) {
            // Solid obstacle or ground contact: end the boost at once so no collision/fall damage can accumulate.
            teto.stopBoost();
            teto.setVelocity(teto.getVelocity().multiply(0.2D, 0.0D, 0.2D));
            return;
        }
        double positionX = teto.getX();
        double positionY = teto.getY();
        double positionZ = teto.getZ();
        if (!Double.isFinite(positionX) || !Double.isFinite(positionY) || !Double.isFinite(positionZ)) {
            teto.stopBoost();
            teto.setVelocity(Vec3d.ZERO);
            teto.requestTeleport(teto.getX(), Math.max(teto.getEntityWorld().getBottomY() + 4, 64), teto.getZ());
            return;
        }
        if (!TetoBoostPhysics.isWithinSafeBounds(teto.getEntityWorld(), positionX, positionY, positionZ)) {
            teto.stopBoost();
            teto.setVelocity(teto.getVelocity().multiply(0.25D, 0.0D, 0.25D));
            return;
        }
        if (teto.isOnGround()) {
            teto.setVelocity(velocity.x * 0.85D, 0.0D, velocity.z * 0.85D);
        } else {
            teto.setVelocity(teto.getVelocity().multiply(0.985D, 0.985D, 0.985D));
        }
        if (teto.age % TetoEntity.SHADOW_PARTICLE_INTERVAL == 0) {
            ((ServerWorld) teto.getEntityWorld()).spawnParticles(activeTier >= 2 ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.CLOUD,
                    positionX - velocity.x * 2.0D, positionY + 0.8D, positionZ - velocity.z * 2.0D,
                    activeTier >= 2 ? 3 : 2, 0.2D, 0.2D, 0.2D, 0.01D);
        }
        if (ticksLeft - 1 <= 0) {
            teto.stopBoost();
            teto.setVelocity(teto.getVelocity().multiply(0.6D, teto.isOnGround() ? 0.0D : 0.6D, 0.6D));
            if (teto.boostBudget <= 0) {
                teto.startTiredness(teto.getControllingPassenger() instanceof ServerPlayerEntity rider ? rider : null);
            }
        }
    }

    void stopBoost() {
        teto.tracker().set(TetoEntity.BOOST_TICKS, 0);
        teto.tracker().set(TetoEntity.BOOST_TOTAL, 0);
        teto.tracker().set(TetoEntity.BOOST_TIER, 0);
        if (!teto.flightMode) {
            teto.setNoGravity(false);
        }
    }

    boolean hasValidBoostRider() {
        return !teto.isRemoved() && teto.hasControllingPassenger() && teto.isAlive();
    }

    static boolean isFinite(Vec3d vec) {
        return Double.isFinite(vec.x) && Double.isFinite(vec.y) && Double.isFinite(vec.z);
    }

    boolean handleFallDamage(double fallDistance, float damageMultiplier, DamageSource damageSource) {
        if (teto.isBoosting() || teto.flightMode) {
            return false;
        }
        teto.fallDistance = 0.0F;
        return teto.superHandleFallDamage(fallDistance, damageMultiplier, damageSource);
    }
}
