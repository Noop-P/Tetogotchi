package com.tetogotchi.entity.ai;

import com.tetogotchi.entity.TetoAction;
import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.entity.TetoGuard;
import com.tetogotchi.entity.TetoMode;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.entity.mob.CreeperEntity;

/**
 * Defends the owner against hostile monsters while keeping clear of creepers.
 * Never starts while frightened or regrouping, and swings faster as the Combat branch grows.
 */
public final class TetoAttackGoal extends MeleeAttackGoal {
    private final TetoEntity teto;

    public TetoAttackGoal(TetoEntity teto, double speed, boolean pauseWhenMobIdle) {
        super(teto, speed, pauseWhenMobIdle);
        this.teto = teto;
    }

    @Override
    public boolean canStart() {
        return this.canFight() && this.teto.getTarget() != null && this.isValidTarget(this.teto.getTarget())
                && super.canStart();
    }

    @Override
    public boolean shouldContinue() {
        return this.canFight() && this.isValidTarget(this.teto.getTarget()) && super.shouldContinue();
    }

    private boolean canFight() {
        return this.teto.mode() != TetoMode.STAY && this.teto.visualAction() != TetoAction.CUT
                && !this.teto.hasPassengers() && !this.teto.hasVehicle() && !this.teto.isBoosting() && !this.teto.isFlightMode()
                && !this.teto.isSleeping() && !this.teto.isFrightened() && !this.teto.isRegrouping()
                && !this.teto.isEscapingFluid() && !this.teto.isResting() && !this.teto.isOffended()
                && !this.teto.isCalled() && !this.teto.isBedLocked() && !this.teto.isOnFire()
                && this.teto.getFireTicks() <= 0;
    }

    @Override
    public void stop() {
        super.stop();
        // Never keep swinging a weapon once the fight is over.
        this.teto.setAttacking(false);
        this.teto.getNavigation().stop();
    }

    @Override
    protected int getTickCount(int ticks) {
        double attackSpeed = 1.0D + this.teto.combatLevel() * 0.06D;
        return Math.max(1, super.getTickCount((int) Math.round(ticks / attackSpeed)));
    }

    @Override
    protected boolean canAttack(LivingEntity target) {
        return canFight() && isValidTarget(target) && super.canAttack(target);
    }

    private boolean isValidTarget(LivingEntity target) {
        return !(target instanceof CreeperEntity) && TetoGuard.hostile(teto, target);
    }
}
