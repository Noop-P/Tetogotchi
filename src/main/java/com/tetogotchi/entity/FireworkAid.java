package com.tetogotchi.entity;

import com.tetogotchi.registry.TetoSound;
import com.tetogotchi.registry.TetogotchiItems;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsage;
import net.minecraft.item.Items;
import net.minecraft.potion.Potions;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.Hand;
import net.minecraft.util.Uuids;

import java.util.UUID;

/** The injury survives cancellation of the launch. The initial answer is never overwritten by late care. */
final class FireworkAid {
    enum Phase { WELL, RECOIL, ANSWER, WATER, DRESSING, READY, PAIN, LATE_DRESSING }
    enum Answer { NONE, KIND, DISMISS, SILENT }
    private final TetoEntity pet;
    private Phase phase = Phase.WELL;
    private Answer answer = Answer.NONE;
    private UUID ownerId;
    private static final long DAY = 24_000L;
    private static final String[] DAILY = {"burn_day_one", "burn_day_two", "burn_day_three", "burn_day_four",
            "burn_day_five", "burn_day_six", "burn_day_seven"};
    private int prompt, reportedDays, durationDays = 5;
    private long answerUntil, careUntil, injuredAt;
    private long wrappedUntil, nextComplaint;
    private int recordedTasks;
    private String lastComplaint = "";
    private boolean refused, helpedLate, left;

    FireworkAid(TetoEntity pet) { this.pet = pet; }
    boolean waiting() { return phase == Phase.ANSWER || phase == Phase.WATER || phase == Phase.DRESSING; }
    boolean ready() { return phase == Phase.READY; }
    boolean recoiling() { return phase == Phase.RECOIL; }
    boolean sore() { return phase == Phase.PAIN || phase == Phase.LATE_DRESSING; }
    boolean busy() { return phase != Phase.WELL; }
    void disarm() { if (ready()) phase = Phase.WELL; }
    private long healedAt() { return injuredAt + durationDays * DAY; }

    private void syncHand() {
        BurnHand hand = switch (phase) {
            case RECOIL, ANSWER, WATER, PAIN -> left ? BurnHand.LEFT_TORN : BurnHand.RIGHT_TORN;
            case DRESSING, LATE_DRESSING -> left ? BurnHand.LEFT_RINSED : BurnHand.RIGHT_RINSED;
            case READY, WELL -> wrappedUntil == 0 ? BurnHand.CLEAR : left ? BurnHand.LEFT_WRAPPED : BurnHand.RIGHT_WRAPPED;
        };
        pet.getDataTracker().set(TetoEntity.BURN_HAND,hand.ordinal());
    }

    static boolean burns(int index, int roll) {
        return roll >= 0 && roll < switch (index) {
            case 0 -> 25;
            case 1 -> 12;
            case 2 -> 5;
            case 3 -> 15;
            default -> 0;
        };
    }
    static float healthAfter(float health) { return Math.max(Math.min(health, 2F), health - 2F); }
    static int refusalTrust(Answer first) { return first == Answer.DISMISS ? -8 : -4; }

    private boolean valid(ServerPlayerEntity owner) {
        return owner.getUuid().equals(ownerId) && pet.isOwner(owner) && owner.getEntityWorld() == pet.getEntityWorld()
                && owner.isAlive() && !owner.isSpectator() && pet.isAlive();
    }

    void start(ServerPlayerEntity owner) {
        if (busy() || !pet.isOwner(owner)) return;
        ownerId = owner.getUuid();
        phase = Phase.RECOIL;
        answer = Answer.NONE;
        left = pet.fuseHand() > 0;
        injuredAt = owner.getEntityWorld().getTimeOfDay();
        durationDays = 5 + pet.getRandom().nextInt(3);
        wrappedUntil = nextComplaint = careUntil = 0;
        recordedTasks = 0;
        lastComplaint = "";
        syncHand();
        pet.getDataTracker().set(TetoEntity.FUSE_HAND,0);
        helpedLate = refused = false;
        reportedDays = 0;
        prompt = pet.getRandom().nextInt(Integer.MAX_VALUE - 1) + 1;
        answerUntil = 0;
        pet.setHealth(healthAfter(pet.getHealth()));
        pet.addEmotion(-3, 6, 0, 0);
        pet.setVisualAction(TetoAction.BURN_FLINCH, 46);
        pet.dialogue.pause();
        pet.remember("burn");
        note("burn_first");
        note(pet.fireworkCoat() ? left ? "burn_left" : "burn_right" : left ? "burn_left_bare" : "burn_right_bare");
    }

