package com.tetogotchi.entity;

import com.tetogotchi.registry.TetoRecords;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.JukeboxBlockEntity;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Consent is scoped to one uninterrupted playback. A saved world never restores motion. */
final class TetoPairDance {
    private final TetoEntity teto;
    private String song="", ourSong="";
    private BlockPos record;
    private long began, end;
    private int token, expires, steps, period, turn;
    private double leadWeight, closeWeight;
    private Vec3d center, axis;
    private boolean closer, lead, kiss;
    private TetoAction style;

    TetoPairDance(TetoEntity teto) { this.teto=teto; }
    boolean busy() { return record!=null; }
    private boolean safe(ServerPlayerEntity owner) {
        return teto.progression.isMarried() && teto.sharedSafe(owner) && teto.canSee(owner)
                && teto.newYear.host(owner)
                && owner.isOnGround() && teto.isOnGround() && Math.abs(owner.getY()-teto.getY())<.12
                && !owner.isOnFire() && !teto.isOnFire() && !owner.isTouchingWater() && !teto.isTouchingWater()
                && !teto.isTired() && !teto.isWeakFromHunger() && owner.hurtTime==0 && teto.hurtTime==0
                && !teto.solitude.active() && !teto.bond.leaving() && !teto.journey.underway() && !teto.routine.busy()
                && !teto.kitchen.busy() && !teto.kitchen.waiting() && !teto.support.busy() && !teto.outing.busy();
    }
    private boolean floor(ServerPlayerEntity owner) {
        var world=owner.getEntityWorld();
        var area=new Box(center.x-1.35,center.y+.01,center.z-1.35,center.x+1.35,center.y+1.96,center.z+1.35);
        if (!world.getWorldBorder().contains(area) || !world.isSpaceEmpty(null,area)) return false;
        for (var feet:BlockPos.iterate(BlockPos.ofFloored(area.minX,area.minY,area.minZ),BlockPos.ofFloored(area.maxX,area.minY,area.maxZ))) {
            if (!world.isChunkLoaded(feet)) return false;
            var p=feet.down();
            var block=world.getBlockState(p);
            if (!block.isSideSolidFullSquare(world,p,Direction.UP) || block.isOf(Blocks.MAGMA_BLOCK)
                    || !world.isAir(feet) || !world.isAir(feet.up())) return false;
        }
        return world.getOtherEntities(teto,area,e->e!=owner && e.isAlive() && e.isPushable()).isEmpty();
    }
    private void say(ServerPlayerEntity owner,String key) {
        TetoDialogue.tell(owner,"pair_dance_"+key);
        teto.diary.exchange("dance","talk.tetogotchi.pair_dance_"+key);
    }

