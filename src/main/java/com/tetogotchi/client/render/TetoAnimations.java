package com.tetogotchi.client.render;

/**
 * Clip names used by the in-model keyframe animator ({@link TetoPoseAnimator}) and by the render
 * state flags in {@link TetoEntityRenderState}. Kept as stable ids so an add-on resource pack or
 * optional custom model can map the same clip names without any extra dependency.
 */
public final class TetoAnimations {
    public static final String IDLE = "idle";
    public static final String WALK = "walk";
    public static final String RUN = "run";
    public static final String ATTACK = "attack";
    public static final String FEED = "feed";
    public static final String PET = "pet";
    public static final String SLEEP = "sleep";
    public static final String SONIC_BOOST = "sonic_boost";
    public static final String SONIC_TIER_2 = "sonic_boost_tier_2";
    public static final String SIT = "sit";
    public static final String KISS = "kiss";
    public static final String HUG = "hug";
    public static final String MELT = "melt";
    public static final String WEDDING = "wedding";
    public static final String REST = "rest";
    public static final String ANGRY = "angry";

    private TetoAnimations() {
    }
}
