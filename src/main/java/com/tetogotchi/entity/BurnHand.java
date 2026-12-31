package com.tetogotchi.entity;

/** Model coordinates: Teto's right is negative X, her left positive X. */
public enum BurnHand {
    CLEAR(0), RIGHT_TORN(-1), LEFT_TORN(1), RIGHT_RINSED(-1), LEFT_RINSED(1), RIGHT_WRAPPED(-1), LEFT_WRAPPED(1);

    public final int side;

    BurnHand(int side) { this.side = side; }

    public boolean torn() { return this == RIGHT_TORN || this == LEFT_TORN; }
    public boolean wrapped() { return this == RIGHT_WRAPPED || this == LEFT_WRAPPED; }
    public boolean hurts() { return this != CLEAR && !wrapped(); }

    static BurnHand decode(int index) {
        return index >= 0 && index < STATES.length ? STATES[index] : CLEAR;
    }

    private static final BurnHand[] STATES = values();
}
