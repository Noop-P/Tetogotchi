package com.tetogotchi.entity.ai;

import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.entity.TetoInventory;
import com.tetogotchi.entity.TetoMode;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CropBlock;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import com.tetogotchi.entity.TetoAction;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;

/**
 * Autonomous chores: while following in FOLLOW mode Teto looks for nearby opportunities to
 * do useful farm work on her own - harvest ripe crops, gather hay, feed and breed animals, till
 * soil, plant seeds or mine ore with a pickaxe from her backpack. Work is paced by branch levels
 * and is always evaluated on the server.
 */
public final class TetoChoreGoal extends Goal {
    private static final int WORK_TICKS = 16;
    private static final int MOVE_TIMEOUT = 150;
    private static final int HINT_COOLDOWN = 2400;
    private static final double OWNER_RANGE = 26.0D;
    private static final double ABORT_OWNER_RANGE = 36.0D;
    private static final double FEED_REACH_SQ = 2.5D * 2.5D;
    private static final double MATE_RANGE_SQ = 8.0D * 8.0D; // AnimalMateGoal.findMate

    private enum Chore {
        NONE, MINE, HARVEST, HAY, TILL, PLANT, FEED_ANIMAL, FETCH_FEED
    }

    private final TetoEntity teto;
    private final double speed;
    private Chore chore = Chore.NONE;
    @Nullable
    private BlockPos targetBlock;
    private int targetAnimalId = -1;
    private boolean moving;
    private int workTicks;
    private int repathTicks;
    private int moveTicks;
    private int nextScanAge;
    private int nextWideScan;
    private ItemEntity droppedFeed;
    private int blockedDrop = -1, retryDrop;
    private int outingUntil;
    private boolean miningTrip;
    private boolean planting;

    public void requestPlanting(ServerPlayerEntity owner) {
        if (!teto.isOwner(owner) || owner.getEntityWorld() != teto.getEntityWorld() || !owner.getAbilities().allowModifyWorld
                || !isAvailable() || teto.squaredDistanceTo(owner) > 144) {
            owner.sendMessage(net.minecraft.text.Text.translatable("message.tetogotchi.plant_busy"), true);
            return;
        }
        if (findSeedStack().isEmpty()) {
            teto.sayChat("ask_seeds");
            return;
        }
        preferOuting(false);
        planting = true;
        teto.sayChat("plant_requested");
    }

    public void preferOuting(boolean mine) {
        planting = false;
        miningTrip = mine;
        outingUntil = teto.age + 1200;
        nextScanAge = teto.age;
    }
    private int hintCooldown;
    private BlockPos failedBlock;
    private int retryAge;
    private int mateId = -1;
    private int readyPartnerId = -1;

    public TetoChoreGoal(TetoEntity teto, double speed) {
        this.teto = teto;
        this.speed = speed;
        this.setControls(EnumSet.of(Goal.Control.MOVE, Goal.Control.LOOK));
    }

    @Override
    public boolean canStart() {
        if (!(this.teto.getEntityWorld() instanceof ServerWorld world)) {
            return false;
        }
        if (!this.isAvailable()) {
            return false;
        }
        if (!ownerInRange(OWNER_RANGE)) {
            return false;
        }
        if (this.teto.age < this.nextScanAge) {
            return false;
        }
        if (!this.planChore(world)) {
            this.nextScanAge = this.teto.age + 8;
            this.maybeAskForSupplies(world);
            return false;
        }
        return this.chore != Chore.NONE;
    }

    private boolean ownerInRange(double outingRange) {
        LivingEntity owner = this.teto.getOwner();
        if (owner == null || !owner.isAlive() || owner.getEntityWorld() != this.teto.getEntityWorld()) return false;
        double distance = this.teto.squaredDistanceTo(owner);
        return this.teto.age < outingUntil ? distance <= outingRange * outingRange
                : distance < TetoFollowOwnerGoal.START_DISTANCE * TetoFollowOwnerGoal.START_DISTANCE;
    }

    private boolean isAvailable() {
        return !teto.followsClosely() && !this.teto.dayOff() && !this.teto.buildingPen() && this.teto.mode() == TetoMode.FOLLOW && !this.teto.isSleeping() && !this.teto.isBoosting()
                && !this.teto.hasPassengers() && !this.teto.isBusyWithAction() && this.teto.getTarget() == null
                && !this.teto.isFrightened() && !this.teto.isRegrouping() && !this.teto.isEscapingFluid()
                && !this.teto.isHeadingToBed() && !this.teto.isOffended() && !this.teto.isResting()
                && !this.teto.isWeddingPending()
                && !this.teto.isCalled() && !this.teto.isBedLocked() && !this.teto.isTired()
                && !this.teto.isInLava() && !this.teto.isOnFire() && this.teto.getFireTicks() <= 0;
    }

