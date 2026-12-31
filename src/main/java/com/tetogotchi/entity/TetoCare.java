package com.tetogotchi.entity;

import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import com.tetogotchi.progression.SkillBranch;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/** Per-companion timers, measured in ticks spent in play with the owner. */
final class TetoCare {
    private static final int DIGEST_POINT = 200;
    private static final int WARN_AT = 7 * DIGEST_POINT;
    private static final int BLOAT_AT = 11 * DIGEST_POINT;
    static final int BLOAT_TICKS = 1200;
    static final int FOOD_REWARD_GAP = 120;
    static final int LONELY_TICKS = 15 * 1200;
    static final int HUNGRY_TICKS = 3 * 1200;
    static final int LOSS_INTERVAL = 2 * 1200;
    static final int RECOVERY_INTERVAL = 1200;
    private static final int SERIES_WINDOW = 600;
    private static final int SERIES_LENGTH = 6;
    static final int BREAK_TICKS = 120;

    private final TetoEntity teto;
    private int excess, bloatTicks, foodGap, refusalGap;
    private boolean warned;
    private int pressure, emptyMeals;
    private boolean retched;
    private int unattended, hungry, lossTicks, lostXp, recoveryGap;
    private int reliefTicks;
    private int chores, seriesTicks;
    private SkillBranch lastChore;
    private boolean alternate;

    TetoCare(TetoEntity teto) { this.teto = teto; }

    boolean bloated() { return bloatTicks > 0; }
    boolean firmBoundary() { return pressure >= 3; }
    boolean fullAfterWarning() { return warned && !firmBoundary(); }
    boolean worried() { return unattended >= LONELY_TICKS || hungry >= HUNGRY_TICKS; }

    boolean refusesFood(ServerPlayerEntity owner) {
        if (firmBoundary() && (bloated() || teto.companionHunger() >= TetoEntity.MAX_HUNGER)) {
            if (refusalGap == 0) {
                refusalGap = 80;
                TetoDialogue.tell(owner,"meal_no");
                if (available(owner)) teto.setVisualAction(TetoAction.REFUSE_MEAL,44);
            }
            return true;
        }
        if (!bloated()) return false;
        if (refusalGap == 0) {
            owner.sendMessage(Text.translatable("message.tetogotchi.care_full", (bloatTicks + 19) / 20)
                    .formatted(Formatting.YELLOW), true);
            refusalGap = 80;
            recordPressure();
            TetoDialogue.tell(owner,firmBoundary() ? "meal_boundary" : "meal_please");
            if (available(owner)) teto.setVisualAction(TetoAction.REFUSE_MEAL,44);
        }
        return true;
    }

    private void recordPressure() {
        if (firmBoundary()) return;
        pressure++;
        teto.personality.changeTrust(pressure == 1 ? -1 : -3);
        teto.addEmotion(-2,pressure,pressure,pressure-1);
        String entry = switch (pressure) { case 1 -> "meal_first"; case 2 -> "meal_again"; default -> "meal_boundary"; };
        teto.diary.exchange("meal_pressure", "diary.tetogotchi." + entry);
    }

    /** After acceptance, before hunger is clamped. Only the surplus needs digesting. */
    boolean portion(int size) {
        int surplus = size - (TetoEntity.MAX_HUNGER - teto.companionHunger());
        if (surplus <= 0) return true;
        excess = Math.min(BLOAT_AT, excess + surplus * DIGEST_POINT);
        if (warned && excess >= BLOAT_AT) {
            excess = 0;
            warned = false;
            bloatTicks = BLOAT_TICKS;
            retched = false;
            refusalGap = 60;
            recordPressure();
            teto.addEmotion(-5, 4, 0, 0);
            teto.setVisualAction(TetoAction.BLOATED, 60);
            foodLine("care_bloated");
            if (firmBoundary() && teto.getOwner() instanceof ServerPlayerEntity owner) TetoDialogue.tell(owner,"meal_boundary");
            return false;
        }
        if (!warned && excess >= WARN_AT) {
            warned = true;
            foodLine("care_enough");
        }
        return !warned;
    }

