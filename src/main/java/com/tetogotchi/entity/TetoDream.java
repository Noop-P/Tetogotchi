package com.tetogotchi.entity;

import com.tetogotchi.progression.SkillBranch;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;

/** The night roll persists, but an interrupted bedside scene never locks a reloaded world. */
final class TetoDream {
    private final TetoEntity teto;
    private long checked = -1, last = -4, stressUntil = -1;
    private int stress, restless, waiting, comfort;
    private boolean helped, morning, refused;
    private final OwnerDream ownerDream;
    private net.minecraft.util.math.BlockPos bedside;
    private int returnTicks;

    TetoDream(TetoEntity teto) { this.teto = teto; this.ownerDream = new OwnerDream(teto); }
    private long day() { return Math.floorDiv(teto.getEntityWorld().getTimeOfDay(),24000L); }
    boolean afterNightmare() { return morning && day() == last+1; }
    boolean paired() { return helped && day() == last && teto.getEntityWorld().isNight(); }
    void stress(int chance) {
        if (day() > stressUntil) stress = 0;
        stress = Math.max(stress,chance);
        stressUntil = day()+1;
    }
    private boolean safe(ServerPlayerEntity owner) {
        return owner.isAlive() && !owner.isSpectator() && owner.getEntityWorld() == teto.getEntityWorld()
                && teto.isAlive() && !teto.isOffended() && !teto.isFrightened() && !teto.solitude.active()
                && !teto.solitude.celebrating() && !teto.bond.leaving() && teto.nearbyHostiles() == 0
                && owner.squaredDistanceTo(teto) <= 256 && teto.getEntityWorld().isNight();
    }
    boolean interrupt(ServerPlayerEntity owner) {
        if (!safe(owner)) return false;
        if (restless > 0 || comfort > 0 || ownerDream.active()) return true;
        long now = day();
        if (!teto.isSleeping() || !teto.nightSleeping || now <= checked) return false;
        checked = now;
        if (now-last < 4) return false;
        int chance = teto.joy >= 75 && teto.progression.getLevel(SkillBranch.FRIENDSHIP) >= 8 ? 3 : 10;
        if (now <= stressUntil) chance = Math.max(chance,stress);
        stress = 0;
        int roll=teto.getRandom().nextInt(1000);
        if (roll>=chance) {
            if (roll>=chance+10 || !ownerDream.begin(owner,teto.getRandom().nextInt(5))) return false;
            last=now;
            morning=helped=refused=false;
            return true;
        }
        bedside = teto.getSleepingPosition().orElse(null);
        last = now;
        helped = refused = false;
        morning = true;
        restless = 400 + teto.getRandom().nextInt(401);
        teto.dreamTicks(1);
        teto.remember("nightmare");
        line(owner,"start");
        return true;
    }
    private void line(ServerPlayerEntity owner, String key) {
        TetoDialogue.tell(owner,"dream_"+key);
        teto.diary.exchange("dream","talk.tetogotchi.dream_"+key);
        teto.dialogue.pause();
    }
    void tick(ServerPlayerEntity owner) {
        ownerDream.tick(owner);
        if (morning && day() > last && !teto.getEntityWorld().isNight() && !teto.isSleeping()
                && !teto.solitude.active() && !teto.isOffended() && !teto.isFrightened() && !teto.dialogue.busy()
                && owner.squaredDistanceTo(teto)<64) {
            morning = false;
            if (day() == last+1) line(owner,helped ? "thanks" : refused ? "refused" : "morning");
        }
        if (returnTicks > 0) {
            if (--returnTicks == 0 || !safe(owner) || !paired() || teto.isSleeping() || teto.isCalled()
                    || teto.hasPassengers() || teto.hasVehicle() || teto.isEscapingFluid()) {
                returnTicks = 0;
            } else if (owner.isSleeping() && !teto.isBusyWithAction() && returnTicks % 5 == 0) {
                returnToBed(owner);
            }
        }
        if (restless+waiting+comfort == 0) return;
        if (!safe(owner) || day()!=last || restless > 0 && !teto.isSleeping()) {
            teto.dreamTicks(0);
            restless = waiting = comfort = 0;
            return;
        }
        if (restless > 0) {
            if (!owner.isSleeping()) { awaken(owner); return; }
            teto.dreamTicks(teto.dreamTicks()+1);
            if (--restless == 0) {
                teto.audio.soft(com.tetogotchi.registry.TetoSound.SHOUT);
                owner.wakeUp(false,true);
                awaken(owner);
            } else if (restless % 100 == 0) teto.audio.soft(restless<=300 ? com.tetogotchi.registry.TetoSound.SOB : com.tetogotchi.registry.TetoSound.BREATH);
        } else if (waiting > 0) {
            if (--waiting == 0) line(owner,"quiet");
        } else if (comfort > 0) {
            if (owner.squaredDistanceTo(teto)>9 || !owner.canSee(teto)) { comfort = 0; return; }
            if (--comfort == 40 && teto.progression.isRomanceUnlocked()) {
                teto.setVisualAction(teto.progression.getLevel(SkillBranch.ROMANCE)>=2 ? TetoAction.GOODNIGHT_LIPS : TetoAction.GOODNIGHT_CHEEK,40);
            }
            if (comfort == 0) {
                helped = true;
                returnTicks = 600;
                teto.remember("dream_hug");
                line(owner,"safe");
                teto.noteAffection();
            }
        }
    }
    private void returnToBed(ServerPlayerEntity owner) {
        var head = owner.getSleepingPosition().orElse(null);
        if (head == null) return;
        var world = owner.getEntityWorld();
        var bed = world.getBlockState(head);
        if (!(bed.getBlock() instanceof net.minecraft.block.BedBlock)) return;
        var facing = bed.get(net.minecraft.block.BedBlock.FACING);
        var side = facing.rotateYClockwise();
        var target = bedside;
        for (int sign : new int[]{1,-1}) {
            var adjacent = head.offset(side,sign);
            if (world.isChunkLoaded(adjacent) && teto.rest.valid(adjacent,true)
                    && world.getBlockState(adjacent).get(net.minecraft.block.BedBlock.FACING) == facing) {
                target = adjacent;
                break;
            }
        }
        if (target == null || !world.isChunkLoaded(target) || !teto.rest.valid(target,true)) return;
        if (teto.canReachBed(target)) {
            if (teto.rest.layInBed(target)) returnTicks = 0;
        } else if (teto.mode() == TetoMode.FOLLOW && teto.getNavigation().isIdle() && returnTicks % 20 == 0) {
            var route = teto.getNavigation().findPathTo(target,1);
            if (route != null && route.reachesTarget()) teto.getNavigation().startMovingAlong(route,0.9);
        }
    }
    boolean waitingForOwner() { return waiting > 0 || comfort > 0 || ownerDream.listening(); }

