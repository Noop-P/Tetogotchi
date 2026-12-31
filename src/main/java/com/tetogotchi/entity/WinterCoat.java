package com.tetogotchi.entity;

import com.tetogotchi.Tetogotchi;
import com.tetogotchi.TetogotchiConfig;
import com.tetogotchi.WinterCalendar;
import com.tetogotchi.item.WinterWear;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.Hand;

import java.util.UUID;

/** One outstanding puffer per companion. Only the server commits the exchange. */
final class WinterCoat {
    private static final String MARK = "TetoPufferLoan";
    private final TetoEntity pet;
    private String loan = "";
    private long expires, nextOffer;
    private int question;
    private UUID participant;
    private boolean handing;
    private Hand returning;

    WinterCoat(TetoEntity pet) { this.pet = pet; }
    boolean waiting() { return question != 0; }

    private boolean near(ServerPlayerEntity owner) {
        return pet.sharedSafe(owner, 3) && pet.canSee(owner) && !pet.isLeaving() && !pet.solitude.active()
                && !pet.solitude.celebrating() && !pet.fireworks.active() && !pet.wantsSpace()
                && pet.hurtTime==0 && owner.hurtTime==0 && !pet.isOnFire() && !owner.isOnFire();
    }

    private boolean available(ServerPlayerEntity owner) {
        return loan.isEmpty() && near(owner) && pet.getEquippedStack(EquipmentSlot.CHEST).isEmpty()
                && WinterWear.color(owner.getEquippedStack(EquipmentSlot.CHEST), false) == null;
    }

    void offer(ServerPlayerEntity owner) {
        long now = owner.getEntityWorld().getTime();
        if (now < nextOffer || !available(owner) || pet.dialogue.busy() || pet.isBusyWithAction() || pet.visualAction().isWork()) return;
        question = pet.getRandom().nextInt(Integer.MAX_VALUE - 1) + 1;
        participant = owner.getUuid();
        expires = now + 300;
        nextOffer = now + 12000;
        owner.sendMessage(TetoDialogue.line("coat_offer").append(TetoDialogue.button(question,"coat_yes",pet.getId()))
                .append(TetoDialogue.button(question,"coat_no",pet.getId())),false);
    }

    boolean answer(ServerPlayerEntity owner, String reply) { return reply(owner, question, "coat_" + reply); }

    boolean reply(ServerPlayerEntity owner, int id, String reply) {
        if (!waiting() || id != question || !owner.getUuid().equals(participant) || !pet.isOwner(owner) || owner.getEntityWorld().getTime() >= expires
                || !(reply.equals("coat_yes") || reply.equals("coat_no") || reply.equals("coat_later"))) return false;
        cancel();
        if (!reply.equals("coat_yes") || !available(owner) || pet.isBusyWithAction() || pet.visualAction().isWork()) return true;
        if (owner.getInventory().getEmptySlot() < 0) { TetoDialogue.tell(owner,"coat_full"); return true; }
        participant = owner.getUuid();
        handing = true;
        pet.getNavigation().stop();
        pet.setVisualAction(TetoAction.LEND_COAT, 40);
        return true;
    }

    void cancel() {
        question = 0;
        participant = null;
        if (handing && pet.visualAction()==TetoAction.LEND_COAT || returning!=null && pet.visualAction()==TetoAction.RETURN_COAT) pet.clearVisualAction();
        handing = false;
        returning = null;
    }