    private void foodLine(String key) {
        teto.sayChat(key);
        teto.diary.exchange("food", "chat.tetogotchi." + key);
    }

    boolean rewardFood() {
        if (foodGap > 0 || bloated() || teto.isDiabetic() || teto.isOffended()) return false;
        foodGap = FOOD_REWARD_GAP;
        return true;
    }

    /** Only accepted care can reset this clock. The older attention clock also counts calls. */
    void affection() {
        if (!teto.progression.isRomanceUnlocked() || teto.isOffended()) return;
        boolean anxious = worried();
        unattended = 0;
        if (teto.companionHunger() > TetoEntity.HUNGER_ASK_THRESHOLD) hungry = 0;
        if (worried()) return;
        lossTicks = 0;
        if (anxious) reliefTicks = 120;
        if (lostXp == 0 || recoveryGap > 0 || bloated() || teto.isDiabetic() || teto.isWeakFromHunger()) return;
        int xp = teto.progression.getXp(SkillBranch.ROMANCE);
        lostXp = Math.min(lostXp, SkillBranch.ROMANCE.maxXp() - xp);
        if (lostXp > 0) {
            teto.progression.setSkillXp(SkillBranch.ROMANCE, xp + 1);
            teto.bond.gain(1);
            lostXp--;
            recoveryGap = RECOVERY_INTERVAL;
        }
    }

    void tick(ServerPlayerEntity owner) {
        if (owner == null || !owner.isAlive() || owner.isSpectator() || owner.isRemoved() || !teto.isAlive() || teto.isRemoved()
                || owner.getEntityWorld() != teto.getEntityWorld() || !teto.isOwner(owner)) return;
        if (foodGap > 0) foodGap--;
        if (refusalGap > 0) refusalGap--;
        if (recoveryGap > 0) recoveryGap--;
        if (excess > 0 && --excess == 0) warned = false;
        if (bloatTicks > 0 && --bloatTicks == 0) {
            reliefTicks = 120;
            teto.sayChat("care_better");
        } else if (bloated() && available(owner)) {
            if (bloatTicks == 800 || bloatTicks == 360) {
                teto.setVisualAction(TetoAction.BLOATED,50);
                TetoDialogue.tell(owner,bloatTicks == 800 ? "meal_pain" : "meal_sick");
            } else if (!retched && bloatTicks <= 80) {
                retched = true;
                teto.setVisualAction(TetoAction.RETCH,56);
                teto.diary.exchange("meal_pressure","diary.tetogotchi.meal_sick");
                teto.audio.soft(com.tetogotchi.registry.TetoSound.BREATH);
            }
        }
        if (teto.visualAction() == TetoAction.RETCH && (teto.actionTicks() == 34 || teto.actionTicks() == 20)) {
            var mouth = teto.getEyePos().add(net.minecraft.util.math.Vec3d.fromPolar(0,teto.getHeadYaw()).multiply(.53)).add(0,-.43,0);
            owner.getEntityWorld().spawnParticles(new net.minecraft.particle.ItemStackParticleEffect(net.minecraft.particle.ParticleTypes.ITEM,
                    new net.minecraft.item.ItemStack(net.minecraft.item.Items.BREAD)),mouth.x,mouth.y,mouth.z,6,.06,.08,.06,.04);
        }
        if (!owner.isSleeping() && !teto.isSleeping() && teto.progression.isRomanceUnlocked()) tickRomance(owner);
        tickWork(owner);
        // Keep the original kiss, hug or gift animation intact.
        if (reliefTicks > 0) {
            reliefTicks--;
            if (!worried() && !bloated() && available(owner)) {
                reliefTicks = 0;
                teto.setVisualAction(TetoAction.RELIEVED, 36);
            }
        }
    }

