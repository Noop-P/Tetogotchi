package com.tetogotchi.entity;

import com.tetogotchi.entity.ai.TetoChoreGoal;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.entity.player.PlayerAbilities;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.storage.NbtReadView;
import net.minecraft.storage.NbtWriteView;
import net.minecraft.util.ErrorReporter;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/** Server-free exercise of the real chore planner, food consumption, reservations and progress. */
public final class BreedingCheck {
    private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
        var unsafe = Class.forName("sun.misc.Unsafe");
        var field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), type));
    }

    private static final class Level extends ServerWorld {
        Level() { super(null, null, null, null, null, null, false, 0, List.of(), false, null); }
        long time;
        Companion current;
        List<Parent> herd;
        @Override public long getTime() { return time; }
        @Override public Entity getEntity(UUID id) {
            if (current.getUuid().equals(id)) return current;
            return herd.stream().filter(a -> a.getUuid().equals(id)).findFirst().orElse(null);
        }
        @Override public Entity getEntityById(int id) {
            return herd.stream().filter(a -> a.getId() == id).findFirst().orElse(null);
        }
        @Override public <T extends Entity> List<T> getEntitiesByClass(Class<T> type, Box box, Predicate<? super T> filter) {
            return herd.stream().filter(type::isInstance).map(type::cast).filter(filter).toList();
        }
    }

    private static final class Owner extends ServerPlayerEntity {
        Owner() { super(null, null, null, null); }
        @Override public PlayerAbilities getAbilities() { return new PlayerAbilities(); }
    }

    private static final class Parent extends AnimalEntity {
        Parent(Level world) { super(EntityType.PIG, null); setWorld(world); }
        @Override public PassiveEntity createChild(ServerWorld world, PassiveEntity mate) { return null; }
        @Override public boolean isBreedingItem(ItemStack stack) { return stack.isOf(Items.CARROT) || stack.isOf(Items.POTATO); }
        @Override public void lovePlayer(PlayerEntity player) { setLoveTicks(600); }
    }

    private static final class Companion extends TetoEntity {
        final Owner owner;
        int xp;
        Companion(Level level, Owner owner) {
            super(EntityType.WOLF, null);
            this.owner = owner;
            setWorld(level);
            level.current = this;
        }
        @Override public Owner getOwner() { return owner; }
        @Override public boolean canSee(Entity entity) { return true; }
        @Override public boolean addChoreProgress(StatType stat, int amount, SkillBranch branch, int points, String chat) {
            expect(stat == StatType.BREED_ANIMALS && amount == 1 && branch == SkillBranch.HUSBANDRY && points == 12, "reward");
            xp += points;
            return true;
        }
        TetoChoreGoal planFeed() throws Exception {
            var goal = new TetoChoreGoal(this, 1);
            var plan = TetoChoreGoal.class.getDeclaredMethod("findBreedingAction", ServerWorld.class, BlockPos.class, int.class, boolean.class);
            plan.setAccessible(true);
            expect((boolean) plan.invoke(goal, getEntityWorld(), BlockPos.ORIGIN, 8, false), "missing feed plan");
            return goal;
        }
        void feed(TetoChoreGoal goal) throws Exception {
            var give = TetoChoreGoal.class.getDeclaredMethod("feedAnimal");
            give.setAccessible(true);
            give.invoke(goal);
        }
        NbtCompound save() {
            var out = NbtWriteView.create(ErrorReporter.EMPTY);
            attention.write(out);
            return out.getNbt();
        }
        void load(NbtCompound nbt) {
            attention.read(NbtReadView.create(ErrorReporter.EMPTY, DynamicRegistryManager.EMPTY, nbt));
        }
        void poll() throws Exception {
            var check = TetoAttention.class.getDeclaredMethod("checkBreeding", ServerWorld.class);
            check.setAccessible(true);
            check.invoke(attention, getEntityWorld());
        }
    }

    private static void birth(Level world, Parent a, Parent b) {
        a.resetLoveTicks();
        b.resetLoveTicks();
        a.setBreedingAge(6000);
        b.setBreedingAge(6000);
        TetoBreeding.onBred(world, a, b);
    }

    private static void expect(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    public static void run() throws Exception {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        var level = allocate(Level.class);
        var owner = allocate(Owner.class);
        level.time = 3_000_000_000L;
        var a = new Parent(level);
        var b = new Parent(level);
        var c = new Parent(level);
        var d = new Parent(level);
        level.herd = List.of(a, b, c, d);
        var teto = new Companion(level, owner);
        var carrots = new ItemStack(Items.CARROT, 1);
        var potatoes = new ItemStack(Items.POTATO, 3);
        teto.inventory.setStack(TetoInventory.BACKPACK_START, carrots);
        teto.inventory.setStack(TetoInventory.BACKPACK_START + 1, potatoes);
        for (int i = 0; i < 4; i++) teto.feed(teto.planFeed());
        expect(carrots.isEmpty() && potatoes.isEmpty() && level.herd.stream().allMatch(teto::paired), "four parents / mixed feed");
        var saved = teto.save();
        teto = new Companion(level, owner);
        teto.load(saved);
        boolean restored = teto.save().getInt("TetoPairCount", 0) == 2 && level.herd.stream().allMatch(teto::paired);
        level.time += 106;
        birth(level, a, c);
        teto.poll();
        expect(teto.xp == 12 && teto.paired(b) && teto.paired(d), "first crossed birth");
        level.time += 18;
        birth(level, b, d);
        teto.poll();
        int crossed = teto.xp;
        for (Parent p : level.herd) { p.setBreedingAge(0); p.setLoveTicks(600); }
        teto.watchBreeding(a, b);
        birth(level, a, c);
        birth(level, b, d);
        teto.poll();
        int unrelated = teto.xp - crossed;
        for (Parent p : level.herd) p.setBreedingAge(0);
        level.herd = List.of(a, c, b);
        a.setLoveTicks(600);
        var portion = new ItemStack(Items.CARROT);
        teto.inventory.setStack(TetoInventory.BACKPACK_START, portion);
        var pending = teto.planFeed();
        b.setLoveTicks(600);
        teto.feed(pending);
        boolean external = teto.paired(a) && teto.paired(b) && !teto.paired(c) && !c.isInLove() && portion.getCount() == 1;
        expect(restored && crossed == 24 && unrelated == 0 && external,
                "reload=" + restored + " crossedXP=" + crossed + " unrelatedXP=" + unrelated + " external=" + external);

        b.setLoveTicks(0);
        expect(!teto.paired(a), "single externally fed partner");
        b.setLoveTicks(40);
        teto.watchBreeding(a, b);
        var shortWatch = teto.save();
        level.herd = List.of(a, c);
        level.time += 39;
        teto.load(shortWatch);
        expect(teto.paired(a) && teto.save().getInt("TetoPairCount", 0) == 1, "short reservation lost on reload");
        level.herd = List.of(a, b, c, d);
        level.time++;
        teto.load(shortWatch);
        birth(level, a, b);
        expect(teto.xp == 24 && !teto.save().contains("TetoPairCount"), "expired reservation revived");

        for (Parent p : level.herd) p.setBreedingAge(0);
        teto.inventory.setStack(TetoInventory.BACKPACK_START, new ItemStack(Items.CARROT, 4));
        for (int i = 0; i < 4; i++) teto.feed(teto.planFeed());
        birth(level, b, a);
        birth(level, c, d);
        TetoBreeding.onBred(level, c, d);
        teto.poll();
        expect(teto.xp == 48 && !teto.save().contains("TetoPairCount"), "normal herd / duplicate notification");
    }

}
