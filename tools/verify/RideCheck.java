package com.tetogotchi.entity;

import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import com.tetogotchi.progression.TetogotchiData;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.network.packet.c2s.play.PlayerInputC2SPacket;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.border.WorldBorder;

import java.util.List;

public final class RideCheck {
    private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
        var unsafe = Class.forName("sun.misc.Unsafe");
        var field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), type));
    }

    private static final class Level extends ServerWorld {
        WorldBorder border;
        Companion teto;
        boolean client;
        Level() { super(null, null, null, null, null, null, false, 0, List.of(), false, null); }
        @Override public boolean isClient() { return client; }
        @Override public Entity getEntityById(int id) { return id == teto.getId() ? teto : null; }
        @Override public BlockState getBlockState(BlockPos pos) {
            return (pos.getY() < 0 ? Blocks.STONE : Blocks.AIR).getDefaultState();
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockView getChunkAsView(int x, int z) { return this; }
        @Override public boolean isChunkLoaded(int x, int z) { return true; }
        @Override public int getBottomY() { return -64; }
        @Override public int getHeight() { return 384; }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public boolean hasRain(BlockPos pos) { return false; }
        @Override public List<VoxelShape> getEntityCollisions(Entity entity, Box box) { return List.of(); }
        @Override public <T extends ParticleEffect> int spawnParticles(T effect, double x, double y, double z,
                int count, double dx, double dy, double dz, double speed) { return count; }
    }

    private static final class Rider extends ServerPlayerEntity {
        Level level;
        Entity vehicle;
        Text reply;
        Rider() { super(null, null, null, null); }
        @Override public ServerWorld getEntityWorld() { return level; }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isMainPlayer() { return level.client; }
        @Override public Entity getVehicle() { return vehicle; }
        @Override public boolean startRiding(Entity mount, boolean force, boolean emitEvent) {
            vehicle = mount;
            ((Companion) mount).seat(this);
            return true;
        }
        @Override public void sendMessage(Text message, boolean overlay) { reply = message; }
    }

    private static final class Companion extends TetoEntity {
        final Rider rider;
        Companion(Rider rider) {
            super(EntityType.WOLF, null);
            this.rider = rider;
            setWorld(rider.level);
            calculateDimensions();
            setPosition(0.5, 0, 0.5);
            setOnGround(true);
        }
        void seat(Rider player) { addPassenger(player); }
        @Override public boolean isOwner(LivingEntity player) { return player == rider; }
        @Override public boolean isTamed() { return true; }
        @Override protected EntityDimensions getBaseDimensions(EntityPose pose) { return EntityDimensions.fixed(0.6F, 1.8F); }
        @Override protected MoveEffect getMoveEffect() { return MoveEffect.NONE; }
        @Override protected void fall(double height, boolean ground, BlockState state, BlockPos pos) { }
        @Override protected void tickCramming() { }
        @Override public void playSound(SoundEvent sound, float volume, float pitch) { }
    }

    private static Companion create(int friendship) throws ReflectiveOperationException {
        var level = allocate(Level.class);
        level.border = new WorldBorder();
        var rider = allocate(Rider.class);
        rider.level = level;
        var pos = Entity.class.getDeclaredField("pos");
        pos.setAccessible(true);
        pos.set(rider, new Vec3d(0.5, 0, 0.5));
        level.teto = new Companion(rider);
        level.teto.progression().setSkillXp(SkillBranch.FRIENDSHIP, SkillBranch.FRIENDSHIP.xpForLevel(friendship));
        return level.teto;
    }

    private static void tick(Companion teto, boolean jump) {
        var packet = new PlayerInputC2SPacket(new PlayerInput(false, false, false, false, jump, false, false));
        teto.rider.setPlayerInput(packet.input());
        teto.tickMountJumps(teto.rider);
        Vec3d velocity = teto.getVelocity();
        double y = teto.getY() + velocity.y;
        double nextVelocity = (velocity.y - 0.08D) * 0.98D;
        if (y <= 0.0D) {
            y = 0.0D;
            nextVelocity = 0.0D;
            teto.setOnGround(true);
        } else {
            teto.setOnGround(false);
        }
        teto.setPosition(teto.getX(), y, teto.getZ());
        teto.setVelocity(velocity.x, nextVelocity, velocity.z);
    }

    private static void repeatedJumps() throws ReflectiveOperationException {
        // Exercise jump edges across landings, including presses just below the charge threshold.
        for (int cycle = 0; cycle < 128; cycle++) {
            var pet = create(3);
            var data = pet.progression();
            data.addUnlock(TetogotchiData.UNLOCK_HYPER_JUMP);
            data.addUnlock(TetogotchiData.UNLOCK_DOUBLE_JUMP);
            if (!pet.mountPlayer(pet.rider)) throw new AssertionError("mount cycle=" + cycle);
            int tap = 1 + cycle % 19;
            int gap = 1 + cycle / 19;
            for (int i = 0; i < tap; i++) tick(pet, true);
            if (!pet.isOnGround()) throw new AssertionError("early charge cycle=" + cycle);
            for (int i = 0; i < gap; i++) tick(pet, false);
            double before = pet.getY();
            tick(pet, true);
            if (before <= 0 || Math.abs(pet.getY() - before - 0.72) > 0.0001)
                throw new AssertionError("second press cycle=" + cycle + " gap=" + gap + " y=" + before);
            tick(pet, false);
            tick(pet, true);
            for (int i = 0; i < 25; i++) tick(pet, false);
            if (!pet.isOnGround() || data.getStat(StatType.DOUBLE_JUMPS) != 1)
                throw new AssertionError("airborne replay cycle=" + cycle);
            double peak = 0;
            for (int i = 0; i < 40 + cycle % 22; i++) {
                tick(pet, true);
                peak = Math.max(peak, pet.getY());
            }
            tick(pet, false);
            if (!pet.isOnGround() || Math.abs(peak - 2.5168) > 0.001 || data.getStat(StatType.MOUNT_JUMPS) != 1
                    || data.getStat(StatType.DOUBLE_JUMPS) != 1 || data.getStat(StatType.HYPER_JUMPS) != 1)
                throw new AssertionError("charge after double jump cycle=" + cycle + " peak=" + peak);
        }
        System.out.println("RideCheck: 128 tap, double, repeated input, landing and hyper schedules passed");
    }

    public static void run() throws Exception {
        var teto = create(3);
        if (!teto.mountPlayer(teto.rider)) throw new AssertionError("safe mount at friendship 3");
        tick(teto, true);
        double first = teto.getY(), peak = first;
        for (int i = 0; i < 20; i++) {
            tick(teto, false);
            peak = Math.max(peak, teto.getY());
        }
        int jumps = teto.progression().getStat(StatType.MOUNT_JUMPS);
        System.out.println("RideCheck normal: first=" + first + " peak=" + peak + " jumps=" + jumps);
        if (!(Math.abs(first - 0.42) < 0.0001 && Math.abs(peak - 1.2522) < 0.001 && jumps == 1))
            throw new AssertionError("rider Space must move Teto like a player");
        var low = create(2);
        if (low.mountPlayer(low.rider) || low.canAddPassenger(low.rider) || low.rider.reply == null || low.emotionAnger() != 0)
            throw new AssertionError("friendship below 3 must refuse riding");
        for (int i = 0; i < 2; i++) {
            low.age += 10;
            if (low.mountPlayer(low.rider)) throw new AssertionError("repeat mount");
        }
        if (low.emotionAnger() == 0 || low.visualAction() != TetoAction.ANGRY) throw new AssertionError("insistence");
        var hyper = create(3);
        hyper.progression().addUnlock(TetogotchiData.UNLOCK_HYPER_JUMP);
        if (!hyper.mountPlayer(hyper.rider)) throw new AssertionError("hyper mount");
        tick(hyper, true);
        tick(hyper, false);
        if (Math.abs(hyper.getY() - 0.42) > 0.0001) throw new AssertionError("tap with hyper unlocked");
        for (int i = 0; i < 20; i++) tick(hyper, false);
        for (int i = 0; i < 20; i++) tick(hyper, true);
        double charged = hyper.getY(), high = charged;
        for (int i = 0; i < 20; i++) {
            tick(hyper, true);
            high = Math.max(high, hyper.getY());
        }
        System.out.println("RideCheck hyper: first=" + charged + " peak=" + high);
        if (hyper.progression().getStat(StatType.HYPER_JUMPS) != 1 || Math.abs(charged - 0.62) > 0.0001
                || Math.abs(high - 2.5168) > 0.001 || hyper.progression().getStat(StatType.MOUNT_JUMPS) != 1)
            throw new AssertionError("Jump Boost II hyper jump");
        System.out.println("RideCheck: friendship gate and hyper jump passed");
        repeatedJumps();
    }
}