    void landed(ServerPlayerEntity owner) {
        if (!recoiling() || !valid(owner) || !pet.isOnGround()) return;
        phase = Phase.ANSWER;
        answerUntil = owner.getEntityWorld().getTime() + 120;
        pet.audio.cryOut();
        TetoDialogue.tell(owner,left ? "burn_shout_left" : "burn_shout_right");
        String cry = stash(owner) ? "burn_chest" : "burn_cry";
        owner.sendMessage(TetoDialogue.line(cry).append(TetoDialogue.button(prompt,"burn_comfort",pet.getId()))
                .append(TetoDialogue.button(prompt,"burn_dismiss",pet.getId())), false);
    }

    // Only an accessible, already generated chest at the marked home can receive both supplies.
    private boolean stash(ServerPlayerEntity owner) {
        return pet.home.usePantry(owner, chest -> {
            int first = -1;
            for (int i = 0; i < chest.size(); i++) if (chest.getStack(i).isEmpty()) {
                if (first == -1) { first = i; continue; }
                chest.setStack(first, PotionContentsComponent.createStack(Items.POTION, Potions.WATER));
                chest.setStack(i, new ItemStack(TetogotchiItems.BANDAGE));
                return true;
            }
            return false;
        });
    }

    private void note(String key) { pet.diary.exchange("burn", "diary.tetogotchi." + key); }

    private void respond(ServerPlayerEntity owner, Answer response, long decidedAt) {
        answer = response;
        phase = Phase.WATER;
        careUntil = decidedAt + 1800;
        String key;
        if (response == Answer.KIND) {
            pet.personality.changeTrust(2);
            pet.addEmotion(1, -2, 0, 0);
            key = "burn_kind";
        } else if (response == Answer.DISMISS) {
            pet.personality.changeTrust(-3);
            pet.addEmotion(-2, 3, 4, 2);
            key = "burn_rude";
        } else key = "burn_silent";
        note(key);
        if (owner.getEntityWorld().getTime() - careUntil < 0)
            owner.sendMessage(TetoDialogue.line(key).append(TetoDialogue.button(prompt, "burn_endure", pet.getId())), false);
    }

    boolean chat(ServerPlayerEntity owner, String line) {
        String choice = switch (line) {
            case "утешить", "утешить тето", "comfort" -> "burn_comfort";
            case "не ной", "stop whining" -> "burn_dismiss";
            case "терпи", "deal with it" -> "burn_endure";
            default -> "";
        };
        return !choice.isEmpty() && reply(owner, prompt, choice);
    }

    boolean reply(ServerPlayerEntity owner, int id, String choice) {
        if (id == prompt && valid(owner) && ready()) return pet.fireworks.answerKiss(owner, choice);
        if (!valid(owner) || !waiting() || id != prompt || pet.squaredDistanceTo(owner) > 100 || !pet.canSee(owner)) return false;
        expire(owner);
        if (phase == Phase.ANSWER) {
            long now = owner.getEntityWorld().getTime();
            if (choice.equals("burn_comfort")) respond(owner, Answer.KIND, now);
            else if (choice.equals("burn_dismiss")) respond(owner, Answer.DISMISS, now);
            else return false;
            return true;
        }
        if (!waiting() || !choice.equals("burn_endure")) return false;
        fail(owner, true);
        return true;
    }

    private void fail(ServerPlayerEntity owner, boolean refusal) {
        refused = refusal;
        var world = owner.getEntityWorld();
        phase = phase == Phase.DRESSING ? Phase.LATE_DRESSING : Phase.PAIN;
        pet.fireworks.cancel();
        pet.personality.changeTrust(refusal ? refusalTrust(answer) : -1);
        pet.addEmotion(-3, 4, refusal ? 5 : 1, 0);
        String key = refusal ? (answer == Answer.DISMISS ? "burn_both" : "burn_refused") : "burn_missed";
        note(key);
        if (pet.squaredDistanceTo(owner) <= 100 && world.getTimeOfDay() < healedAt()) TetoDialogue.tell(owner, key);
    }

    private void expire(ServerPlayerEntity owner) {
        long now = owner.getEntityWorld().getTime();
        // Unloaded chunks can skip both deadlines. Silence belongs to the original answer deadline.
        if (phase == Phase.ANSWER && now - answerUntil >= 0) respond(owner, Answer.SILENT, answerUntil);
        if ((phase == Phase.WATER || phase == Phase.DRESSING) && now - careUntil >= 0) fail(owner, false);
        if (busy() && owner.getEntityWorld().getTimeOfDay() >= healedAt()) {
            phase = Phase.WELL;
            wrappedUntil = 0;
            if (pet.fireworks.active()) pet.fireworks.cancel();
            syncHand();
        }
    }

