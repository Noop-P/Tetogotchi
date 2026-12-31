package com.tetogotchi.entity;

import com.tetogotchi.entity.ai.TetoChoreGoal;
import com.tetogotchi.entity.ai.TetoDeliverGoal;
import com.tetogotchi.entity.ai.TetoFleeGoal;
import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import com.tetogotchi.entity.ai.TetoFollowOwnerGoal;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import com.tetogotchi.progression.TetogotchiData;
import com.tetogotchi.registry.TetoSound;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CropBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityEquipment;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.pathing.MobNavigation;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.storage.NbtReadView;
import net.minecraft.storage.NbtWriteView;
import net.minecraft.text.Text;
import net.minecraft.util.ErrorReporter;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

public final class PriorityCheck {
    private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
        var unsafe = Class.forName("sun.misc.Unsafe");
        var field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), type));
    }

    private static final class Level extends ServerWorld {
        long dayOffset;
        @Override public long getTimeOfDay() { return 2000L + dayOffset; }
        @Override public long getTime() { return 0; }
        java.util.Map<BlockPos, BlockState> placed;
        @Override public boolean setBlockState(BlockPos p, BlockState s, int flags, int depth) {
            placed.put(p.toImmutable(), s);
            return true;
        }
        @Override public void sendEntityStatus(Entity entity, byte status) { }
        @Override public boolean isDay() { return !night; }
        @Override public net.minecraft.registry.RegistryKey<net.minecraft.world.World> getRegistryKey() {
            return net.minecraft.world.World.OVERWORLD;
        }
        @Override public net.minecraft.world.border.WorldBorder getWorldBorder() { return border; }
        net.minecraft.world.border.WorldBorder border;
        @Override public List<net.minecraft.util.shape.VoxelShape> getEntityCollisions(Entity entity, Box box) { return List.of(); }
        boolean night;
        boolean ore, lava;
        boolean fire;
        @Override public net.minecraft.world.BlockView getChunkAsView(int x, int z) { return this; }
        @Override public int getBottomY() { return -64; }
        @Override public int getHeight() { return 384; }
        @Override public <T extends net.minecraft.particle.ParticleEffect> int spawnParticles(T effect, double x, double y, double z,
                int count, double dx, double dy, double dz, double speed) { return count; }
        @Override public net.minecraft.fluid.FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        List<LivingEntity> mobs;
        private Level() { super(null, null, null, null, null, null, false, 0, List.of(), false, null); }
        @Override public boolean isNight() { return night; }
        @Override public boolean isChunkLoaded(int x, int z) { return true; }
        @Override public BlockState getBlockState(BlockPos pos) {
            if (placed != null && placed.containsKey(pos)) return placed.get(pos);
            if (placed != null && pos.getY() < 0) return Blocks.STONE.getDefaultState();
            if (fire && pos.equals(BlockPos.ORIGIN.east())) return Blocks.FIRE.getDefaultState();
            if (fire && pos.getY() < 0) return Blocks.STONE.getDefaultState();
            if (ore && pos.equals(BlockPos.ORIGIN.east(2))) return Blocks.IRON_ORE.getDefaultState();
            if (lava && pos.equals(BlockPos.ORIGIN.east(3))) return Blocks.LAVA.getDefaultState();
            return pos.equals(BlockPos.ORIGIN.east()) ? Blocks.WHEAT.getDefaultState().with(CropBlock.AGE, 7)
                    : Blocks.AIR.getDefaultState();
        }
        @Override public <T extends Entity> List<T> getEntitiesByClass(Class<T> type, Box box, Predicate<? super T> filter) {
            return mobs.stream().filter(type::isInstance).map(type::cast).filter(filter).toList();
        }
    }

    private static final class Listener extends ServerPlayNetworkHandler {
        PlaySoundS2CPacket last;
        int count;
        Listener() { super(null, null, null, null); }
        @Override public void sendPacket(Packet<?> packet) {
            if (packet instanceof PlaySoundS2CPacket sound) {
                last = sound;
                count++;
            }
        }
    }

    private static final class Owner extends ServerPlayerEntity {
        Level level;
        PlayerInventory bag;
        boolean sneaking;
        boolean grounded;
        @Override public boolean isOnGround() { return grounded; }
        @Override public ItemStack getEquippedStack(net.minecraft.entity.EquipmentSlot slot) { return ItemStack.EMPTY; }
        Owner() { super(null, null, null, null); }
        @Override public ServerWorld getEntityWorld() { return level; }
        @Override public BlockPos getBlockPos() { return BlockPos.ofFloored(getEntityPos()); }
        @Override public PlayerInventory getInventory() { return bag; }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isSleeping() { return false; }
        @Override public boolean isOnFire() { return false; }
        @Override public boolean isSneaking() { return sneaking; }
        @Override public boolean isInCreativeMode() { return false; }
        @Override public ItemStack getMainHandStack() { return bag.getStack(0); }
        @Override public ItemStack getOffHandStack() { return bag.getStack(PlayerInventory.OFF_HAND_SLOT); }
        @Override public void sendMessage(Text message, boolean overlay) { }
    }

    private static final class Hunter extends ZombieEntity {
        Hunter() { super(EntityType.ZOMBIE, null); initGoals(); }
        boolean targetsCompanion() throws ReflectiveOperationException {
            var type = net.minecraft.entity.ai.goal.ActiveTargetGoal.class.getDeclaredField("targetClass");
            type.setAccessible(true);
            for (var entry : targetSelector.getGoals()) {
                if (entry.getGoal() instanceof net.minecraft.entity.ai.goal.ActiveTargetGoal<?> goal
                        && type.get(goal) == TetoEntity.class) return true;
            }
            return false;
        }
    }

    private static final class Navigation extends MobNavigation {
        int moves;
        double targetX, targetZ;
        boolean reachable = true;
        boolean crossingDoor;
        @Override public boolean isIdle() { return !crossingDoor && super.isIdle(); }
        Navigation(Companion teto) { super(teto, null); }
        @Override public boolean startMovingTo(double x, double y, double z, double speed) {
            moves++;
            targetX = x;
            targetZ = z;
            return reachable;
        }
        @Override public boolean startMovingTo(Entity target, double speed) {
            return startMovingTo(target.getX(), target.getY(), target.getZ(), speed);
        }
        @Override public net.minecraft.entity.ai.pathing.Path findPathTo(BlockPos target, int distance) {
            return new net.minecraft.entity.ai.pathing.Path(List.of(new net.minecraft.entity.ai.pathing.PathNode(
                    target.getX(), target.getY(), target.getZ())), target, reachable);
        }
        @Override public boolean startMovingAlong(net.minecraft.entity.ai.pathing.Path path, double speed) {
            return startMovingTo(path.getTarget().getX() + 0.5, 0, 0, speed);
        }
    }

    private static final class Companion extends TetoEntity {
        Owner owner;
        final Navigation nav;
        boolean obscured;
        @Override public boolean canSee(Entity target) { return !obscured; }
        Companion(Owner owner) {
            super(EntityType.WOLF, null);
            this.owner = owner;
            setWorld(owner.level);
            nav = new Navigation(this);
            initGoals();
            setMode(TetoMode.FOLLOW);
        }
        @Override public LivingEntity getOwner() { return owner; }
        @Override public boolean isOwner(LivingEntity player) { return owner == player; }
        @Override public Navigation getNavigation() { return nav; }
        @Override Optional<BlockPos> findBedHeadNear(BlockPos pos, int radius) {
            return owner.level.placed == null ? Optional.of(pos.west(7)) : super.findBedHeadNear(pos, radius);
        }
        int roomRequests;
        @Override public void sayChat(String key, Object... args) { if (key.equals("room_ask")) roomRequests++; }
        String warning;
        @Override void requestDistressChat(String key) { warning = key; }
        @Override public void requestFluidChat(String key) { warning = key; }
        @Override public void syncToOwner(ServerPlayerEntity player) { }
    }

    private final List<String> failures = new ArrayList<>();
    private int checks;

    private void expect(boolean passes, String name) {
        checks++;
        if (!passes) failures.add(name);
    }

    public static void run() throws ReflectiveOperationException {
        new PriorityCheck().exercise();
    }

    private void rest(Owner owner, java.lang.reflect.Field pos) throws ReflectiveOperationException {
        var world = owner.level;
        world.border = new net.minecraft.world.border.WorldBorder();
        world.placed = new java.util.HashMap<>();
        var bed = net.minecraft.block.Blocks.RED_BED.getDefaultState().with(net.minecraft.block.BedBlock.FACING, net.minecraft.util.math.Direction.NORTH);
        var head = BlockPos.ORIGIN.north();
        world.placed.put(head, bed.with(net.minecraft.block.BedBlock.PART, net.minecraft.block.enums.BedPart.HEAD));
        world.placed.put(head.south(), bed.with(net.minecraft.block.BedBlock.PART, net.minecraft.block.enums.BedPart.FOOT));
        pos.set(owner, new Vec3d(1.5, 0, -0.5));
        owner.setUuid(java.util.UUID.randomUUID());
        var pet = new Companion(owner);
        pet.setSilent(true);
        pet.setOwnerUuid(owner.getUuid());
        pet.setPosition(1.5, 0, -0.5);
        for (int duration : new int[]{99, 100}) {
            pet.age += 50;
            pet.bedLockTicks = 0;
            pet.emptyHandInteract(owner);
            if (!pet.isSleeping()) throw new AssertionError("empty hand beside bed must start sleep");
            for (int i = 0; i < duration; i++) { pet.age++; pet.tickSleeping(); }
            expect(pet.progression().getStat(StatType.SLEEP_TOGETHER) == 0, "no credit before waking");
            pet.wakeUpFromBed();
            pet.wakeUpFromBed();
            expect(pet.progression().getStat(StatType.SLEEP_TOGETHER) == (duration == 100 ? 1 : 0), "rest duration " + duration);
            expect(!world.getBlockState(head).get(net.minecraft.block.BedBlock.OCCUPIED), "bed released");
            pet.setPosition(1.5, 0, -0.5);
        }
        owner.setYaw(90);
        pet.setPosition(2.5, 0, -0.5);
        pet.rest.tickGreeting();
        expect(pet.visualAction() != TetoAction.HUG && pet.nav.targetX < owner.getX(), "walk in front before greeting");
        pet.setPosition(0.6, 0, -0.5);
        pet.setOnGround(false);
        pet.rest.tickGreeting();
        expect(pet.visualAction() != TetoAction.HUG, "wait for landing before greeting");
        pet.setOnGround(true);
        pet.obscured = true;
        pet.rest.tickGreeting();
        expect(pet.visualAction() != TetoAction.HUG, "no greeting through a wall");
        pet.obscured = false;
        pet.rest.tickGreeting();
        expect(pet.visualAction() == TetoAction.HUG, "friendly wake hug without romance");
        pet.clearVisualAction();
        pet.rest.tickGreeting();
        expect(pet.visualAction() != TetoAction.HUG, "one greeting per sleep");
        var room = head.east(4);
        world.placed.put(room, world.placed.get(head));
        world.placed.put(room.south(), world.placed.get(head.south()));
        world.placed.put(head, world.placed.get(head).with(net.minecraft.block.BedBlock.OCCUPIED, true));
        pet.bedLockTicks = 0;
        pet.fatigue = 80;
        pet.updateMindState();
        expect(pet.isHeadingToBed() && pet.nav.targetX == 4.5, "skip occupied bed on a daytime fatigue route");
        pet.commandStop(owner);
        expect(!pet.isHeadingToBed() && !pet.isSleeping(), "stop cancels active bed route");
        world.placed.put(head, world.placed.get(head).with(net.minecraft.block.BedBlock.OCCUPIED, false));
        pet.markRomanceHome(owner);
        pet.markRomanceHome(owner);
        expect(pet.hasHome() && pet.roomRequests == 1, "home before romance, one request");
        pos.set(owner, new Vec3d(4.5, 0, -0.5));
        pet.markRoom(owner);
        pet.setPosition(-4.5, 0, -0.5);
        pet.commandHome(owner);
        expect(pet.isHeadingToBed() && pet.nav.targetX == 4.5 && pet.getX() == -4.5, "walk to room without teleporting");
        for (int cycle=0; cycle<140; cycle++) {
            pet.age++;
            pet.nav.crossingDoor = true;
            pet.horizontalCollision = true;
            pet.setOnGround(true);
            pet.setVelocity(Vec3d.ZERO);
            pet.tickSmartMovement();
            if (pet.getVelocity().y>0) throw new AssertionError("unrequested jump at door age="+pet.age);
            pet.nav.crossingDoor = false;
            pet.horizontalCollision = false;
            pet.setOnGround(false);
            pet.nav.reachable=false;
            pet.rest.seek(false);
            if (!pet.isHeadingToBed()) throw new AssertionError("lost route while airborne at door age="+pet.age);
            pet.setOnGround(true);
            pet.nav.reachable=true;
            pet.rest.seek(false);
            if (!pet.isHeadingToBed()) throw new AssertionError("lost route on landing");
        }
        System.out.println("Home: 140 door collisions, interrupted paths and landings");
        for (int cycle=0;cycle<128;cycle++) {
            pet.commandStop(owner);
            pet.age+=10;
            pet.setPosition(-4.5-cycle%5,0,-.5);
            pos.set(owner,pet.getEntityPos().add(1.25,0,0));
            pet.commandCall(owner);
            pet.tickCalled();
            pet.updateMindState();
            if (!pet.followsClosely() || pet.isHeadingToBed()) throw new AssertionError("automatic rest overrode recall "+cycle);
            pet.commandHome(owner);
            pet.updateMindState();
            if (!pet.isHeadingToBed() || pet.nav.targetX!=4.5) throw new AssertionError("explicit home lost after recall "+cycle);
        }
        System.out.println("Home: 128 explicit routes after close recall, no unsolicited naps");
        pet.setPosition(-4.5,0,-.5);
        pos.set(owner,new Vec3d(4.5,0,-.5));
        pet.commandStop(owner);
        pet.nav.reachable = false;
        pet.commandHome(owner);
        expect(!pet.isHeadingToBed() && pet.mode() == TetoMode.STAY && pet.getX() == -4.5, "unreachable home waits");
        pet.nav.reachable = true;
        world.placed.remove(head);
        pet.commandHome(owner);
        expect(!pet.isHeadingToBed() && pet.mode() == TetoMode.STAY, "broken home bed blocks command");
        world.placed = null;
        pos.set(owner, new Vec3d(10, 0, 0));
    }

    private static void dayOff(Owner owner, java.lang.reflect.Field pos) throws ReflectiveOperationException {
        var day = NbtWriteView.create(ErrorReporter.EMPTY);
        day.putString("TetoMood", "LAZY");
        for (int cycle = 0; cycle < 128; cycle++) {
            var pet = new Companion(owner);
            pet.age = 10 + cycle * 19;
            pos.set(owner, new Vec3d(1 + (cycle % 16) * 0.25, 0, (cycle / 16) * 0.25));
            boolean mining = (cycle & 1) != 0;
            owner.level.ore = mining;
            if (mining) pet.tetoInventory().setStack(TetoInventory.BACKPACK_START, new ItemStack(Items.IRON_PICKAXE));
            var goal = new TetoChoreGoal(pet, 1.1);
            goal.preferOuting(mining);
            if (!goal.canStart()) throw new AssertionError("work unavailable before rest cycle=" + cycle);
            goal.start();
            pet.life.read(NbtReadView.create(ErrorReporter.EMPTY, DynamicRegistryManager.EMPTY, day.getNbt()));
            if (!pet.dayOff() || goal.shouldContinue()) throw new AssertionError("rest did not stop work cycle=" + cycle);
            goal.stop();
            var saved = NbtWriteView.create(ErrorReporter.EMPTY);
            pet.life.write(saved);
            pet.life.read(NbtReadView.create(ErrorReporter.EMPTY, DynamicRegistryManager.EMPTY, saved.getNbt()));
            goal.preferOuting(mining);
            pet.obscured = true;
            if (!pet.dayOff() || goal.canStart() || pet.life.persuade(owner, "please help"))
                throw new AssertionError("rest bypassed after reload cycle=" + cycle);
            pet.obscured = false;
            String ask = mining ? "помоги, пожалуйста" : "please help";
            if (pet.life.persuade(owner, "потом") || !pet.life.persuade(owner, ask) || pet.dayOff()
                    || pet.life.persuade(owner, ask) || !goal.canStart() || !goal.shouldContinue())
                throw new AssertionError("work after explicit request cycle=" + cycle);
            goal.stop();
        }
        owner.level.ore = false;
        System.out.println("Day off: 128 harvest/mining interruptions, reloads and requests passed");
    }

    private static void kissInvitation(Owner owner, java.lang.reflect.Field pos) throws ReflectiveOperationException {
        owner.grounded=true;
        for (int i=0;i<128;i++) {
            var pet=new Companion(owner);
            pet.setOnGround(true);
            pet.progression.addUnlock(TetogotchiData.UNLOCK_ROMANCE);
            pet.progression.setSkillXp(SkillBranch.FRIENDSHIP,SkillBranch.FRIENDSHIP.xpForLevel(10));
            pet.progression.setSkillXp(SkillBranch.ROMANCE,SkillBranch.ROMANCE.xpForLevel(2));
            pos.set(owner,new Vec3d(.8+(i%13)*.05,0,0));
            var invitation=NbtWriteView.create(ErrorReporter.EMPTY);
            invitation.putString("Conversation","KISS:"+(i+1)+":500:false:false");
            pet.dialogue.read(NbtReadView.create(ErrorReporter.EMPTY,DynamicRegistryManager.EMPTY,invitation.getNbt()));
            int joy=pet.joy;
            if (i%2==0) pet.requestKiss(owner);
            else if (!pet.dialogue.answerChat(owner,i%4==1 ? "я тебя поцелую" : "i'll kiss you")) throw new AssertionError("missing first kiss reply");
            if (pet.dialogue.occupied() || pet.visualAction()!=TetoAction.RECEIVE_KISS || pet.dialogue.answerChat(owner,"yes"))
                throw new AssertionError("player's kiss did not consume Teto's invitation "+i);
            pet.requestKiss(owner);
            pet.getDataTracker().set(TetoEntity.ACTION_TICKS,25-i%8);
            switch (i%4) {
                case 0 -> owner.hurtTime=1;
                case 1 -> pet.obscured=true;
                case 2 -> pos.set(owner,new Vec3d(4,0,0));
                default -> pet.commandStop(owner);
            }
            pet.romance.tickContact();
            if (pet.joy!=joy || pet.visualAction()==TetoAction.RECEIVE_KISS || pet.kissSpam!=0 || pet.progression.getStat(StatType.ROMANCE_KISSES)!=0)
                throw new AssertionError("cancel or replay before kiss contact "+i);
            owner.hurtTime=0;
        }
        owner.grounded=false;
        System.out.println("Kiss invitation: 128 key and RU/EN replies, duplicate inputs and pre-contact interruptions");
    }

    private static void healing(Owner owner) {
        for (int cycle=0; cycle<144; cycle++) {
            int days=5+cycle%3;
            boolean left=cycle%2==0, wrapped=cycle%12>=6;
            var pet=new Companion(owner);
            var aid=pet.fireworks.aid;
            owner.level.dayOffset=cycle*1777L;
            var state=NbtWriteView.create(ErrorReporter.EMPTY);
            state.put("BurnOwner",net.minecraft.util.Uuids.INT_STREAM_CODEC,owner.getUuid());
            state.putBoolean("BurnLeft",left);
            state.putString("BurnPhase",wrapped?"WELL":"PAIN");
            state.putLong("BurnStart",owner.level.getTimeOfDay());
            state.putInt("BurnDurationDays",days);
            state.putInt("BurnDays",days);
            if (wrapped) state.putLong("BurnWrappedUntil",owner.level.getTimeOfDay()+days*24000L);
            aid.read(NbtReadView.create(ErrorReporter.EMPTY,DynamicRegistryManager.EMPTY,state.getNbt()));
            owner.level.dayOffset+=days*24000L-1;
            aid.tick(owner);
            if (pet.burnHand().side!=(left?1:-1) || pet.burnHand().wrapped()!=wrapped || aid.sore()==wrapped)
                throw new AssertionError("burn disappeared before day "+days+" cycle="+cycle);
            var saved=NbtWriteView.create(ErrorReporter.EMPTY);
            aid.write(saved);
            if (saved.getNbt().getInt("BurnDurationDays",0)!=days || saved.getNbt().getInt("BurnDays",0)!=days)
                throw new AssertionError("burn duration or reports lost on save "+cycle);
            aid.read(NbtReadView.create(ErrorReporter.EMPTY,DynamicRegistryManager.EMPTY,saved.getNbt()));
            owner.level.dayOffset++;
            aid.tick(owner);
            if (aid.busy() || pet.burnHand()!=BurnHand.CLEAR) throw new AssertionError("burn lingered "+cycle);
        }
        owner.level.dayOffset=0;
        System.out.println("Burn: 144 reloads, both hands, untreated and bandaged, 5/6/7 game days at expiry -1/0");
    }

    private static void recall(Owner owner, java.lang.reflect.Field pos) throws ReflectiveOperationException {
        for (int cycle = 0; cycle < 128; cycle++) {
            var pet = new Companion(owner);
            pet.setMode(cycle % 2 == 0 ? TetoMode.STAY : TetoMode.FOLLOW);
            pos.set(owner, new Vec3d(1.4, 0, 0));
            pet.commandCall(owner);
            for (int tick = 0; tick <= 600; tick++) pet.tickCalled();
            var route = new TetoFollowOwnerGoal(pet, 1.1, 8, 4.5F, false);
            if (pet.mode() != TetoMode.FOLLOW || route.canStart()) throw new AssertionError("call should settle beside owner in FOLLOW");
            pos.set(owner, new Vec3d(2.1 + cycle / 128.0, 0, 0));
            if (!route.canStart()) throw new AssertionError("call lost after arrival + 601 ticks, cycle=" + cycle);
            route.start();
            route.tick();
            pos.set(owner, new Vec3d(1.2, 0, 0));
            if (route.shouldContinue()) throw new AssertionError("walked through owner");
            route.stop();
            pet.commandStop(owner);
            pos.set(owner, new Vec3d(10, 0, 0));
            if (pet.mode() != TetoMode.STAY || route.canStart()) throw new AssertionError("resumed after stop");
        }
        System.out.println("Recall: 128 calls, arrival, 601 ticks, renewed travel and explicit stops");
        owner.level.placed=new java.util.HashMap<>();
        owner.level.border=new net.minecraft.world.border.WorldBorder();
        owner.grounded=true;
        for (int i=0;i<128;i++) {
            var pet=new Companion(owner);
            var origin=new Vec3d(8.1+i%9*.1,0,8.1+i%7*.13);
            pos.set(owner,origin);
            owner.setYaw(i*360F/128);
            var forward=Vec3d.fromPolar(0,owner.getYaw());
            pet.setPosition(origin.add(forward.multiply(i%2==0 ? .72 : 1.35)));
            pet.commandCall(owner);
            pet.tickCalled();
            var route=new TetoFollowOwnerGoal(pet,1.1,8,4.5F,false);
            if (!route.canStart()) throw new AssertionError("settled in front or too close after recall "+i);
            route.start();
            route.tick();
            var target=new Vec3d(pet.nav.targetX,0,pet.nav.targetZ);
            if (target.distanceTo(origin)<1 || target.distanceTo(origin)>2 || origin.subtract(target).dotProduct(forward)<.8)
                throw new AssertionError("wrong trailing target "+i+" "+target);
            pet.setPosition(target);
            if (route.shouldContinue()) throw new AssertionError("did not settle behind owner "+i);
            route.stop();
            owner.setYaw(owner.getYaw()+180);
            if (route.canStart()) throw new AssertionError("circled a stationary owner "+i);
        }
        owner.level.placed=null;
        owner.grounded=false;
        System.out.println("Recall: 128 headings and offsets, rear spacing and stationary turns");
    }

    private static void loan(Owner owner, java.lang.reflect.Field pos) throws ReflectiveOperationException {
        pos.set(owner, new Vec3d(1.5,0,0));
        owner.setUuid(java.util.UUID.randomUUID());
        var other=allocate(Owner.class);
        other.level=owner.level;
        other.setUuid(java.util.UUID.randomUUID());
        other.bag=new PlayerInventory(other,new EntityEquipment());
        pos.set(other,owner.getEntityPos());
        for (int i=0;i<128;i++) {
            var pet=new Companion(owner);
            pet.coat.offer(owner);
            if (i%4==0) {
                pet.owner=other;
                if (pet.dialogue.answerChat(other,"yes")) throw new AssertionError("new owner used previous coat consent");
                continue;
            }
            if (!pet.dialogue.answerChat(owner,"yes")) throw new AssertionError("valid consent rejected");
            pet.getDataTracker().set(TetoEntity.ACTION_TICKS,40-(i/4)%24);
            if (i%4==1) pet.owner=other;
            if (i%4==2) owner.hurtTime=1;
            if (i%4==3) pet.hurtTime=1;
            pet.coat.tick(pet.owner);
            owner.hurtTime=0;
            if (pet.visualAction()==TetoAction.LEND_COAT || pet.coatLent() || !other.bag.isEmpty())
                throw new AssertionError("coat handoff survived interruption cycle="+i);
        }
        System.out.println("Puffer: 128 consent, ownership and damage interruptions before contact");
        for (int cycle=0;cycle<128;cycle++) {
            var pet = new Companion(owner);
            owner.bag = new PlayerInventory(owner, new EntityEquipment());
            pet.coat.offer(owner);
            boolean accept = cycle%4 != 0;
            if (!pet.dialogue.answerChat(owner, accept ? "да" : "нет")) throw new AssertionError("unanswered coat offer");
            if (pet.dialogue.answerChat(owner,"yes")) throw new AssertionError("accepted a duplicate answer");
            if (cycle%4==1) pet.commandStop(owner);
            if (cycle%4==2) for(int i=0;i<36;i++) owner.bag.setStack(i,new ItemStack(Items.STONE));
            if (cycle%4==3) pet.obscured = true;
            for(int i=0;i<=40;i++) {
                pet.age++;
                pet.coat.tick(owner);
                if (pet.actionTicks()>0) pet.getDataTracker().set(TetoEntity.ACTION_TICKS,pet.actionTicks()-1);
            }
            if (pet.coatLent() || owner.bag.count(Items.STONE)!=(cycle%4==2?36:0) || cycle%4!=2 && !owner.bag.isEmpty())
                throw new AssertionError("invalid transfer cycle="+cycle);
        }
        System.out.println("Puffer: 128 refused, stopped, full or obstructed exchanges; registered item tested in LiveJudge");
    }

    private void exercise() throws ReflectiveOperationException {
        var world = allocate(Level.class);
        world.mobs = List.of();
        var owner = allocate(Owner.class);
        owner.level = world;
        owner.bag = new PlayerInventory(owner, new EntityEquipment());
        var pos = Entity.class.getDeclaredField("pos");
        pos.setAccessible(true);
        loan(owner, pos);
        kissInvitation(owner, pos);
        healing(owner);
        recall(owner, pos);
        pos.set(owner, new Vec3d(10, 0, 0));
        var teto = new Companion(owner);
        rest(owner, pos);
        var follow = new TetoFollowOwnerGoal(teto, 1.1, 8, 4.5F, false);
        world.night = true;
        teto.updateMindState();
        expect(teto.isHeadingToBed() && teto.nav.moves == 1, "night bed search");
        world.night = false;
        teto.updateMindState();
        expect(!teto.isHeadingToBed() && follow.canStart(), "follow at dawn");
        int paths = teto.nav.moves;
        follow.start();
        follow.tick();
        expect(teto.nav.moves == paths + 1, "no duplicate follow route on first tick");
        follow.stop();
        world.night = true;
        teto.nav.reachable = false;
        teto.updateMindState();
        expect(!teto.isHeadingToBed() && follow.canStart(), "failed bed route");
        teto.nav.reachable = true;
        teto.updateMindState();
        teto.commandStop(owner);
        int before = teto.nav.moves;
        teto.updateMindState();
        expect(!teto.isHeadingToBed() && teto.nav.moves == before, "stay at night");
        teto.offendedTicks = 60;
        teto.tickOffendedAvoidance();
        expect(teto.nav.moves == before, "stay when offended");
        teto.offendedTicks = 0;
        var zombie = new ZombieEntity(EntityType.ZOMBIE, null);
        expect(new Hunter().targetsCompanion(), "zombie target selector includes companion under Fabric");
        teto.setTarget(zombie);
        expect(teto.getTarget() == null, "stay rejects pursuit");

        world.night = false;
        teto = new Companion(owner);
        var flee = new TetoFleeGoal(teto, 1.45);
        var creeper = new CreeperEntity(EntityType.CREEPER, null);
        creeper.setPosition(2, 0, 0);
        world.mobs = List.of(creeper);
        teto.commandCall(owner);
        teto.updateMindState();
        teto.tickCalled();
        expect(teto.nearestThreat() == creeper && teto.isFrightened() && flee.canStart() && teto.nav.moves == 0,
                "creeper interrupts call");
        teto.commandCall(owner);
        expect(teto.isCalled() && flee.canStart(), "second call cannot cancel flight");
        flee.start();
        expect(teto.nav.targetX < 0, "retreat away from creeper between companion and owner");
        expect("scared".equals(teto.warning), "creeper escape warning");
        teto.commandStop(owner);
        expect(flee.shouldContinue() && !teto.isCalled(), "stay permits emergency escape");
        teto.setMode(TetoMode.FOLLOW);
        teto.offendedTicks = 60;
        teto.restTicks = 60;
        teto.setVisualAction(TetoAction.REST, 60);
        teto.setHealth(1);
        world.mobs = List.of(zombie);
        teto.updateMindState();
        expect(teto.isFrightened() && flee.canStart(), "wounded retreat during offense and rest");
        teto.setVisualAction(TetoAction.HUG, 30);
        expect(flee.canStart(), "gesture cannot block retreat");
        teto.commandCall(owner);
        world.mobs = List.of();
        teto.updateMindState();
        teto.tickCalled();
        expect(!flee.canStart() && !teto.isCalled(), "offense blocks recall after escape");
        teto.offendedTicks = 0;
        teto.commandCall(owner);
        teto.tickCalled();
        expect(teto.nav.targetX == 10, "call resumes after reconciliation");

        teto = new Companion(owner);
        world.fire = true;
        teto.setOnGround(true);
        teto.setFireTicks(100);
        var fire = new TetoFluidEscapeGoal(teto);
        expect(fire.canStart(), "fire interrupts follow immediately");
        fire.start();
        fire.tick();
        expect(teto.warning != null && teto.nav.moves > 0 && teto.nav.targetX < 0, "flee from fire even without water");
        fire.stop();
        world.fire = false;

        teto = new Companion(owner);
        var chores = new TetoChoreGoal(teto, 1.1);
        expect(!chores.canStart(), "distant follow before chores");
        pos.set(owner, new Vec3d(2, 0, 0));
        expect(chores.canStart(), "nearby harvest");
        chores.start();
        pos.set(owner, new Vec3d(8, 0, 0));
        expect(!chores.shouldContinue(), "interrupt harvest at follow threshold");
        chores.stop();
        chores.preferOuting(false);
        expect(chores.canStart() && chores.shouldContinue(), "requested gardening");
        chores.stop();
        world.ore = true;
        teto.tetoInventory().setStack(TetoInventory.BACKPACK_START, new ItemStack(Items.IRON_PICKAXE));
        chores.preferOuting(true);
        boolean planned = chores.canStart();
        int movesBeforeMining = teto.nav.moves;
        if (planned) {
            chores.start();
            chores.tick();
        }
        expect(planned && teto.nav.moves > movesBeforeMining && teto.nav.targetX == 2.5 && chores.shouldContinue(),
                "approach exposed ore with suitable pickaxe");
        world.lava = true;
        expect(!chores.shouldContinue(), "abort approach when lava flows next to ore");
        chores.stop();
        chores.preferOuting(true);
        expect(!chores.canStart(), "skip ore next to lava");
        world.ore = world.lava = false;

        dayOff(owner, pos);
        pos.set(owner, new Vec3d(2, 0, 0));
        var delivery = new TetoDeliverGoal(teto, 3.2);
        int slot = TetoInventory.BACKPACK_START;
        for (int i = 0; i < 6; i++) teto.tetoInventory().setStack(slot + i, new ItemStack(Items.STONE, 64));
        owner.sneaking = true;
        owner.bag.setStack(0, new ItemStack(Items.APPLE));
        expect(!delivery.canStart(), "sneak with item");
        owner.bag.setStack(0, ItemStack.EMPTY);
        expect(!delivery.canStart(), "emptying hand while crouching");
        owner.sneaking = false;
        delivery.canStart();
        owner.sneaking = true;
        expect(delivery.canStart(), "empty hand delivery");
        delivery.start();
        expect(owner.bag.count(Items.STONE) == 64 && !teto.tetoInventory().getStack(slot + 1).isEmpty(), "one stack");
        owner.bag.setStack(0, ItemStack.EMPTY);
        expect(!delivery.canStart(), "no repeat while crouching");
        owner.sneaking = false;
        delivery.canStart();
        owner.sneaking = true;
        expect(delivery.canStart(), "new gesture");
        var listener = allocate(Listener.class);
        var far = new Companion(owner);
        far.setPosition(5, 0, 0);
        far.requestHug(owner);
        expect(far.visualAction() != TetoAction.HUG && far.hugCooldown == 0, "no remote hug or cooldown");
        far.setPosition(3.501, 0, 0);
        far.requestHug(owner);
        expect(far.hugCooldown == 0, "no hug beyond 1.5");
        far.setPosition(3.5, 0, 0);
        far.obscured = true;
        far.requestHug(owner);
        expect(far.hugCooldown == 0, "no hug through wall");
        far.obscured = false;
        far.requestHug(owner);
        expect(far.visualAction() == TetoAction.HUG && far.hugCooldown > 0, "visible hug at exactly 1.5");
        owner.networkHandler = listener;
        var companion = new Companion(owner);
        companion.setPosition(9, 0, 0);
        companion.audio.progress(TetoSound.CLAIM);
        companion.audio.progress(TetoSound.UNLOCK);
        companion.audio.progress(TetoSound.LEVEL);
        companion.audio.tick();
        expect(listener.count == 1 && listener.last.getSound() == TetoSound.UNLOCK.event, "one unlock per batch");
        companion.progression.addUnlock(TetogotchiData.UNLOCK_ROMANCE);
        companion.progression.setSkillXp(SkillBranch.FRIENDSHIP, SkillBranch.FRIENDSHIP.xpForLevel(10));
        companion.progression.setSkillXp(SkillBranch.ROMANCE, SkillBranch.ROMANCE.xpForLevel(2));
        companion.setVisualAction(TetoAction.KISS, 30);
        companion.audio.tick();
        expect(listener.count == 1, "no early contact");
        companion.tracker().set(TetoEntity.ACTION_TICKS, 17);
        companion.audio.tick();
        expect(listener.count == 1, "no contact at seven blocks");
        companion.setPosition(owner.getX() + 1, 0, 0);
        companion.obscured = true;
        companion.audio.tick();
        expect(listener.count == 1, "no contact through walls");
        companion.obscured = false;
        companion.age = 13;
        companion.audio.tick();
        companion.audio.tick();
        expect(listener.count == 2 && listener.last.getSound() == TetoSound.KISS.event, "one personal contact cue");
        companion.audio.progress(TetoSound.CLAIM);
        companion.audio.tick();
        expect(listener.count == 2, "claim cooldown");
        companion.clearVisualAction();
        companion.age = 33;
        companion.audio.tick();
        expect(listener.count == 3 && listener.last.getVolume() < TetoSound.CLAIM.gain, "duck under contact");
        if (!failures.isEmpty()) throw new AssertionError("Priority " + failures.size() + "/" + checks + " failed: " + failures);
        System.out.println("PriorityCheck: " + checks + " passed");
    }
}
