package com.tetogotchi.entity.ai;

import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.entity.TetoInventory;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.EnumSet;

/** One backpack stack per nearby, empty-handed crouch. */
public final class TetoDeliverGoal extends Goal {
    private final TetoEntity teto;
    private final double deliveryRadius;
    private boolean crouching;

    public TetoDeliverGoal(TetoEntity teto, double deliveryRadius) {
        this.teto = teto;
        this.deliveryRadius = deliveryRadius;
        this.setControls(EnumSet.of(Goal.Control.MOVE));
    }

    @Override
    public boolean canStart() {
        LivingEntity owner = this.teto.getOwner();
        if (!(owner instanceof ServerPlayerEntity player) || !player.isSneaking()) {
            crouching = false;
            return false;
        }
        if (crouching) return false;
        crouching = true;
        if (this.teto.dayOff() || this.teto.buildingPen() || this.teto.isSleeping() || this.teto.isBoosting() || this.teto.hasPassengers()
                || this.teto.isBusyWithAction() || this.teto.getTarget() != null || this.teto.getEntityWorld().isClient()
                || this.teto.isFrightened() || this.teto.isRegrouping() || this.teto.isResting()
                || this.teto.isOffended() || this.teto.isCalled() || this.teto.isBedLocked() || this.teto.isHeadingToBed()) {
            return false;
        }
        return deliverySlot(player) >= 0;
    }

    private int deliverySlot(ServerPlayerEntity player) {
        if (!player.isAlive() || player.isSpectator() || !player.isSneaking() || player.getEntityWorld() != teto.getEntityWorld()
                || !player.getMainHandStack().isEmpty() || !player.getOffHandStack().isEmpty()
                || player.currentScreenHandler != player.playerScreenHandler
                || teto.squaredDistanceTo(player) > deliveryRadius * deliveryRadius) return -1;
        TetoInventory inventory = this.teto.tetoInventory();
        for (int slot = TetoInventory.BACKPACK_START; slot < TetoInventory.SIZE; slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (!stack.isEmpty() && !teto.personalBook(stack) && (player.getInventory().getEmptySlot() >= 0
                    || player.getInventory().getOccupiedSlotWithRoomForStack(stack) >= 0)) return slot;
        }
        return -1;
    }

    @Override
    public void start() {
        LivingEntity owner = this.teto.getOwner();
        if (!(owner instanceof ServerPlayerEntity serverOwner)) {
            return;
        }
        int slot = deliverySlot(serverOwner);
        if (slot < 0) return;
        TetoInventory inventory = this.teto.tetoInventory();
        ItemStack stack = inventory.getStack(slot);
        ItemStack attempt = stack.copy();
        serverOwner.getInventory().insertStack(attempt);
        if (attempt.getCount() < stack.getCount()) {
            inventory.setStack(slot, attempt.isEmpty() ? ItemStack.EMPTY : attempt);
            serverOwner.sendMessage(net.minecraft.text.Text.translatable("message.tetogotchi.delivered", 1), true);
        }
    }

    @Override
    public boolean shouldContinue() {
        return false;
    }

    @Override
    public boolean canStop() {
        return true;
    }
}
