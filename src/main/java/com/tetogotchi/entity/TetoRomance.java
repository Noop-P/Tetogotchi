package com.tetogotchi.entity;

import com.tetogotchi.compat.TetoCompat;
import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import com.tetogotchi.network.AffectionPayload;
import com.tetogotchi.progression.ProgressNode;
import com.tetogotchi.progression.ProgressTree;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import com.tetogotchi.progression.TetogotchiData;
import com.tetogotchi.registry.TetoSound;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.component.type.WritableBookContentComponent;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/**
 * Romance subsystem: kisses, hugs, flowers, wedding flow and the romance home.
 * Server-side subsystem of {@link TetoEntity}.
 */
final class TetoRomance {
    private static final String BOOK_MARK = "TetogotchiProposal";
    private final TetoEntity teto;
    final KissResponse response;
    private TetoProposal proposal;
    private int declineId, declineUntil;
    private boolean waitForNewGift;
    private boolean proposedBefore;
    private boolean needsBook;
    private final WeddingCelebration celebration;
    private ItemStack lastFlower = ItemStack.EMPTY;

    TetoRomance(TetoEntity teto) {
        this.teto = teto;
        this.response = new KissResponse(teto);
        this.celebration = new WeddingCelebration(teto);
    }

    boolean celebrating() { return celebration.active(); }

    boolean hasProposed() {
        return proposedBefore || teto.weddingPending || waitForNewGift || teto.progression.romanceRejected();
    }

    void afterReunion() {
        waitForNewGift = true;
        teto.kissCooldown = TetoEntity.KISS_COOLDOWN_TICKS;
    }

    /** One small burst at contact, shared by ordinary, morning and wedding gestures. */
    void tickContact() {
        response.tick();
        TetoAction action = teto.visualAction();
        if (action.isFinalKiss() && teto.actionTicks() > 0
                && (!(teto.getOwner() instanceof ServerPlayerEntity partner) || !holdFarewell(partner))) {
            teto.clearVisualAction();
            return;
        }
        boolean joy = action == TetoAction.WEDDING && celebrating();
        if ((!joy && action != TetoAction.HUG && action != TetoAction.KISS && !action.isFinalKiss()
                && action != TetoAction.TRIP_KISS && action != TetoAction.REUNION_KISS) || teto.actionTicks() <= 0
                || teto.actionTotalTicks() - teto.actionTicks() != Math.round((joy ? 0.42F : action.contact()) * teto.actionTotalTicks())
                || !(teto.getOwner() instanceof ServerPlayerEntity player) || !owner(player) || player.isSleeping()
                || teto.isFrightened() || teto.isOffended() || teto.isSleeping() || teto.isEscapingFluid()
                || teto.squaredDistanceTo(player) > (joy ? 25 : action == TetoAction.HUG ? 2.25 : 4) || !teto.canSee(player)) return;
        if (action==TetoAction.REUNION_KISS) teto.bond.contact(player);
        if (action == TetoAction.KISS && response.active()) creditKiss(player, false, false);
        if (action.isFinalKiss()) {
            creditKiss(player, false, false);
            if (action == TetoAction.FIREWORK_KISS) {
                teto.diary.exchange("burn", response.active() ? "diary.tetogotchi.burn_return_kiss" : "diary.tetogotchi.burn_kissed");
                if (!response.active()) TetoDialogue.tell(player, "burn_kissed");
            }
            else teto.pastimes.farewellContact(player, action);
        }
        player.getEntityWorld().spawnParticles(ParticleTypes.HEART, teto.getX(), teto.getEyeY() + 0.26, teto.getZ(),
                3, 0.24, 0.05, 0.12, 0.005);
        if (!joy) AffectionPayload.send(player, teto.getId());
    }

    void stopCelebration() {
        if (!celebrating()) return;
        celebration.reset();
        teto.getNavigation().stop();
        teto.clearVisualAction();
    }

    private void sayReaction(String intent, String line) {
        teto.sayChat(line);
        teto.diary.exchange(intent, TetoChatter.translationKey(line));
    }

    void tickWeddingAndKiss() {
        if (celebrating()) {
            celebration.tick();
            return;
        }
        if (teto.life.dating()) {
            teto.life.tickDate();
            return;
        }
        if (teto.kissAskTicks > 0) {
            if (!teto.dialogue.canKiss()) { teto.kissAskTicks = 0; return; }
            teto.kissAskTicks--;
            if (teto.getOwner() instanceof ServerPlayerEntity owner && owner.getEntityWorld() == teto.getEntityWorld()
                    && teto.squaredDistanceTo(owner) <= 4 && teto.canSee(owner) && available(owner) && !teto.isOffended()) {
                teto.performKiss(owner);
            } else if (teto.kissAskTicks == 0) {
                teto.kissCooldown = Math.max(teto.kissCooldown, 200);
            }
            return;
        }
        if (teto.age % 100 == 0 && teto.progression.isWeddingReady()
                && teto.getOwner() instanceof ServerPlayerEntity owner) {
            // After timeout, wait for a new flower or ring instead of giving a free book every minute.
            if (!waitForNewGift && !teto.weddingPending && (proposal == null || TetoCompat.isWeddingRing(owner.getMainHandStack())
                    || TetoCompat.isWeddingRing(owner.getOffHandStack()))) {
                teto.startWeddingOffer(owner, owner.getEntityWorld());
            } else if (needsBook && current(owner) && safe(owner)) {
                giveBook(owner);
                if (!needsBook) remind(owner);
            }
        }
    }

