package com.tetogotchi.entity;

/** Clockwise from just north of the entrance. Leave the exit open until the last step. */
record PenRoute(int x, int z, boolean gate) {
    static final int FENCES = 31;

    static PenRoute step(int index) {
        if (index < 0 || index > FENCES) throw new IllegalArgumentException("Invalid pen step");
        int edge = (index + 29) % 32;
        if (edge < 8) return new PenRoute(edge, 0, false);
        if (edge < 16) return new PenRoute(8, edge - 8, false);
        if (edge < 24) return new PenRoute(24 - edge, 8, false);
        return new PenRoute(0, 32 - edge, index == FENCES);
    }
}
