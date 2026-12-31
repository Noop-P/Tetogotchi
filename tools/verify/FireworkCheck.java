package com.tetogotchi.entity;

public final class FireworkCheck {
    public static void run() {
        int leftCount=0,rightCount=0,safe=0;
        int[] odds = {25,12,5,15};
        for (int n=0;n<odds.length;n++) {
            for (int roll=0;roll<100;roll++) for (boolean left:new boolean[]{false,true}) {
                int side=TetoFireworks.ignitionHand(n,roll,left);
                if (side!=(roll>=odds[n] ? 0 : left ? 1 : -1)) throw new AssertionError("Ignition side "+n+"/"+roll+"/"+left);
                if(side==1) leftCount++; else if(side==-1) rightCount++; else safe++;
            }
        }
        if(leftCount!=57 || rightCount!=57 || safe!=686) throw new AssertionError("Wrong side split");
        for (int angle=0;angle<360;angle++) {
            var v = net.minecraft.util.math.Vec3d.fromPolar(0,angle).normalize();
            var origin = new net.minecraft.util.math.Vec3d(12345.125,72, -85322.35);
            var prev = origin;
            for (int t=0;t<=FireworkPath.SEATED;t++) {
                var next = FireworkPath.jump(origin,v,t);
                if (next.distanceTo(prev)>.34 || t>3 && t<14 && next.y<=origin.y
                        || t>=14 && (Math.abs(next.distanceTo(origin)-2)>1e-7 || next.y!=origin.y))
                    throw new AssertionError("Jump "+angle+"/"+t);
                prev=next;
            }
            prev=origin;
            int out=0, watch=0, back=0;
            for (int t=0;t<=190;t++) {
                var pos=FireworkPath.solo(origin,v,t);
                double delta=prev.subtract(pos).dotProduct(v);
                double distance=origin.subtract(pos).dotProduct(v);
                if (pos.distanceTo(prev)>.095 || pos.y!=origin.y || distance<-.0001 || distance>1.251
                        || (t<=110 || t>=180) && !pos.equals(origin)) throw new AssertionError("Rack route "+angle+"/"+t);
                if (delta>.001) out++;
                else if (delta<-.001) back++;
                else if (distance>1.249) watch++;
                prev=pos;
            }
            if (out<15 || watch<15 || back<15) throw new AssertionError("Incomplete rack route "+angle);
        }
        System.out.println("Rack route: 360 headings, retreat, watch and return before next fuse");
        System.out.println("Burn combinations: "+leftCount+" left, "+rightCount+" right, "+safe+" safe");
        int cycles = 0;
        for (int duration=3750; duration<=5500; duration+=10) {
            int previous = 0, strikes = 0, launches = 0;
            var random = new java.util.Random(duration);
            for (int left=duration; left>-180; left-=25+random.nextInt(56)) {
                int phase=TetoFireworks.preparationPhase(left,duration);
                if (phase < previous || phase > previous + 3 || left > 0 && phase >= TetoFireworks.LIFT_OFF)
                    throw new AssertionError("Broken countdown " + duration + "ms left=" + left + " phase=" + phase);
                if (previous < TetoFireworks.IGNITION && phase >= TetoFireworks.IGNITION) strikes++;
                if (previous < TetoFireworks.LIFT_OFF && phase == TetoFireworks.LIFT_OFF) launches++;
                previous = phase;
            }
            if (strikes != 1 || launches != 1 || TetoFireworks.preparationPhase(duration,duration) != 0
                    || TetoFireworks.preparationPhase(duration+1,duration) != -1
                    || TetoFireworks.preparationPhase(-1001,duration) != -1)
                throw new AssertionError("Launch clock duration=" + duration);
            cycles++;
        }
        System.out.println("Firework preparation: " + cycles + " jittered schedules, no early or repeated launches");
    }
}
