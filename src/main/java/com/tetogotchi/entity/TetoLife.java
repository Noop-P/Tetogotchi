package com.tetogotchi.entity;

import com.tetogotchi.progression.SkillBranch;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.math.GlobalPos;
import net.minecraft.util.math.BlockPos;
import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;

final class TetoLife {
    private enum Mood { CALM, LAZY, APPLE, MINE, GARDEN }
    private final TetoEntity teto;
    private final TetoDay day = new TetoDay();
    private final TetoDate date = new TetoDate();
    private GlobalPos favoriteSpot;
    private int nextVisit;
    private Mood mood = Mood.CALM;
    private boolean worried;

    TetoLife(TetoEntity teto) { this.teto = teto; }

    void morning(ServerPlayerEntity owner, long before, long after) {
        if (!day.advance(owner.getSleepTimer(), before, after, owner.getEntityWorld().getTime())) return;
        teto.cold.slept(after - before);
        if (teto.dialogue.personal()) teto.diary.closeDay(day.shortSleep());
        teto.togetherTicks = 0;
        worried = false;
        teto.daysTogether++;
        teto.onDayTogether();
        teto.dialogue.newDay();
        mood = switch (teto.getRandom().nextInt(6)) {
            case 0 -> Mood.LAZY;
            case 1 -> teto.progression.getLevel(SkillBranch.FRIENDSHIP) > 0 ? Mood.APPLE : Mood.CALM;
            case 2 -> teto.dialogue.personal() ? Mood.MINE : Mood.CALM;
            case 3 -> teto.dialogue.personal() ? Mood.GARDEN : Mood.CALM;
            default -> Mood.CALM;
        };
        String moodKey = "day_" + mood.name().toLowerCase(java.util.Locale.ROOT);
        teto.diary.note(moodKey);
        teto.addEmotion(day.shortSleep() ? -2 : 5, day.shortSleep() ? 5 : -3, 0, 0);
        TetoDialogue.tell(owner, moodKey);
        teto.syncToOwner(owner);
    }

    void tick(ServerPlayerEntity owner) {
        if (!teto.dialogue.busy()) date.dismiss();
        if (teto.togetherTicks == Integer.MAX_VALUE) return;
        if (++teto.togetherTicks % TetoEntity.DAY_TICKS == 0) {
            teto.diary.note("long_day");
        }
        if (!worried && teto.togetherTicks >= 2 * TetoEntity.DAY_TICKS && !owner.isSleeping()
                && !teto.isSleeping() && !teto.dialogue.busy() && teto.getTarget() == null) {
            worried = true;
            teto.dialogue.pause();
            TetoDialogue.tell(owner, "worried");
            teto.addEmotion(-3, 6, 0, 0);
        }
    }

    boolean relaxing() { return mood == Mood.LAZY; }

    boolean persuade(ServerPlayerEntity owner, String line) {
        if (!relaxing() || !(line.equals("помоги") || line.equals("помоги, пожалуйста") || line.equals("please help"))) return false;
        if (teto.isSleeping() || teto.isResting() || teto.isOffended() || teto.getTarget() != null
                || teto.isFrightened() || teto.diary.waiting() || !teto.canSee(owner)) return false;
        mood = Mood.CALM;
        teto.getLookControl().lookAt(owner, 25, 20);
        TetoDialogue.tell(owner, "persuaded");
        teto.diary.exchange("help", "talk.tetogotchi.persuaded");
        return true;
    }

    boolean wantsMine() {
        return mood == Mood.MINE && !teto.tetoInventory().findCarried(s -> s.isIn(ItemTags.PICKAXES)).isEmpty();
    }
    boolean wantsGarden() { return mood == Mood.GARDEN; }
    boolean wantsGift() { return mood == Mood.APPLE; }

    boolean offerApple(ServerPlayerEntity owner, ItemStack stack) {
        if (!wantsGift() || !stack.isOf(Items.APPLE) || teto.isSleeping() || teto.isOffended() || teto.getTarget() != null) return false;
        if (!owner.isCreative()) stack.decrement(1);
        mood = Mood.CALM;
        teto.setVisualAction(TetoAction.FEED, 32);
        teto.addEmotion(12, -5, 0, 0);
        teto.progression.addSkillXp(SkillBranch.FRIENDSHIP, 6);
        teto.diary.note("favorite");
        TetoDialogue.tell(owner, "thanks");
        teto.attention.received(Items.APPLE);
        teto.care.affection();
        teto.diary.exchange("gift", "talk.tetogotchi.thanks", Items.APPLE);
        return true;
    }