    boolean offer(ServerPlayerEntity owner, Hand hand) {
        if (!valid(owner) || (!waiting() && !sore()) || !pet.sharedSafe(owner, 2) || !pet.canSee(owner)
                || !owner.isOnGround() || owner.isOnFire() || owner.hurtTime > 0 || pet.hurtTime > 0) return false;
        ItemStack stack = owner.getStackInHand(hand);
        boolean bucket = stack.isOf(Items.WATER_BUCKET);
        boolean water = bucket || stack.isOf(Items.POTION)
                && stack.getOrDefault(DataComponentTypes.POTION_CONTENTS, PotionContentsComponent.DEFAULT).matches(Potions.WATER);
        if (!water && !stack.isOf(TetogotchiItems.BANDAGE)) return false;
        expire(owner);
        if (!waiting() && !sore()) return false;
        boolean washed = phase == Phase.DRESSING || phase == Phase.LATE_DRESSING;
        if (water == washed || pet.visualAction() == TetoAction.BURN_WASH && pet.actionTicks() > 0) return true;
        if (phase == Phase.ANSWER) {
            // The owner already brought water. Do not shout for it again or claim they ignored her.
            answer = Answer.SILENT;
            careUntil = owner.getEntityWorld().getTime() + 1800;
        }
        boolean late = sore();
        if (water) {
            owner.setStackInHand(hand, ItemUsage.exchangeStack(stack, owner, new ItemStack(bucket ? Items.BUCKET : Items.GLASS_BOTTLE)));
            phase = late ? Phase.LATE_DRESSING : Phase.DRESSING;
            syncHand();
            pet.setVisualAction(TetoAction.BURN_WASH, 32);
            pet.playSound(net.minecraft.sound.SoundEvents.ITEM_BUCKET_EMPTY, .6F, 1.2F);
            note("burn_washed");
            var washedLine = TetoDialogue.line("burn_washed");
            if (!late) washedLine.append(TetoDialogue.button(prompt, "burn_endure", pet.getId()));
            owner.sendMessage(washedLine,false);
            return true;
        }
        stack.decrementUnlessCreative(1, owner);
        helpedLate = late;
        phase = late || !pet.fireworks.active() ? Phase.WELL : Phase.READY;
        wrappedUntil = healedAt();
        syncHand();
        pet.setVisualAction(TetoAction.BURN_WRAP, 36);
        pet.audio.soft(TetoSound.RELIEF);
        pet.personality.changeTrust(late ? 1 : 3);
        String key = late ? "burn_late" : switch (answer) {
            case DISMISS -> "burn_returned";
            case SILENT -> "burn_quiet";
            default -> "burn_helped";
        };
        note(key);
        pet.remember("burn_care");
        TetoDialogue.tell(owner, key);
        if (ready()) TetoDialogue.tell(owner, "burn_sit");
        return true;
    }

    void askKiss(ServerPlayerEntity owner) {
        owner.sendMessage(TetoDialogue.line("burn_ask").append(TetoDialogue.button(prompt,"burn_yes",pet.getId()))
                .append(TetoDialogue.button(prompt,"burn_no",pet.getId())), false);
    }

    void tick(ServerPlayerEntity owner) {
        if (wrappedUntil != 0 && owner.getEntityWorld().getTimeOfDay() >= wrappedUntil) {
            wrappedUntil = 0;
            syncHand();
        }
        if (!busy()) return;
        if (!valid(owner)) { pet.fireworks.cancel(); return; }
        if (recoiling() && !pet.fireworks.active()) landed(owner);
        expire(owner);
        if (phase == Phase.ANSWER && answerUntil - owner.getEntityWorld().getTime() == 78) pet.audio.soft(TetoSound.SOB);
        if (pet.visualAction()==TetoAction.BURN_WASH && pet.actionTicks()>=6 && pet.actionTicks()<=25
                && pet.squaredDistanceTo(owner)<=4 && pet.canSee(owner)) {
            var look=owner.getEntityPos().subtract(pet.getEntityPos()).multiply(1,0,1).normalize();
            var at=pet.getEntityPos().add(look.multiply(.49)).add(0,pet.fireworkScene()?.61:1.12,0)
                    .add(look.z*(left?.14:-.14),0,-look.x*(left?.14:-.14));
            owner.getEntityWorld().spawnParticles(net.minecraft.particle.ParticleTypes.SPLASH,at.x,at.y,at.z,3,.05,.05,.05,.02);
        }
        if (sore()) {
            reactToUse(owner);
            long age = Math.max(0, owner.getEntityWorld().getTimeOfDay() - injuredAt);
            int day = (int)(age / DAY);
            if (reportedDays <= day && !pet.isBusyWithAction() && !pet.visualAction().isWork() && pet.sharedSafe(owner)) {
                reportedDays = day + 1;
                String key = DAILY[day];
                note(key);
                pet.setVisualAction(TetoAction.BURN_ACHE, 52);
                TetoDialogue.tell(owner,key);
            }
        }
    }