    void tick(ServerPlayerEntity owner) {
        var world = owner.getEntityWorld();
        if (participant!=null && !participant.equals(owner.getUuid())) { cancel(); return; }
        if (returning!=null) {
            var stack=owner.getStackInHand(returning);
            if (pet.visualAction()!=TetoAction.RETURN_COAT || !near(owner) || !matches(stack)) { cancel(); return; }
            pet.getLookControl().lookAt(owner,30,30);
            if (pet.actionTotalTicks()-pet.actionTicks()<Math.round(pet.actionTotalTicks()*TetoAction.RETURN_COAT.contact())) return;
            returning=null;
            participant=null;
            stack.decrement(1);
            setLoan("");
            nextOffer=world.getTime()+12000;
            pet.remember("coat_returned");
            TetoDialogue.tell(owner,"coat_returned");
            return;
        }
        if (waiting() && (world.getTime() >= expires || !available(owner) || pet.isBusyWithAction())) cancel();
        if (handing) {
            if (pet.visualAction() != TetoAction.LEND_COAT || !available(owner)) { cancel(); return; }
            pet.getLookControl().lookAt(owner, 30, 30);
            if (pet.actionTotalTicks() - pet.actionTicks() < Math.round(pet.actionTotalTicks()*TetoAction.LEND_COAT.contact())) return;
            int slot = owner.getInventory().getEmptySlot();
            if (slot < 0) { cancel(); TetoDialogue.tell(owner, "coat_full"); return; }
            var stack = new ItemStack(Registries.ITEM.get(Tetogotchi.id("red_puffer")));
            if (WinterWear.color(stack, false) != WinterWear.Color.RED) throw new IllegalStateException("Missing red puffer");
            String token = UUID.randomUUID().toString();
            var tag = new NbtCompound();
            tag.putString(MARK, token);
            stack.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(tag));
            owner.getInventory().setStack(slot, stack);
            handing = false;
            participant = null;
            setLoan(token);
            pet.remember("coat_given");
            TetoDialogue.tell(owner, "coat_given");
            return;
        }
        if (pet.age % 100 != 0 || !TetogotchiConfig.get().winterSnow || !WinterCalendar.snowy(WinterCalendar.now().toLocalDate())
                || world != pet.getEntityWorld() || !world.isSkyVisible(pet.getBlockPos().up()) || pet.isSleeping()
                || pet.isBusyWithAction() || pet.visualAction().isWork() || pet.isOnFire()) return;
        if (!loan.isEmpty()) {
            if (pet.visualAction()==TetoAction.IDLE && !pet.isBoosting() && !pet.isFrightened()) pet.setVisualAction(TetoAction.SHIVER, 32);
        } else if (world.isSkyVisible(owner.getBlockPos().up()) && (world.isNight() || world.isRaining()
                || world.getBiome(owner.getBlockPos()).value().isCold(owner.getBlockPos(),world.getSeaLevel()))) offer(owner);
    }

    private boolean matches(ItemStack stack) {
        if (loan.isEmpty() || WinterWear.color(stack,false)!=WinterWear.Color.RED) return false;
        var tag = stack.get(DataComponentTypes.CUSTOM_DATA);
        return tag!=null && loan.equals(tag.copyNbt().getString(MARK,""));
    }

    boolean takeBack(ServerPlayerEntity owner, ItemStack stack) {
        if (!matches(stack) || !pet.isOwner(owner)) return false;
        if (!near(owner) || pet.isBusyWithAction()) return true;
        if (stack!=owner.getMainHandStack() && stack!=owner.getOffHandStack()) return false;
        returning=stack==owner.getMainHandStack() ? Hand.MAIN_HAND : Hand.OFF_HAND;
        participant=owner.getUuid();
        pet.getNavigation().stop();
        pet.setVisualAction(TetoAction.RETURN_COAT, 36);
        return true;
    }

    private void setLoan(String value) {
        loan = value;
        pet.getDataTracker().set(TetoEntity.COAT_LENT, !loan.isEmpty());
    }

    void write(WriteView out) {
        if (!loan.isEmpty()) out.putString(MARK, loan);
        out.putLong("NextCoatOffer", nextOffer);
    }

    void read(ReadView in) {
        cancel();
        setLoan(in.getString(MARK, ""));
        nextOffer = in.getLong("NextCoatOffer", 0);
    }
}