    void acceptGift(ServerPlayerEntity owner) {
        if (!offerApple(owner, owner.getMainHandStack()) && !offerApple(owner, owner.getOffHandStack())) {
            teto.setVisualAction(TetoAction.NOD, 24);
            TetoDialogue.tell(owner, "bring");
            teto.diary.exchange("yes", "talk.tetogotchi.bring");
        }
    }

    void outing(ServerPlayerEntity owner, boolean mine) {
        if (relaxing()) { TetoDialogue.tell(owner, "day_lazy"); return; }
        teto.setMode(TetoMode.FOLLOW);
        teto.chores.preferOuting(mine);
        mood = Mood.CALM;
        teto.setVisualAction(TetoAction.NOD, 24);
        TetoDialogue.tell(owner, "together");
        teto.diary.exchange(mine ? "mine" : "garden", "talk.tetogotchi.together");
    }

    private GlobalPos here() {
        return GlobalPos.create(teto.getEntityWorld().getRegistryKey(), teto.getBlockPos().toImmutable());
    }

    void rememberSpot(boolean sharedSunset) {
        if (favoriteSpot != null && !sharedSunset || !teto.isOnGround() || teto.isOnFire()) return;
        if (!(teto.getOwner() instanceof ServerPlayerEntity owner) || owner.getEntityWorld() != teto.getEntityWorld()
                || teto.squaredDistanceTo(owner) > 64 || !safeSpot(teto.getBlockPos())) return;
        favoriteSpot = here();
        nextVisit = teto.age + 2400;
    }

    private boolean safeSpot(BlockPos pos) {
        var world = teto.getEntityWorld();
        if (!world.isChunkLoaded(pos) || !world.getWorldBorder().contains(pos)) return false;
        var floor = world.getBlockState(pos.down());
        return floor.isSolidBlock(world, pos.down()) && !TetoFluidEscapeGoal.hazardous(floor)
                && world.getBlockState(pos).isAir() && world.getBlockState(pos.up()).isAir();
    }

    BlockPos visitTarget() {
        if (favoriteSpot == null || teto.age < nextVisit || teto.dialogue.busy() || dating()
                || !favoriteSpot.dimension().equals(teto.getEntityWorld().getRegistryKey())) return null;
        nextVisit = teto.age + 1200;
        BlockPos pos = favoriteSpot.pos();
        var owner = teto.getOwner();
        if (owner == null || !pos.isWithinDistance(owner.getEntityPos(), 7)
                || !pos.isWithinDistance(teto.getEntityPos(), 12) || !safeSpot(pos)) return null;
        var path = teto.getNavigation().findPathTo(pos, 0);
        if (path == null || !path.reachesTarget()) return null;
        nextVisit = teto.age + 6000 + teto.getRandom().nextInt(6000);
        return pos;
    }

    boolean atFavoriteSpot(BlockPos pos) {
        return favoriteSpot != null && favoriteSpot.dimension().equals(teto.getEntityWorld().getRegistryKey())
                && favoriteSpot.pos().equals(pos) && safeSpot(pos);
    }

    String dateKey(ServerPlayerEntity owner) {
        return date.invite(here(), teto.mode() == TetoMode.FOLLOW && owner.getEntityWorld() == teto.getEntityWorld()
                && teto.getRandom().nextInt(3) == 0);
    }

    boolean dating() { return date.active(); }

    private boolean safeDate(ServerPlayerEntity owner) {
        long time = Math.floorMod(teto.getEntityWorld().getTimeOfDay(), 24000);
        return time >= 11000 && time <= 13500 && owner.getEntityWorld() == teto.getEntityWorld()
                && teto.isOwner(owner) && owner.isAlive() && !owner.isSpectator() && !owner.isSleeping()
                && !owner.hasVehicle() && !owner.isOnFire() && !owner.isTouchingWater() && !owner.isInLava()
                && owner.hurtTime == 0 && teto.hurtTime == 0 && teto.isAlive() && !teto.isSleeping()
                && !teto.isResting() && !teto.isOffended() && !teto.isHeadingToBed() && !teto.isCalled()
                && !teto.isFrightened() && !teto.isEscapingFluid() && !teto.isOnFire() && !teto.isInLava()
                && !teto.isTouchingWater() && !teto.isBoosting() && !teto.hasPassengers() && !teto.hasVehicle()
                && !teto.weddingPending && !teto.buildingPen() && !teto.diary.waiting()
                && (date.kissing() || teto.kissCooldown == 0) && teto.kissAskTicks == 0 && teto.progression.isRomanceUnlocked()
                && Conversation.Topic.DATE.available(teto.progression.getLevel(SkillBranch.FRIENDSHIP),
                        teto.progression.getLevel(SkillBranch.ROMANCE))
                && teto.getTarget() == null && teto.nearbyHostiles() == 0 && teto.canSee(owner)
                && teto.getEntityWorld().getEntitiesByClass(LivingEntity.class, teto.getBoundingBox().expand(8),
                        entity -> entity instanceof Monster && entity.isAlive()).isEmpty();
    }

