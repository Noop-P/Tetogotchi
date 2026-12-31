package com.tetogotchi.entity;

import net.minecraft.block.Blocks;
import net.minecraft.block.CampfireBlock;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.decoration.DisplayEntity;
import net.minecraft.entity.projectile.FishingBobberEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.loot.LootTables;
import net.minecraft.loot.context.LootContextParameters;
import net.minecraft.loot.context.LootContextTypes;
import net.minecraft.loot.context.LootWorldContext;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.input.SingleStackRecipeInput;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.stat.Stats;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.AffineTransformation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.joml.Vector3f;

import static com.tetogotchi.entity.TetoOuting.Question;

/** The player's hook, rod and rewards stay under vanilla control. Only Teto's casts roll loot here. */
final class TetoFishing {
    private enum Stage { IDLE, RODS, HURT, OWNER, READY, CAST, WAIT, REEL, MISS, PAUSE, DONE, FIRE, GRILL }
    private final TetoEntity teto;
    private final TetoOuting outing;
    private Stage stage = Stage.IDLE;
    private BlockPos favorite, water, fire;
    private ItemStack rod = ItemStack.EMPTY;
    private Hook hook;
    private FishingBobberEntity witnessed;
    private boolean shared, race, helped, spoke, submerged, warned;
    private int left, remaining, stat, hers, theirs, cod, salmon, oldCod, oldSalmon;

    TetoFishing(TetoEntity teto, TetoOuting outing) {
        this.teto = teto;
        this.outing = outing;
    }

    private static boolean rod(ItemStack stack) { return stack.isOf(Items.FISHING_ROD) && stack.getCount() == 1; }
    private ItemStack ownRod() { return teto.inventory.findCarried(TetoFishing::rod); }

    private int rods(ServerPlayerEntity owner) {
        int count = rod(owner.getOffHandStack()) ? 1 : 0;
        for (var stack : owner.getInventory().getMainStacks()) if (rod(stack)) count++;
        return count;
    }

    // Borrow by reference, never by copying or taking a rod out of its slot. Selecting it revokes the loan.
    private ItemStack availableRod(ServerPlayerEntity owner) {
        ItemStack own = ownRod();
        if (!shared || !own.isEmpty()) return own;
        if (owner.fishHook != null || rods(owner) != 1) return ItemStack.EMPTY;
        for (var stack : owner.getInventory().getMainStacks())
            if (stack != owner.getMainHandStack() && rod(stack)) return stack;
        return ItemStack.EMPTY;
    }

    boolean possible(ServerPlayerEntity owner) {
        return (rods(owner) > 0 || !ownRod().isEmpty()) && findWater(owner) != null;
    }

    void begin(ServerPlayerEntity owner) {
        int total = rods(owner) + teto.inventory.countCarried(Items.FISHING_ROD);
        if (total == 0) { outing.finish(owner, "no_rod"); return; }
        water = findWater(owner);
        if (water == null) { outing.finish(owner, "no_water"); return; }
        teto.getNavigation().stop();
        stage = Stage.RODS;
        left = 2400;
        if (water.equals(favorite)) outing.say(owner, "lucky");
        if (total == 1) outing.ask(owner, Question.SECOND);
        else arrange(owner);
    }

    private void arrange(ServerPlayerEntity owner) {
        if (rods(owner) > 0 && !ownRod().isEmpty()) outing.ask(owner, Question.RACE);
        else outing.say(owner, "divide");
    }

    void answer(ServerPlayerEntity owner, Question question, boolean yes) {
        switch (question) {
            case SECOND -> {
                if (rods(owner) + teto.inventory.countCarried(Items.FISHING_ROD) >= 2) arrange(owner);
                else if (yes) outing.say(owner, "craft");
                else {
                    stage = Stage.HURT;
                    left = 42;
                    teto.addEmotion(-2, 2, Math.min(4, Math.max(0, 59 - teto.emotionOffense())), 0);
                    teto.getLookControl().lookAt(owner, 30, 20);
                    teto.setVisualAction(TetoAction.POUT, left);
                    outing.say(owner, "pout");
                }
            }
            case SHARE -> {
                if (!yes) { outing.finish(owner, "stop"); return; }
                shared = true;
                outing.ask(owner, Question.RACE);
            }
            case RACE -> {
                if (!shared && (rods(owner) == 0 || ownRod().isEmpty())) { outing.finish(owner, "divide"); return; }
                race = yes;
                remaining = 9600;
                oldCod = count(Items.COD);
                oldSalmon = count(Items.SALMON);
                stat = caught(owner);
                outing.say(owner, race ? "race" : "relax");
                if (shared && ownRod().isEmpty()) ownerTurn(owner);
                else ready(owner);
            }
            case DINNER -> {
                if (!yes) { outing.finish(owner, "packed"); return; }
                stage = Stage.FIRE;
                left = 1200;
                outing.say(owner, "fire");
            }
            default -> throw new IllegalArgumentException("Not a fishing question: " + question);
        }
    }

