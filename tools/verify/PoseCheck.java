package com.tetogotchi.client.render;

import com.tetogotchi.entity.TetoAction;
import com.tetogotchi.entity.BurnHand;
import net.minecraft.client.model.Dilation;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;

public final class PoseCheck {
    public static void run() throws Exception {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        var model = new TetoEntityModel(TetoEntityModel.getTexturedModelData().createModel());
        var armor = new TetoArmorPoseModel(TetoEntityModel.getTexturedModelData().createModel());
        // Re-evaluating the armor must not overwrite the pose used as the reference.
        armor.follow(new TetoEntityModel(TetoEntityModel.getTexturedModelData().createModel()));
        var state = new TetoEntityRenderState();
        for (int variant : new int[]{0, 1, 2, 1, 0}) {
            state.pink = variant > 0;
            state.boosting = variant == 2;
            model.setAngles(state);
            if (model.leftDrill.visible != (variant != 1) || model.rightDrill.visible != (variant != 1))
                throw new AssertionError("drills leaked across outfits");
            for (var part : new ModelPart[]{model.leftDrill,model.rightDrill}) {
                if (Math.abs(part.xScale-.9F)>.0001F || Math.abs(part.yScale-.9F)>.0001F || Math.abs(part.zScale-.9F)>.0001F)
                    throw new AssertionError("Unexpected drill scale after skin change: " + part.xScale);
            }
        }
        checkGamesKiss(model, armor);
        checkReceiveKiss(model, armor);
        checkReunion(model, armor);
        capMotion();
        checkFireworkContact(model, armor);
        checkRackSteps(model, armor);
        var talking = new TetoPoseAnimator.Frame();
        talking.action=TetoAction.LIGHT_FIREWORKS;
        for(int i=0;i<190;i++) {
            talking.actionProgress=i/190F;
            talking.speech=0;
            model.setAngles(talking);
            float pitch=model.rightArm.pitch, leg=model.leftLeg.pitch;
            if (model.mouth.visible) throw new AssertionError("Mouth left open in pause "+i);
            talking.speech=.24F+.75F*(i%10)/9F;
            model.setAngles(talking);
            if (!model.mouth.visible || pitch!=model.rightArm.pitch || leg!=model.leftLeg.pitch)
                throw new AssertionError("Speech interrupted ignition "+i);
        }
        checkBurn(model,armor);
        int frames = 0;
        var signatures = new java.util.HashMap<String,TetoAction>();
        double maxSlip = 0;
        int drift = 0;
        for (var action : TetoAction.values()) {
            if (!action.isGesture() && action != TetoAction.KISS && action != TetoAction.ANGRY
                && action != TetoAction.HUG && action != TetoAction.PET && action != TetoAction.WEDDING) continue;
            state.action = action;
            state.angryAnimation.setRunning(action==TetoAction.ANGRY,0);
            var signature = new StringBuilder();
            state.kissAnimation.setRunning(action == TetoAction.KISS, 0);
            state.weddingAnimation.setRunning(action == TetoAction.WEDDING, 0);
            state.petAnimation.setRunning(action == TetoAction.PET, 0);
            state.hugAnimation.setRunning(action == TetoAction.HUG, 0);
            for (int i = 0; i <= 100; i++) {
                state.actionProgress = i / 100F;
                state.age = 22000 + i / 5F;
                model.setAngles(state);
                if (action.contact() > 0 && (i == 0 || i == 100 || i == Math.round(action.contact() * 100))
                        && model.mouth.visible != (i > 0 && i < 100)) throw new AssertionError("Mouth " + action + i);
                float pitch = model.head.pitch;
                float arm = model.rightArm.pitch;
                if(i%5==0) for(var part:java.util.List.of(model.getRootPart(),model.head,model.leftArm,model.rightArm,model.leftLeg,model.rightLeg))
                    signature.append(part.pitch).append(':').append(part.yaw).append(':').append(part.roll).append(':').append(part.originY).append(';');
                if(action==TetoAction.DANCE && i>=32 && i<=50){
                    var root=model.getRootPart();var leg=model.rightLeg;
                    double x=leg.originX-12*leg.yScale*Math.cos(leg.pitch)*Math.sin(leg.roll);
                    double z=12*leg.yScale*Math.sin(leg.pitch);
                    double wx=root.originX+x*Math.cos(root.yaw)+z*Math.sin(root.yaw);
                    double wz=root.originZ+z*Math.cos(root.yaw)-x*Math.sin(root.yaw);
                    maxSlip=Math.max(maxSlip,Math.hypot(wx+2,wz));
                }
                if (!Float.isFinite(pitch + arm + model.leftDrill.yaw)) throw new AssertionError(action);
                if (action == TetoAction.LONG_KISS && i >= 19 && i <= 79
                        && (model.getRootPart().originZ > -7.8F || model.head.pitch > -.15F || model.head.roll < .18F
                            || !model.mouth.visible || model.rightArm.pitch > -1.42F))
                    throw new AssertionError("Lost close contact at " + i);
                if (action == TetoAction.CRY && i >= 25 && i <= 77 && (!model.leftTear.visible
                        || model.leftTear.yScale < .49F || model.leftTear.originZ > -4.02F))
                    throw new AssertionError("Missing cheek tears at " + i);
                if (action != TetoAction.CRY && action != TetoAction.HAPPY_TEARS && action != TetoAction.BURN_FLINCH
                        && (model.leftTear.visible || model.rightTear.visible))
                    throw new AssertionError("Tears leaked into " + action);
                if (action == TetoAction.ANGRY && i >= 46 && i <= 70 && (model.head.yaw > -.65F || pitch > -.29F
                        || model.leftArm.yaw < 1.2F || model.rightArm.yaw > -1.2F || model.leftArm.originZ >= model.rightArm.originZ))
                    throw new AssertionError("Self-embrace or upward left gaze lost at " + i);
                if (action == TetoAction.WEDDING && Math.abs(model.getRootPart().yaw) > 0.001F) throw new AssertionError("wedding spin");
                armor.setAngles(state);
                armor.setAngles(state);
                if (!aligned(model, armor)) drift++;
                frames++;
            }
            var previous=signatures.put(signature.toString(),action);
            if(previous!=null)throw new AssertionError("Duplicate motions: "+previous+" / "+action);
        }
        checkReconciliation(model, armor);
        checkTransitions(model, armor);
        checkDaily(model, armor);
        holiday(model);
        System.out.println("frames=" + frames + " armor drift=" + drift);
        System.out.println("Unique sequences="+signatures.size()+" turn support error px="+maxSlip);
        state.action = TetoAction.BEAT_LEFT;
        float jump=0;
        int samples=0;
        for (int bpm:new int[]{60,125,150,172,175,200}) {
            var chart=new com.tetogotchi.entity.RhythmGame(41325,bpm,2400,4);
            state.chart=chart;
            float prev=0;
            for(int ms=chart.beatMillis(0);ms<chart.beatMillis(chart.beats());ms+=8){
                state.chartMillis=ms;
                model.setAngles(state);
                if(ms!=chart.beatMillis(0))jump=Math.max(jump,Math.abs(model.rightArm.pitch-prev));
                prev=model.rightArm.pitch;
                samples++;
            }
        }
        if(jump>.092F)throw new AssertionError("Rhythm jump "+jump);
        System.out.println("Rhythm samples="+samples+" max pitch delta/8ms="+jump);
        if (drift != 0 || frames < 45 * 101 || maxSlip > 0.002) throw new AssertionError("Pose verification");
        if (TetoBlink.frame(1, 0, false, false, TetoAction.PET, 0.4F) != 2) throw new AssertionError("Pet eyelids");
        var phases = new HashSet<Integer>();
        for (int tick = 0; tick < 10000; tick++) {
            int phase = TetoBlink.frame(12, tick, false, false, TetoAction.IDLE, 0);
            phases.add(phase);
            if (TetoBlink.frame(12, tick, true, false, TetoAction.IDLE, 0) != 2) throw new AssertionError("Sleep");
        }
        if (!phases.equals(java.util.Set.of(0, 1, 2)) || TetoBlink.frame(1, 0, false, false, TetoAction.KISS, 0.5F) != 2
                || TetoBlink.frame(1, 0, false, false, TetoAction.KISS, 1) != 0) throw new AssertionError("Blink");
        System.out.println("Blink: 10000 ticks; sleep, kiss OK");
        int count = 0;
        try (var paths = Files.list(Path.of("src/main/resources/data/tetogotchi/tags/item"))) {
            for (var path : paths.toList()) {
                for (var id : JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonArray("values")) {
                    if (id.getAsString().startsWith("#")) continue;
                    if (!Registries.ITEM.containsId(Identifier.of(id.getAsString()))) throw new AssertionError(id);
                    count++;
                }
            }
        }
        System.out.println("Registry: " + count + " item IDs");
    }

