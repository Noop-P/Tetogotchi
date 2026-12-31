package com.tetogotchi.entity.ai;

import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.entity.TetoMode;
import net.minecraft.entity.ai.goal.WanderAroundFarGoal;

/** Wander goal is active only in WANDER mode and never while sleeping, boosting, mounted or gesturing. */
public final class TetoWanderGoal extends WanderAroundFarGoal {
    private final TetoEntity teto;

    public TetoWanderGoal(TetoEntity teto, double speed) {
        super(teto, speed);
        this.teto = teto;
    }

    @Override
    public boolean canStart() {
        return this.teto.mode() == TetoMode.WANDER && this.canWander() && super.canStart();
    }

    @Override
    public boolean shouldContinue() {
        return this.teto.mode() == TetoMode.WANDER && this.canWander() && super.shouldContinue();
    }

    private boolean canWander() {
        return !this.teto.isSleeping() && !this.teto.isBoosting() && !this.teto.hasPassengers()
                && !this.teto.isBusyWithAction() && this.teto.getTarget() == null
                && !this.teto.isFrightened() && !this.teto.isRegrouping() && !this.teto.isEscapingFluid()
                && !this.teto.isHeadingToBed() && !this.teto.isResting() && !this.teto.isOffended()
                && !this.teto.isCalled() && !this.teto.isBedLocked();
    }
}
