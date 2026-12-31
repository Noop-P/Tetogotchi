package com.tetogotchi.entity.ai;

import com.tetogotchi.entity.TetoEntity;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.util.math.BlockPos;

import java.util.EnumSet;

/**
 * Small everyday curiosity: while her owner lingers nearby (or while wandering), Teto walks to an
 * interesting block within a few steps, inspects it for a moment and reacts with a line and a mood
 * boost. A higher-priority goal interrupts her safely and starts a short cooldown.
 */
public final class TetoCuriosityGoal extends Goal {
    private static final int INSPECT_TICKS = 30;
    private static final int MAX_TICKS = 220;

    private final TetoEntity teto;
    private BlockPos target;
    private String kind = "";
    private int lookTicks;
    private int ticks;

    public TetoCuriosityGoal(TetoEntity teto) {
        this.teto = teto;
        this.setControls(EnumSet.of(Goal.Control.MOVE, Goal.Control.LOOK));
    }

    @Override
    public boolean canStart() {
        if (this.teto.getEntityWorld().isClient() || !this.teto.canStartCuriosity()) {
            return false;
        }
        BlockPos favorite = teto.favoriteVisitTarget();
        if (favorite != null) {
            target = favorite;
            kind = "favorite_spot";
            return true;
        }
        BlockPos found = this.teto.findCuriosityTarget();
        if (found == null) {
            this.teto.noCuriosityFound();
            return false;
        }
        String foundKind = this.teto.curiosityKind(this.teto.getEntityWorld().getBlockState(found));
        if (foundKind == null) {
            this.teto.noCuriosityFound();
            return false;
        }
        this.target = found;
        this.kind = foundKind;
        return true;
    }

    @Override
    public boolean shouldContinue() {
        return this.target != null && this.ticks <= MAX_TICKS && this.teto.canContinueCuriosity();
    }

    @Override
    public void start() {
        this.lookTicks = 0;
        this.ticks = 0;
        if (this.target != null) {
            this.teto.getNavigation().startMovingTo(this.target.getX() + 0.5D, this.target.getY(),
                    this.target.getZ() + 0.5D, 1.0D);
        }
    }

    @Override
    public void tick() {
        if (this.target == null) {
            return;
        }
        this.ticks++;
        double dx = this.target.getX() + 0.5D - this.teto.getX();
        double dy = this.target.getY() + 0.5D - (this.teto.getY() + 1.0D);
        double dz = this.target.getZ() + 0.5D - this.teto.getZ();
        boolean visiting = kind.equals("favorite_spot");
        if (visiting ? dx * dx + dz * dz < 1 && Math.abs(dy + 1) < 0.6 : dx * dx + dy * dy + dz * dz <= 6.25D) {
            this.teto.getNavigation().stop();
            this.teto.getLookControl().lookAt(this.target.getX() + 0.5D, this.target.getY() + 0.5D, this.target.getZ() + 0.5D);
            this.lookTicks++;
            if (this.lookTicks >= INSPECT_TICKS) {
                BlockPos done = this.target;
                String doneKind = this.kind;
                this.target = null;
                this.teto.completeCuriosity(done, doneKind);
            }
            return;
        }
        if (this.ticks % 20 == 0) {
            this.teto.getNavigation().startMovingTo(this.target.getX() + 0.5D, this.target.getY(),
                    this.target.getZ() + 0.5D, 1.0D);
        }
    }

    @Override
    public void stop() {
        this.teto.getNavigation().stop();
        if (this.target != null) {
            this.teto.abandonCuriosity();
        }
        this.target = null;
        this.kind = "";
    }
}