    void tickDate() {
        boolean kissed = date.kissing();
        boolean seated = date.sitting();
        boolean ownPose = seated && !teto.isResting()
                && teto.visualAction() == (date.kissing() ? TetoAction.KISS : TetoAction.REST);
        if (!(teto.getOwner() instanceof ServerPlayerEntity owner)) {
            date.cancel();
            if (ownPose) teto.clearVisualAction();
            return;
        }
        boolean safe = (seated ? ownPose : !teto.isBusyWithAction() && !teto.visualAction().isWork()) && safeDate(owner);
        boolean settled = owner.isOnGround() && teto.isOnGround() && !owner.isSprinting()
                && owner.getVelocity().horizontalLengthSquared() < 0.01 && teto.getVelocity().horizontalLengthSquared() < 0.01;
        switch (date.step(here(), teto.squaredDistanceTo(owner), safe, settled)) {
            case WAIT -> { /* The player guides her using normal follow behaviour. */ }
            case SIT -> {
                teto.getNavigation().stop();
                teto.setVisualAction(TetoAction.REST, TetoDate.SUNSET_TICKS + 1);
            }
            case SUNSET -> teto.getLookControl().lookAt(teto.getX() - 24, teto.getEyeY() + 3, teto.getZ(), 12, 8);
            case TURN -> teto.getLookControl().lookAt(owner, 18, 12);
            case KISS -> {
                rememberSpot(true);
                teto.diary.note("sunset");
                teto.addEmotion(8, -5, 0, 0);
                teto.progression.addSkillXp(SkillBranch.ROMANCE, 6);
                teto.romance.performDateKiss(owner);
            }
            case END -> {
                if (ownPose) teto.clearVisualAction();
                if (!kissed && owner.getEntityWorld() == teto.getEntityWorld() && owner.isAlive()) {
                    TetoDialogue.tell(owner, "date_end");
                    teto.diary.exchange("date_end", "talk.tetogotchi.date_end");
                }
            }
        }
    }

    void sitTogether(ServerPlayerEntity owner, boolean romantic) {
        if (romantic) {
            if (!safeDate(owner) || !date.accept(here())) {
                date.dismiss();
                TetoDialogue.tell(owner, "unsafe");
                return;
            }
            teto.dialogue.pause();
            teto.getNavigation().stop();
            teto.getLookControl().lookAt(owner, 30, 30);
            TetoDialogue.tell(owner, "date_close");
            teto.diary.exchange("date_yes", "talk.tetogotchi.date_close");
            return;
        }
        teto.getNavigation().stop();
        teto.getLookControl().lookAt(owner, 30, 30);
        teto.setVisualAction(TetoAction.REST, 140);
        rememberSpot(true);
        teto.addEmotion(8, -5, 0, 0);
        teto.progression.addSkillXp(SkillBranch.FRIENDSHIP, 6);
        teto.diary.note("sunset");
        TetoDialogue.tell(owner, "view");
        teto.diary.exchange("sunset", "talk.tetogotchi.view");
    }

    void joke(ServerPlayerEntity owner) {
        teto.setVisualAction(TetoAction.WAVE, 32);
        teto.addEmotion(4, -2, 0, 0);
        TetoDialogue.tell(owner, "punchline");
        teto.diary.exchange("joke", "talk.tetogotchi.punchline");
    }

    void write(WriteView view) {
        date.write(view);
        if (favoriteSpot != null) view.put("TetoFavoriteSpot", GlobalPos.CODEC, favoriteSpot);
        view.putInt("TetoKissCooldown", teto.kissCooldown);
        view.putLong("TetoLastSleep", day.lastSkip);
        view.putBoolean("TetoWorried", worried);
        view.putString("TetoMood", mood.name());
    }

    void read(ReadView view) {
        date.read(view);
        favoriteSpot = view.read("TetoFavoriteSpot", GlobalPos.CODEC).orElse(null);
        nextVisit = teto.age + 1200;
        teto.kissCooldown = Math.clamp(view.getInt("TetoKissCooldown", 0), 0, TetoEntity.KISS_COOLDOWN_TICKS);
        day.lastSkip = view.getLong("TetoLastSleep", -1L);
        worried = view.getBoolean("TetoWorried", false);
        String saved = view.getString("TetoMood", "CALM");
        mood = Mood.CALM;
        for (Mood value : Mood.values()) if (value.name().equals(saved)) mood = value;
    }
}
