package com.tetogotchi.entity;

import net.minecraft.util.math.Vec3d;

public final class WakeCheck {
    public static void run() {
        int attempts=0;
        double closest=10;
        var route=new WakeApproach();
        for (int yaw=0; yaw<360; yaw+=15) {
            var forward=Vec3d.fromPolar(0,yaw);
            for (int angle=0; angle<360; angle+=5) {
                for (double radius:new double[]{1,1.1,1.6,2.3}) {
                    route.reset();
                    var pos=Vec3d.fromPolar(0,angle).multiply(radius);
                    for (int i=0; !WakeApproach.inFront(pos,forward); i++) {
                        if (i>=48) throw new AssertionError("Wake timeout yaw="+yaw+" start="+angle+" radius="+radius);
                        var delta=route.step(pos,forward);
                        if (!(delta.length()<=.145001)) throw new AssertionError("Wake velocity "+delta);
                        for(int part=1;part<=4;part++) {
                            var point=pos.add(delta.multiply(part*.25));
                            closest=Math.min(closest,Math.max(Math.abs(point.x),Math.abs(point.z)));
                            if (closest<.70) throw new AssertionError("Wake collision yaw="+yaw+" angle="+angle+" at "+point);
                        }
                        pos=pos.add(delta);
                    }
                    attempts++;
                }
            }
        }
        System.out.println("Wake approaches="+attempts+" min axis separation="+closest);
    }
}
