package com.tetogotchi.client;

import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.entity.WinterGames;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

/** Local movement uses the same input, collision and movement packets as ordinary walking. */
public final class SkateControls {
    private static KeyBinding left,right,spin;
    private static ClientPlayerEntity skater;
    private static int trick,elapsed,duration;
    private static Vec3d entry=Vec3d.ZERO;
    private SkateControls() {}

    static void register(KeyBinding.Category category) {
        left=bind("left",GLFW.GLFW_KEY_KP_4,category);
        spin=bind("spin",GLFW.GLFW_KEY_KP_5,category);
        right=bind("right",GLFW.GLFW_KEY_KP_6,category);
        ClientTickEvents.END_CLIENT_TICK.register(SkateControls::tick);
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler,client)->reset());
    }

    private static KeyBinding bind(String name,int key,KeyBinding.Category category) {
        return KeyBindingHelper.registerKeyBinding(new KeyBinding("key.tetogotchi.skate_"+name,InputUtil.Type.KEYSYM,key,category));
    }

    private static void reset() { skater=null; trick=elapsed=duration=0; entry=Vec3d.ZERO; }
    private static boolean pressed(KeyBinding key) {
        boolean down=false;
        while(key.wasPressed()) down=true;
        return down;
    }
    public static boolean gliding() { return skater!=null && (trick!=0 || skater.getVelocity().horizontalLengthSquared()>.003); }
    public static float spin(float delta) {
        return trick==2 ? 360*ease((elapsed-1+delta)/duration) : 0;
    }
    private static float ease(float progress) {
        float t=Math.clamp(progress,0F,1F);
        return t*t*(3-2*t);
    }

    private static void tick(MinecraftClient client) {
        boolean l=pressed(left),s=pressed(spin),r=pressed(right);
        var p=client.player;
        if(p==null || client.world==null || client.currentScreen!=null || client.isPaused() || p.hurtTime>0
                || !WinterGames.wearingSkates(p) || client.world.getEntityById(ClientTetoState.companionEntityId()) instanceof TetoEntity pet
                && pet.isOwner(p) && (WinterGames.paired(pet) || WinterGames.snowballFight(pet))) { reset(); return; }
        if(skater!=p) { reset(); skater=p; }
        var input=p.input.playerInput;
        var v=p.getVelocity().multiply(1,0,1);
        if(elapsed>=duration) trick=0;
        if(input.sneak() || p.horizontalCollision) {
            trick=0;
            v=v.multiply(input.sneak()?.48:.78);
        } else {
            if(trick==0 && (s || l!=r) && v.horizontalLengthSquared()>.008) {
                trick=s?2:l?-1:1;
                if (s) TetogotchiKeybinds.sendCompanionAction(client,com.tetogotchi.network.TetoActionPayload.Action.SKATE_SPIN);
                duration=s?22:12;
                elapsed=0;
                entry=v;
            }
            if(trick!=0) {
                float from=ease((float)elapsed/duration), to=ease((float)++elapsed/duration);
                if(trick==2) v=entry.multiply(1-.62*to);
                else {
                    p.setYaw(p.getYaw()+trick*180*(to-from));
                    v=entry.rotateY((float)(-trick*Math.PI*to)).multiply(1-.14*to);
                }
            } else {
                var forward=Vec3d.fromPolar(0,p.getYaw());
                var lateral=new Vec3d(forward.z,0,-forward.x);
                var wish=forward.multiply((input.forward()?1:0)-(input.backward()?1:0))
                        .add(lateral.multiply((input.left()?1:0)-(input.right()?1:0))).normalize();
                // Compensate for vanilla drag on ice, retaining momentum when the keys are released.
                v=v.multiply(1.065).add(wish.multiply(.044));
            }
        }
        double speed=v.horizontalLength();
        if(speed<.007) v=Vec3d.ZERO;
        else if(speed>.48) v=v.multiply(.48/speed);
        p.setVelocity(v.x,p.getVelocity().y,v.z);
    }
}
