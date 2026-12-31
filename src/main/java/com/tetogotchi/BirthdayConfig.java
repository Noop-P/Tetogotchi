package com.tetogotchi;

import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.MonthDay;

/** The local calendar belongs to the server running this world (the PC in single player). */
public final class BirthdayConfig {
    private static volatile MonthDay date;
    private static volatile boolean pending;
    private static volatile boolean asked;
    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("tetogotchi-birthday.json"); }

    private BirthdayConfig() {}

    public static void load() {
        Path file = file();
        date=null;
        pending=true;
        asked=false;
        try {
            if (Files.notExists(file)) return;
            if (Files.size(file) > 4096) throw new IOException("Birthday file exceeds 4 KiB");
            String json=Files.readString(file);
            var object=JsonParser.parseString(json).getAsJsonObject();
            if (object.has("skipped") && object.get("skipped").getAsBoolean()) { pending=false; return; }
            date=parse(json);
            // Older installations wrote January 11 automatically, even without a reply.
            pending=!object.has("confirmed") && date.equals(MonthDay.of(1,11));
            if (pending) date=null;
        } catch (IOException | RuntimeException invalid) {
            date = null;
            Tetogotchi.LOGGER.error("Could not load {} (birthday must be MM-DD). Please enter a date again.",file);
        }
    }

    static MonthDay parse(String json) {
        var value = JsonParser.parseString(json).getAsJsonObject().getAsJsonPrimitive("birthday");
        if (value == null || !value.isString() || !value.getAsString().matches("[0-9]{2}-[0-9]{2}"))
            throw new IllegalArgumentException("Missing birthday in MM-DD format");
        return MonthDay.parse("--" + value.getAsString());
    }

    public static boolean pending() { return pending; }
    public static boolean awaitingReply() { return asked && pending; }
    public static void prompt(boolean open) { asked=open; }

    public static boolean save(MonthDay value) {
        var file=file();
        var temp=file.resolveSibling(file.getFileName()+".tmp");
        try {
            Files.createDirectories(file.getParent());
            var obj=new com.google.gson.JsonObject();
            if(value==null) obj.addProperty("skipped",true);
            else {
                obj.addProperty("birthday",value.toString().substring(2));
                obj.addProperty("confirmed",true);
            }
            Files.writeString(temp,obj+"\n");
            try { Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch(java.nio.file.AtomicMoveNotSupportedException unsupported) { Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING); }
            date=value;
            pending=false;
            asked=false;
            return true;
        } catch(IOException | SecurityException error) {
            Tetogotchi.LOGGER.error("Could not save birthday file {}",file,error);
            return false;
        }
    }

    public static boolean matches(LocalDate today) { return MonthDay.from(today).equals(date); }
}