    private void ready(ServerPlayerEntity owner) {
        stage = Stage.READY;
        left = 1200;
        if (shared) outing.say(owner, ownRod().isEmpty() ? "stow" : "my_turn");
    }

    private void ownerTurn(ServerPlayerEntity owner) {
        stage = Stage.OWNER;
        left = 1400;
        teto.getLookControl().lookAt(owner, 40, 20);
        teto.setVisualAction(TetoAction.WAVE, 28);
        outing.say(owner, rods(owner) > 0 ? "your_turn" : "take_rod");
    }

    private static int caught(ServerPlayerEntity owner) {
        return owner.getStatHandler().getStat(Stats.CUSTOM, Stats.FISH_CAUGHT);
    }

    private void watchOwner(ServerPlayerEntity owner) {
        int now = caught(owner);
        FishingBobberEntity current = owner.fishHook;
        if (witnessed != current) {
            if (witnessed != null && (!shared || stage == Stage.OWNER)) {
                // Stats are incremented by vanilla on a successful reel, never on inventory pickup.
                if (submerged && now > stat) {
                    theirs++;
                    favorite = witnessed.getBlockPos();
                    score(owner);
                }
                if (stage == Stage.OWNER && theirs < 3) ready(owner);
            }
            witnessed = current;
            submerged = warned = false;
        }
        stat = now;
        if (current == null || current.getPlayerOwner() != owner || current.squaredDistanceTo(teto) > 32 * 32) return;
        if (stage == Stage.OWNER) teto.getLookControl().lookAt(current, 35, 20);
        if (submerged && !warned && current.getHookedEntity() == null && current.getVelocity().y < -0.2) {
            warned = true;
            outing.say(owner, "pull");
        }
        if (current.isTouchingWater()) submerged = true;
    }

    private void score(ServerPlayerEntity owner) {
        if (race) outing.say(owner, "score", theirs, hers);
    }

    boolean hint(ServerPlayerEntity owner) {
        if (stage != Stage.WAIT && stage != Stage.REEL) return false;
        if (!helped && (stage == Stage.REEL || left <= 40)) {
            helped = true;
            outing.say(owner, "thanks");
        }
        return true;
    }

    private void confide(ServerPlayerEntity owner) {
        if (spoke || teto.personality.trust() < 35 || teto.squaredDistanceTo(owner) > 36 || !teto.canSee(owner)) return;
        spoke = true;
        if (teto.solitude.promisedPeace() && teto.dialogue.canKiss() && teto.getRandom().nextBoolean()) {
            outing.ask(owner, Question.PEACE);
            return;
        }
        String key = teto.dialogue.canKiss() && teto.personality.trust() >= 60 ? "love" : "worry";
        outing.say(owner, key);
        teto.diary.exchange("outing_talk", "talk.tetogotchi.outing_" + key);
    }

    private static boolean source(ServerWorld world, BlockPos pos) {
        if (!world.isChunkLoaded(pos) || !world.getWorldBorder().contains(pos) || !world.isInBuildLimit(pos)) return false;
        var state = world.getBlockState(pos);
        return state.getFluidState().isIn(FluidTags.WATER) && state.getFluidState().isStill()
                && state.getCollisionShape(world, pos).isEmpty();
    }

    private static Vec3d surface(BlockPos pos) { return pos.toCenterPos().add(0, 0.39, 0); }

    private boolean clear(ServerWorld world, Vec3d from, Vec3d to) {
        return world.raycast(new RaycastContext(from, to, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, teto)).getType() == HitResult.Type.MISS;
    }