    /** "Ask for a kiss" button: she asks the player to come closer and kisses once they are near. */
    void requestKiss(ServerPlayerEntity player) {
        if (!teto.isOwner(player) || !teto.isAlive()) {
            return;
        }
        if (!teto.dialogue.canKiss()) {
            player.sendMessage(Text.translatable("message.tetogotchi.kiss_locked").formatted(Formatting.GRAY), true);
            teto.diary.exchange("kiss", "message.tetogotchi.kiss_locked");
            return;
        }
        if (!available(player) || teto.isOffended()) {
            player.sendMessage(Text.translatable("message.tetogotchi.kiss_not_now").formatted(Formatting.GRAY), true);
            teto.diary.exchange("kiss", "message.tetogotchi.kiss_not_now");
            return;
        }
        if (teto.kissCooldown > 0 || teto.kissAskTicks > 0) {
            teto.registerKissSpam(player);
            return;
        }
        if (player.squaredDistanceTo(teto) > 576.0D) {
            player.sendMessage(Text.translatable("message.tetogotchi.kiss_too_far").formatted(Formatting.GRAY), true);
            teto.diary.exchange("kiss", "message.tetogotchi.kiss_too_far");
            return;
        }
        teto.kissAskTicks = TetoEntity.KISS_ASK_TICKS;
        teto.getLookControl().lookAt(player, 30.0F, 30.0F);
        teto.getNavigation().stop();
        teto.addShyness(4);
        sayReaction("kiss", "kiss_ask");
        player.sendMessage(Text.translatable("message.tetogotchi.kiss_asked").formatted(Formatting.LIGHT_PURPLE), true);
        teto.syncToOwner(player);
    }

    /** Spamming the kiss button while she needs a moment: first she warns, then she gets offended. */
    void registerKissSpam(ServerPlayerEntity player) {
        if (teto.age - teto.kissSpamAge > TetoEntity.KISS_SPAM_WINDOW_TICKS) {
            teto.kissSpam = 0;
        }
        teto.kissSpam++;
        teto.kissSpamAge = teto.age;
        if (teto.kissSpam >= TetoEntity.KISS_SPAM_OFFEND) {
            teto.kissSpam = 0;
            teto.kissAskTicks = 0;
            teto.offendedTicks = TetoEntity.OFFENDED_TICKS;
            teto.kissCooldown = Math.max(teto.kissCooldown, TetoEntity.KISS_COOLDOWN_TICKS);
            teto.setVisualAction(TetoAction.ANGRY, 40);
            teto.addEmotion(-10, 8, 25, 25);
            teto.addShyness(5);
            sayReaction("kiss", "kiss_spam_angry");
            player.sendMessage(Text.translatable("message.tetogotchi.kiss_spam_angry").formatted(Formatting.RED), true);
            teto.syncToOwner(player);
            return;
        }
        if (teto.kissSpam == TetoEntity.KISS_SPAM_WARN) {
            teto.addEmotion(-3, 2, 8, 6);
            sayReaction("kiss", "kiss_spam_warn");
            player.sendMessage(Text.translatable("message.tetogotchi.kiss_spam_warn").formatted(Formatting.YELLOW), true);
            return;
        }
        player.sendMessage(Text.translatable("message.tetogotchi.kiss_cooldown").formatted(Formatting.GRAY), true);
    }

    void performKiss(ServerPlayerEntity owner) {
        performKiss(owner, false);
    }

    void shortKiss(ServerPlayerEntity owner) {
        teto.setVisualAction(TetoAction.KISS, TetoEntity.KISS_TICKS);
        creditKiss(owner, false, false);
    }

    void creditLongKiss(ServerPlayerEntity owner) { creditKiss(owner, false, true); }
    void creditTrip(ServerPlayerEntity owner) { creditKiss(owner, false, false); }

    void performDateKiss(ServerPlayerEntity owner) {
        performKiss(owner, true);
    }

    boolean afterGames(ServerPlayerEntity owner) {
        if (teto.busyPose() || !teto.dialogue.canKiss() || !holdFarewell(owner)) return false;
        teto.setVisualAction(TetoAction.GAMES_KISS, 42);
        return true;
    }

    boolean afterFireworks(ServerPlayerEntity owner) {
        if (teto.busyPose() || !teto.dialogue.canKiss() || !holdFarewell(owner)) return false;
        teto.setVisualAction(TetoAction.FIREWORK_KISS, 42);
        return true;
    }

    boolean afterDance(ServerPlayerEntity owner) {
        if (teto.busyPose() || !teto.progression.isMarried() || !holdFarewell(owner)) return false;
        teto.setVisualAction(TetoAction.DANCE_KISS, 60);
        return true;
    }