    private static void capMotion() {
        var cap=WinterClothes.layers().getChild("cap");
        var fold=cap.getChild("fold");
        var pom=fold.getChild("tail").getChild("pom");
        var initial=pom.originX;
        int samples=0;
        for(int trial=0;trial<120;trial++) {
            var motion=new CapMotion();
            int rate=1+trial%6;
            float peak=0, lag=0;
            for(int i=0;i<=100*rate;i++) {
                float time=i/(float)rate;
                float yaw=(trial%2==0?1:-1)*Math.min(time,5)*(11+trial%8);
                motion.update(time,new Vec3d(0,Math.max(0,1-Math.abs(6-time)/6),.14*Math.min(time,10)),yaw,0,0);
                motion.apply(cap);
                float travel=Math.abs(pom.originX-initial);
                if (!Float.isFinite(travel) || travel>.63F || Math.abs(fold.roll-.16F)>.32F) throw new AssertionError("hat joint limit");
                if (time>5 && time<12) lag=Math.max(lag,travel);
                peak=Math.max(peak,travel);
                samples++;
            }
            if (peak<.05F || lag<.04F || Math.abs(pom.originX-initial)>.002F) throw new AssertionError("pom failed to settle "+trial);
            motion.update(101,new Vec3d(50,30,11),-175,1,0);
            motion.apply(cap);
            if(pom.originX!=initial) throw new AssertionError("teleport inertia");
        }
        System.out.println("Cap: 120 turns, jumps, settling and teleport resets; "+samples+" samples");
    }

    private static void holiday(TetoEntityModel model) {
        winterLayers();
        breathTiming();
        var s = new TetoEntityRenderState();
        s.winter = true;
        int samples = 0;
        double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
        for (var clip : new TetoAction[]{TetoAction.TRIM_TREE, TetoAction.NEW_YEAR_GIFT, TetoAction.LIGHT_FIREWORKS}) {
            s.action = clip;
            for (int yaw = 0; yaw < 360; yaw += 90) for (int table = 0; table < 2; table++) {
                s.bodyYaw = yaw;
                s.pink = yaw % 180 != 0;
                s.treeHeight = table;
                for (int frame = 0; frame <= 256; frame++) {
                    s.actionProgress = frame / 256F;
                    model.setAngles(s);
                    var sample = checkMouth(model, s.bodyYaw, frame);
                    if (!(Math.abs(sample.forward().length() - 1) < .00001) || !Double.isFinite(sample.mouth().length()))
                        throw new AssertionError("Invalid breath transform " + clip);
                    low = Math.min(low, sample.mouth().y);
                    high = Math.max(high, sample.mouth().y);
                    if (clip != TetoAction.LIGHT_FIREWORKS && frame % 4 == 0
                            && TetoEntityRenderer.showsWorkItem(clip, 64, 64 - frame / 4) != (frame / 4 < Math.round(clip.contact() * 64)))
                        throw new AssertionError("Early or late transfer " + clip);
                    samples++;
                }
            }
        }
        if (high - low < .35 || low < .25 || high > 2) throw new AssertionError("Mouth travel " + low + ".." + high);
        System.out.println("Holiday breath and transfers: " + samples + " samples, mouth Y=" + low + ".." + high);
    }

    private static void breathTiming() {
        var s = new TetoEntityRenderState();
        s.breathId = com.tetogotchi.client.ClientTetoState.companionEntityId();
        var stack = new MatrixStack();
        int samples = 0;
        for (int i=1; i<=128; i++) for (boolean lent : new boolean[]{false,true}) {
            s.coatLent = lent;
            int start = i * (lent ? 31 : 57) - s.breathId;
            for (int tick : new int[]{0,3,6}) for (int lag=0; lag<=2; lag++) {
                s.age = start + tick - lag + .5F;
                BreathPose.begin(s,stack);
                if (s.viewToEntity == null) throw new AssertionError("missing mouth sample: lent="+lent+" cycle="+i+" puff="+tick+" lag="+lag);
                samples++;
            }
        }
        System.out.println("Breath: 128 cycles per outfit, 31/57 ticks, "+samples+" mouth samples at lag 0..2");
    }