    boolean chat(ServerPlayerEntity owner,String text) {
        if (ownerDream.chat(owner,text)) return true;
        if (waiting<=0 || !safe(owner) || !teto.isOwner(owner) || owner.squaredDistanceTo(teto)>9 || !owner.canSee(teto)) return false;
        switch (text) {
            case "да", "обними", "обнять", "я рядом", "yes", "hug", "i'm here" -> { return reassure(owner); }
            case "нет", "не останусь", "no", "i can't stay" -> {
                waiting=0;
                refused=true;
                line(owner,"alone");
            }
            case "что приснилось", "что тебе приснилось", "what did you dream" -> {
                if (!teto.dialogue.busy()) line(owner,teto.getRandom().nextBoolean()?"tell":"private");
            }
            case "взять за руку", "погладить", "hold hand", "pat" -> {
                if (!teto.isBusyWithAction()) {
                    teto.setVisualAction(TetoAction.TOUCH_SHOULDER,54);
                    line(owner,"hand");
                }
            }
            default -> { return false; }
        }
        return true;
    }
    private void awaken(ServerPlayerEntity owner) {
        teto.dreamTicks(0);
        restless = 0;
        teto.rest.slept = 0;
        teto.wakeUpFromBed();
        waiting = 600;
        line(owner,"wake");
    }
    boolean reassure(ServerPlayerEntity owner) {
        if (waiting <= 0 || !safe(owner) || owner.squaredDistanceTo(teto)>9 || !owner.canSee(teto)
                || teto.isSleeping() || owner.isSleeping() || teto.isBusyWithAction()) return false;
        waiting = 0;
        comfort = 150;
        teto.setVisualAction(TetoAction.CONSOLE_HUG,teto.progression.isRomanceUnlocked()?110:150);
        line(owner,"hug");
        return true;
    }
    void write(WriteView v) {
        v.putLong("DreamChecked",checked);
        v.putLong("DreamNight",last);
        v.putLong("DreamStressUntil",stressUntil);
        v.putInt("DreamStress",stress);
        v.putBoolean("DreamHelped",helped);
        v.putBoolean("DreamMorning",morning);
        v.putBoolean("DreamRefused",refused);
    }
    void read(ReadView v) {
        checked = v.getLong("DreamChecked",-1);
        last = v.getLong("DreamNight",-4);
        stressUntil = v.getLong("DreamStressUntil",-1);
        stress = Math.clamp(v.getInt("DreamStress",0),0,200);
        helped = v.getBoolean("DreamHelped",false);
        morning = v.getBoolean("DreamMorning",false);
        refused = v.getBoolean("DreamRefused",false);
        ownerDream.reset();
        restless = waiting = comfort = returnTicks = 0;
        bedside = null;
    }
}