    private boolean holdFarewell(ServerPlayerEntity owner) {
        if (teto.visualAction()==TetoAction.DANCE_KISS) {
            var input=owner.getPlayerInput();
            if (!teto.progression.isMarried() || input.left() || input.right() || input.forward() || input.backward() || input.jump()) return false;
        } else if (teto.visualAction().isFinalKiss() && !teto.dialogue.canKiss()) return false;
        if (teto.visualAction() == TetoAction.FIREWORK_KISS) {
            var input = owner.getPlayerInput();
            if (input.left() || input.right() || input.forward() || input.backward() || input.jump()) return false;
        }
        if (!teto.sharedSafe(owner) || teto.wantsSpace() || teto.solitude.active()
                || teto.hurtTime > 0 || owner.hurtTime > 0 || owner.isOnFire() || teto.isOnFire()
                || !owner.isOnGround() || !teto.isOnGround() || owner.isSneaking() || owner.isSwimming()
                || Math.abs(teto.getY() - owner.getY()) > .16 || !teto.canSee(owner)) return false;
        Vec3d toOwner = owner.getEntityPos().subtract(teto.getEntityPos()).multiply(1, 0, 1);
        double distance = toOwner.length();
        if (distance < .52 || distance > 1.8) return false;
        Vec3d step = toOwner.multiply((distance - .692) / distance);
        if (!teto.getEntityWorld().isSpaceEmpty(teto, teto.getBoundingBox().stretch(step).contract(.01))) return false;
        teto.getNavigation().stop();
        teto.setVelocity(0, teto.getVelocity().y, 0);
        faceHugPartner(owner);
        return true;
    }

    private void performKiss(ServerPlayerEntity owner, boolean quiet) {
        teto.setVisualAction(TetoAction.KISS, TetoEntity.KISS_TICKS);
        creditKiss(owner, quiet, false);
        if (!quiet) sayReaction("kiss", "kiss");
    }

    private void creditKiss(ServerPlayerEntity owner, boolean quiet, boolean prolonged) {
        teto.kissAskTicks = 0;
        teto.kissCooldown = TetoEntity.KISS_COOLDOWN_TICKS;
        teto.addProgressionStat(StatType.ROMANCE_KISSES, 1);
        teto.addProgressionStat(StatType.ROMANCE_MOMENTS, 1);
        teto.progression.addSkillXp(SkillBranch.ROMANCE, prolonged ? 32 : 12);
        teto.bond.gain(prolonged ? 5 : 2);
        int joy = prolonged ? 35 : 20;
        teto.addEmotion(joy, -10, -10, -10);
        response.credited(joy);
        teto.getLookControl().lookAt(owner, 30.0F, 30.0F);
        teto.getNavigation().stop();
        if (quiet) {
            owner.sendMessage(Text.translatable("message.tetogotchi.kiss_sunset").formatted(Formatting.LIGHT_PURPLE), true);
            teto.diary.exchange("kiss", "message.tetogotchi.kiss_sunset");
        }
        teto.diary.note("kiss");
        teto.attention.kissed(quiet);
        teto.fulfillWish("kiss", owner);
        teto.noteAffection();
        teto.care.affection();
        teto.refreshProgressTree();
    }

    void greetAfterSleep(ServerPlayerEntity player) {
        hug(player, true);
    }

    /**
     * "Hug" button/hotkey. Her reaction depends on the current mood: an offended Teto refuses,
     * a sad one is comforted, an angry one softens, a shy one gets flustered, and spam has
     * consequences (warning at the 3rd click, offense at the 5th).
     */
    void requestHug(ServerPlayerEntity player) {
        hug(player, false);
    }

    private boolean available(ServerPlayerEntity player) {
        return owner(player) && !player.isSleeping() && !player.hasVehicle() && !player.isOnFire()
                && !teto.isSleeping() && !teto.isResting() && !teto.isBoosting() && !teto.hasPassengers()
                && !teto.isFrightened() && !teto.isEscapingFluid() && !teto.isOnFire() && !teto.isInLava()
                && !teto.life.dating() && !celebrating() && !teto.journey.celebrating() && !teto.weddingPending && !teto.pastimes.busy()
                && !teto.longKiss.busy() && !teto.guard.busy() && !teto.kitchen.busy() && !teto.outfit.busy()
                && teto.getTarget() == null && teto.nearbyHostiles() == 0;
    }

