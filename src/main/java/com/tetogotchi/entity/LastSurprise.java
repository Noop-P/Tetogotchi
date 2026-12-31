package com.tetogotchi.entity;

import com.tetogotchi.WinterCalendar;
import com.tetogotchi.registry.SurpriseTree;
import com.tetogotchi.registry.TetoSound;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.WrittenBookContentComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.map.MapState;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.RawFilteredPair;
import net.minecraft.text.Text;
import net.minecraft.world.World;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A one-off make-up celebration. Only committed milestones survive interruption. */
public final class LastSurprise {
    static final int UNLOCKED=1, LETTER=2, TREE=3, SHOW=4, DANCE=5, PHOTO=6;
    private final TetoEntity pet;
    private UUID participant;
    private int elapsed;
    private boolean display,dancing,full;
    private int offer,offeredStage;
    private long expires;

    LastSurprise(TetoEntity pet) { this.pet=pet; }
    static boolean eligible(LocalDate date) {
        return date.getYear()==2027 && date.getMonthValue()==1 && date.getDayOfMonth()<=20;
    }
    static void unlock(ServerPlayerEntity owner,TetoRegistryState registry,TetoRegistryState.CompanionRecord record) {
        var server=owner.getEntityWorld().getServer();
        if(record.surprise!=0 || !record.owner.equals(owner.getUuid()) || server.isDedicated() || server.isRemote()
                || server.getHostProfile()==null || !server.getHostProfile().id().equals(owner.getUuid())
                || !eligible(WinterCalendar.now().toLocalDate())) return;
        record.surprise=UNLOCKED;
        registry.markDirty();
    }
    private static int stage(ServerPlayerEntity player) {
        var record=TetoRegistryState.get(player.getEntityWorld().getServer()).record(player.getUuid());
        return record==null?0:record.surprise;
    }
    private static void advance(ServerPlayerEntity player,int next) {
        var registry=TetoRegistryState.get(player.getEntityWorld().getServer());
        var record=registry.record(player.getUuid());
        if(record!=null && record.surprise==next-1) { record.surprise=next; registry.markDirty(); }
    }
    private static ItemStack letter() {
        var book=new ItemStack(Items.WRITTEN_BOOK);
        List<RawFilteredPair<Text>> pages=List.of(RawFilteredPair.of(Text.translatable("book.tetogotchi.surprise_apology")),
                RawFilteredPair.of(Text.translatable("book.tetogotchi.surprise_evening")));
        book.set(DataComponentTypes.WRITTEN_BOOK_CONTENT,new WrittenBookContentComponent(RawFilteredPair.of("Last Surprise!"),"Tetogotchi",2,pages,true));
        return book;
    }
    private void deliver(ServerPlayerEntity owner,int stage) {
        if(stage==UNLOCKED && TetoInventory.giveOne(owner,letter())) { advance(owner,LETTER); stage=LETTER; }
        if(stage==LETTER && TetoInventory.giveOne(owner,new ItemStack(SurpriseTree.ITEM))) {
            advance(owner,TREE);
            pet.diary.exchange("new_year","talk.tetogotchi.surprise_tree",SurpriseTree.ITEM);
            ask(owner,TREE);
            full=false;
        } else if(!full) { TetoDialogue.tell(owner,"surprise_full"); full=true; }
    }

