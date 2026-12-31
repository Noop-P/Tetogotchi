package com.tetogotchi.entity;

import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;

/** Learns only from completed outings while Teto stayed home. One sample per Minecraft day. */
final class HomeHabits {
    private long last = -1, candidate = -1, packed = -1;
    private int time = -1, observed, count;
    private ItemStack portion = ItemStack.EMPTY;
    private java.util.UUID recipient;

    void reset() {
        last = candidate = packed = -1;
        time = -1;
        count = 0;
        cancel();
    }

    void cancel() {
        recipient = null;
        portion = ItemStack.EMPTY;
    }

    void departing(long day, int tick) {
        candidate = day;
        observed = tick;
    }

    void confirm() {
        if (candidate <= last) return;
        int delta = Math.floorMod(observed - time + 12000, 24000) - 12000;
        if (time < 0 || Math.abs(delta) > 1800 || candidate - last > 7) {
            time = observed;
            count = 1;
        } else {
            time = Math.floorMod(time + delta / 3, 24000);
            count = Math.min(count+1, 8);
        }
        last = candidate;
    }

    boolean due(long day, int tick) {
        int until = Math.floorMod(time - tick, 24000);
        return count >= 3 && last < day && day - last <= 7 && day > packed && until >= 100 && until <= 900;
    }

    boolean pack(TetoEntity pet, long day, int tick) {
        if (!due(day, tick) || pet.companionHunger() < 14 || !(pet.getOwner() instanceof ServerPlayerEntity owner)) return false;
        var food = pet.tetoInventory().findBackpack(s -> s.getCount() >= 2 && TetoHouse.meal(s));
        if (food.isEmpty()) return false;
        packed = day;
        portion = food.copyWithCount(1);
        recipient = owner.getUuid();
        pet.getNavigation().stop();
        pet.showWork(TetoAction.PACK_LUNCH, 50, portion);
        return true;
    }

    void contact(TetoEntity pet, ServerPlayerEntity owner) {
        if (portion.isEmpty()) return;
        if (pet.visualAction() != TetoAction.PACK_LUNCH || pet.actionTotalTicks() != 50 || !owner.getUuid().equals(recipient)
                || owner.isDisconnected() || !pet.routine.safe(owner) || pet.squaredDistanceTo(owner) > 3.24
                || Math.abs(pet.getY() - owner.getY()) >= 1 || pet.companionHunger() < 14) {
            cancel();
            if (pet.visualAction() == TetoAction.PACK_LUNCH) pet.clearVisualAction();
            return;
        }
        pet.getNavigation().stop();
        pet.getLookControl().lookAt(owner, 35, 25);
        if (pet.actionTicks() > 23) return;
        var food = pet.tetoInventory().findBackpack(s -> s.getCount() >= 2 && ItemStack.areItemsAndComponentsEqual(s, portion));
        cancel();
        if (pet.actionTicks() != 23 || food.isEmpty() || !TetoInventory.giveOne(owner, food.copyWithCount(1))) return;
        food.decrement(1);
        pet.tetoInventory().markDirty();
        TetoDialogue.tell(owner, "home_packed");
        pet.remember("packed_lunch");
        pet.diary.exchange("home_life", "talk.tetogotchi.home_packed", food.getItem());
    }

    void write(WriteView out) {
        out.putLong("HabitsLast", last);
        out.putLong("HabitsCandidate", candidate);
        out.putInt("HabitsObserved", observed);
        out.putInt("HabitsTime", time);
        out.putInt("HabitsCount", count);
        out.putLong("HabitsPacked", packed);
    }

    void read(ReadView in) {
        reset();
        last = in.getLong("HabitsLast", -1);
        candidate = in.getLong("HabitsCandidate", -1);
        observed = Math.clamp(in.getInt("HabitsObserved", 0), 0, 23999);
        time = Math.clamp(in.getInt("HabitsTime", -1), -1, 23999);
        count = time < 0 ? 0 : Math.clamp(in.getInt("HabitsCount", 0), 0, 8);
        packed = in.getLong("HabitsPacked", -1);
    }
}