    private void hug(ServerPlayerEntity player, boolean greeting) {
        if (!teto.isOwner(player) || !teto.isAlive()) {
            return;
        }
        if (!available(player)) {
            player.sendMessage(Text.translatable("message.tetogotchi.hug_not_now").formatted(Formatting.GRAY), true);
            teto.diary.exchange("hug", "message.tetogotchi.hug_not_now");
            return;
        }
        if (teto.isOffended()) {
            sayReaction("hug", "hug_refused");
            player.sendMessage(Text.translatable("message.tetogotchi.hug_refused").formatted(Formatting.RED), true);
            return;
        }
        if (!teto.canHug(player)) {
            player.sendMessage(Text.translatable("message.tetogotchi.hug_too_far").formatted(Formatting.GRAY), true);
            teto.diary.exchange("hug", "message.tetogotchi.hug_too_far");
            return;
        }
        if (teto.hugCooldown > 0) {
            teto.registerHugSpam(player);
            return;
        }
        teto.hugCooldown = TetoEntity.HUG_COOLDOWN_TICKS;
        teto.hugSpam = 0;
        teto.setVisualAction(TetoAction.HUG, TetoEntity.HUG_TICKS);
        teto.getNavigation().stop();
        faceHugPartner(player);
        if (teto.getTarget() != null) {
            teto.superSetTarget(null);
        }
        int joyGain = 12;
        int angerDrop = 6;
        String line;
        if ("hug".equals(teto.promise)) {
            joyGain += 10;
            line = "promise_hug";
            teto.setVisualAction(TetoAction.HUG, TetoEntity.HUG_TICKS + 20);
            teto.progression.addSkillXp(SkillBranch.ROMANCE, 18);
            if (teto.progression.isRomanceUnlocked()) {
                teto.addProgressionStat(StatType.ROMANCE_MOMENTS, 1);
            }
            teto.clearPromise();
            teto.remember("promise");
        } else if (teto.sadness >= 50 && teto.sadness >= teto.joy) {
            joyGain += 8;
            line = "hug_sad";
        } else if (teto.anger >= 40) {
            angerDrop = 20;
            line = "hug_soften";
        } else if (teto.shyness >= 65) {
            line = "hug_shy";
        } else if (teto.joy >= 60) {
            line = "hug_happy";
        } else {
            line = "hug";
        }
        teto.addEmotion(joyGain, -10, -6, -angerDrop);
        teto.addShyness(teto.progression.isRomanceUnlocked() ? 8 : 3);
        teto.progression.addSkillXp(SkillBranch.FRIENDSHIP, 8);
        if (teto.progression.isRomanceUnlocked()) {
            teto.addProgressionStat(StatType.ROMANCE_MOMENTS, 1);
            teto.progression.addSkillXp(SkillBranch.ROMANCE, 6);
            teto.bond.gain(1);
        }
        // When she approached after a nap, the player never asked her for a hug.
        if (greeting && !line.equals("promise_hug")) {
            line = switch (line) {
                case "hug_sad" -> "wake_hug_quiet";
                case "hug_soften" -> "wake_hug_still_upset";
                case "hug_shy" -> "wake_hug_shy";
                default -> "wake_hug";
            };
        }
        sayReaction("hug", line);
        teto.fulfillWish("hug", player);
        teto.diary.note("hug");
        teto.attention.hugged();
        teto.noteAffection();
        teto.care.affection();
        if (!greeting) player.sendMessage(Text.translatable("message.tetogotchi.hug_ok").formatted(Formatting.LIGHT_PURPLE), true);
        teto.refreshProgressTree();
        teto.syncToOwner(player);
    }

    void faceHugPartner(ServerPlayerEntity player) {
        float yaw = (float) Math.toDegrees(Math.atan2(teto.getX() - player.getX(), player.getZ() - teto.getZ()));
        teto.setYaw(yaw);
        teto.setBodyYaw(yaw);
        teto.setHeadYaw(yaw);
        teto.getLookControl().lookAt(player, 30.0F, 30.0F);
    }

    /** Spamming the hug button while she is still cooling down: warn at 3, offend at 5. */
    void registerHugSpam(ServerPlayerEntity player) {
        if (teto.age - teto.hugSpamAge > TetoEntity.HUG_SPAM_WINDOW_TICKS) {
            teto.hugSpam = 0;
        }
        teto.hugSpam++;
        teto.hugSpamAge = teto.age;
        if (teto.hugSpam >= TetoEntity.HUG_SPAM_OFFEND) {
            teto.hugSpam = 0;
            teto.offendedTicks = TetoEntity.OFFENDED_TICKS;
            teto.hugCooldown = Math.max(teto.hugCooldown, TetoEntity.HUG_COOLDOWN_TICKS);
            teto.setVisualAction(TetoAction.ANGRY, 50);
            teto.addEmotion(-12, 8, 25, 25);
            teto.addShyness(5);
            sayReaction("hug", "hug_spam_angry");
            player.sendMessage(Text.translatable("message.tetogotchi.hug_spam_angry").formatted(Formatting.RED), true);
            teto.syncToOwner(player);
            return;
        }
        if (teto.hugSpam == TetoEntity.HUG_SPAM_WARN) {
            teto.addEmotion(-3, 2, 6, 6);
            sayReaction("hug", "hug_spam_warn");
            player.sendMessage(Text.translatable("message.tetogotchi.hug_spam_warn").formatted(Formatting.YELLOW), true);
            return;
        }
        player.sendMessage(Text.translatable("message.tetogotchi.hug_cooldown").formatted(Formatting.GRAY), true);
    }

    boolean canDefineRomanceHome() {
        if (!teto.progression.isRomanceUnlocked()
                || teto.progression.isCompleted(TetogotchiData.ROMANCE_READY_NODE)
                || teto.progression.isReady(TetogotchiData.ROMANCE_READY_NODE)) {
            return false;
        }
        ProgressNode homeNode = ProgressTree.get().node(TetogotchiData.ROMANCE_READY_NODE);
        return homeNode != null && ProgressTree.get().requirementsMet(teto.progression, homeNode);
    }

    void completeRomanceHome(ServerWorld world, BlockPos bedPos) {
        if (teto.progression.getStat(StatType.ROMANCE_HOME) > 0) {
            return;
        }
        teto.addProgressionStat(StatType.ROMANCE_HOME, 1);
        teto.progression.addSkillXp(SkillBranch.ROMANCE, 20);
        teto.addEmotion(15, -10, 0, 0);
        world.spawnParticles(ParticleTypes.HEART, bedPos.getX() + 0.5D, bedPos.getY() + 1.2D, bedPos.getZ() + 0.5D,
                10, 0.3D, 0.3D, 0.3D, 0.02D);
        sayReaction("home", "house_ready");
        teto.refreshProgressTree();
        if (teto.getOwner() instanceof ServerPlayerEntity owner) {
            teto.syncToOwner(owner);
        }
    }