    boolean busy() { return participant!=null; }
    boolean waiting() { return offer!=0; }
    private static long time(ServerPlayerEntity owner) { return owner.getEntityWorld().getTime(); }
    private void remind(ServerPlayerEntity owner,long at) {
        var registry=TetoRegistryState.get(owner.getEntityWorld().getServer());
        var record=registry.record(owner.getUuid());
        if(record!=null) { record.surpriseReminder=at; registry.markDirty(); }
    }
    private void ask(ServerPlayerEntity owner,int current) {
        offeredStage=current;
        offer=pet.getRandom().nextInt(Integer.MAX_VALUE-1)+1;
        expires=time(owner)+600;
        var line=TetoDialogue.line(current==DANCE?"surprise_photo":current==SHOW?"surprise_retry":"surprise_tree");
        for(String key:new String[]{current==DANCE?"surprise_snap":current==SHOW?"surprise_steps":"surprise_yes","surprise_later","surprise_no"})
            line.append(TetoDialogue.button(offer,key,pet.getId()));
        owner.sendMessage(line,false);
        remind(owner,time(owner)+24000);
        pet.dialogue.pause();
    }
    boolean shortAnswer(ServerPlayerEntity owner,String answer) {
        return reply(owner,offer,switch(answer) {
            case "yes" -> offeredStage==DANCE?"surprise_snap":offeredStage==SHOW?"surprise_steps":"surprise_yes";
            case "later" -> "surprise_later";
            default -> "surprise_no";
        });
    }
    boolean reply(ServerPlayerEntity owner,int token,String answer) {
        if(token==0 || token!=offer || !pet.newYear.host(owner) || time(owner)>=expires || stage(owner)!=offeredStage) return false;
        boolean later=answer.equals("surprise_later"), no=answer.equals("surprise_no");
        if(!later && !no && !answer.equals(offeredStage==DANCE?"surprise_snap":offeredStage==SHOW?"surprise_steps":"surprise_yes")) return false;
        offer=0;
        if(later || no) {
            remind(owner,no?Long.MAX_VALUE:time(owner)+1200);
            TetoDialogue.tell(owner,no?"surprise_ok":"surprise_wait");
            return true;
        }
        remind(owner,time(owner)+1200);
        if(offeredStage!=DANCE) return chat(owner,"last surprise");
        if(!photoReady(owner,pet)) { TetoDialogue.tell(owner,"surprise_closer"); remind(owner,time(owner)+80); return true; }
        com.tetogotchi.network.SceneCue.send(owner,pet.getId(),com.tetogotchi.network.SceneCue.PHOTO,30);
        return true;
    }
    private boolean ready(ServerPlayerEntity owner) {
        return pet.newYear.host(owner) && owner.getEntityWorld().getRegistryKey()==World.OVERWORLD && pet.routine.safe(owner)
                && pet.squaredDistanceTo(owner)<36 && pet.isOnGround() && owner.isOnGround() && !pet.isTired() && !pet.isWeakFromHunger()
                && !pet.wantsSpace() && !pet.dialogue.occupied() && !pet.outing.busy() && !pet.support.busy() && !pet.aid.busy();
    }
    boolean chat(ServerPlayerEntity owner,String text) {
        if(!pet.isOwner(owner)) return false;
        if(busy() && (text.equals("стоп") || text.equals("stop") || text.equals("отмена"))) { cancel(); return true; }
        if(!text.equals("второй новый год") && !text.equals("last surprise") && !text.equals("second new year")
                && !text.equals("отметим еще раз") && !text.equals("встретим новый год еще раз")) return false;
        int current=stage(owner);
        if(current==0 || !pet.newYear.host(owner)) return false;
        offer=0;
        if(current==PHOTO) { TetoDialogue.tell(owner,"surprise_done"); return true; }
        if(current==DANCE) { ask(owner,DANCE); return true; }
        if(busy() || !ready(owner) || pet.isBusyWithAction() || pet.visualAction().isWork()) {
            TetoDialogue.tell(owner,"snow_busy"); return true;
        }
        if(current<TREE) { deliver(owner,current); return true; }
        if(current==SHOW) { dance(owner); return true; }
        if(!pet.fireworks.canOffer(owner)) { TetoDialogue.tell(owner,"fireworks_space"); return true; }
        participant=owner.getUuid();
        elapsed=0;
        pet.dialogue.pause();
        return true;
    }
    void cancel() {
        offer=0;
        if(display) pet.fireworks.cancel();
        if(dancing && pet.pastimes.busy()) pet.pastimes.cancel();
        display=dancing=false;
        participant=null;
    }
    boolean launched(ServerPlayerEntity owner) {
        if(!display || !owner.getUuid().equals(participant)) return false;
        advance(owner,SHOW);
        return true;
    }
    private void dance(ServerPlayerEntity owner) {
        participant=null;
        display=false;
        pet.pastimes.startDance(owner);
        if(pet.visualAction()==TetoAction.DANCE && pet.pastimes.busy()) {
            participant=owner.getUuid();
            dancing=true;
        } else ask(owner,SHOW);
    }
    boolean danced(ServerPlayerEntity owner) {
        if(!dancing || !owner.getUuid().equals(participant) || stage(owner)!=SHOW) return false;
        advance(owner,DANCE);
        dancing=false;
        participant=null;
        ask(owner,DANCE);
        pet.diary.exchange("new_year","talk.tetogotchi.surprise_photo");
        return true;
    }
    void tick(ServerPlayerEntity owner) {
        if(!busy()) {
            if(waiting() && (time(owner)>=expires || !pet.newYear.host(owner) || owner.squaredDistanceTo(pet)>100)) offer=0;
            if(pet.age%100!=0 || !pet.newYear.host(owner)) return;
            var registry=TetoRegistryState.get(owner.getEntityWorld().getServer());
            var record=registry.record(owner.getUuid());
            if(record==null) return;
            unlock(owner,registry,record);
            if(record.surprise>=UNLOCKED && record.surprise<PHOTO && !pet.isBusyWithAction() && !pet.visualAction().isWork() && ready(owner)) {
                if(record.surprise<TREE) deliver(owner,record.surprise);
                else if(time(owner)>=record.surpriseReminder) ask(owner,record.surprise);
            }
            return;
        }
        if(!owner.getUuid().equals(participant) || !pet.newYear.host(owner)) { cancel(); return; }
        if(dancing) {
            if(!pet.pastimes.busy()) { cancel(); remind(owner,time(owner)+100); }
            return;
        }
        if(!ready(owner)) { cancel(); return; }
        pet.getNavigation().stop();
        if(display && !pet.fireworks.active()) {
            if(stage(owner)!=SHOW) { cancel(); TetoDialogue.tell(owner,"fireworks_space"); }
            else if(pet.visualAction()!=TetoAction.LIGHT_FIREWORKS) dance(owner);
            return;
        }
        if(elapsed==200-TetoFireworks.LIFT_OFF) {
            participant=null;
            if(!pet.fireworks.surprise(owner)) { TetoDialogue.tell(owner,"fireworks_space"); return; }
            participant=owner.getUuid();
            display=true;
        }
        if(elapsed<=200 && elapsed%20==0) {
            int n=10-elapsed/20;
            var cue=TetoSound.countdown(n,owner.getClientOptions().language());
            pet.playSound(cue.event.value(),cue.gain,1);
            owner.sendMessage(n==0?Text.translatable("subtitles.tetogotchi.new_year"):Text.literal(Integer.toString(n)),true);
        }
        elapsed++;
    }