    private boolean reachable(ServerWorld world, BlockPos pos) {
        if (pos == null || !pos.isWithinDistance(teto.getEntityPos(), 9) || !source(world, pos)
                || !world.getBlockState(pos.up()).isAir()) return false;
        Vec3d start = teto.getEyePos(), end = surface(pos);
        Vec3d middle = start.lerp(end, 0.5).add(0, 1.1, 0);
        return world.isChunkLoaded(BlockPos.ofFloored(start.x, end.y, end.z))
                && world.isChunkLoaded(BlockPos.ofFloored(end.x, end.y, start.z))
                && clear(world, start, end) && clear(world, start, middle) && clear(world, middle, end);
    }

    private boolean castingSpot(ServerPlayerEntity owner, BlockPos pos) {
        var world = owner.getEntityWorld();
        if (pos == null || pos.isWithinDistance(teto.getEntityPos(), 2.5) || !reachable(world, pos)
                || owner.fishHook != null && pos.isWithinDistance(owner.fishHook.getEntityPos(), 1.5)) return false;
        for (var dir : Direction.Type.HORIZONTAL) if (!source(world, pos.offset(dir))) return false;
        return true;
    }

    private BlockPos findWater(ServerPlayerEntity owner) {
        if (castingSpot(owner, favorite)) return favorite;
        for (BlockPos pos : BlockPos.iterateOutwards(teto.getBlockPos(), 8, 3, 8))
            if (castingSpot(owner, pos)) return pos.toImmutable();
        return null;
    }

    // Vanilla only renders a FishingBobberEntity for a player and assigns it to player.fishHook.
    // Keep the gameplay hook server-side and synchronize its position through a non-saving display.
    private static final class FloatDisplay extends DisplayEntity.BlockDisplayEntity {
        private int lease = 40;

        FloatDisplay(ServerWorld world) {
            super(EntityType.BLOCK_DISPLAY, world);
            setBlockState(Blocks.RED_MUSHROOM_BLOCK.getDefaultState());
            setTransformation(new AffineTransformation(new Vector3f(-0.085F, -0.07F, -0.085F), null,
                    new Vector3f(0.17F, 0.23F, 0.17F), null));
            setTeleportDuration(1);
        }

        @Override public boolean shouldSave() { return false; }
        @Override public void tick() {
            super.tick();
            if (--lease <= 0) discard();
        }
    }

    private static final class Hook extends FishingBobberEntity {
        final FloatDisplay marker;
        boolean open;

        Hook(ServerWorld world, TetoEntity teto) {
            super(EntityType.FISHING_BOBBER, world);
            setOwner(teto);
            marker = new FloatDisplay(world);
            moveTo(teto.getEyePos());
        }

        void moveTo(Vec3d pos) {
            setPosition(pos);
            marker.setPosition(pos);
            marker.lease = 40;
        }

        @Override public boolean isInOpenWater() { return open; }
    }

    private boolean openWater(ServerWorld world) {
        for (BlockPos p : BlockPos.iterate(water.add(-2, 0, -2), water.add(2, 0, 2))) {
            if (!source(world, p) || !source(world, p.down()) || !world.getBlockState(p.up()).isAir()
                    || !world.getBlockState(p.up(2)).isAir()) return false;
        }
        return true;
    }

    private void retrieve() {
        if (hook != null) {
            hook.marker.discard();
            hook.discard();
            hook = null;
        }
        rod = ItemStack.EMPTY;
    }

    private void cast(ServerPlayerEntity owner) {
        var world = owner.getEntityWorld();
        if (--left == 16) {
            hook = new Hook(world, teto);
            if (!world.spawnEntity(hook.marker)) { outing.finish(owner, "changed"); return; }
            teto.playSound(SoundEvents.ENTITY_FISHING_BOBBER_THROW, 0.65F, 1.06F);
        }
        if (hook == null) return;
        double t = 1 - left / 16.0;
        Vec3d next = teto.getEyePos().lerp(surface(water), t).add(0, 4.4 * t * (1 - t), 0);
        if (!clear(world, hook.getEntityPos(), next)) { miss(owner); return; }
        hook.moveTo(next);
        if (left > 0) return;
        hook.open = openWater(world);
        splash(world);
        int lure = (int) (EnchantmentHelper.getFishingTimeReduction(world, rod, teto) * 20);
        left = 40 + Math.max(20, 100 + teto.getRandom().nextInt(501) - lure);
        stage = Stage.WAIT;
        teto.showWork(TetoAction.FISH_WAIT, left, rod);
    }

