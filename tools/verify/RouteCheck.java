package com.tetogotchi.entity;

import java.util.HashSet;

public final class RouteCheck {
    public static void run() {
        var cells = new HashSet<Integer>();
        int gates = 0;
        for (int i = 0; i < 32; i++) {
            PenRoute step = PenRoute.step(i);
            if (!cells.add(10 * step.x() + step.z()) || Math.max(Math.abs(step.x()-4), Math.abs(step.z()-4)) != 4) {
                throw new AssertionError(step);
            }
            if (step.gate()) {
                gates++;
                if (i != 31 || step.x() != 0 || step.z() != 4) throw new AssertionError(step);
            }
        }
        if (gates != 1 || PenRoute.FENCES != 31) throw new AssertionError("Wrong material cost");
        System.out.println("Route: 32 unique perimeter cells, gate last, 31 fences");
    }
}