    void invite(ServerPlayerEntity owner,JukeboxBlockEntity box,boolean requested) {
        if (box==null || busy() || !safe(owner) || teto.isBusyWithAction() || teto.visualAction().isWork()
                || teto.dialogue.occupied() || teto.squaredDistanceTo(owner)>16) return;
        var manager=box.getManager();
        if (!manager.isPlaying() || manager.getSong()==null) return;
        var stack=box.getStack();
        String id=Registries.ITEM.getId(stack.getItem()).toString();
        if (TetoPastimes.reaction(stack,"").equals("disc_eerie")) return;
        boolean special=id.equals(ourSong);
        long time=Math.floorMod(owner.getEntityWorld().getTimeOfDay(),24000L);
        boolean holiday = teto.newYear.danceInvitation(owner);
        if (!requested && !holiday && teto.newYear.suppressRoutineDance(owner)) return;
        if (!requested && !holiday && !special && (teto.routine.celebrationDay() ? teto.getRandom().nextInt(4)==0
                : time<10500 || teto.getRandom().nextInt(4)!=0)) return;
        if (manager.getSong().getLengthInTicks()-manager.getTicksSinceSongStarted()<120) return;
        var track=TetoRecords.track(stack);
        int bpm=track==null?96:track.bpm();
        style=switch (id) {
            case "minecraft:music_disc_wait", "minecraft:music_disc_mall", "minecraft:music_disc_far" -> TetoAction.SLOW_SWAY;
            case "minecraft:music_disc_pigstep", "minecraft:music_disc_cat", "minecraft:music_disc_otherside" -> TetoAction.QUICK_STEP;
            default -> bpm>=120 ? TetoAction.QUICK_STEP : TetoAction.WALTZ;
        };
        period=Math.clamp(Math.round((style==TetoAction.WALTZ ? 7200F : 4800F)/bpm),24,88);
        record=box.getPos().toImmutable();
        song=id;
        began=owner.getEntityWorld().getTime()-manager.getTicksSinceSongStarted();
        end=began+manager.getSong().getLengthInTicks();
        token=1+teto.getRandom().nextInt(Integer.MAX_VALUE-1);
        expires=teto.age+400;
        if (holiday) teto.newYear.invited();
        String label=holiday?"year_dance":special?"pair_dance_again":"pair_dance_ask";
        owner.sendMessage(TetoDialogue.line(label).append(TetoDialogue.button(token,"pair_dance_yes",teto.getId()))
                .append(TetoDialogue.button(token,"pair_dance_no",teto.getId())),false);
        teto.diary.exchange("dance","talk.tetogotchi."+label,stack.getItem());
        teto.setVisualAction(TetoAction.INVITE_DANCE,54);
        teto.dialogue.pause();
    }
    boolean reply(ServerPlayerEntity owner,int id,String choice) {
        if (!busy() || token==0 || id!=token || teto.age>=expires || !safe(owner) || !sameSong(owner)) return false;
        if (choice.equals("pair_dance_no")) { cancel(); say(owner,"later"); return true; }
        if (!choice.equals("pair_dance_yes")) return false;
        center=owner.getEntityPos().lerp(teto.getEntityPos(),.5);
        axis=teto.getEntityPos().subtract(owner.getEntityPos()).multiply(1,0,1);
        if (axis.lengthSquared()<.36 || axis.lengthSquared()>4 || !floor(owner) || end-owner.getEntityWorld().getTime()<100) {
            cancel(); say(owner,"space"); return true;
        }
        axis=axis.normalize();
        token=0;
        steps=turn=0;
        leadWeight=closeWeight=0;
        closer=lead=false;
        kiss=style==TetoAction.WALTZ;
        teto.getNavigation().stop();
        teto.syncToOwner(owner);
        teto.setVisualAction(style,period);
        say(owner,"begin");
        return true;
    }
    boolean chat(ServerPlayerEntity owner,String text) {
        if (!busy() || !teto.isOwner(owner)) return false;
        if (token!=0) return switch (text) {
            case "да", "давай", "yes" -> reply(owner,token,"pair_dance_yes");
            case "нет", "потом", "later", "no" -> reply(owner,token,"pair_dance_no");
            default -> false;
        };
        switch(text) {
            case "поворот", "поднять руку", "turn" -> { if (turn==0) turn=period; }
            case "ближе", "closer" -> { if (style==TetoAction.SLOW_SWAY) closer=true; }
            case "я веду", "let me lead" -> lead=true;
            case "поцелуй в конце", "kiss at the end" -> kiss=true;
            case "без поцелуя", "не целуй", "не надо", "no kiss", "don't kiss me" -> kiss=false;
            default -> { return false; }
        }
        return true;
    }
    private boolean sameSong(ServerPlayerEntity owner) {
        var world=owner.getEntityWorld();
        return world.isChunkLoaded(record) && record.isWithinDistance(owner.getEntityPos(),10)
                && world.getBlockEntity(record) instanceof JukeboxBlockEntity box && box.getManager().isPlaying()
                && song.equals(Registries.ITEM.getId(box.getStack().getItem()).toString())
                && Math.abs(world.getTime()-box.getManager().getTicksSinceSongStarted()-began)<=2;
    }
    private static Vec3d step(Vec3d from,Vec3d target) {
        Vec3d delta=target.subtract(from).multiply(1,0,1);
        return delta.multiply(Math.min(.37,.092/Math.max(.001,delta.length())));
    }
    void tick(ServerPlayerEntity owner) {
        if (!safe(owner) || !sameSong(owner) || token!=0 && teto.age>=expires) { cancel(); return; }
        teto.getLookControl().lookAt(owner,35,25);
        if (token!=0) return;
        if (teto.visualAction()!=style && teto.visualAction()!=TetoAction.UNDERARM_TURN) { cancel(); return; }
        var input=owner.getPlayerInput();
        if (input.forward() || input.backward() || input.left() || input.right() || input.jump()
                || owner.squaredDistanceTo(center)>1.5 || teto.squaredDistanceTo(center)>1.5 || !floor(owner)) {
            cancel(); say(owner,"stop"); return;
        }
        if (owner.getEntityWorld().getTime()>=end) {
            boolean first=ourSong.isEmpty() && steps>=80;
            if (first) ourSong=song;
            cancel();
            if (steps>=80) {
                teto.newYear.danced(owner, true);
                say(owner,first?"first":"finish");
                if (!kiss || !teto.romance.afterDance(owner)) teto.setVisualAction(TetoAction.DANCE_BOW,48);
            }
            return;
        }
        double remaining=end-owner.getEntityWorld().getTime();
        double settle=kiss?Math.clamp(1-remaining/32,0,1):0;
        double beat=2*Math.PI*(steps-16*settle*settle)/period;
        double angle=style==TetoAction.SLOW_SWAY ? .23*Math.sin(beat) : beat*(style==TetoAction.WALTZ?.5:.25);
        if (lead) leadWeight=Math.min(1,leadWeight+.065);
        if (closer) closeWeight=Math.min(1,closeWeight+.055);
        angle+=Math.sin(beat)*.45*leadWeight;
        double radius=style==TetoAction.QUICK_STEP?.64+.09*Math.sin(beat*2):.54-.16*closeWeight;
        radius+=(.41-radius)*settle*settle*(3-2*settle);
        var arm=axis.rotateY((float)angle).multiply(radius);
        Vec3d a=step(owner.getEntityPos(),center.subtract(arm));
        Vec3d b=step(teto.getEntityPos(),center.add(arm));
        owner.setVelocity(a.x,owner.getVelocity().y,a.z);
        owner.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(owner));
        teto.setVelocity(b.x,teto.getVelocity().y,b.z);
        teto.velocityDirty=true;
        teto.romance.faceHugPartner(owner);
        if (turn==period) teto.setVisualAction(TetoAction.UNDERARM_TURN,period);
        if (turn>0) turn--;
        else if (teto.actionTicks()==0) teto.setVisualAction(style,period);
        steps++;
    }
    void cancel() {
        if (!busy()) return;
        if (teto.visualAction()==style || teto.visualAction()==TetoAction.INVITE_DANCE
                || teto.visualAction()==TetoAction.UNDERARM_TURN) teto.clearVisualAction();
        token=0;
        record=null;
    }
    void write(WriteView view) { if (!ourSong.isEmpty()) view.putString("OurSong",ourSong); }
    void read(ReadView view) {
        cancel();
        var id=Identifier.tryParse(view.getString("OurSong",""));
        ourSong=id!=null && Registries.ITEM.containsId(id) ? id.toString() : "";
    }
}