    private void splash(ServerWorld world) {
        Vec3d p = surface(water);
        world.spawnParticles(ParticleTypes.SPLASH, p.x, p.y, p.z, 10, 0.13, 0.08, 0.13, 0.08);
        world.playSound(null, water, SoundEvents.ENTITY_FISHING_BOBBER_SPLASH, teto.getSoundCategory(), 0.45F, 1.05F);
    }

    private void waitForBite(ServerPlayerEntity owner) {
        ServerWorld world = owner.getEntityWorld();
        Vec3d p = surface(water);
        hook.moveTo(p.add(0, Math.sin(left * 0.22) * 0.035, 0));
        if (left % 20 == 0) hook.open &= openWater(world);
        if (left == 55) confide(owner);
        if (left <= 40 && left % 3 == 0)
            world.spawnParticles(ParticleTypes.FISHING, p.x + left * 0.023, p.y, p.z, 2, 0.06, 0.05, 0.06, 0.01);
        if (--left > 0) return;
        splash(world);
        stage = Stage.REEL;
        left = Math.round(32 * TetoAction.FISH_REEL.contact());
        teto.showWork(TetoAction.FISH_REEL, 32, rod);
    }

    private void miss(ServerPlayerEntity owner) {
        teto.showWork(TetoAction.FISH_MISS, 36, rod);
        retrieve();
        stage = Stage.MISS;
        left = 36;
        outing.say(owner, "miss");
    }

    private void reel(ServerPlayerEntity owner) {
        var world = owner.getEntityWorld();
        hook.moveTo(surface(water).add(0, -0.17, 0));
        if (--left > 0) return;
        if (outing.dangerNow(owner)) { outing.postpone(owner, "unsafe"); return; }
        if (!helped && teto.getRandom().nextInt(teto.personality.prefers("fishing") ? 9 : 6) == 0) { miss(owner); return; }
        hook.open &= openWater(world);
        var context = new LootWorldContext.Builder(world)
                .add(LootContextParameters.ORIGIN, hook.getEntityPos()).add(LootContextParameters.TOOL, rod)
                .add(LootContextParameters.THIS_ENTITY, hook).luck(EnchantmentHelper.getFishingLuckBonus(world, rod, teto))
                .build(LootContextTypes.FISHING);
        var loot = world.getServer().getReloadableRegistries().getLootTable(LootTables.FISHING_GAMEPLAY).generateLoot(context);
        if (loot.isEmpty()) { miss(owner); return; }
        rod.damage(1, world, null, item -> teto.playSound(SoundEvents.ENTITY_ITEM_BREAK.value(), 0.8F, 1));
        teto.inventory.markDirty();
        owner.getInventory().markDirty();
        teto.playSound(SoundEvents.ENTITY_FISHING_BOBBER_RETRIEVE, 0.8F, 1.04F);
        for (ItemStack stack : loot) {
            if (stack.isEmpty()) continue;
            ItemStack rest = teto.inventory.insertBackpack(stack);
            int stored = stack.getCount() - rest.getCount();
            if (!rest.isEmpty()) owner.getInventory().offerOrDrop(rest);
            outing.say(owner, "catch", stack.getName());
            if (!stack.isIn(ItemTags.FISHES)) continue;
            if (plain(stack, Items.COD)) cod += stored;
            if (plain(stack, Items.SALMON)) salmon += stored;
            hers = Math.min(3, hers + stack.getCount());
            favorite = water;
            teto.diary.note("outing_fish");
        teto.routine.sawCatch();
            score(owner);
        }
        retrieve();
        stage = Stage.PAUSE;
        left = 32 - Math.round(32 * TetoAction.FISH_REEL.contact());
    }

    boolean completed() { return stage == Stage.DONE || stage == Stage.FIRE || stage == Stage.GRILL; }

    private void complete(ServerPlayerEntity owner) {
        retrieve();
        switch (teto.visualAction()) {
            case FISH_CAST, FISH_WAIT, FISH_REEL, FISH_MISS -> teto.clearVisualAction();
            default -> { }
        }
        outing.clearPrompt();
        stage = Stage.DONE;
        teto.personality.experience("fishing");
        teto.addEmotion(8, -4, 0, 0);
        if (race) {
            teto.diary.note(theirs >= 3 ? "outing_player_won" : "outing_teto_won");
            outing.say(owner, theirs >= 3 ? "you_won" : "i_won");
        }
        if (cod + salmon >= 2) outing.ask(owner, Question.DINNER);
        else outing.finish(owner, "packed");
    }