    /**
     * Hidden romance path: once Friendship is maxed out, any flower is accepted as a gift. The first
     * flower unlocks the secret Romance branch; later flowers raise relationship moments. When all
     * romance milestones are complete, the next flower starts the little wedding ceremony.
     */
    ActionResult giveFlower(ServerPlayerEntity player, ItemStack held) {
        if (teto.flowerCooldown > 0 || teto.progression.romanceRejected()) {
            return ActionResult.FAIL;
        }
        ServerWorld world = player.getEntityWorld();
        boolean unlocking = !teto.progression.isRomanceUnlocked();
        teto.flowerCooldown = TetoEntity.FLOWER_COOLDOWN_TICKS;
        lastFlower = new ItemStack(held.getItem());
        teto.setVisualAction(TetoAction.PET, TetoEntity.PET_TICKS);
        if (!player.isCreative()) {
            held.decrement(1);
        }
        if (unlocking) {
            teto.progression.addUnlock(TetogotchiData.UNLOCK_ROMANCE);
            teto.audio.progress(TetoSound.UNLOCK);
        }
        teto.progression.addSkillXp(SkillBranch.ROMANCE, unlocking ? 25 : 8);
        teto.bond.gain(2);
        teto.addProgressionStat(StatType.FLOWERS_GIVEN, 1);
        teto.addProgressionStat(StatType.ROMANCE_MOMENTS, 1);
        teto.addEmotion(unlocking ? 18 : 10, -6, -4, -4);
        world.spawnParticles(ParticleTypes.HEART, teto.getX(), teto.getY() + 1.4D, teto.getZ(),
                unlocking ? 12 : 4, 0.35D, 0.35D, 0.35D, 0.01D);
        teto.getLookControl().lookAt(player, 30.0F, 30.0F);
        teto.getNavigation().stop();
        if (unlocking) {
            sayReaction("flower", "flower_first");
            player.sendMessage(Text.translatable("message.tetogotchi.romance_unlocked").formatted(Formatting.LIGHT_PURPLE), true);
        } else {
            player.sendMessage(Text.translatable("message.tetogotchi.flower_given", teto.progression.getStat(StatType.FLOWERS_GIVEN))
                    .formatted(Formatting.LIGHT_PURPLE), true);
            if (teto.getRandom().nextFloat() < 0.45F) {
                String[] lines = {"romance_1", "romance_2", "romance_3", "romance_4", "romance_5", "romance_6",
                        "romance_7", "romance_8"};
                sayReaction("flower", lines[teto.getRandom().nextInt(lines.length)]);
            } else sayReaction("flower", "flower_thanks");
        }
        teto.fulfillWish("flower", player);
        teto.remember("flower");
        teto.noteAffection();
        teto.care.affection();
        teto.refreshProgressTree();
        if (teto.progression.isWeddingReady() && !teto.weddingPending) {
            teto.startWeddingOffer(player, world);
        }
        return ActionResult.SUCCESS;
    }

    private boolean owner(ServerPlayerEntity player) {
        return player != null && teto.isAlive() && player.isAlive() && !player.isSpectator()
                && player.getEntityWorld() == teto.getEntityWorld() && teto.isOwner(player);
    }

    private boolean current(ServerPlayerEntity player) {
        return owner(player) && teto.weddingPending && teto.progression.isWeddingReady()
                && proposal != null && proposal.belongsTo(teto.getUuid(), player.getUuid());
    }

    /** The flower gesture and the proposal itself must not block an immediate answer. */
    private boolean safe(ServerPlayerEntity player) {
        return teto.squaredDistanceTo(player) <= 25 && !player.isSleeping() && !player.hasVehicle()
                && !player.isOnFire() && !player.isInLava() && !player.isTouchingWater() && player.hurtTime == 0
                && !teto.isSleeping() && !teto.isResting() && !teto.isOffended() && !teto.isHeadingToBed()
                && !teto.isCalled() && !teto.isFrightened() && !teto.isEscapingFluid() && !teto.isOnFire()
                && !teto.isInLava() && !teto.isTouchingWater() && !TetoFluidEscapeGoal.needsRescue(teto)
                && !teto.hasPassengers() && !teto.hasVehicle() && !teto.isBoosting() && teto.hurtTime == 0
                && !teto.buildingPen() && !teto.life.dating() && !teto.diary.waiting() && teto.kissAskTicks == 0
                && !teto.visualAction().isWork() && (!teto.isBusyWithAction()
                    || teto.visualAction() == TetoAction.WEDDING || teto.visualAction() == TetoAction.PET)
                && teto.getTarget() == null && teto.nearbyHostiles() == 0 && teto.canSee(player)
                && player.getEntityWorld().getEntitiesByClass(LivingEntity.class, teto.getBoundingBox().expand(8),
                    entity -> entity instanceof Monster && entity.isAlive()).isEmpty();
    }