    public static boolean photoReady(ServerPlayerEntity owner,TetoEntity pet) {
        return pet.newYear.host(owner) && stage(owner)==DANCE && pet.squaredDistanceTo(owner)<=9 && pet.canSee(owner)
                && !pet.wantsSpace() && !pet.isOffended() && pet.isAlive() && !pet.isSleeping() && !pet.isLeaving();
    }
    public static void photo(ServerPlayerEntity owner,TetoEntity pet,byte[] pixels) {
        if(!photoReady(owner,pet) || pixels.length!=128*128) return;
        if(owner.getInventory().getEmptySlot()<0) { TetoDialogue.tell(owner,"surprise_full"); return; }
        var world=owner.getEntityWorld();
        var page=MapState.of((byte)0,true,world.getRegistryKey());
        for(int i=0;i<pixels.length;i++) page.setColor(i%128,i/128,pixels[i]);
        var id=world.increaseAndGetMapId();
        var item=new ItemStack(Items.FILLED_MAP);
        item.set(DataComponentTypes.MAP_ID,id);
        item.set(DataComponentTypes.CUSTOM_NAME,Text.translatable("item.tetogotchi.surprise_photo"));
        if(!TetoInventory.giveOne(owner,item)) { TetoDialogue.tell(owner,"surprise_full"); return; }
        world.putMapState(id,page);
        advance(owner,PHOTO);
        TetoDialogue.tell(owner,"surprise_done");
        pet.diary.exchange("new_year","talk.tetogotchi.surprise_done",Items.FILLED_MAP);
    }
}
