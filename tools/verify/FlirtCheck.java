package com.tetogotchi.entity;

import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import com.tetogotchi.progression.TetogotchiData;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageSources;
import net.minecraft.entity.damage.DamageType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.storage.NbtWriteView;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableTextContent;
import net.minecraft.util.ErrorReporter;
import net.minecraft.util.math.Vec3d;

import java.util.HashSet;
import java.util.List;

public final class FlirtCheck {
    private static final String PREFIX = "chat.tetogotchi.flirt.";

    private static void expect(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
        var unsafe = Class.forName("sun.misc.Unsafe");
        var field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), type));
    }

    private static final class Sources extends DamageSources {
        Sources() { super(null); }
        @Override public DamageSource mobAttack(LivingEntity attacker) {
            return new DamageSource(RegistryEntry.of(new DamageType("mob", 0.1F)), attacker);
        }
    }

    private static final class Level extends ServerWorld {
        Sources sources;
        Level() { super(null, null, null, null, null, null, false, 0, List.of(), false, null); }
        @Override public DamageSources getDamageSources() { return sources; }
    }

    private static final class Player extends ServerPlayerEntity {
        Level level;
        boolean creative, spectator;
        float health;
        int lines, hits;
        String key;
        Player() { super(null, null, null, null); }
        @Override public ServerWorld getEntityWorld() { return level; }
        @Override public boolean isAlive() { return health > 0; }
        @Override public boolean isSpectator() { return spectator; }
        @Override public boolean isOnFire() { return false; }
        @Override public boolean isInCreativeMode() { return creative; }
        @Override public boolean isSleeping() { return false; }
        @Override public float getHealth() { return health; }
        @Override public boolean damage(ServerWorld world, DamageSource source, float amount) {
            expect(!creative && !spectator && amount == 0.5F && health >= 2 && world == level
                    && source.getAttacker() instanceof Companion pet && pet.player == this
                    && pet.squaredDistanceTo(this) <= 4 && pet.canSee(this), "unsafe slap");
            hits++;
            return true;
        }
        @Override public void sendMessage(Text message, boolean overlay) {
            if (overlay || !(message.getContent() instanceof TranslatableTextContent format)
                    || !format.getKey().equals("chat.tetogotchi.format") || format.getArgs().length != 1
                    || !(format.getArgs()[0] instanceof Text inner)
                    || !(inner.getContent() instanceof TranslatableTextContent line)) throw new AssertionError(message);
            key = line.getKey();
            lines++;
        }
    }

    private static final class Companion extends TetoEntity {
        final Player player;
        final TetoFlirt subject = new TetoFlirt(this);
        boolean wall;

        Companion(Player player) {
            super(EntityType.WOLF, null);
            this.player = player;
            setWorld(player.level);
            setMode(TetoMode.STAY);
            setPosition(2, 0, 0);
        }
        @Override public boolean isOwner(LivingEntity other) { return other == player; }
        @Override public LivingEntity getOwner() { return player; }
        @Override public boolean canSee(Entity other) { return !wall; }
        @Override public boolean buildingPen() { return false; }
        @Override public void sayChat(String key, Object... args) { throw new AssertionError("public reply: " + key); }

        void levels(int friends, int hearts) {
            progression.setSkillXp(SkillBranch.FRIENDSHIP, SkillBranch.FRIENDSHIP.xpForLevel(friends));
            progression.setSkillXp(SkillBranch.ROMANCE, SkillBranch.ROMANCE.xpForLevel(hearts));
        }

        NbtCompound journal() {
            var out = NbtWriteView.create(ErrorReporter.EMPTY);
            diary.write(out);
            return out.getNbt();
        }

        void reply(String input, String topic, String intent) {
            int before = player.lines;
            if (input == null) subject.button(player);
            else expect(subject.chat(player, input), "missed: " + input);
            expect(player.lines == before + 1 && player.key.startsWith(PREFIX + topic), input + " -> " + player.key);
            NbtCompound data = journal();
            int last = data.getInt("DiaryExchanges", 0) - 1;
            expect(last >= 0 && data.getString("DiaryExchange" + last, "").contains(":" + intent + ":" + player.key + ":"),
                    "diary must contain the delivered reply: " + player.key);
            age += 80;
        }
    }

    private static Companion create(int friends, int hearts) throws ReflectiveOperationException {
        var player = allocate(Player.class);
        player.level = allocate(Level.class);
        player.level.sources = allocate(Sources.class);
        player.health = 20;
        var pos = Entity.class.getDeclaredField("pos");
        pos.setAccessible(true);
        pos.set(player, Vec3d.ZERO);
        var pet = new Companion(player);
        pet.levels(friends, hearts);
        if (hearts >= 0) pet.progression.addUnlock(TetogotchiData.UNLOCK_ROMANCE);
        return pet;
    }

    private static void access() throws Exception {
        var pet = create(10, -1);
        pet.levels(10, 10);
        var owner = pet.player;
        expect(!pet.subject.chat(owner, "я тебя люблю"), "locked romance");
        pet.subject.button(owner);
        pet.progression.addUnlock(TetogotchiData.UNLOCK_ROMANCE);
        pet.levels(10, 0);
        expect(!pet.subject.chat(owner, "i love you"), "untrained romance");
        pet.subject.button(owner);
        pet.levels(10, 1);
        for (String phrase : List.of("я тебя не люблю", "кажется я тебя люблю", "i love your house", "hug me", "kiss me"))
            expect(!pet.subject.chat(owner, phrase), "incidental chat: " + phrase);
        pet.restTicks = 40;
        pet.subject.button(owner);
        pet.restTicks = 0;
        pet.wall = true;
        pet.subject.chat(owner, "i love you");
        pet.wall = false;
        expect(owner.lines == 0 && pet.journal().getInt("DiaryExchanges", -1) == 0, "blocked replies");
        pet.reply(null, "flirt", "flirt");
        pet.age--;
        pet.subject.button(owner);
        expect(pet.subject.chat(owner, "люблю тебя"), "cooldown must consume recognized chat");
        expect(owner.lines == 1 && pet.journal().getInt("DiaryExchanges", 0) == 1, "shared cooldown");
        pet.age++;
        pet.reply("я тебя люблю", "love", "love");
        pet.reply("ты красивая", "beauty", "compliment");
        pet.reply("me or bread", "bread", "joke");
        pet.reply("пошути про любовь", "wit", "joke");
        pet.levels(10, 5);
        pet.reply(null, "wit", "flirt");
        pet.levels(10, 8);
        pet.reply("come closer", "close", "flirt");
        pet.levels(10, 9);
        pet.reply("шепни мне на ушко", "whisper", "flirt");
        pet.reply(null, "bold", "flirt");
        pet.sadness = 60;
        pet.reply(null, "quiet", "flirt");
    }

    private static void declarations() throws Exception {
        var pet = create(10, 1);
        String previous = "";
        for (int round = 0; round < 2; round++) {
            var seen = new HashSet<String>();
            for (int i = 0; i < 24; i++) {
                pet.reply(i % 2 == 0 ? "я тебя люблю" : "i love you", "love", "love");
                String key = pet.player.key;
                expect(!previous.equals(key) && seen.add(key), "repeated declaration: " + key);
                previous = key;
            }
        }
        expect(pet.progression.getXp(SkillBranch.ROMANCE) == SkillBranch.ROMANCE.xpForLevel(1)
                && pet.progression.getStat(StatType.ROMANCE_MOMENTS) == 0, "farmable rewards");
        for (int friends = 0; friends < 10; friends++) {
            pet.levels(friends, 10);
            pet.reply("я люблю тебя", "decline", "love");
            pet.reply("i love your smile", "decline", "compliment");
            pet.reply(null, "decline", "flirt");
        }
        expect(pet.player.hits == 0, "calm rejection");
    }

    private static void anger() throws Exception {
        var pet = create(1, 10);
        var owner = pet.player;
        pet.anger = TetoEntity.STRONG_ANGER - 1;
        pet.reply("я тебя люблю", "upset", "love");
        pet.anger++;
        var stranger = create(10, 10).player;
        stranger.level = owner.level;
        expect(!pet.subject.chat(stranger, "я тебя люблю"), "non-owner");
        pet.subject.button(stranger);
        expect(stranger.hits == 0 && stranger.lines == 0, "stranger received reply");
        owner.spectator = true;
        expect(!pet.subject.chat(owner, "i love you"), "spectator");
        owner.spectator = false;
        pet.wall = true;
        pet.subject.chat(owner, "я тебя люблю");
        pet.wall = false;
        owner.creative = true;
        pet.reply("я тебя люблю", "reject", "love");
        owner.creative = false;
        owner.health = 1.5F;
        pet.reply("я тебя люблю", "reject", "love");
        owner.health = 2;
        pet.setPosition(2.01, 0, 0);
        pet.reply("я тебя люблю", "reject", "love");
        pet.setPosition(2, 0, 0);
        pet.levels(2, 10);
        pet.reply("i love you", "upset", "love");
        pet.levels(0, 10);
        pet.reply(null, "upset", "flirt");
        expect(owner.hits == 0, "invalid slap");
        pet.reply("я тебя люблю", "reject", "love");
        expect(owner.hits == 0 && pet.visualAction() == TetoAction.SLAP, "missing wind-up");
        pet.age -= 80; // reply() normally skips the entire cooldown between independent lines.
        pet.age += 8;
        pet.tickOffendedAvoidance();
        expect(owner.hits == 1 && pet.offendedTicks > 0, "missing close-range response");
        pet.tickOffendedAvoidance();
        pet.age += 72;
        pet.clearVisualAction();
        pet.reply("i love you", "reject", "love");
        expect(owner.hits == 1, "multiple slaps per dispute");
    }

    public static void run() throws Exception {
        access();
        declarations();
        anger();
        System.out.println("FlirtCheck: access, friendship 0-10, 2x24 replies, diary, cooldown, safe slap OK");
    }
}
