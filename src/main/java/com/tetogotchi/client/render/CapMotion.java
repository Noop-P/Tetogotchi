package com.tetogotchi.client.render;

import net.minecraft.client.model.ModelPart;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** Two damped joints in head space, sampled once per rendered age. Angles are in radians. */
final class CapMotion {
    private static final class Joint {
        float angle, velocity;
        void step(float goal, float stiffness, float damping, float dt) {
            velocity += ((goal-angle)*stiffness-velocity*damping)*dt;
            angle = Math.clamp(angle + velocity*dt,-.46F,.46F);
        }
        void reset() { angle=velocity=0; }
    }
    private final Joint bend=new Joint(), swing=new Joint(), bob=new Joint(), trail=new Joint();
    private Vec3d last;
    private float age, yaw, pitch;
    private double speed, rise;

    void update(float time, Vec3d pos, float facing, float nod, float lean) {
        float dt=time-age;
        if (last==null || dt<0 || dt>4 || last.squaredDistanceTo(pos)>9) {
            bend.reset(); swing.reset(); bob.reset(); trail.reset();
            speed=rise=0;
        } else if (dt>0) {
            float turn=MathHelper.wrapDegrees(facing-yaw)/dt;
            var movement=pos.subtract(last).multiply(1/dt);
            double along=movement.dotProduct(Vec3d.fromPolar(0,facing));
            float side=Math.clamp(-lean*.58F-turn*.016F+(float)(movement.y-rise)*.38F,-.29F,.29F);
            float drag=Math.clamp((pitch-nod)*.82F/dt-nod*.38F+(float)(along-speed)*.65F+(float)along*.32F,-.34F,.34F);
            int substeps=(int)Math.ceil(dt*6);
            for(int i=0;i<substeps;i++) {
                float h=dt/substeps;
                bend.step(side,.42F,.60F,h);
                swing.step(drag,.37F,.54F,h);
                bob.step(bend.angle-.95F*bend.velocity,.22F,.30F,h);
                trail.step(swing.angle-1.25F*swing.velocity,.18F,.25F,h);
            }
            speed=along;
            rise=movement.y;
        } else return;
        last=pos; age=time; yaw=facing; pitch=nod;
    }

    void apply(ModelPart cap) {
        var fold=cap.getChild("fold");
        var tail=fold.getChild("tail");
        var pom=tail.getChild("pom");
        fold.resetTransform(); tail.resetTransform(); pom.resetTransform();
        fold.roll+=bend.angle*.68F;
        fold.yaw+=swing.angle*.58F;
        tail.roll+=bob.angle*.68F;
        tail.pitch+=trail.angle;
        pom.originX-=bob.angle*1.35F;
        pom.originY-=.68F*(bob.angle*bob.angle+trail.angle*trail.angle);
        pom.originZ+=trail.angle*1.2F;
        pom.roll+=bob.angle+2* bob.velocity;
        pom.pitch+=trail.angle+2*trail.velocity;
    }
}