    void hungry(ServerPlayerEntity owner) {
        if (teto.companionHunger() > TetoEntity.HUNGER_ASK_THRESHOLD) { emptyMeals = 0; return; }
        if (bloated() || !available(owner)) return;
        boolean ate = teto.home.usePantry(owner, chest -> {
            if (!chest.getPos().isWithinDistance(teto.getEntityPos(),3.25)) return false;
            for (int slot = 0; slot < chest.size(); slot++) {
                var item = chest.getStack(slot);
                if (!TetoHouse.meal(item) || teto.isDiabetic() && !TetoFeeding.isVegetable(item)
                        || item.contains(net.minecraft.component.DataComponentTypes.USE_REMAINDER)) continue;
                int nutrition = item.get(net.minecraft.component.DataComponentTypes.FOOD).nutrition();
                if (nutrition <= 0) continue;
                chest.removeStack(slot,1);
                teto.setCompanionHunger(teto.companionHunger()+nutrition);
                teto.setVisualAction(TetoAction.FEED,TetoEntity.FEED_TICKS);
                teto.applySkillAttributes();
                return true;
            }
            return false;
        });
        if (ate) {
            emptyMeals = 0;
            TetoDialogue.tell(owner,"meal_pantry");
            teto.diary.exchange("food","diary.tetogotchi.meal_pantry");
        } else if (++emptyMeals == 1 || emptyMeals == 4) {
            String key = emptyMeals == 1 ? "meal_ask" : "meal_empty";
            TetoDialogue.tell(owner,key);
            teto.diary.exchange("neglect","diary.tetogotchi."+key);
            if (emptyMeals == 4) teto.personality.changeTrust(-2);
        }
    }

    private void tickRomance(ServerPlayerEntity owner) {
        boolean anxious = worried();
        unattended = Math.min(LONELY_TICKS, unattended + 1);
        hungry = teto.companionHunger() <= TetoEntity.HUNGER_ASK_THRESHOLD ? Math.min(HUNGRY_TICKS, hungry + 1) : 0;
        if (!worried()) {
            lossTicks = 0;
            return;
        }
        if (!anxious) {
            String key = hungry >= HUNGRY_TICKS ? "care_hungry" : "care_lonely";
            owner.sendMessage(Text.translatable("chat.tetogotchi.format", Text.translatable("chat.tetogotchi." + key))
                    .formatted(Formatting.LIGHT_PURPLE), false);
            if (available(owner)) teto.setVisualAction(TetoAction.WORRIED, 44);
            teto.diary.exchange("neglect", "chat.tetogotchi." + key);
            teto.remember("neglect");
            return;
        }
        if (++lossTicks < LOSS_INTERVAL) return;
        lossTicks = 0;
        teto.bond.lose(2);
        int xp = teto.progression.getXp(SkillBranch.ROMANCE);
        int loss = Math.min(2, xp);
        if (loss > 0) {
            teto.progression.setSkillXp(SkillBranch.ROMANCE, xp - loss);
            lostXp = Math.min(SkillBranch.ROMANCE.maxXp(), lostXp + loss);
        }
    }

    /** Progression already charges eight fatigue per job. Only sustained work adds strain. */
    void chore(SkillBranch branch) {
        if (!workBranch(branch)) return;
        lastChore = branch;
        seriesTicks = SERIES_WINDOW;
        chores = Math.min(SERIES_LENGTH, chores + 1);
        if (chores > 2) teto.fatigue = Math.min(100, teto.fatigue + 2);
    }

    private static boolean workBranch(SkillBranch branch) {
        return branch == SkillBranch.MINING || branch == SkillBranch.GARDENING || branch == SkillBranch.HUSBANDRY;
    }

    private boolean available(ServerPlayerEntity owner) {
        return !teto.isBusyWithAction() && !teto.visualAction().isWork() && !teto.dialogue.occupied()
                && !teto.isRegrouping() && !teto.isOnFire() && teto.sharedSafe(owner);
    }