    @Override
    public boolean shouldContinue() {
        if (!this.isAvailable()) {
            return false;
        }
        if (!ownerInRange(ABORT_OWNER_RANGE)) {
            return false;
        }
        if (!(this.teto.getEntityWorld() instanceof ServerWorld world)) {
            return false;
        }
        return this.targetStillValid(world);
    }

    @Override
    public void start() {
        this.moving = true;
        this.workTicks = 0;
        this.repathTicks = 0;
        this.moveTicks = 0;
    }

    @Override
    public void stop() {
        this.readyPartnerId = -1;
        this.teto.endWork();
        this.mateId = -1;
        if (this.moving) {
            this.teto.getNavigation().stop();
        }
        this.moving = false;
        this.chore = Chore.NONE;
        this.targetBlock = null;
        this.targetAnimalId = -1;
        // A nearby drop can also be collected by the ordinary loot tick on the way there.
        if (droppedFeed != null && !droppedFeed.isAlive()) nextWideScan = teto.age;
        this.droppedFeed = null;
        this.nextScanAge = this.teto.age + 5;
    }

    @Override
    public boolean shouldRunEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (!(this.teto.getEntityWorld() instanceof ServerWorld world)) {
            return;
        }
        if (this.moving) {
            this.tickMoving(world);
        } else {
            this.tickWorking(world);
        }
    }

    private void tickMoving(ServerWorld world) {
        this.moveTicks++;
        if (chore == Chore.FETCH_FEED) {
            fetchFeed(world);
            return;
        }
        boolean reached = this.isAtTarget(world);
        if (reached) {
            this.moving = false;
            int level = this.choreLevel();
            this.workTicks = Math.max(10, WORK_TICKS + (this.chore == Chore.MINE ? 12 : 0) - level)
                    + this.teto.getRandom().nextInt(3);
            this.beginGesture(world);
            this.teto.getNavigation().stop();
            this.teto.getLookControl().lookAt(this.lookTargetX(), this.lookTargetY(), this.lookTargetZ(), 30.0F, 30.0F);
            return;
        }
        int timeout = MOVE_TIMEOUT + this.choreLevel() * 15;
        // An animal may be approaching while Teto waits with the food.
        if (this.moveTicks > timeout || (chore != Chore.FEED_ANIMAL && this.moveTicks > 50 && this.teto.getNavigation().isIdle())) {
            this.failedBlock = this.targetBlock;
            this.retryAge = this.teto.age + 100;
            this.teto.getNavigation().stop();
            this.chore = Chore.NONE;
            return;
        }
        if (--this.repathTicks <= 0) {
            this.repathTicks = chore == Chore.FEED_ANIMAL ? 6 : 10;
            this.pathToTarget(world);
        }
    }

    private void tickWorking(ServerWorld world) {
        if (!this.isAtTarget(world)) {
            this.teto.endWork();
            this.moving = true;
            this.repathTicks = 0;
            return;
        }
        this.teto.getLookControl().lookAt(this.lookTargetX(), this.lookTargetY(), this.lookTargetZ(), 30.0F, 30.0F);
        if (--this.workTicks > 0) return;
        if (!this.isAvailable() || !ownerInRange(ABORT_OWNER_RANGE) || !this.targetStillValid(world)
                || !(this.teto.getOwner() instanceof ServerPlayerEntity owner)
                || !owner.getAbilities().allowModifyWorld || (this.targetBlock != null && !world.canEntityModifyAt(owner, this.targetBlock))) {
            this.chore = Chore.NONE;
            return;
        }
        this.performWork(world);
        if (this.chore == Chore.TILL || this.chore == Chore.HARVEST) {
            BlockPos soil = this.chore == Chore.TILL ? this.targetBlock : this.targetBlock.down();
            if (this.isPlantable(world, soil)) {
                this.targetBlock = soil;
                this.chore = Chore.PLANT;
                this.start();
                return;
            }
        }
        if (this.chore == Chore.FEED_ANIMAL && this.mateId >= 0 && this.targetAnimal() != null && this.targetAnimal().isInLove()) {
            this.readyPartnerId = this.targetAnimalId;
            this.targetAnimalId = this.mateId;
            this.mateId = -1;
            this.start();
            return;
        }
        this.chore = Chore.NONE;
    }

    private void beginGesture(ServerWorld world) {
        ItemStack hoe = this.teto.tetoInventory().findCarried(s -> s.isIn(ItemTags.HOES));
        switch (this.chore) {
            case MINE -> this.teto.showWork(TetoAction.MINE, workTicks, this.findPickaxe(world.getBlockState(targetBlock)));
            case TILL -> this.teto.showWork(TetoAction.DIG, workTicks, hoe);
            case HARVEST, HAY -> this.teto.showWork(TetoAction.REAP, workTicks, hoe);
            case PLANT -> this.teto.showWork(TetoAction.SOW, workTicks, this.findSeedStack());
            case FEED_ANIMAL -> this.teto.showWork(TetoAction.OFFER, workTicks, this.findBreedingItem(this.targetAnimal()));
            case NONE, FETCH_FEED -> { }
        }
    }

    private int choreLevel() {
        return switch (this.chore) {
            case MINE -> this.teto.progression().getLevel(SkillBranch.MINING);
            case HARVEST, TILL, PLANT -> this.teto.progression().getLevel(SkillBranch.GARDENING);
            case HAY, FEED_ANIMAL -> this.teto.progression().getLevel(SkillBranch.HUSBANDRY);
            default -> 0;
        };
    }

    private double lookTargetX() {
        AnimalEntity animal = this.targetAnimal();
        if (animal != null) {
            return animal.getX();
        }
        return this.targetBlock != null ? this.targetBlock.getX() + 0.5D : this.teto.getX();
    }

    private double lookTargetY() {
        AnimalEntity animal = this.targetAnimal();
        if (animal != null) {
            return animal.getY() + animal.getStandingEyeHeight() * 0.6D;
        }
        return this.targetBlock != null ? this.targetBlock.getY() + 0.5D : this.teto.getY() + 1.0D;
    }

    private double lookTargetZ() {
        AnimalEntity animal = this.targetAnimal();
        if (animal != null) {
            return animal.getZ();
        }
        return this.targetBlock != null ? this.targetBlock.getZ() + 0.5D : this.teto.getZ();
    }

    private boolean isAtTarget(ServerWorld world) {
        if (this.chore == Chore.FEED_ANIMAL) {
            return readyToFeed(targetAnimal(), partnerAnimal());
        }
        if (this.targetBlock == null) {
            return false;
        }
        double dx = this.targetBlock.getX() + 0.5D - this.teto.getX();
        double dy = this.targetBlock.getY() - this.teto.getY();
        double dz = this.targetBlock.getZ() + 0.5D - this.teto.getZ();
        if (dx * dx + dz * dz > 6.0D || dy < -1.6D || dy > 2.6D) return false;
        if (this.chore == Chore.MINE && this.targetBlock.equals(this.teto.getBlockPos().down())) return false;
        var hit = world.raycast(new RaycastContext(teto.getEyePos(), Vec3d.ofCenter(targetBlock),
                RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, teto));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(targetBlock);
    }

    private void pathToTarget(ServerWorld world) {
        if (this.chore == Chore.FEED_ANIMAL) {
            approachPair();
            return;
        }
        if (this.targetBlock != null) {
            this.teto.getNavigation().startMovingTo(this.targetBlock.getX() + 0.5D, this.targetBlock.getY(), this.targetBlock.getZ() + 0.5D, this.speed);
        }
    }

    @Nullable
    private AnimalEntity targetAnimal() {
        if (this.targetAnimalId < 0 || !(this.teto.getEntityWorld() instanceof ServerWorld world)) {
            return null;
        }
        return world.getEntityById(this.targetAnimalId) instanceof AnimalEntity animal ? animal : null;
    }

    @Nullable
    private AnimalEntity partnerAnimal() {
        int id = mateId >= 0 ? mateId : readyPartnerId;
        return id >= 0 && teto.getEntityWorld().getEntityById(id) instanceof AnimalEntity animal ? animal : null;
    }

    private boolean targetStillValid(ServerWorld world) {
        return switch (this.chore) {
            case NONE -> false;
            case FETCH_FEED -> {
                var animal = targetAnimal();
                yield droppedFeed != null && usableDrop(world, droppedFeed) && availableParent(animal)
                        && !animal.isInLove() && animal.isBreedingItem(droppedFeed.getStack())
                        && animal.squaredDistanceTo(droppedFeed) <= 100;
            }
            case MINE -> this.targetBlock != null && isOre(world.getBlockState(this.targetBlock))
                    && exposedOre(world, this.targetBlock)
                    && !this.findPickaxe(world.getBlockState(this.targetBlock)).isEmpty();
            case HARVEST -> this.targetBlock != null && isMatureCrop(world.getBlockState(this.targetBlock));
            case HAY -> this.targetBlock != null && world.getBlockState(this.targetBlock).isOf(Blocks.HAY_BLOCK);
            case TILL -> this.targetBlock != null && isTillable(world, this.targetBlock);
            case PLANT -> this.targetBlock != null && this.isPlantable(world, this.targetBlock);
            case FEED_ANIMAL -> !pairFood(targetAnimal(), partnerAnimal()).isEmpty();
        };
    }

    // ---------------------------------------------------------------------------------------------
    // Planning
    // ---------------------------------------------------------------------------------------------

    private boolean planChore(ServerWorld world) {
        BlockPos origin = this.teto.getBlockPos();
        int gardening = this.teto.progression().getLevel(SkillBranch.GARDENING);
        int husbandry = this.teto.progression().getLevel(SkillBranch.HUSBANDRY);
        int mining = this.teto.progression().getLevel(SkillBranch.MINING);
        if (teto.age < outingUntil) {
            if (planting) {
                if (findPlantTarget(world, origin, 6 + gardening / 2) || findTillTarget(world, origin, 5 + gardening / 2)) return true;
                planting = false;
                outingUntil = teto.age;
                if (findSeedStack().isEmpty()) teto.sayChat("ask_seeds");
                else if (teto.tetoInventory().findCarried(s -> s.isIn(ItemTags.HOES)).isEmpty()) teto.sayChat("ask_hoe");
                else teto.sayChat("plant_no_space");
                return false;
            }
            if (miningTrip) return findOre(world, origin, 7 + mining);
            return findMatureCrop(world, origin, 7 + gardening) || findPlantTarget(world, origin, 6 + gardening / 2)
                    || findTillTarget(world, origin, 5 + gardening / 2);
        }

        // Small, frequent checks close to her feet. Keep the cost of the large search off most ticks.
        boolean wide = teto.age >= nextWideScan;
        if (wide) nextWideScan = teto.age + 36;
        if (this.findMatureCrop(world, origin, wide ? 7 + gardening : 3)) {
            return true;
        }
        if (this.findBreedingAction(world, origin, wide ? 8 + husbandry / 2 : 6, wide)) {
            return true;
        }
        if (this.findOre(world, origin, wide ? 7 + mining : 3)) {
            return true;
        }
        if (this.findPlantTarget(world, origin, wide ? 6 + gardening / 2 : 3)) {
            return true;
        }
        if (this.findTillTarget(world, origin, wide ? 5 + gardening / 2 : 3)) {
            return true;
        }
        return wide && this.findHay(world, origin, 8 + husbandry / 2);
    }

    private boolean availableCell(ServerWorld world, BlockPos pos) {
        return (this.teto.age >= retryAge || !pos.equals(failedBlock)) && world.isChunkLoaded(pos);
    }

    private boolean exposedOre(ServerWorld world, BlockPos pos) {
        if (pos.equals(teto.getBlockPos().down())) return false;
        boolean open = false;
        for (Direction direction : Direction.values()) {
            BlockPos adjacent = pos.offset(direction);
            if (!world.isChunkLoaded(adjacent) || !world.getFluidState(adjacent).isEmpty()) return false;
            if (direction != Direction.DOWN && world.isAir(adjacent)) open = true;
        }
        return open;
    }

    private boolean findOre(ServerWorld world, BlockPos origin, int radius) {
        if (this.teto.tetoInventory().findCarried(stack -> stack.isIn(ItemTags.PICKAXES)).isEmpty()) {
            return false;
        }
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        int height = Math.min(radius, 4);
        for (BlockPos pos : BlockPos.iterate(origin.add(-radius, -height, -radius), origin.add(radius, height, radius))) {
            if (!availableCell(world, pos)) continue;
            BlockState state = world.getBlockState(pos);
            if (!isOre(state) || !exposedOre(world, pos) || this.findPickaxe(state).isEmpty()) {
                continue;
            }
            double distance = pos.getSquaredDistance(origin);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos.toImmutable();
            }
        }
        if (best == null) {
            return false;
        }
        this.chore = Chore.MINE;
        this.targetBlock = best;
        this.teto.getNavigation().startMovingTo(best.getX() + 0.5D, best.getY() + 1.0D, best.getZ() + 0.5D, this.speed);
        return true;
    }

    private boolean findMatureCrop(ServerWorld world, BlockPos origin, int radius) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.iterate(origin.add(-radius, -2, -radius), origin.add(radius, 2, radius))) {
            if (!availableCell(world, pos) || !isMatureCrop(world.getBlockState(pos))) {
                continue;
            }
            double distance = pos.getSquaredDistance(origin);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos.toImmutable();
            }
        }
        if (best == null) {
            return false;
        }
        this.chore = Chore.HARVEST;
        this.targetBlock = best;
        this.teto.getNavigation().startMovingTo(best.getX() + 0.5D, best.getY(), best.getZ() + 0.5D, this.speed);
        return true;
    }

    private boolean findHay(ServerWorld world, BlockPos origin, int radius) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.iterate(origin.add(-radius, -2, -radius), origin.add(radius, 2, radius))) {
            if (!availableCell(world, pos) || !world.getBlockState(pos).isOf(Blocks.HAY_BLOCK)) {
                continue;
            }
            double distance = pos.getSquaredDistance(origin);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos.toImmutable();
            }
        }
        if (best == null) {
            return false;
        }
        this.chore = Chore.HAY;
        this.targetBlock = best;
        this.teto.getNavigation().startMovingTo(best.getX() + 0.5D, best.getY() + 1.0D, best.getZ() + 0.5D, this.speed);
        return true;
    }

    private boolean findTillTarget(ServerWorld world, BlockPos origin, int radius) {
        if (this.teto.tetoInventory().findCarried(stack -> stack.isIn(ItemTags.HOES)).isEmpty()
                || this.findSeedStack().isEmpty()) {
            return false;
        }
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.iterate(origin.add(-radius, -2, -radius), origin.add(radius, 2, radius))) {
            if (!availableCell(world, pos) || !isTillable(world, pos)) {
                continue;
            }
            double distance = pos.getSquaredDistance(origin);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos.toImmutable();
            }
        }
        if (best == null) {
            return false;
        }
        this.chore = Chore.TILL;
        this.targetBlock = best;
        this.teto.getNavigation().startMovingTo(best.getX() + 0.5D, best.getY() + 1.0D, best.getZ() + 0.5D, this.speed);
        return true;
    }

    private boolean findPlantTarget(ServerWorld world, BlockPos origin, int radius) {
        if (this.findSeedStack().isEmpty()) {
            return false;
        }
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.iterate(origin.add(-radius, -2, -radius), origin.add(radius, 2, radius))) {
            if (!availableCell(world, pos) || !this.isPlantable(world, pos)) {
                continue;
            }
            double distance = pos.getSquaredDistance(origin);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos.toImmutable();
            }
        }
        if (best == null) {
            return false;
        }
        this.chore = Chore.PLANT;
        this.targetBlock = best;
        this.teto.getNavigation().startMovingTo(best.getX() + 0.5D, best.getY() + 1.0D, best.getZ() + 0.5D, this.speed);
        return true;
    }

    private boolean findBreedingAction(ServerWorld world, BlockPos origin, int radius, boolean wide) {
        if (!(teto.getOwner() instanceof ServerPlayerEntity player) || !player.getAbilities().allowModifyWorld) return false;
        Box box = new Box(origin).expand(radius, 3.0D, radius);
        // The adults can wander while Teto fetches the food or waits for the previous calf.
        Box pasture = wide ? box.expand(4, 0, 4) : box;
        List<AnimalEntity> animals = world.getEntitiesByClass(AnimalEntity.class, pasture, this::availableParent)
                .stream().sorted(Comparator.comparingDouble(teto::squaredDistanceTo)).toList();
        if (animals.isEmpty()) {
            return false;
        }
        // Prefer an animal that already has a partner in love nearby so the feeding finishes a breed.
        for (AnimalEntity animal : animals) {
            if (animal.isInLove() || this.findBreedingItem(animal).isEmpty()) {
                continue;
            }
            AnimalEntity partner = this.findPartnerInLove(animals, animal);
            if (partner != null) {
                this.readyPartnerId = partner.getId();
                this.chore = Chore.FEED_ANIMAL;
                this.targetAnimalId = animal.getId();
                return true;
            }
        }
        for (AnimalEntity animal : animals) {
            ItemStack feed = this.findBreedingItem(animal);
            if (animal.isInLove() || feed.isEmpty()) continue;
            AnimalEntity mate = animals.stream().filter(other -> other != animal && !other.isInLove()
                    && other.getType() == animal.getType()
                    && hasSecondPortion(other, feed)).findFirst().orElse(null);
            if (mate == null) continue;
            this.mateId = mate.getId();
            this.chore = Chore.FEED_ANIMAL;
            this.targetAnimalId = animal.getId();
            return true;
        }
        if (!world.getGameRules().getValue(net.minecraft.world.rule.GameRules.DO_MOB_GRIEFING)) return false;
        // An animal's own food predicate also understands modded feed and species.
        double best = Double.MAX_VALUE;
        for (var drop : world.getEntitiesByClass(ItemEntity.class, box, item -> usableDrop(world, item))) {
            double distance = teto.squaredDistanceTo(drop);
            if (distance >= best || !teto.canSee(drop)) continue;
            for (var animal : animals) {
                if (animal.isInLove() || animal.squaredDistanceTo(drop) > 100 || !animal.isBreedingItem(drop.getStack())) continue;
                best = distance;
                droppedFeed = drop;
                targetAnimalId = animal.getId();
                break;
            }
        }
        if (droppedFeed != null) {
            chore = Chore.FETCH_FEED;
            return true;
        }
        return false;
    }

    private static boolean adult(AnimalEntity animal) {
        return animal != null && animal.isAlive() && !animal.isBaby() && animal.getBreedingAge() == 0;
    }

    private boolean availableParent(AnimalEntity animal) {
        return adult(animal) && animal != teto && !teto.paired(animal) && !animal.isAiDisabled()
                && !animal.hasVehicle() && !animal.hasPassengers() && animal.getTarget() == null && !animal.isPanicking()
                && (!(animal instanceof TameableEntity pet) || !pet.isSitting() && pet.isOwner(teto.getOwner()));
    }

    private boolean usableDrop(ServerWorld world, ItemEntity drop) {
        return drop.isAlive() && !drop.cannotPickup() && drop.getEntityWorld() == world
                && (drop.getId() != blockedDrop || teto.age >= retryDrop) && teto.canGather(world, drop.getStack())
                && (drop.getOwner() == null || drop.getOwner() == teto || drop.getOwner() == teto.getOwner());
    }

    private void fetchFeed(ServerWorld world) {
        if (!targetStillValid(world)) { chore = Chore.NONE; return; }
        teto.getLookControl().lookAt(droppedFeed, 35, 35);
        double distance = teto.squaredDistanceTo(droppedFeed);
        if (distance <= 1.96 && teto.canSee(droppedFeed)) {
            teto.getNavigation().stop();
            teto.gatherFeed(world, droppedFeed);
            chore = Chore.NONE;
            return;
        }
        if (moveTicks > 100 || moveTicks > 32 && teto.getNavigation().isIdle() && distance > 4) {
            blockedDrop = droppedFeed.getId();
            retryDrop = teto.age + 100;
            chore = Chore.NONE;
            return;
        }
        if (distance < 4 && teto.getNavigation().isIdle()) {
            teto.getMoveControl().moveTo(droppedFeed.getX(), droppedFeed.getY(), droppedFeed.getZ(), 0.9);
        } else if (--repathTicks <= 0) {
            repathTicks = 8;
            teto.getNavigation().startMovingTo(droppedFeed, speed);
        }
    }

    @Nullable
    private AnimalEntity findPartnerInLove(List<AnimalEntity> animals, AnimalEntity animal) {
        for (AnimalEntity other : animals) {
            if (other != animal && other.getType() == animal.getType() && other.isInLove()
                    && other.squaredDistanceTo(animal) <= MATE_RANGE_SQ) {
                return other;
            }
        }
        return null;
    }

    private void maybeAskForSupplies(ServerWorld world) {
        if (this.teto.age < this.hintCooldown) {
            return;
        }
        if (this.teto.getRandom().nextFloat() > 0.2F) {
            return;
        }
        TetoInventory inventory = this.teto.tetoInventory();
        int mining = this.teto.progression().getLevel(SkillBranch.MINING);
        int gardening = this.teto.progression().getLevel(SkillBranch.GARDENING);
        int husbandry = this.teto.progression().getLevel(SkillBranch.HUSBANDRY);
        String key = null;
        if (husbandry >= 3 && inventory.countBackpackInTag(ItemTags.FENCE_GATES) > 0 && inventory.countBackpackInTag(ItemTags.FENCES) < 31) {
            key = "ask_fence";
        } else if (husbandry >= 2 && !this.hasAnyAnimalFeed(inventory)) {
            key = "ask_hay";
        } else if (mining >= 1 && inventory.findCarried(stack -> stack.isIn(ItemTags.PICKAXES)).isEmpty()) {
            key = "ask_pickaxe";
        } else if (this.findSeedStack().isEmpty()
                && !inventory.findCarried(stack -> stack.isIn(ItemTags.HOES)).isEmpty()) {
            key = "ask_seeds";
        } else if (gardening >= 1 && inventory.findCarried(stack -> stack.isIn(ItemTags.HOES)).isEmpty()) {
            key = "ask_hoe";
        } else if (gardening >= 1 && this.findSeedStack().isEmpty()) {
            key = "ask_seeds";
        }
        if (key != null) {
            this.hintCooldown = this.teto.age + HINT_COOLDOWN;
            this.teto.sayChat(key);
        }
    }

    private boolean hasAnyAnimalFeed(TetoInventory inventory) {
        return !inventory.findBackpack(stack -> stack.isOf(Items.WHEAT) || stack.isOf(Items.HAY_BLOCK)
                || stack.isOf(Items.CARROT) || stack.isOf(Items.POTATO) || stack.isOf(Items.BEETROOT)
                || stack.isOf(Items.WHEAT_SEEDS) || stack.isOf(Items.GOLDEN_CARROT)
                || stack.isOf(Items.GOLDEN_APPLE) || stack.isOf(Items.ENCHANTED_GOLDEN_APPLE)
                || stack.isOf(Items.SWEET_BERRIES) || stack.isOf(Items.APPLE)).isEmpty();
    }

    // ---------------------------------------------------------------------------------------------
    // Work
    // ---------------------------------------------------------------------------------------------

    private void performWork(ServerWorld world) {
        switch (this.chore) {
            case MINE -> this.mine(world);
            case HARVEST -> this.harvest(world);
            case HAY -> this.gatherHay(world);
            case TILL -> this.till(world);
            case PLANT -> this.plant(world);
            case FEED_ANIMAL -> this.feedAnimal();
            default -> {
            }
        }
    }

    /** Damages a tool stored in the backpack directly; the old code damaged the main-hand slot instead. */
    private void damageTool(ItemStack tool, int amount) {
        if (tool == null || tool.isEmpty() || !tool.isDamageable()) {
            return;
        }
        tool.setDamage(tool.getDamage() + amount);
        if (tool.getDamage() >= tool.getMaxDamage()) {
            tool.setCount(0);
        }
        this.teto.tetoInventory().markDirty();
    }

    private void mine(ServerWorld world) {
        if (this.targetBlock == null) {
            return;
        }
        BlockState state = world.getBlockState(this.targetBlock);
        if (!isOre(state)) {
            return;
        }
        ItemStack pickaxe = this.findPickaxe(state);
        if (pickaxe.isEmpty()) {
            return;
        }
        if (!exposedOre(world, targetBlock) || !world.breakBlock(this.targetBlock, false, this.teto)) return;
        Block.dropStacks(state, world, targetBlock, null, this.teto, pickaxe);
        this.damageTool(pickaxe, 1);
        this.teto.addChoreProgress(StatType.TETO_ORES_MINED, 1, SkillBranch.MINING, 8, "chore_mine");
    }

    private void harvest(ServerWorld world) {
        if (this.targetBlock == null || !isMatureCrop(world.getBlockState(this.targetBlock))) {
            return;
        }
        if (!world.breakBlock(this.targetBlock, true, this.teto)) return;
        this.teto.addChoreProgress(StatType.HARVEST_CROPS, 1, SkillBranch.GARDENING, 8, "chore_farm");
    }

    private void gatherHay(ServerWorld world) {
        if (this.targetBlock == null || !world.getBlockState(this.targetBlock).isOf(Blocks.HAY_BLOCK)) {
            return;
        }
        if (!world.breakBlock(this.targetBlock, true, this.teto)) return;
        this.teto.addChoreProgress(StatType.GATHER_HAY, 1, SkillBranch.HUSBANDRY, 8, "chore_hay");
    }

    private void till(ServerWorld world) {
        if (this.targetBlock == null || !isTillable(world, this.targetBlock)) {
            return;
        }
        ItemStack hoe = this.teto.tetoInventory().findCarried(stack -> stack.isIn(ItemTags.HOES));
        if (hoe.isEmpty()) {
            return;
        }
        if (this.findSeedStack().isEmpty() || !world.setBlockState(this.targetBlock, Blocks.FARMLAND.getDefaultState())) return;
        this.damageTool(hoe, 1);
        this.teto.addChoreProgress(StatType.TILL_SOIL, 1, SkillBranch.GARDENING, 6, "chore_till");
    }

    private void plant(ServerWorld world) {
        if (this.targetBlock == null) {
            return;
        }
        BlockPos soil = this.targetBlock.up();
        if (!world.getBlockState(this.targetBlock).isOf(Blocks.FARMLAND) || !world.getBlockState(soil).isAir()) {
            return;
        }
        ItemStack seeds = this.findSeedStack();
        BlockState cropState = seedCropState(seeds);
        if (seeds.isEmpty() || cropState == null || !cropState.canPlaceAt(world, soil)) {
            return;
        }
        if (!(teto.getOwner() instanceof ServerPlayerEntity owner) || !world.canEntityModifyAt(owner, soil)
                || !world.setBlockState(soil, cropState)) return;
        seeds.decrement(1);
        this.teto.tetoInventory().markDirty();
        this.teto.addChoreProgress(StatType.PLANT_SEEDS, 1, SkillBranch.GARDENING, 8, "chore_plant");
    }

    private boolean hasSecondPortion(AnimalEntity mate, ItemStack first) {
        return !teto.tetoInventory().findCarried(stack -> (stack != first || stack.getCount() >= 2)
                && mate.isBreedingItem(stack)).isEmpty();
    }

    private ItemStack pairFood(AnimalEntity animal, AnimalEntity mate) {
        if (!availableParent(animal) || !availableParent(mate) || animal == mate || animal.getType() != mate.getType()
                || animal.isInLove() || mate.isInLove() != (readyPartnerId >= 0)) {
            return ItemStack.EMPTY;
        }
        ItemStack food = findBreedingItem(animal);
        return mateId >= 0 && !food.isEmpty() && !hasSecondPortion(mate, food) ? ItemStack.EMPTY : food;
    }

    private boolean inFeedReach(AnimalEntity animal) {
        return animal != null && teto.squaredDistanceTo(animal) <= FEED_REACH_SQ && teto.canSee(animal);
    }

    private boolean readyToFeed(AnimalEntity animal, AnimalEntity mate) {
        // Bring both within reach before spending the first portion. A fed partner only needs to be in mating range.
        return inFeedReach(animal) && mate != null && (mateId >= 0 ? inFeedReach(mate)
                : animal.squaredDistanceTo(mate) <= MATE_RANGE_SQ);
    }

    private void approachPair() {
        AnimalEntity animal = targetAnimal(), mate = partnerAnimal();
        ItemStack food = pairFood(animal, mate);
        if (food.isEmpty() || !(teto.getOwner() instanceof ServerPlayerEntity owner) || !owner.getAbilities().allowModifyWorld) {
            chore = Chore.NONE;
            return;
        }
        if (teto.visualAction() != TetoAction.OFFER) teto.showWork(TetoAction.OFFER, WORK_TICKS, food);
        boolean coming = lure(animal, food);
        boolean together = mateId >= 0 ? lure(mate, food) : animal.squaredDistanceTo(mate) <= MATE_RANGE_SQ;
        AnimalEntity focus = coming && !together ? mate : animal;
        teto.getLookControl().lookAt(focus, 35, 35);
        if (coming && together) teto.getNavigation().stop();
        else teto.getNavigation().startMovingTo(focus, speed);
    }

    private boolean lure(AnimalEntity animal, ItemStack food) {
        // Vanilla TemptGoal only follows players. Use the animal's own pathfinder and temptation range.
        if (inFeedReach(animal)) return true;
        if (animal.isLeashed() || !animal.isBreedingItem(food) || !animal.getAttributes().hasAttribute(EntityAttributes.TEMPT_RANGE)) return false;
        double range = animal.getAttributeValue(EntityAttributes.TEMPT_RANGE);
        return animal.squaredDistanceTo(teto) <= range * range && animal.canSee(teto)
                && animal.getNavigation().startMovingTo(teto, speed);
    }

    private void feedAnimal() {
        AnimalEntity animal = targetAnimal(), mate = partnerAnimal();
        ItemStack food = pairFood(animal, mate);
        if (food.isEmpty() || !readyToFeed(animal, mate) || !(teto.getOwner() instanceof ServerPlayerEntity owner)
                || !owner.getAbilities().allowModifyWorld) return;
        animal.lovePlayer(owner);
        if (!animal.isInLove()) return;
        food.decrement(1);
        this.teto.tetoInventory().markDirty();
        if (readyPartnerId >= 0) teto.watchBreeding(animal, mate);
    }

    // ---------------------------------------------------------------------------------------------
    // Item and block helpers
    // ---------------------------------------------------------------------------------------------

    private ItemStack findPickaxe(BlockState state) {
        return this.teto.tetoInventory().findCarried(stack -> stack.isIn(ItemTags.PICKAXES) && stack.isSuitableFor(state));
    }

    private ItemStack findBreedingItem(AnimalEntity animal) {
        return this.teto.tetoInventory().findCarried(animal::isBreedingItem);
    }

    private ItemStack findSeedStack() {
        return this.teto.tetoInventory().findCarried(stack -> seedCropState(stack) != null);
    }

    @Nullable
    private static BlockState seedCropState(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        Item item = stack.getItem();
        if (item instanceof BlockItem blockItem && blockItem.getBlock() instanceof CropBlock) {
            return blockItem.getBlock().getDefaultState();
        }
        if (stack.isOf(Items.WHEAT_SEEDS)) {
            return Blocks.WHEAT.getDefaultState();
        }
        if (stack.isOf(Items.CARROT)) {
            return Blocks.CARROTS.getDefaultState();
        }
        if (stack.isOf(Items.POTATO)) {
            return Blocks.POTATOES.getDefaultState();
        }
        if (stack.isOf(Items.BEETROOT_SEEDS)) {
            return Blocks.BEETROOTS.getDefaultState();
        }
        return null;
    }

    private boolean isPlantable(ServerWorld world, BlockPos farmlandPos) {
        if (!world.getBlockState(farmlandPos).isOf(Blocks.FARMLAND) || !world.getBlockState(farmlandPos.up()).isAir()) {
            return false;
        }
        BlockState cropState = seedCropState(this.findSeedStack());
        return cropState != null && cropState.canPlaceAt(world, farmlandPos.up());
    }

    private static boolean isTillable(ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (!state.isOf(Blocks.GRASS_BLOCK) && !state.isOf(Blocks.DIRT)) {
            return false;
        }
        return world.getBlockState(pos.up()).isAir();
    }

    private static boolean isMatureCrop(BlockState state) {
        return state.getBlock() instanceof CropBlock crop && crop.isMature(state);
    }

    private static boolean isOre(BlockState state) {
        if (state.isIn(BlockTags.DIAMOND_ORES) || state.isIn(BlockTags.IRON_ORES) || state.isIn(BlockTags.GOLD_ORES)
                || state.isIn(BlockTags.COAL_ORES) || state.isIn(BlockTags.COPPER_ORES) || state.isIn(BlockTags.REDSTONE_ORES)
                || state.isIn(BlockTags.LAPIS_ORES) || state.isIn(BlockTags.EMERALD_ORES)) {
            return true;
        }
        Block block = state.getBlock();
        return block == Blocks.ANCIENT_DEBRIS || block == Blocks.NETHER_QUARTZ_ORE || block == Blocks.NETHER_GOLD_ORE;
    }
}