    private static boolean plain(ItemStack stack, Item item) {
        return stack.isOf(item) && ItemStack.areItemsAndComponentsEqual(stack, item.getDefaultStack());
    }

    private int count(Item item) {
        int total = 0;
        for (int i = TetoInventory.BACKPACK_START; i < TetoInventory.SIZE; i++) {
            ItemStack s = teto.inventory.getStack(i);
            if (plain(s, item)) total += s.getCount();
        }
        return total;
    }

    private boolean lit(ServerWorld world, BlockPos pos) {
        if (!world.isChunkLoaded(pos) || !pos.isWithinDistance(teto.getEntityPos(), 4)
                || !CampfireBlock.isLitCampfire(world.getBlockState(pos))) return false;
        return clear(world, teto.getEyePos(), pos.toCenterPos().add(0, 0.4, 0));
    }

    private static ItemStack cook(ServerWorld world, Item item) {
        var input = new SingleStackRecipeInput(item.getDefaultStack());
        var recipe = world.getRecipeManager().getFirstMatch(RecipeType.CAMPFIRE_COOKING, input, world);
        if (recipe.isEmpty()) return ItemStack.EMPTY;
        var result = recipe.get().value().craft(input, world.getRegistryManager());
        return result.getCount() == 1 && plain(result, item == Items.COD ? Items.COOKED_COD : Items.COOKED_SALMON)
                ? result : ItemStack.EMPTY;
    }

    private void dinner(ServerPlayerEntity owner) {
        ServerWorld world = owner.getEntityWorld();
        if (cod + salmon < 2 || !reachable(world, water)) { outing.finish(owner, "no_dinner"); return; }
        if (stage == Stage.FIRE) {
            if (--left <= 0) { outing.finish(owner, "packed"); return; }
            if (left % 20 != 0) return;
            for (var p : BlockPos.iterateOutwards(teto.getBlockPos(), 4, 2, 4)) {
                if (!lit(world, p)) continue;
                fire = p.toImmutable();
                stage = Stage.GRILL;
                left = 120;
                break;
            }
            return;
        }
        if (fire == null || !lit(world, fire) || !teto.canSee(owner) || teto.squaredDistanceTo(owner) > 25) {
            outing.finish(owner, "no_dinner");
            return;
        }
        Item first = cod > 0 ? Items.COD : Items.SALMON, second = cod >= 2 ? Items.COD : Items.SALMON;
        teto.getLookControl().lookAt(fire.getX() + 0.5, fire.getY() + 0.7, fire.getZ() + 0.5);
        if (teto.visualAction() != TetoAction.GRILL) teto.showWork(TetoAction.GRILL, left, first.getDefaultStack());
        if (--left > 0) return;
        if (outing.dangerNow(owner)) { outing.finish(owner, "unsafe"); return; }
        ItemStack meal = cook(world, first), plate = cook(world, second);
        if (meal.isEmpty() || plate.isEmpty()) { outing.finish(owner, "no_dinner"); return; }
        teto.inventory.removeBackpack(s -> plain(s, first), 1);
        teto.inventory.removeBackpack(s -> plain(s, second), 1);
        TetoPicnic.serve(teto, owner, meal, plate);
        teto.diary.note("outing_dinner");
        outing.finish(owner, "dinner");
    }