    private void tickWork(ServerPlayerEntity owner) {
        if (teto.visualAction() == TetoAction.WORK_BREAK && (!teto.isResting() || teto.isFrightened()
                || teto.getTarget() != null || teto.nearbyHostiles() > 0 || teto.isOnFire() || teto.isEscapingFluid()
                || TetoFluidEscapeGoal.needsRescue(teto))) {
            teto.restTicks = 0;
            teto.clearVisualAction();
        }
        if (seriesTicks == 0) return;
        if (--seriesTicks == 0 || teto.isSleeping() || teto.isResting()) {
            clearSeries();
            return;
        }
        // Give a harvest its immediate replant before considering a break.
        if (seriesTicks == SERIES_WINDOW - 1 || (chores < SERIES_LENGTH && (chores < 3 || teto.fatigue < 80))) return;
        if (!available(owner) || !teto.getNavigation().isIdle()) return;
        teto.restTicks = BREAK_TICKS;
        teto.restSpamCount = 0;
        teto.setVisualAction(TetoAction.WORK_BREAK, BREAK_TICKS);
        teto.sayChat("care_break_" + lastChore.id() + (alternate ? "2" : "1"));
        alternate = !alternate;
        clearSeries();
    }

    private void clearSeries() {
        chores = seriesTicks = 0;
        lastChore = null;
    }

    void write(WriteView out) {
        out.putInt("CareExcess", excess);
        out.putBoolean("CareWarned", warned);
        out.putInt("CareBloat", bloatTicks);
        out.putInt("MealPressure",pressure);
        out.putInt("EmptyMeals",emptyMeals);
        out.putInt("MealRefusal",refusalGap);
        out.putBoolean("MealRetched",retched);
        out.putInt("CareFoodGap", foodGap);
        out.putInt("CareChewing", teto.feedCooldown);
        out.putBoolean("CareApologyBread", teto.breadWhileOffended);
        out.putInt("CareUnattended", unattended);
        out.putInt("CareHungry", hungry);
        out.putInt("CareLossTicks", lossTicks);
        out.putInt("CareLostXp", lostXp);
        out.putInt("CareRecoveryGap", recoveryGap);
        out.putInt("CareChores", chores);
        out.putInt("CareSeries", seriesTicks);
        if (lastChore != null) out.putString("CareBranch", lastChore.id());
        out.putBoolean("CareAlternate", alternate);
        out.putInt("CareBreak", teto.visualAction() == TetoAction.WORK_BREAK ? teto.restTicks : 0);
    }

    void read(ReadView in) {
        reliefTicks = 0;
        refusalGap = bounded(in,"MealRefusal",80);
        pressure = bounded(in,"MealPressure",3);
        emptyMeals = bounded(in,"EmptyMeals",5);
        retched = in.getBoolean("MealRetched",false);
        bloatTicks = bounded(in, "CareBloat", BLOAT_TICKS);
        excess = bloated() ? 0 : bounded(in, "CareExcess", BLOAT_AT);
        warned = excess > 0 && in.getBoolean("CareWarned", false);
        foodGap = bounded(in, "CareFoodGap", FOOD_REWARD_GAP);
        teto.feedCooldown = bounded(in, "CareChewing", 200);
        teto.breadWhileOffended = in.getBoolean("CareApologyBread", false);
        unattended = bounded(in, "CareUnattended", LONELY_TICKS);
        hungry = bounded(in, "CareHungry", HUNGRY_TICKS);
        lossTicks = worried() ? bounded(in, "CareLossTicks", LOSS_INTERVAL - 1) : 0;
        lostXp = bounded(in, "CareLostXp", SkillBranch.ROMANCE.maxXp());
        recoveryGap = bounded(in, "CareRecoveryGap", RECOVERY_INTERVAL);
        chores = bounded(in, "CareChores", SERIES_LENGTH);
        seriesTicks = bounded(in, "CareSeries", SERIES_WINDOW);
        lastChore = SkillBranch.byId(in.getOptionalString("CareBranch").orElse(""));
        if (chores == 0 || seriesTicks == 0 || !workBranch(lastChore)) clearSeries();
        alternate = in.getBoolean("CareAlternate", false);
        int rest = bounded(in, "CareBreak", BREAK_TICKS);
        if (rest > 0 && !teto.isSleeping()) {
            teto.restTicks = rest;
            teto.setVisualAction(TetoAction.WORK_BREAK, rest);
        }
    }

    private static int bounded(ReadView in, String key, int max) {
        return Math.clamp(in.getInt(key, 0), 0, max);
    }
}
