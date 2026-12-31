package com.tetogotchi.client.render;

import com.tetogotchi.entity.TetoAction;

import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.entity.AnimationState;

/** Per-frame snapshot of the companion that drives the keyframe pose animator and sonic cone. */
public class TetoEntityRenderState extends PlayerEntityRenderState {
    public boolean standingOnSkates;
    public TetoAction action = TetoAction.IDLE;
    public int eyelids;
    public int dreamTicks;
    public int coldAppearance;
    public int embraceSide;
    public final AnimationState idleAnimation = new AnimationState();
    public final AnimationState walkAnimation = new AnimationState();
    public final AnimationState runAnimation = new AnimationState();
    public final AnimationState attackAnimation = new AnimationState();
    public final AnimationState feedAnimation = new AnimationState();
    public final AnimationState petAnimation = new AnimationState();
    public final AnimationState sleepAnimation = new AnimationState();
    public final AnimationState sonicAnimation = new AnimationState();
    public final AnimationState sonicTier2Animation = new AnimationState();
    public final AnimationState kissAnimation = new AnimationState();
    public final AnimationState hugAnimation = new AnimationState();
    public final AnimationState meltAnimation = new AnimationState();
    public final AnimationState weddingAnimation = new AnimationState();
    public final AnimationState restAnimation = new AnimationState();
    public final AnimationState angryAnimation = new AnimationState();
    public boolean boosting;
    public boolean pink, partyHat, winter, festiveCap, coatLent;
    public int rackRemaining;
    public boolean fireworkScene;
    public float rackX, rackY, rackZ, rackTurn;
    public net.minecraft.util.math.Vec3d handDelta;
    public int fuseHand;
    public float speech;
    public com.tetogotchi.entity.BurnHand burnHand = com.tetogotchi.entity.BurnHand.CLEAR;
    CapMotion capMotion;
    net.minecraft.util.math.Vec3d capPosition;
    public boolean diaryBlush;
    public boolean sleepy;
    public int boostTier;
    /** Remaining boost budget plus partial tick. */
    public float boostProgress;
    /** Ticks elapsed since the boost started, including partial tick. */
    public float boostElapsed;
    /** Full duration of the current boost in ticks (0 when not boosting). */
    public int boostTotal;
    /** Normalized 0..1 progress of the current one-shot action clip (0 when idle). */
    public float actionProgress;
    public float partnerDistance = 1.25F;
    float reunionHeight;
    public float treeHeight;
    public int breathId;
    org.joml.Matrix4f viewToEntity;
    public com.tetogotchi.entity.RhythmGame chart;
    public long chartMillis;
}
