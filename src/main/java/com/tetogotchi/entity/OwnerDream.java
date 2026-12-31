package com.tetogotchi.entity;

import com.tetogotchi.TetogotchiConfig;
import com.tetogotchi.progression.SkillBranch;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.function.Consumer;

/** The integrated client receives an immutable scene, never a world or inventory to edit. */
public final class OwnerDream {
    public record Scene(int story, int days, boolean married, int noticeSeconds) {}
    public interface Presenter {
        void open(MinecraftServer server, Scene scene, Consumer<Boolean> finish);
    }
    private static volatile Presenter presenter;
    public static void register(Presenter value) { presenter = value; }

    private final TetoEntity teto;
    private int pending, conversation;
    private Scene active;

    OwnerDream(TetoEntity teto) { this.teto=teto; }

    boolean begin(ServerPlayerEntity player, int story) {
        var server=player.getEntityWorld().getServer();
        if (presenter==null || !TetogotchiConfig.get().ownerNightmares || server.isRemote() || !server.isSingleplayer()
                || !player.isSleeping() || !teto.isOwner(player)) return false;
        boolean close=player.squaredDistanceTo(teto)<=12.25 && teto.canSee(player);
        int friendship=teto.progression.getLevel(SkillBranch.FRIENDSHIP);
        Scene scene=new Scene(story,teto.daysTogether(),teto.progression.isMarried(),close ? 38-2*friendship : 0);
        active=scene;
        pending=100; // Only advances if the local client failed to pause the world.
        presenter.open(server,scene,noticed -> server.execute(() -> finish(player,scene,noticed)));
        return true;
    }

    boolean active() { return active!=null; }
    boolean listening() { return conversation>0; }
    void reset() { active=null; pending=conversation=0; }

    void tick(ServerPlayerEntity player) {
        if (conversation>0 && (--conversation==0 || !near(player) || player.isSleeping())) conversation=0;
        if (active!=null && (--pending<=0 || !player.isSleeping() || !player.isAlive()
                || player.getEntityWorld()!=teto.getEntityWorld())) reset();
    }

    private boolean near(ServerPlayerEntity player) {
        return teto.isOwner(player) && player.getEntityWorld()==teto.getEntityWorld() && player.isAlive()
                && teto.isAlive() && player.squaredDistanceTo(teto)<=16 && teto.canSee(player)
                && !teto.isFrightened() && !teto.isOffended() && teto.nearbyHostiles()==0;
    }

    private void finish(ServerPlayerEntity player, Scene scene, boolean noticed) {
        if (active!=scene) return;
        reset();
        if (!player.isAlive() || !player.isSleeping() || !teto.isOwner(player)) return;
        boolean helped=noticed && scene.noticeSeconds()>0 && near(player);
        player.wakeUp(false,true);
        if (!helped) return;
        if (teto.isSleeping()) {
            teto.rest.slept=0;
            teto.wakeUpFromBed();
        }
        conversation=600;
        teto.getLookControl().lookAt(player,35,25);
        teto.setVisualAction(TetoAction.TOUCH_SHOULDER,70);
        say(player,"wake");
    }

    private void say(ServerPlayerEntity player,String message) {
        TetoDialogue.tell(player,"owner_dream_"+message);
        teto.diary.exchange("owner_sleep","talk.tetogotchi.owner_dream_"+message);
        teto.dialogue.pause();
    }

    boolean chat(ServerPlayerEntity player,String text) {
        if (conversation<=0 || !near(player)) return false;
        String answer=switch (text) {
            case "мне приснился кошмар", "рассказать сон", "i had a nightmare" -> "listen";
            case "побудь рядом", "останься со мной", "stay with me" -> "stay";
            case "все хорошо", "все нормально", "i'm okay", "i'm fine" -> "okay";
            case "обними", "обними меня", "hug me" -> "hug";
            default -> null;
        };
        if (answer==null) return false;
        if (answer.equals("hug") && player.squaredDistanceTo(teto)>4) return false;
        conversation=0;
        teto.setVisualAction(switch (answer) {
            case "hug" -> TetoAction.CONSOLE_HUG;
            case "okay" -> TetoAction.RELIEVED;
            default -> TetoAction.LISTEN_CLOSE;
        },answer.equals("okay")?36:110);
        say(player,answer);
        return true;
    }
}