    /** Observe the existing action. Never restart it, change its contact tick or award it twice. */
    private void reactToUse(ServerPlayerEntity owner) {
        var action = pet.visualAction();
        var task = action.handTask();
        if (task == null || left && !task.both || pet.actionTicks() <= 0 || pet.isSleeping()
                || owner.isSleeping() || pet.squaredDistanceTo(owner)>100 || pet.dialogue.occupied()) return;
        int elapsed = pet.actionTotalTicks() - pet.actionTicks();
        if (elapsed != Math.max(1,Math.round(pet.actionTotalTicks()*task.contact))) return;
        long now = owner.getEntityWorld().getTime();
        if (now < nextComplaint || task.key.equals(lastComplaint) && now - nextComplaint < 480) return;
        nextComplaint = now + 100;
        lastComplaint = task.key;
        String key = left ? "burn_use_left" : "burn_use_" + task.key;
        TetoDialogue.tell(owner,key);
        pet.audio.soft(TetoSound.BREATH);
        int bit = left ? 1 << TetoAction.HandTask.values().length : 1 << task.ordinal();
        if ((recordedTasks & bit) == 0) {
            recordedTasks |= bit;
            note(key);
        }
    }

    void write(WriteView out) {
        if (ownerId == null) return;
        out.put("BurnOwner", Uuids.INT_STREAM_CODEC, ownerId);
        out.putString("BurnPhase", phase.name());
        out.putString("BurnAnswer", answer.name());
        out.putBoolean("BurnRefusal", refused);
        out.putBoolean("BurnLateHelp", helpedLate);
        out.putBoolean("BurnLeft",left);
        out.putLong("BurnWrappedUntil",wrappedUntil);
        out.putLong("BurnNextComplaint",nextComplaint);
        out.putString("BurnLastTask",lastComplaint);
        out.putInt("BurnTasks",recordedTasks);
        out.putLong("BurnAnswerUntil", answerUntil);
        out.putLong("BurnCareUntil", careUntil);
        out.putLong("BurnStart", injuredAt);
        out.putInt("BurnDurationDays", durationDays);
        out.putInt("BurnDays", reportedDays);
        out.putInt("BurnPrompt", prompt);
    }

    void read(ReadView in) {
        ownerId = in.read("BurnOwner", Uuids.INT_STREAM_CODEC).orElse(null);
        phase = Phase.WELL;
        answer = Answer.NONE;
        wrappedUntil = 0;
        if (ownerId == null) { syncHand(); return; }
        for (Phase p : Phase.values()) if (p.name().equals(in.getString("BurnPhase", ""))) phase = p;
        for (Answer a : Answer.values()) if (a.name().equals(in.getString("BurnAnswer", ""))) answer = a;
        refused = in.getBoolean("BurnRefusal", false);
        helpedLate = in.getBoolean("BurnLateHelp", false);
        left = in.getBoolean("BurnLeft",false);
        long oldWrap = Math.max(0,in.getLong("BurnWrappedUntil",0));
        int savedDuration = in.getInt("BurnDurationDays",0);
        durationDays = Math.clamp(savedDuration,5,7);
        long now = pet.getEntityWorld().getTimeOfDay();
        // Older worlds recorded only the onset of untreated pain or the end of a one-day wrap.
        long start = in.getLong("BurnStart",now);
        if (savedDuration == 0 && !sore()) start = oldWrap == 0 ? now : oldWrap - DAY;
        injuredAt = Math.clamp(start,0L,Math.max(0L,now));
        wrappedUntil = oldWrap == 0 ? 0 : healedAt();
        nextComplaint = Math.max(0,in.getLong("BurnNextComplaint",0));
        lastComplaint = "";
        for (var task : TetoAction.HandTask.values()) if (task.key.equals(in.getString("BurnLastTask",""))) lastComplaint = task.key;
        recordedTasks = in.getInt("BurnTasks",0) & ((1 << (TetoAction.HandTask.values().length + 1)) - 1);
        syncHand();
        answerUntil = in.getLong("BurnAnswerUntil", 0);
        careUntil = in.getLong("BurnCareUntil", 0);
        reportedDays = Math.clamp(in.getInt("BurnDays",0), 0, durationDays);
        prompt = Math.max(1, in.getInt("BurnPrompt",1));
    }
}
