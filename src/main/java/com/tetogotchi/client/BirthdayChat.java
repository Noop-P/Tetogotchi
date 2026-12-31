package com.tetogotchi.client;

import com.tetogotchi.BirthdayConfig;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import java.time.DateTimeException;
import java.time.Month;
import java.time.MonthDay;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.regex.Pattern;

/** Only an explicit answer in the owner's private game is consumed locally. */
public final class BirthdayChat {
    private static final Pattern PREFIX=Pattern.compile("^(?:(?:тето|teto)[, ]+)?(?:мой день рождения|моя днюха|my birthday)(?: is)?[ :]+(.+)$");
    private static final Pattern NUMERIC=Pattern.compile("(\\d{1,2})[./-](\\d{1,2})");
    private static final Pattern WORDS=Pattern.compile("(\\d{1,2}) +(\\p{L}+)|(\\p{L}+) +(\\d{1,2})");
    private BirthdayChat() {}

    public static void register() {
        ClientPlayConnectionEvents.DISCONNECT.register((handler,client)->BirthdayConfig.prompt(false));
        ClientSendMessageEvents.ALLOW_CHAT.register(BirthdayChat::allow);
    }

    private static boolean local(MinecraftClient client) {
        var server=client.getServer();
        return client.world!=null && client.player!=null && server!=null && server.isSingleplayer() && !server.isRemote()
                && server.getHostProfile()!=null && server.getHostProfile().id().equals(client.player.getUuid());
    }

    private static void tell(MinecraftClient client,String key) {
        client.player.sendMessage(Text.translatable("chat.tetogotchi.format",Text.translatable("talk.tetogotchi.birthday_"+key)),false);
    }

    static boolean allow(String message) {
        var client=MinecraftClient.getInstance();
        if(!local(client) || message.length()>96) return true;
        String text=message.strip().toLowerCase(Locale.ROOT);
        var prefixed=PREFIX.matcher(text);
        boolean edit=prefixed.matches();
        if(edit) text=prefixed.group(1).strip();
        else if(!BirthdayConfig.awaitingReply()) return true;
        boolean skip=text.equals("пропустить") || text.equals("skip");
        MonthDay value=null;
        if(!skip) {
            try { value=parse(text); }
            catch(DateTimeException invalid) { tell(client,"invalid"); return false; }
            if(value==null) {
                if(!edit && !text.matches("\\d{1,2}[./-]\\d{1,2}[./-]\\d{2,4}|\\d{1,2} +\\p{L}+ +\\d{4}")) return true;
                tell(client,"invalid");
                return false;
            }
        }
        if(!BirthdayConfig.save(value)) tell(client,"error");
        else tell(client,skip?"skip":"saved");
        return false;
    }

    public static MonthDay parse(String text) {
        var n=NUMERIC.matcher(text);
        if(n.matches()) return MonthDay.of(Integer.parseInt(n.group(2)),Integer.parseInt(n.group(1)));
        var words=WORDS.matcher(text);
        if(!words.matches()) return null;
        boolean first=words.group(1)!=null;
        String name=words.group(first?2:3);
        for(var month:Month.values()) {
            if(!name.equals(month.getDisplayName(TextStyle.FULL,Locale.forLanguageTag("ru")))
                    && !name.equals(month.name().toLowerCase(Locale.ROOT))) continue;
            return MonthDay.of(month,Integer.parseInt(words.group(first?1:4)));
        }
        return null;
    }
}