    void tick(ServerPlayerEntity owner) {
        if (stage == Stage.IDLE || stage == Stage.DONE) { outing.finish(owner, "stop"); return; }
        if (stage == Stage.RODS) {
            if (--left <= 0) outing.finish(owner, "stop");
            else if (left % 10 == 0 && rods(owner) > 0 && !ownRod().isEmpty()) outing.ask(owner, Question.RACE);
            return;
        }
        if (stage == Stage.HURT) {
            if (--left <= 0) outing.ask(owner, Question.SHARE);
            return;
        }
        if (cod > 0) cod = Math.clamp(count(Items.COD) - oldCod, 0, cod);
        if (salmon > 0) salmon = Math.clamp(count(Items.SALMON) - oldSalmon, 0, salmon);
        if (completed()) { dinner(owner); return; }
        if (--remaining <= 0) { outing.finish(owner, "stop"); return; }
        if (hers < 3) watchOwner(owner);
        if (theirs >= 3 || hers >= 3 && stage != Stage.PAUSE) { complete(owner); return; }
        if (stage == Stage.OWNER) {
            if (--left <= 0) outing.finish(owner, "stop");
            return;
        }
        if (stage == Stage.READY) {
            if (--left <= 0) { outing.finish(owner, "stop"); return; }
            if (left % 10 != 0) return;
            rod = availableRod(owner);
            if (rod.isEmpty()) {
                if (!shared || rods(owner) == 0) outing.finish(owner, "no_rod");
                return;
            }
            water = findWater(owner);
            if (water == null) { outing.finish(owner, "no_water"); return; }
            helped = false;
            stage = Stage.CAST;
            left = 30;
            teto.showWork(TetoAction.FISH_CAST, left, rod);
            return;
        }
        if (stage == Stage.MISS || stage == Stage.PAUSE) {
            if (--left > 0) return;
            if (hers >= 3) complete(owner);
            else if (ownRod().isEmpty() && rods(owner) == 0) outing.finish(owner, "no_rod");
            else if (shared) ownerTurn(owner);
            else ready(owner);
            return;
        }
        if (!rod(rod) || rod != availableRod(owner) || !reachable(owner.getEntityWorld(), water)
                || hook != null && hook.marker.isRemoved()) { miss(owner); return; }
        Vec3d p = surface(water);
        teto.getLookControl().lookAt(p.x, p.y, p.z, 45, 30);
        switch (stage) {
            case CAST -> cast(owner);
            case WAIT -> waitForBite(owner);
            case REEL -> reel(owner);
            default -> outing.finish(owner, "stop");
        }
    }

    void reset() {
        retrieve();
        switch (teto.visualAction()) {
            case FISH_CAST, FISH_WAIT, FISH_REEL, FISH_MISS -> teto.clearVisualAction();
            case GRILL -> { if (stage == Stage.GRILL) teto.clearVisualAction(); }
            case POUT -> { if (stage == Stage.HURT) teto.clearVisualAction(); }
            default -> { }
        }
        stage = Stage.IDLE;
        shared = race = spoke = helped = submerged = warned = false;
        witnessed = null;
        left = remaining = hers = theirs = cod = salmon = oldCod = oldSalmon = stat = 0;
        water = fire = null;
    }

    void write(WriteView out) {
        if (favorite != null) out.putLong("FishFavorite", favorite.asLong());
        if (stage == Stage.IDLE) return;
        out.putString("FishStage", stage.name());
        out.putInt("FishLeft", left);
        out.putInt("FishRemaining", remaining);
        out.putBoolean("FishShared", shared);
        out.putBoolean("FishRace", race);
        out.putBoolean("FishTalk", spoke);
        out.putInt("FishHers", hers);
        out.putInt("FishTheirs", theirs);
        out.putInt("FishCod", cod);
        out.putInt("FishSalmon", salmon);
        out.putInt("FishOldCod", oldCod);
        out.putInt("FishOldSalmon", oldSalmon);
        if (water != null) out.putLong("FishWater", water.asLong());
        if (fire != null) out.putLong("FishFire", fire.asLong());
    }

    void read(ReadView in, boolean active) {
        favorite = in.getOptionalLong("FishFavorite").map(BlockPos::fromLong).orElse(null);
        if (!active) return;
        stage = TetoOuting.readEnum(in, "FishStage", Stage.IDLE);
        left = Math.clamp(in.getInt("FishLeft", 0), 0, 2400);
        remaining = Math.clamp(in.getInt("FishRemaining", 0), 0, 9600);
        shared = in.getBoolean("FishShared", false);
        race = in.getBoolean("FishRace", false);
        spoke = in.getBoolean("FishTalk", false);
        hers = Math.clamp(in.getInt("FishHers", 0), 0, 3);
        theirs = Math.clamp(in.getInt("FishTheirs", 0), 0, 3);
        cod = Math.clamp(in.getInt("FishCod", 0), 0, hers);
        salmon = Math.clamp(in.getInt("FishSalmon", 0), 0, hers - cod);
        oldCod = Math.clamp(in.getInt("FishOldCod", 0), 0, 1728);
        oldSalmon = Math.clamp(in.getInt("FishOldSalmon", 0), 0, 1728);
        water = in.getOptionalLong("FishWater").map(BlockPos::fromLong).orElse(null);
        fire = in.getOptionalLong("FishFire").map(BlockPos::fromLong).orElse(null);
        // An in-flight line is never payable after loading. Recast with a real rod and a fresh timer.
        if (stage == Stage.CAST || stage == Stage.WAIT || stage == Stage.REEL) { stage = Stage.READY; left = 1200; }
    }
}