    private void giveBook(ServerPlayerEntity player) {
        ItemStack book = new ItemStack(Items.WRITABLE_BOOK);
        if (proposal.letter().isEmpty()) proposal.setLetter(TetoLetter.compose(player, teto));
        book.set(DataComponentTypes.WRITABLE_BOOK_CONTENT, TetoLetter.writable(proposal.letter()));
        NbtCompound tag = new NbtCompound();
        tag.putString(BOOK_MARK, proposal.stamp());
        book.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(tag));
        book.set(DataComponentTypes.CUSTOM_NAME, Text.translatable("item.tetogotchi.proposal_book"));
        // Vanilla can silently discard an insertion into a full creative inventory.
        if (player.getInventory().getEmptySlot() < 0 || !player.giveItemStack(book)) {
            ItemEntity drop = new ItemEntity(player.getEntityWorld(), player.getX(), player.getY(), player.getZ(), book);
            drop.setOwner(player.getUuid());
            if (!player.getEntityWorld().spawnEntity(drop)) {
                needsBook = true;
                return;
            }
        }
        needsBook = false;
    }

    /** Confession and book only. Neither this animation nor the ring implies consent. */
    void startWeddingOffer(ServerPlayerEntity player, ServerWorld world) {
        if (!owner(player) || player.getEntityWorld() != world || teto.weddingPending || teto.ringGiven
                || !teto.progression.isWeddingReady() || !safe(player)) return;
        proposal = new TetoProposal(teto.getUuid(), player.getUuid());
        proposedBefore = true;
        waitForNewGift = false;
        declineId = 0;
        teto.weddingPending = true;
        teto.weddingOfferTicks = 12000;
        teto.setVisualAction(TetoAction.INSPECT, 36);
        teto.getNavigation().stop();
        Vec3d from = new Vec3d(teto.getX(), teto.getY() + 1.2D, teto.getZ());
        Vec3d toward = player.getEntityPos().add(0.0D, 1.0D, 0.0D).subtract(from);
        if (toward.lengthSquared() < 1.0E-4D) {
            toward = teto.getRotationVector();
        }
        Vec3d velocity = toward.normalize().multiply(0.35D).add(0.0D, 0.18D, 0.0D);
        ItemEntity flower = new ItemEntity(world, from.x, from.y, from.z, new ItemStack(Items.PINK_TULIP),
                velocity.x, velocity.y, velocity.z);
        flower.setToDefaultPickupDelay();
        world.spawnEntity(flower);
        giveBook(player);
        teto.audio.soft(TetoSound.GIFT);
        teto.sayChat("wedding_confession");
        teto.diary.exchange("proposal", "chat.tetogotchi.wedding_confession");
        player.sendMessage(Text.translatable("message.tetogotchi.wedding_ring_hint").formatted(Formatting.LIGHT_PURPLE), false);
        offerDecline(player);
        teto.refreshProgressTree();
        teto.syncToOwner(player);
    }

    private static boolean inHand(ServerPlayerEntity player, ItemStack stack) {
        return stack == player.getStackInHand(Hand.MAIN_HAND) || stack == player.getStackInHand(Hand.OFF_HAND);
    }

    /** Right-click may only offer the actual server-side stack in either hand. */
    ActionResult giveWeddingRing(ServerPlayerEntity player, ItemStack held) {
        if (!owner(player) || !inHand(player, held)) return ActionResult.FAIL;
        return acceptRing(player, held);
    }

    /** Also used by the radial action, which fetches its own stack from an inventory slot. */
    private ActionResult acceptRing(ServerPlayerEntity player, ItemStack held) {
        if (!TetoCompat.isWeddingRing(held)) {
            return ActionResult.FAIL;
        }
        if (!teto.weddingPending && teto.progression.isWeddingReady()) {
            startWeddingOffer(player, player.getEntityWorld());
        }
        if (!current(player)) {
            player.sendMessage(Text.translatable("message.tetogotchi.ring_not_now").formatted(Formatting.GRAY), true);
            return ActionResult.SUCCESS;
        }
        if (teto.ringGiven) {
            player.sendMessage(Text.translatable("message.tetogotchi.ring_already").formatted(Formatting.GRAY), true);
            return ActionResult.SUCCESS;
        }
        if (!safe(player)) {
            TetoDialogue.tell(player, "unsafe");
            return ActionResult.SUCCESS;
        }
        if (!proposal.acceptRing()) return ActionResult.FAIL;
        boolean golden = !TetoCompat.hasJustPotionRings() || TetoCompat.isGoldenRing(held);
        if (!player.isCreative()) {
            held.decrement(1);
            player.getInventory().markDirty();
        }
        teto.ringGiven = true;
        teto.weddingOfferTicks = Math.max(teto.weddingOfferTicks, 1200);
        teto.setVisualAction(TetoAction.NOD, 24);
        teto.getLookControl().lookAt(player, 30.0F, 30.0F);
        teto.getNavigation().stop();
        teto.addEmotion(golden ? 20 : 14, -8, -6, -6);
        teto.addShyness(golden ? 10 : 5);
        teto.audio.soft(TetoSound.GIFT);
        sayReaction("ring", golden ? "ring_given_golden" : "ring_given");
        player.sendMessage(Text.translatable("message.tetogotchi.ring_given").formatted(Formatting.LIGHT_PURPLE), true);
        prompt(player);
        teto.refreshProgressTree();
        teto.syncToOwner(player);
        return ActionResult.SUCCESS;
    }

    /** Radial "Give ring" button: finds a ring in the owner's inventory (golden preferred) and offers it. */
    void offerRingFromInventory(ServerPlayerEntity player) {
        if (!owner(player)) {
            return;
        }
        if (!current(player)) {
            player.sendMessage(Text.translatable("message.tetogotchi.ring_not_now").formatted(Formatting.GRAY), true);
            return;
        }
        if (teto.ringGiven) {
            player.sendMessage(Text.translatable("message.tetogotchi.ring_already").formatted(Formatting.GRAY), true);
            return;
        }
        var playerInventory = player.getInventory();
        int bestSlot = -1;
        boolean bestGolden = false;
        for (int slot = 0; slot < playerInventory.size(); slot++) {
            ItemStack stack = playerInventory.getStack(slot);
            if (!TetoCompat.isWeddingRing(stack)) {
                continue;
            }
            boolean golden = !TetoCompat.hasJustPotionRings() || TetoCompat.isGoldenRing(stack);
            if (bestSlot < 0 || (golden && !bestGolden)) {
                bestSlot = slot;
                bestGolden = golden;
                if (golden) {
                    break;
                }
            }
        }
        if (bestSlot < 0) {
            var stored = teto.tetoInventory().findBackpack(TetoCompat::isPotionRing);
            if (!stored.isEmpty()) {
                acceptRing(player, stored);
                teto.tetoInventory().markDirty();
                return;
            }
            player.sendMessage(Text.translatable(TetoCompat.hasJustPotionRings()
                    ? "message.tetogotchi.ring_missing_potion_ring" : "message.tetogotchi.ring_missing_gold")
                    .formatted(Formatting.GRAY), true);
            sayReaction("ring", "need_ring");
            return;
        }
        acceptRing(player, playerInventory.getStack(bestSlot));
    }

    private void prompt(ServerPlayerEntity player) {
        declineId = 0;
        player.sendMessage(TetoDialogue.line("proposal").append(TetoDialogue.button(proposal.id(), "marry", teto.getId()))
                .append(TetoDialogue.button(proposal.id(), "proposal_no", teto.getId())), false);
    }

    private int offerId;

    private void offerDecline(ServerPlayerEntity player) {
        declineId = 0;
        offerId = 1 + teto.getRandom().nextInt(Integer.MAX_VALUE - 1);
        player.sendMessage(TetoDialogue.line("proposal_think").append(TetoDialogue.button(offerId, "proposal_no", teto.getId())), false);
    }

    private void confirmDecline(ServerPlayerEntity player) {
        declineId = 1 + teto.getRandom().nextInt(Integer.MAX_VALUE - 1);
        declineUntil = teto.age + 600;
        player.sendMessage(TetoDialogue.line("proposal_warning").append(TetoDialogue.button(declineId, "proposal_wait", teto.getId()))
                .append(TetoDialogue.button(declineId, "proposal_decline", teto.getId())), false);
    }

    /** Reopen the same question without issuing another book or approving the wedding. */
    void remind(ServerPlayerEntity player) {
        if (!owner(player)) return;
        if (!current(player)) {
            player.sendMessage(Text.translatable("message.tetogotchi.wedding_not_ready").formatted(Formatting.GRAY), true);
        } else if (!teto.ringGiven) {
            player.sendMessage(Text.translatable("message.tetogotchi.wedding_ring_required").formatted(Formatting.GRAY), true);
            offerDecline(player);
        } else if (!safe(player)) {
            TetoDialogue.tell(player, "unsafe");
        } else prompt(player);
    }

    boolean reply(ServerPlayerEntity player, int id, String choice) {
        if (!current(player) || id <= 0) return false;
        if (choice.equals("proposal_decline") || choice.equals("proposal_wait")) {
            if (declineId != id || teto.age >= declineUntil) return false;
            if (choice.equals("proposal_wait")) {
                declineId = 0;
                remind(player);
                return true;
            }
            if (!safe(player)) { TetoDialogue.tell(player, "unsafe"); return false; }
            proposal = null;
            needsBook = teto.ringGiven = teto.weddingPending = false;
            declineId = offerId = teto.weddingOfferTicks = 0;
            teto.bond.reject(player);
            return true;
        }
        if (choice.equals("proposal_no") && id == (teto.ringGiven ? proposal.id() : offerId)) {
            if (!safe(player)) { TetoDialogue.tell(player, "unsafe"); return false; }
            confirmDecline(player);
            return true;
        }
        if (!"marry".equals(choice) || !teto.ringGiven || id != proposal.id()) return false;
        if (!safe(player)) {
            TetoDialogue.tell(player, "unsafe");
            return false;
        }
        if (!proposal.reply(id, choice)) return false;
        signWedding(player);
        return true;
    }

    /** True means the interaction was handled; never deposit a rejected proposal in the backpack. */
    boolean answerBook(ServerPlayerEntity player, ItemStack held) {
        if (!owner(player) || !inHand(player, held) || (!held.isOf(Items.WRITABLE_BOOK) && !held.isOf(Items.WRITTEN_BOOK))) return false;
        NbtComponent tag = held.get(DataComponentTypes.CUSTOM_DATA);
        String stamp = tag == null ? "" : tag.copyNbt().getString(BOOK_MARK, "");
        if (stamp.isEmpty()) return false;
        if (!current(player) || !proposal.stamp().equals(stamp)) {
            player.sendMessage(Text.translatable("message.tetogotchi.proposal_stale").formatted(Formatting.GRAY), true);
            return true;
        }
        if (!teto.ringGiven || !safe(player)) {
            remind(player);
            return true;
        }
        var content = held.get(DataComponentTypes.WRITABLE_BOOK_CONTENT);
        if (held.isOf(Items.WRITABLE_BOOK) && !held.contains(DataComponentTypes.WRITTEN_BOOK_CONTENT) && content != null
                && proposal.asksToDecline(stamp, content.stream(false).toList())) {
            confirmDecline(player);
            return true;
        }
        if (!held.isOf(Items.WRITABLE_BOOK) || held.contains(DataComponentTypes.WRITTEN_BOOK_CONTENT)
                || content == null || !proposal.answerBook(stamp, content.stream(false).toList())) {
            prompt(player);
            return true;
        }
        Hand hand = player.getMainHandStack() == held ? Hand.MAIN_HAND : Hand.OFF_HAND;
        held.decrement(1);
        player.setStackInHand(hand, TetoLetter.keepsake(content.stream(false).toList()));
        player.getInventory().markDirty();
        signWedding(player);
        return true;
    }

    void write(WriteView view) {
        if (hasProposed()) view.putBoolean("TetoEverProposed", true);
        if (waitForNewGift) view.putBoolean("TetoNewProposalGift", true);
        if (!lastFlower.isEmpty()) view.putString("TetoLastFlower", Registries.ITEM.getId(lastFlower.getItem()).toString());
        if (proposal == null || !teto.weddingPending || !teto.progression.isWeddingReady()
                || !proposal.belongsTo(teto.getUuid(), teto.getOwnerUuid())) return;
        view.putBoolean("TetoRingGiven", teto.ringGiven);
        view.putInt("TetoOfferTicks", teto.weddingOfferTicks);
        view.putString("TetoProposal", proposal.stamp());
        if (!proposal.letter().isEmpty()) view.put("TetoProposalLetter", WritableBookContentComponent.CODEC,
                TetoLetter.writable(proposal.letter()));
        view.putInt("TetoProposalReply", proposal.id());
        if (needsBook) view.putBoolean("TetoProposalNeedsBook", true);
    }

    void read(ReadView view) {
        response.cancel();
        waitForNewGift = view.getBoolean("TetoNewProposalGift", false);
        declineId = offerId = 0;
        celebration.reset();
        var flower = Identifier.tryParse(view.getString("TetoLastFlower", ""));
        lastFlower = flower == null ? ItemStack.EMPTY : Registries.ITEM.getOptionalValue(flower)
                .map(ItemStack::new).filter(stack -> stack.isIn(ItemTags.FLOWERS)).orElse(ItemStack.EMPTY);
        boolean ring = view.getBoolean("TetoRingGiven", false);
        int ticks = Math.clamp(view.getInt("TetoOfferTicks", 0), 0, 12000);
        String stamp = view.getString("TetoProposal", "");
        proposal = teto.progression.isWeddingReady() && (ring || ticks > 0)
                ? TetoProposal.restore(teto.getUuid(), teto.getOwnerUuid(), stamp, view.getInt("TetoProposalReply", 0), ring)
                : null;
        teto.weddingPending = proposal != null;
        proposedBefore = view.getBoolean("TetoEverProposed", false) || teto.weddingPending;
        if (proposal != null) view.read("TetoProposalLetter", WritableBookContentComponent.CODEC)
                .ifPresent(content -> proposal.setLetter(content.stream(false).toList()));
        teto.ringGiven = teto.weddingPending && ring;
        teto.weddingOfferTicks = teto.weddingPending ? ticks : 0;
        needsBook = teto.weddingPending && (stamp.isEmpty() || view.getBoolean("TetoProposalNeedsBook", false));
    }

    /** Only the validated book and button paths can set the transient confirmation. */
    void signWedding(ServerPlayerEntity player) {
        if (!current(player) || !teto.ringGiven || !proposal.confirmed()) return;
        proposal = null;
        needsBook = false;
        teto.ringGiven = false;
        teto.weddingPending = false;
        teto.weddingOfferTicks = 0;
        teto.addProgressionStat(StatType.WEDDING_PLANS, 1);
        teto.addProgressionStat(StatType.ROMANCE_MOMENTS, 1);
        teto.progression.addSkillXp(SkillBranch.ROMANCE, 30);
        teto.progression.addUnlock(TetogotchiData.UNLOCK_WEDDING);
        teto.bond.gain(15);
        teto.addEmotion(30, -12, -10, -10);
        teto.addShyness(-15);
        sayReaction("marry", "wedding_signed");
        teto.remember("wedding");
        teto.noteAffection();
        teto.care.affection();
        teto.celebrateWedding(player, teto.getEntityWorld() instanceof ServerWorld serverWorld ? serverWorld : null);
        teto.refreshProgressTree();
        teto.syncToOwner(player);
    }

    /** Wedding celebration: hearts, a bell-like chime, a vow line and the permanent married message. */
    void celebrateWedding(ServerPlayerEntity player, @Nullable ServerWorld world) {
        celebration.start(player, lastFlower.isEmpty() ? new ItemStack(Items.POPPY) : lastFlower);
        if (world != null) teto.audio.wedding();
        sayReaction("vow", "wedding");
        player.sendMessage(Text.translatable("message.tetogotchi.wedding_signed").formatted(Formatting.LIGHT_PURPLE), true);
        player.sendMessage(Text.translatable("message.tetogotchi.married").formatted(Formatting.LIGHT_PURPLE), true);
    }
}
