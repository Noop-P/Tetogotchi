package com.tetogotchi.client.screen;

import com.tetogotchi.network.WordsPayload;
import com.tetogotchi.network.WordsPayload.Input;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.text.Text;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class WordsScreen extends TetoMenuScreen {
    private final WordsPayload prompt;
    private final List<Integer> order = new ArrayList<>(), chosen = new ArrayList<>();
    private boolean sent;
    private WordsScreen(WordsPayload prompt) {
        super(Text.translatable("screen.tetogotchi.words.title"));
        this.prompt = prompt;
        for (int i=0; i<WordsPayload.FRAGMENTS; i++) order.add(i);
        Collections.shuffle(order);
    }
    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(WordsPayload.ID, (p, ctx) -> {
            var mc = ctx.client();
            if (mc.currentScreen instanceof WordsScreen old && old.prompt.entityId() == p.entityId()) {
                if (p.question() == WordsPayload.Question.CLOSED) {
                    if (old.prompt.nonce() == p.nonce()) { old.sent = true; old.close(); }
                    return;
                }
                old.sent = true;
            } else if (p.question() == WordsPayload.Question.CLOSED) return;
            else if (mc.currentScreen != null && !(mc.currentScreen instanceof ChatScreen)) { pause(p); return; }
            mc.setScreen(new WordsScreen(p));
        });
    }
    private static void pause(WordsPayload p) {
        if (ClientPlayNetworking.canSend(Input.ID)) ClientPlayNetworking.send(new Input(p.entityId(),p.nonce(),p.question().step,-1,-1,-1));
    }
    @Override public boolean shouldPause() { return false; }
    @Override public void removed() {
        if (!sent && client.getNetworkHandler()!=null) pause(prompt);
        super.removed();
    }
    public WordsPayload prompt() { return prompt; }
    public int slot(int word) { return order.indexOf(word); }
    public int cellX(int i) { return width/2 + (i%3-1)*Math.min(125,(width-12)/3); }
    public int cellY(int i) { return height/2 - 28 + i/3*29; }
    public float uiScale() { return scale; }
    private int half() { return Math.min(125,(width-12)/3)/2-6; }
    private boolean hit(int x,int y,int i) { return Math.abs(x-cellX(i)) <= half() && Math.abs(y-cellY(i))<=11; }
    @Override public boolean mouseClicked(Click click,boolean doubled) {
        if (sent || click.button()!=0) return false;
        var pt=local(click);
        int x=(int)pt.x(), y=(int)pt.y();
        for (int i=0;i<6;i++) if (hit(x,y,i)) {
            Integer word=order.get(i);
            if (!chosen.remove(word) && chosen.size()<3) chosen.add(word);
            return true;
        }
        for (int i=0;i<chosen.size();i++) if (hit(x,y,i+6)) { chosen.remove(i); return true; }
        if (hit(x,y,10) && chosen.size()==3 && ClientPlayNetworking.canSend(Input.ID)) {
            sent=true;
            ClientPlayNetworking.send(new Input(prompt.entityId(),prompt.nonce(),prompt.question().step,chosen.get(0),chosen.get(1),chosen.get(2)));
            return true;
        }
        return false;
    }
    private void label(DrawContext d,Text t,int x,int y,int w,int color) {
        float size=Math.min(1f,(float)w/Math.max(1,textRenderer.getWidth(t)));
        var m=d.getMatrices(); m.pushMatrix(); m.translate((float)x,(float)y); m.scale(size,size);
        d.drawCenteredTextWithShadow(textRenderer,t,0,-4,color); m.popMatrix();
    }
    @Override protected void drawPanel(DrawContext d,int mx,int my,float delta) {
        int x=width/2,y=height/2,w=Math.min(width/2-2,192);
        d.fill(x-w,y-86,x+w,y+82,0xf51e192c);
        d.fill(x-w,y-86,x+w,y-84,0xffdeaf64);
        label(d,title.copy().append("  "+(prompt.question().step+1)+" / 3"),x,y-74,w*2-12,0xffffd482);
        label(d,Text.translatable("screen.tetogotchi.words."+prompt.question().key()),x,y-59,w*2-10,0xffffffff);
        label(d,Text.translatable("screen.tetogotchi.words."+(prompt.mistakeAt()==prompt.question().step?"retry":"guide")),x,y-46,w*2-8,0xffe0bcd5);
    }
    @Override protected void drawControls(DrawContext d,int mx,int my,float delta) {
        int h=half();
        for (int i=0;i<9;i++) {
            int id=i<6?order.get(i):i-6<chosen.size()?chosen.get(i-6):-1;
            int x=cellX(i),y=cellY(i);
            boolean selected=i<6 && chosen.contains(id);
            int color=hit(mx,my,i)?0xff74547d:selected?0xff312c41:0xff483952;
            d.fill(x-h,y-11,x+h,y+11,color);
            if (id>=0) label(d,Text.translatable("screen.tetogotchi.words."+prompt.question().key()+"."+id),x,y,2*h-4,id==prompt.hint()?0xffffcf62:selected?0xffaaa0b4:0xffffffff);
            if (i>6 && id>=0) {
                boolean ok=WordsPayload.joins(chosen.get(i-7),id);
                for(int k=cellX(i-1)+h;k<x-h;k+=ok?1:4) d.fill(k,y-1,k+2,y+1,ok?0xffffc346:0xffff5259);
            }
        }
        int x=cellX(10),y=cellY(10);
        d.fill(x-h,y-11,x+h,y+11,chosen.size()==3?(hit(mx,my,10)?0xffa46743:0xff864766):0xff3a3545);
        label(d,Text.translatable("screen.tetogotchi.words.say"),x,y,h*2-4,chosen.size()==3?0xffffffff:0xffb9adbf);
    }
}