    private static BreathPose checkMouth(TetoEntityModel model, float yaw, int frame) {
        var stack = new MatrixStack();
        stack.translate(4.5, -2, 7);
        stack.multiply(RotationAxis.POSITIVE_X.rotation(.33F));
        var view = new Matrix4f(stack.peek().getPositionMatrix());
        stack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180 - yaw + 1.25F * (float)Math.cos(frame * 3.25)));
        float scale = TetoEntityRenderer.BASE_SCALE;
        stack.scale(-scale, -scale, scale);
        stack.translate(0, -1.501F, 0);
        var origin = new Vec3d(43, 0, -117);
        var sample = BreathPose.measure(model, stack, new Matrix4f(view).invert(), origin, 1, frame);
        // Independently visit the baked face; the mouth is a single north-facing quad.
        var center = new Vector3f();
        var forward = new Vector3f();
        model.getRootPart().forEachCuboid(stack, (m, path, i, cube) -> {
            if (!path.equals("/head/mouth")) return;
            var face = cube.sides[0];
            for (var v : face.vertices()) center.add(v.worldX(), v.worldY(), v.worldZ());
            m.getPositionMatrix().transformPosition(center.div(face.vertices().length));
            m.getPositionMatrix().transformDirection(forward.set(face.direction())).normalize();
        });
        var p = view.transformPosition(sample.mouth().subtract(origin).toVector3f());
        var d = view.transformDirection(sample.forward().toVector3f());
        if (!(p.distance(center) < .00001F && d.distance(forward) < .00001F))
            throw new AssertionError("Breath missed mouth at " + frame + ": " + p + " vs " + center);
        return sample;
    }

    private static void winterLayers() {
        var clothes = WinterClothes.layers();
        var armor = TexturedModelData.of(PlayerEntityModel.createEquipmentModelData(
                new Dilation(.5F), new Dilation(1)).chest(), 64, 32).createModel();
        var shell = bounds(clothes.getChild("coat"));
        for (var b : shell) {
            if (b.minZ < -2 && b.minX < 1 && b.maxX > -1)
                throw new AssertionError("Puffer shell closes the opening: " + b);
            // Only the pull at the hem is asymmetric.
            if (b.minY < 11.5 && shell.stream().noneMatch(other ->
                    Math.abs(b.minX + other.maxX) < .001 && Math.abs(b.maxX + other.minX) < .001
                    && b.minZ == other.minZ && b.maxZ == other.maxZ && b.minY == other.minY && b.maxY == other.maxY))
                throw new AssertionError("Mismatched puffer sides: " + b);
        }
        int samples = 0;
        for (int side : new int[]{-1, 1}) {
            if (shell.stream().noneMatch(b -> b.minY < 1 && b.maxY >= 12 && b.minZ < -3
                    && b.minX < side * 1.8 && b.maxX > side * 1.8))
                throw new AssertionError("Missing full-length placket side=" + side);
            if (shell.stream().filter(b -> b.minX < side * 3 && b.maxX > side * 3 && b.minZ < -3.25
                    && b.maxY - b.minY > 2 && b.maxY - b.minY < 3).count() < 4)
                throw new AssertionError("Missing quilted panels side=" + side);
            var name = side > 0 ? "left" : "right";
            var arm = clothes.getChild(name);
            var torn = bounds(clothes.getChild(name+"_torn"));
            var skin = bounds(clothes.getChild(name+"_skin"));
            var wrap = bounds(clothes.getChild(name+"_wrapped"));
            if (torn.stream().anyMatch(b -> b.contains(side*.77,9.63,-2.38))
                    || skin.stream().noneMatch(b -> b.contains(side*.77,9.63,-2.36))
                    || wrap.stream().noneMatch(b -> b.contains(side*.77,9.63,-2.4)))
                throw new AssertionError("Missing mitten opening, burn or gauze: "+name);
            var boxes = bounds(arm);
            var plate = armor.getChild(name + "_arm");
            plate.setOrigin(0, 0, 0);
            var outer = bounds(plate).getFirst();
            for (var b : boxes) if (b.minX <= outer.minX || b.maxX >= outer.maxX || b.minY <= outer.minY
                    || b.maxY >= outer.maxY || b.minZ <= outer.minZ || b.maxZ >= outer.maxZ)
                throw new AssertionError(name + " sleeve clips armor: " + b);
            var glove = bounds(arm.getChild("glove")).stream().filter(b -> b.minY < 8 && b.maxY > 10.25
                    && b.minX < side * .5 - 1.75 && b.maxX > side * .5 + 1.75 && b.minZ < -2.25 && b.maxZ > 2.25)
                    .findFirst().orElseThrow(() -> new AssertionError("Incomplete glove side=" + side));
            if (boxes.stream().noneMatch(b -> b.minY < glove.minY && b.maxY > glove.minY + .4
                    && b.minX < glove.minX && b.maxX > glove.maxX && b.minZ < glove.minZ && b.maxZ > glove.maxZ))
                throw new AssertionError("No cuff overlap side=" + side);
            for (int tick = -225; tick <= 1025; tick++) {
                float y = tick / 100F;
                if (boxes.stream().noneMatch(b -> b.minY < y && b.maxY > y && b.minX < side * .5F - 1.75F
                        && b.maxX > side * .5F + 1.75F && b.minZ < -2.25F && b.maxZ > 2.25F))
                    throw new AssertionError("Exposed winter sleeve at " + y + " side=" + side);
                samples++;
            }
        }
        var cap = clothes.getChild("cap");
        if (bounds(cap).stream().anyMatch(b -> b.maxX - b.minX > 7 || b.maxZ - b.minZ > 7))
            throw new AssertionError("Oversized Santa cap");
        var stack = new MatrixStack();
        for (var part : List.of(cap, cap.getChild("fold"), cap.getChild("fold").getChild("tail"),
                cap.getChild("fold").getChild("tail").getChild("pom"))) part.applyTransform(stack);
        var pom = stack.peek().getPositionMatrix().transformPosition(new Vector3f()).mul(16);
        if (pom.x < 4.6F || pom.y < cap.originY + 1.5F || pom.z > -3F) throw new AssertionError("Hat must drape sideways " + pom);
        System.out.println("Winter sleeves: " + samples + " cross sections, open jacket, pom=" + pom);
    }

    // Baked vertices include dilation and child transforms; Cuboid.minX etc. do not.
    private static List<Box> bounds(ModelPart part) {
        var boxes = new java.util.ArrayList<Box>();
        part.forEachCuboid(new MatrixStack(), (m, path, i, cube) -> {
            var lo = new Vector3f(Float.POSITIVE_INFINITY);
            var hi = new Vector3f(Float.NEGATIVE_INFINITY);
            for (var face : cube.sides) for (var v : face.vertices()) {
                var p = m.getPositionMatrix().transformPosition(v.worldX(), v.worldY(), v.worldZ(), new Vector3f()).mul(16);
                lo.min(p);
                hi.max(p);
            }
            boxes.add(new Box(lo.x, lo.y, lo.z, hi.x, hi.y, hi.z));
        });
        return boxes;
    }

    private static TetoPoseAnimator.Frame frame(TetoPoseAnimator.History history, TetoAction action,
                                                 int age, float tick, int total, int left) {
        var s = new TetoPoseAnimator.Frame();
        s.age = age + tick;
        s.action = action;
        s.actionProgress = total == 0 ? 0 : (total - left + tick) / total;
        history.prepare(s, age, tick, total, left);
        return s;
    }

    private static void checkTransitions(TetoEntityModel m, TetoArmorPoseModel armor) {
        var dance = new TetoPoseAnimator.History();
        frame(dance, TetoAction.DANCE, 100, 0, 160, 160);
        if (frame(dance, TetoAction.DANCE, 101, .5F, 160, 160).actionProgress != 1.5F / 160)
            throw new AssertionError("Dance stutter on delayed countdown");
        frame(dance, TetoAction.DANCE, 259, .9F, 160, 1);
        if (frame(dance, TetoAction.DANCE, 500, 0, 160, 160).actionProgress != 0
                || frame(dance, TetoAction.DANCE, 800, 0, 160, 148).actionProgress != 12F / 160)
            throw new AssertionError("Dance did not restart offscreen");
        frame(dance, TetoAction.DANCE, 801, 0, 160, 147);
        if (frame(dance, TetoAction.DANCE, 802, 0, 160, 160).actionProgress != 0)
            throw new AssertionError("Dance did not restart on countdown increase");
        interrupted(m, armor, TetoAction.FAREWELL_WAVE, 55, 25, TetoAction.FAREWELL_TURN);
        interrupted(m, armor, TetoAction.FAREWELL_TURN, 36, 15, TetoAction.FORGIVE);
        interrupted(m, armor, TetoAction.FORGIVE, 40, 20, TetoAction.REUNION_KISS);
        interrupted(m, armor, TetoAction.TEND_FIRE, 40, 20, TetoAction.QTE_STIR);
        interrupted(m, armor, TetoAction.SCARED, 36, 19, TetoAction.TOUCH_SHOULDER);
    }

    private static void interrupted(TetoEntityModel m, TetoArmorPoseModel armor, TetoAction before, int total, int elapsed, TetoAction after) {
        var history = new TetoPoseAnimator.History();
        m.setAngles(frame(history, before, 3000, 0, total, total - elapsed));
        int duration = after == TetoAction.REUNION_KISS ? 104 : 40;
        var parts = new ModelPart[]{m.getRootPart(), m.head, m.body, m.leftArm, m.rightArm, m.leftLeg, m.rightLeg};
        for (int i = 0; i <= 20; i++) {
            var last = java.util.Arrays.stream(parts).map(ModelPart::getTransform).toList();
            var s = frame(history, after, 3001 + i / 4, (i % 4) * .25F, duration, duration - i / 4);
            m.setAngles(s);
            armor.setAngles(s);
            if (!aligned(m, armor)) throw new AssertionError("Transition armor " + before);
            for (int p = 0; p < parts.length; p++) {
                var a = last.get(p);
                var b = parts[p];
                float change = Math.max(Math.abs(a.pitch() - b.pitch), Math.max(Math.abs(a.yaw() - b.yaw), Math.abs(a.roll() - b.roll)));
                if (change > (i == 0 ? .00001F : .23F)) throw new AssertionError(before + " -> " + after + " jump=" + change);
            }
            if (i == 20) {
                armor.setAngles(frame(new TetoPoseAnimator.History(), after, 3006, 0, duration, duration - 5));
                if (!aligned(m, armor)) throw new AssertionError("Unfinished transition " + before);
            }
        }
    }

    private static boolean aligned(TetoEntityModel m, TetoArmorPoseModel a) {
        return same(m.getRootPart(), a.getRootPart()) && same(m.head, a.head) && same(m.hat, a.hat)
                && same(m.body, a.body) && same(m.leftArm, a.leftArm) && same(m.rightArm, a.rightArm)
                && same(m.leftLeg, a.leftLeg) && same(m.rightLeg, a.rightLeg);
    }

    private static void checkGamesKiss(TetoEntityModel model, TetoArmorPoseModel armor) {
        var state = new TetoPoseAnimator.Frame();
        state.action = TetoAction.GAMES_KISS;
        for (float distance : new float[]{.61F, .95F, 1.2F, 1.49F, 1.77F, 1.8F}) {
            state.partnerDistance = distance;
            state.handSwingProgress = .47F;
            state.limbSwingAmplitude = .7F;
            state.limbSwingAnimationProgress = 2;
            for (int i = 0; i <= 160; i++) {
                state.actionProgress = i / 160F;
                model.setAngles(state);
                armor.setAngles(state);
                if (!aligned(model, armor)) throw new AssertionError("After-games armor drift " + i);
                if (i < 82 || i > 94) continue;
                float gap = distance + model.getRootPart().originZ * TetoEntityRenderer.BASE_SCALE / 16;
                if (Math.abs(gap - .692F) > .015F || Math.abs(model.head.yaw) > .15F || !model.mouth.visible
                        || model.rightArm.pitch > -1.25F || model.leftArm.pitch > -1.2F)
                    throw new AssertionError("After-games contact distance=" + distance + " gap=" + gap + " sample=" + i);
            }
        }
    }

    private static void checkReceiveKiss(TetoEntityModel m, TetoArmorPoseModel armor) {
        var action = TetoAction.RECEIVE_KISS;
        if (!action.isGesture() || !action.isKissing() || Math.round(25 * action.contact()) != 8)
            throw new AssertionError("Receive kiss timing or classification");
        for (int i = 0; i < 128; i++) {
            var history = new TetoPoseAnimator.History();
            float distance = .65F + .85F * i / 127;
            String skin = i % 3 == 2 ? "teto_sonic" : i % 3 == 1 ? "teto_pink" : "teto";
            float leftY = 0, rightY = 0;
            for (int f = 0; f <= 100; f++) {
                var s = frame(history, action, 3000 + f / 4, (f % 4) * .25F, 25, 25 - f / 4);
                s.partnerDistance = distance;
                s.coldAppearance = i % 2;
                s.diaryBlush = (i & 2) != 0;
                s.pink = i % 3 == 1;
                s.boosting = i % 3 == 2;
                s.eyelids = TetoBlink.frame(i, s.age, false, false, action, s.actionProgress);
                m.setAngles(s);
                armor.setAngles(s);
                if (f == 0) {
                    leftY = m.leftArm.originY;
                    rightY = m.rightArm.originY;
                }
                var root = m.getRootPart();
                var foot = m.leftLeg.originY > m.rightLeg.originY ? m.leftLeg : m.rightLeg;
                var sole = point(root, foot, 12, -2 * Math.signum(foot.pitch));
                String suffix = f >= 32 ? "_surprised.png" : s.coldAppearance != 0 ? "_cold.png" : ".png";
                if (!aligned(m, armor) || Math.abs(sole.y - 24) > .025F || s.eyelids != 0
                        || !TetoEntityRenderer.faceTexture(s).getPath().equals("textures/entity/" + skin + suffix))
                    throw new AssertionError("Receive kiss support/armor/eyes " + distance + " frame=" + f);
                if (f >= 32 && f <= 48) {
                    float gap = distance * 16 / TetoEntityRenderer.BASE_SCALE + point(root, m.head, -.56F, -4.025F).z - 4;
                    if (gap < 0 || gap > .8F || !m.mouth.visible || s.eyelids != 0 || m.head.pitch > -.14F
                            || m.leftArm.originY >= leftY - .15F || m.rightArm.originY >= rightY - .15F)
                        throw new AssertionError("Receive kiss contact " + distance + " frame=" + f + " gap=" + gap);
                }
            }
            var shy = frame(history, TetoAction.BASHFUL, 3025, 0, 38, 38);
            shy.coldAppearance = i % 2;
            shy.pink = i % 3 == 1;
            shy.boosting = i % 3 == 2;
            m.setAngles(shy);
            if (!TetoEntityRenderer.faceTexture(shy).getPath().equals("textures/entity/" + skin + "_shy.png") || m.mouth.visible
                    || Math.abs(m.getRootPart().originZ) > .001F) throw new AssertionError("Receive -> bashful " + i);
            for (int lid = 0; lid < 3; lid++) {
                String base = "textures/entity/" + skin + (lid == 0 ? "" : lid == 1 ? "_half" : "_closed");
                shy.eyelids = lid;
                shy.action = TetoAction.BASHFUL;
                shy.diaryBlush = false;
                if (!TetoEntityRenderer.faceTexture(shy).getPath().equals(base + "_shy.png"))
                    throw new AssertionError("Frowning during ordinary shyness: " + base);
                shy.action = TetoAction.ANGRY;
                if (!TetoEntityRenderer.faceTexture(shy).getPath().equals(base + "_blush.png"))
                    throw new AssertionError("Angry blush missing: " + base);
                shy.action = TetoAction.IDLE;
                shy.coldAppearance = 0;
                shy.diaryBlush = true;
                if (!TetoEntityRenderer.faceTexture(shy).getPath().equals(base + "_blush.png"))
                    throw new AssertionError("Diary blush missing: " + base);
                shy.coldAppearance = i % 2;
            }
        }
        System.out.println("Brows: 128 transitions, 3 eyelid frames, ordinary and angry embarrassment, diary");
        System.out.println("Receive kiss: 128 distances, 12928 frames, 128 bashful transitions");
    }

    private static void checkReunion(TetoEntityModel m, TetoArmorPoseModel armor) {
        var s = new TetoEntityRenderState();
        s.action = TetoAction.REUNION_KISS;
        if (ReunionKiss.TICKS != 104 || Math.round(104 * s.action.contact()) != 24)
            throw new AssertionError("Reunion clock");
        var owner = new PlayerEntityModel(TexturedModelData.of(PlayerEntityModel.getTexturedModelData(Dilation.NONE, false),
                64, 64).createModel(), false);
        var player = new PlayerEntityRenderState();
        for (float distance : new float[]{.6F, .93F, 1.25F, 1.5F}) {
            s.partnerDistance = distance;
            s.reunionHeight = distance == .93F ? -2 : distance == 1.25F ? 2.26F : 0;
            float previousZ = 0, previousArm = 0, spin = 0;
            for (int frame = 0; frame <= 416; frame++) {
                float t = frame * .25F;
                s.actionProgress = t / 104;
                s.age = player.age = 22000 + t;
                s.eyelids = TetoBlink.frame(17, s.age, false, false, s.action, s.actionProgress);
                m.setAngles(s);
                armor.setAngles(s);
                if (!aligned(m, armor)) throw new AssertionError("Reunion armor at " + t);
                var kiss = new ReunionPartner(1, t, distance, s.reunionHeight, 45, 1);
                player.bodyYaw = -20;
                kiss.orient(player);
                owner.setAngles(player);
                kiss.pose(owner);
                var root = m.getRootPart();
                var other = owner.getRootPart();
                if (Math.abs(previousZ - other.originZ) > .6F || Math.abs(previousArm - owner.rightArm.pitch) > .15F
                        || Math.abs(kiss.pitch()) > 2 || Math.abs(kiss.surge()) > .09F || Math.abs(kiss.lift()) > .03F)
                    throw new AssertionError("Reunion player motion at " + t);
                previousZ = other.originZ;
                previousArm = owner.rightArm.pitch;
                if (t == 8 && (other.originZ >= 0 || root.originZ < 0)) throw new AssertionError("Player must lead");
                if (t >= 24 && t < 58 && s.eyelids != 0) throw new AssertionError("Early blink at " + t);
                if (t == 36) spin = m.leftDrill.yaw;
                if (t >= 36 && t <= 52 && (Math.abs(m.leftDrill.yaw - spin) > .001F || m.rightArm.pitch < -1.05F))
                    throw new AssertionError("Reunion pause lost at " + t);
                if (t == 24 || t >= 64 && t <= 69) {
                    var lips = point(root, m.head, -.56F, -4.025F);
                    var partner = point(other, owner.head, -1.3F, -4);
                    // Opposite body yaws reverse the owner's local X and Z axes.
                    float gap = lips.z + partner.z + distance * 16 / TetoEntityRenderer.BASE_SCALE;
                    if (gap < -.1F || gap > .8F || Math.abs(lips.x + partner.x) > .55F || Math.abs(lips.y - partner.y + s.reunionHeight) > .65F
                            || !m.mouth.visible || player.bodyYaw != 45 || t >= 64 && (s.eyelids != 2 || m.rightArm.pitch > -1.4F))
                        throw new AssertionError("Reunion contact " + distance + " at " + t + " gap=" + gap);
                }
                if (t == 76 && (m.mouth.xScale < 1.3F || !TetoEntityRenderer.faceTexture(s).getPath().endsWith("_shy.png")))
                    throw new AssertionError("Reunion smile");
                if (t == 84 && (m.head.yaw < .25F || point(root, m.rightArm, 8.8F, 0).distance(point(root, m.head, -.56F, -4.025F)) > 1.65F))
                    throw new AssertionError("Hand missed lips");
                if ((t == 0 || t == 104) && (other.originZ != 0 || root.originZ != 0 || player.bodyYaw != -20
                        || kiss.pitch() != 0 || kiss.surge() != 0 || kiss.side() != 0 || kiss.lift() != 0 || m.mouth.visible))
                    throw new AssertionError("Reunion endpoint at " + t);
            }
        }
    }

    private static org.joml.Vector3f point(ModelPart root, ModelPart joint, float y, float z) {
        var stack = new net.minecraft.client.util.math.MatrixStack();
        root.applyTransform(stack);
        joint.applyTransform(stack);
        return stack.peek().getPositionMatrix().transformPosition(0, y/16, z/16, new org.joml.Vector3f()).mul(16);
    }

    private static void checkFireworkContact(TetoEntityModel m, TetoArmorPoseModel armor) {
        var state = new TetoEntityRenderState();
        state.action = TetoAction.LIGHT_FIREWORKS;
        int ticks = com.tetogotchi.entity.TetoFireworks.DURATION;
        int samples = 0;
        double maxError = 0;
        for (int variant = 0; variant < 4; variant++) {
            state.pink = (variant & 1) != 0;
            state.winter = (variant & 2) != 0;
            for (int i = 0; i <= ticks * 4; i++) {
                float tick = i / 4F;
                state.actionProgress = tick / ticks;
                state.age = 400 + tick;
                m.setAngles(state);
                armor.setAngles(state);
                var root = m.getRootPart();
                if (!aligned(m, armor)) throw new AssertionError("Launch armor drift " + tick);
                if (tick >= 44 && (FireworkPose.rackY(m, tick) != FireworkPose.BASE
                        || FireworkPose.rackZ(m, tick) != FireworkPose.PAD_Z)) throw new AssertionError("Rack moved " + tick);
                if (tick >= 17 && tick <= 90) {
                    for (var boot : new ModelPart[]{m.leftLeg, m.rightLeg}) {
                        var sole = point(root, boot, 12, -Math.signum(boot.pitch)*2);
                        if (Math.abs(sole.y-24) > .025) throw new AssertionError("Boot height " + sole.y + " tick=" + tick);
                    }
                }
                if (tick >= 15 && tick <= 44) {
                    for (var arm : new ModelPart[]{m.leftArm, m.rightArm}) {
                        var wrist = point(root, arm, FireworkPose.GRIP, 0);
                        if (Math.abs(wrist.z-FireworkPose.rackZ(m, tick)) > .6
                                || Math.abs(wrist.y+6.8F-FireworkPose.rackY(m,tick)) > .75)
                            throw new AssertionError("Lost rack at " + tick + " wrist=" + wrist + " rack="
                                    + FireworkPose.rackY(m,tick) + "/" + FireworkPose.rackZ(m,tick));
                    }
                }
                if (tick == com.tetogotchi.entity.TetoFireworks.IGNITION) {
                    var tip = point(root, m.rightArm, FireworkPose.TIP, 0);
                    double gap = tip.distance(FireworkPose.FUSE_X, FireworkPose.FUSE_Y, FireworkPose.PAD_Z);
                    if (!(gap < .45)) throw new AssertionError("Missed fuse by " + gap + "px " + tip);
                    maxError = Math.max(maxError, gap);
                }
                samples++;
            }
        }
        System.out.println("Launch pose samples=" + samples + " max fuse gap px=" + maxError);
    }

    private static void checkRackSteps(TetoEntityModel m, TetoArmorPoseModel armor) {
        var s = new TetoEntityRenderState();
        s.action = TetoAction.LIGHT_FIREWORKS;
        s.fireworkScene = true;
        for (int cycle=0;cycle<128;cycle++) {
            s.rackRemaining=1+cycle%3;
            s.winter=(cycle&1)!=0;
            s.pink=(cycle&2)!=0;
            int frames=(cycle&4)==0 ? 48 : 96;
            for (boolean back : new boolean[]{true,false}) {
                int contacts=0, last=0;
                float oldR=0, oldL=0;
                for (int i=0;i<=frames;i++) {
                    float u=(float)i/frames, z=(back ? u : 1-u)*1.25F*FireworkPose.UNIT;
                    float t=back ? 111+u*22 : 152+u*24;
                    s.age=cycle*471+t;
                    s.actionProgress=t/190;
                    s.rackZ=(FireworkPose.PAD_Z-z)/16;
                    m.setAngles(s);
                    armor.setAngles(s);
                    var root=m.getRootPart();
                    var r=point(root,m.rightLeg,12,0);
                    var l=point(root,m.leftLeg,12,0);
                    if (!aligned(m,armor) || Math.abs(m.body.pitch)>.12F) throw new AssertionError("Crouching or armor drift during rack walk at "+t);
                    var planted=r.y>l.y ? m.rightLeg : m.leftLeg;
                    if (Math.abs(point(root,planted,12,-Math.signum(planted.pitch)*2).y-24)>.025F)
                        throw new AssertionError("Lost boot contact during rack walk at "+t);
                    int support=Math.abs(r.y-l.y)<.35F ? 0 : r.y>l.y ? 1 : -1;
                    if (support!=0 && last!=support) { contacts++; last=support; }
                    if (i>0 && support!=0 && Math.abs((support==1 ? r.z-oldR : l.z-oldL)+z)>.18F)
                        throw new AssertionError("Sliding support foot at "+t+" z="+z+" out="+back+" side="+support
                                +" pitch="+root.pitch+" soles="+r.y+"/"+l.y+" lift="+(m.rightLeg.originY-m.leftLeg.originY)
                                +" drift="+(r.z+z-oldR)+"/"+(l.z+z-oldL));
                    oldR=r.z+z;
                    oldL=l.z+z;
                }
                if (contacts<3) throw new AssertionError("Missing alternating rack steps out="+back+" contacts="+contacts);
            }
        }
        System.out.println("Rack walk: 128 retreats and approaches, feet and armor, two speeds");
    }

    private static void checkBurn(TetoEntityModel m, TetoArmorPoseModel armor) {
        var s=new TetoEntityRenderState();
        int checks=0;
        for(int i=0;i<256;i++) {
            int side=i%2==0 ? -1 : 1;
            s.winter=(i&2)!=0;
            s.pink=(i&4)!=0;
            s.age=i*37.31F;
            s.action=TetoAction.LIGHT_FIREWORKS;
            s.fuseHand=side;
            s.burnHand=BurnHand.CLEAR;
            var arm=side<0 ? m.rightArm : m.leftArm;
            var root=m.getRootPart();
            s.actionProgress=72/190F;
            m.setAngles(s);
            var tip=point(root,arm,FireworkPose.TIP,0);
            if (tip.distance(-side*FireworkPose.FUSE_X,FireworkPose.FUSE_Y,FireworkPose.PAD_Z)>.45F)
                throw new AssertionError("Ignition side="+side+" tip="+tip);
            s.actionProgress=110/190F;
            m.setAngles(s);
            var last=point(root,arm,10,0);
            if(root.originZ>.02 || last.distance(-side*FireworkPose.FUSE_X,FireworkPose.FUSE_Y,FireworkPose.PAD_Z)>4.4F)
                throw new AssertionError("Hand already clear at flash "+last);
            s.fuseHand=0;
            m.setAngles(s);
            if(root.originZ<4.9F || point(root,arm,10,0).distance(last)<7) throw new AssertionError("Missing safe retreat");
            s.action=TetoAction.BURN_FLINCH;
            s.burnHand=side<0 ? BurnHand.RIGHT_TORN : BurnHand.LEFT_TORN;
            float step=(i&8)==0 ? .25F : .5F;
            for(float t=0;t<=46;t+=step) {
                s.age+=step;
                s.actionProgress=t/46;
                m.setAngles(s);
                armor.setAngles(s);
                if (!aligned(m,armor)) throw new AssertionError("Burn armor drift "+i+"/"+t);
                if(t==0 && point(root,arm,10,0).distance(last)>.1F) throw new AssertionError("Wrist popped at flash "+side);
                if(t==7 && (Math.abs(root.originZ+24*Math.sin(root.pitch))>.1 || root.originY>0 || m.mouth.yScale>1 && m.mouth.visible))
                    throw new AssertionError("Duplicate jump or early scream: "+root.originZ+"/"+root.originY);
                if(t==14) {
                    var leftSole=point(root,m.leftLeg,12,2);
                    var rightSole=point(root,m.rightLeg,12,-2);
                    float landing=(leftSole.z+rightSole.z)*.5F;
                    if (Math.abs(landing)>.7F || Math.abs(Math.max(leftSole.y,rightSole.y)-24)>.32F)
                        throw new AssertionError("Landing contact: "+leftSole+" / "+rightSole+" travel="+landing);
                }
                if(t==23 && (!(m.leftTear.visible && m.rightTear.visible) || root.originY<8 || !m.mouth.visible || m.mouth.yScale<1))
                    throw new AssertionError("Missing seated scream or tears");
                checks++;
            }
            s.action=TetoAction.MINE;
            s.actionProgress=.43F;
            m.setAngles(s);
            float loaded=m.rightArm.pitch;
            s.burnHand=BurnHand.CLEAR;
            m.setAngles(s);
            if ((side<0 && loaded>m.rightArm.pitch-.2F) || (side>0 && loaded!=m.rightArm.pitch))
                throw new AssertionError("Wrong mining hand "+side);
        }
        System.out.println("Burn: 256 launches, both hands, two speeds, wet and wrapped layers, "+checks+" recoil poses");
    }

    private static void checkDaily(TetoEntityModel m, TetoArmorPoseModel armor) {
        var s = new TetoPoseAnimator.Frame();
        int clips = 0;
        for (var action : TetoAction.values()) {
            if (!action.isDailyGesture()) continue;
            clips++;
            if (!action.isGesture()) throw new AssertionError("Inactive gesture " + action);
            s.action = action;
            s.duration = switch (action) {
                case CONSOLE_HUG -> 110;
                case TRIM_TREE, NEW_YEAR_GIFT -> 64;
                default -> 48;
            };
            for (int i = 0; i <= s.duration * 4; i++) {
                s.actionProgress = i / (4F * s.duration);
                s.age = 850 + i * .25F;
                m.setAngles(s);
                armor.setAngles(s);
                boolean pain = action == TetoAction.BURN_FLINCH;
                if (!aligned(m, armor) || !pain && (m.leftTear.visible || m.rightTear.visible)
                        || pain && i == s.duration * 2 && !(m.leftTear.visible && m.rightTear.visible))
                    throw new AssertionError("Daily armor/tears " + action + " frame " + i);
                if (action == TetoAction.CONSOLE_HUG && i >= 22 * 4 && i <= 90 * 4
                        && (m.leftArm.pitch > -1.2F || m.rightArm.pitch > -1.4F || m.getRootPart().originZ > -10))
                    throw new AssertionError("Support released early: " + i);
                if (i != 2 * s.duration) continue;
                if (action == TetoAction.SCARED && (m.leftArm.pitch > -1.7F || m.rightArm.pitch > -1.8F
                        || m.leftArm.yaw < .38F || m.rightArm.yaw > -.4F)) throw new AssertionError("Hands away from lips");
                if (action == TetoAction.LISTEN_CLOSE && m.getRootPart().pitch < .13F) throw new AssertionError("No listening lean");
                if (action == TetoAction.GIVE_SPACE && m.getRootPart().originZ < 5) throw new AssertionError("No backward step");
            }
        }
        if (clips != 58 || !TetoAction.TRIM_TREE.isDailyGesture() || !TetoAction.NEW_YEAR_GIFT.isDailyGesture()
                || !TetoAction.LEND_COAT.isDailyGesture() || !TetoAction.RETURN_COAT.isDailyGesture())
            throw new AssertionError("Daily clips: " + clips);
        s.action = TetoAction.TOUCH_SHOULDER;
        s.actionProgress = s.action.contact();
        for (int side : new int[]{-1, 1}) {
            s.shoulderAngle = side * 1.37F;
            m.setAngles(s);
            var hand = side < 0 ? m.leftArm : m.rightArm;
            if (hand.pitch > -1.55F || hand.yaw * side < 1.1F) throw new AssertionError("Wrong shoulder " + side);
        }
        var faces = new HashSet<Identifier>();
        s.diaryBlush = true;
        for (int variant = 0; variant < 3; variant++) {
            s.pink = variant == 1;
            s.boosting = variant == 2;
            for (int eyes = 0; eyes < 3; eyes++) {
                s.eyelids = eyes;
                s.action = TetoAction.SCARED;
                var face = TetoEntityRenderer.faceTexture(s);
                s.action = TetoAction.TOUCH_SHOULDER;
                if (!face.getPath().endsWith("_scared.png") || !faces.add(face) || !face.equals(TetoEntityRenderer.faceTexture(s)))
                    throw new AssertionError("Scared face " + face);
                s.action = TetoAction.IDLE;
                if (face.equals(TetoEntityRenderer.faceTexture(s))) throw new AssertionError("Scared face leaked");
            }
        }
        if (Math.round(TetoAction.FISH_CAST.contact() * 30) != 14 || Math.round(TetoAction.FISH_REEL.contact() * 32) != 16
                || Math.round(TetoAction.PICNIC_KISS.contact() * 42) != 20 || Math.round(TetoAction.CONSOLE_HUG.contact() * 110) != 22)
            throw new AssertionError("Daily contact timing");
        for (var action : new TetoAction[]{TetoAction.FISH_CAST, TetoAction.FISH_WAIT, TetoAction.FISH_REEL, TetoAction.FISH_MISS,
                TetoAction.SHARE_MEAL, TetoAction.TEND_FLOWER}) {
            if (!TetoEntityRenderer.showsWorkItem(action, 64, 32)) throw new AssertionError("Item " + action);
        }
        if (TetoEntityRenderer.showsWorkItem(TetoAction.TAKE_FLOWERS, 42, 30)
                || !TetoEntityRenderer.showsWorkItem(TetoAction.TAKE_FLOWERS, 42, 29)
                || TetoEntityRenderer.showsWorkItem(TetoAction.SHARE_MEAL, 42, 20)
                || TetoEntityRenderer.showsWorkItem(TetoAction.IDLE, 0, 0)) throw new AssertionError("Item handoff");
    }

    private static boolean same(ModelPart m, ModelPart a) {
        return m.originX == a.originX && m.originY == a.originY && m.originZ == a.originZ
                && m.pitch == a.pitch && m.yaw == a.yaw && m.roll == a.roll
                && m.xScale == a.xScale && m.yScale == a.yScale && m.zScale == a.zScale;
    }

    private record Clip(TetoAction action, int ticks, int contact, int blink) {}

    private static void checkReconciliation(TetoEntityModel m, TetoArmorPoseModel armor) {
        var s = new TetoEntityRenderState();
        for (var clip : java.util.List.of(new Clip(TetoAction.OUTBURST, 38, 0, 6), new Clip(TetoAction.DOOR_WARNING, 32, 0, 8),
                new Clip(TetoAction.PUSH_BACK, 22, 8, 8), new Clip(TetoAction.BREAKDOWN, 64, 0, 30),
                new Clip(TetoAction.PANIC_PUSH, 18, 7, 7), new Clip(TetoAction.TAKE_FLOWERS, 42, 0, 27),
                new Clip(TetoAction.HAPPY_TEARS, 70, 0, 38), new Clip(TetoAction.MAKE_UP_HUG, 110, 22, 50),
                new Clip(TetoAction.MAKE_UP_KISS, 100, 20, 50), new Clip(TetoAction.REUNION_KISS, 104, 24, 65))) {
            s.action = clip.action();
            if (!s.action.isGesture() || Math.round(s.action.contact() * clip.ticks()) != clip.contact())
                throw new AssertionError("Timing " + s.action);
            for (int variant = 0; variant < 3; variant++) {
                s.pink = variant == 1;
                s.boosting = variant == 2;
                s.partnerDistance = variant == 0 ? 1.25F : variant == 1 ? .62F : 1.38F;
                float right = 0, left = 0, depth = 0, peak = 0, tearStart = 0;
                int peakFrame = -1;
                for (int frame = 0; frame <= 4 * clip.ticks(); frame++) {
                    s.actionProgress = frame / (4F * clip.ticks());
                    s.age = 22000 + frame * .25F;
                    s.eyelids = TetoBlink.frame(1, 0, false, false, s.action, s.actionProgress);
                    m.setAngles(s);
                    armor.setAngles(s);
                    if (!aligned(m, armor)) throw new AssertionError("Armor " + s.action + " frame " + frame);
                    if (frame == 4 * clip.blink() && s.eyelids == 0) throw new AssertionError("Eyelids " + s.action);
                    if (frame > 0 && (Math.abs(right - m.rightArm.pitch) > .2F || Math.abs(left - m.leftArm.pitch) > .2F
                            || Math.abs(depth - m.getRootPart().originZ) > .75F))
                        throw new AssertionError("Quarter-tick jump " + s.action + " frame " + frame);
                    right = m.rightArm.pitch;
                    left = m.leftArm.pitch;
                    depth = m.getRootPart().originZ;
                    if (s.action == TetoAction.PUSH_BACK || s.action == TetoAction.PANIC_PUSH) {
                        float reach = -m.rightArm.originZ - m.leftArm.originZ;
                        if (reach > peak) { peak = reach; peakFrame = frame; }
                        if (frame == clip.contact() * 4 && (reach < 3.5F || right > -1.4F || left > -1.4F || !m.mouth.visible))
                            throw new AssertionError("Push missed " + s.action);
                    }
                    if (s.action == TetoAction.HAPPY_TEARS) {
                        if (frame == 21 * 4) {
                            if (!m.leftTear.visible || !m.rightTear.visible) throw new AssertionError("Missing happy tears");
                            tearStart = m.leftTear.originY;
                        }
                        if (frame == 49 * 4 && (!m.leftTear.visible || m.leftTear.originY - tearStart < .4F))
                            throw new AssertionError("Stationary happy tear");
                    }
                    if ((s.action != TetoAction.HAPPY_TEARS || frame == 0 || frame == 4 * clip.ticks())
                            && (m.leftTear.visible || m.rightTear.visible)) throw new AssertionError("Tears " + s.action);
                    if ((s.action == TetoAction.MAKE_UP_KISS || s.action == TetoAction.MAKE_UP_HUG)
                            && frame >= 4 * clip.contact() && s.actionProgress <= .8F) {
                        boolean kiss = s.action == TetoAction.MAKE_UP_KISS;
                        float gap = s.partnerDistance + depth * TetoEntityRenderer.BASE_SCALE / 16;
                        if (Math.abs(gap - (kiss ? .692F : .59F)) > .015F || s.eyelids != 2 || right > -1.22F || left > -1.22F
                                || (kiss ? !m.mouth.visible || m.head.pitch > -.18F || Math.abs(m.head.roll) < .2F : m.head.yaw < .3F))
                            throw new AssertionError("Contact lost " + s.action + " frame " + frame + " gap " + gap);
                    }
                }
                if (peakFrame >= 0 && peakFrame != 4 * clip.contact()) throw new AssertionError("Push peak " + s.action);
            }
        }
        for (var tears : new TetoAction[]{TetoAction.CRY, TetoAction.HAPPY_TEARS}) {
            s.action = tears;
            s.actionProgress = .4F;
            s.boosting = false;
            m.setAngles(s);
            if (!m.leftTear.visible || !m.rightTear.visible) throw new AssertionError(tears);
            s.action = TetoAction.IDLE;
            m.setAngles(s);
            if (m.leftTear.visible || m.rightTear.visible) throw new AssertionError("Tears after cancelling " + tears);
        }
    }
}
