package com.tetogotchi.entity;

import com.tetogotchi.progression.ProgressNode;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.TetogotchiData;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.message.SignedMessage;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.registry.DynamicRegistryManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.storage.NbtReadView;
import net.minecraft.storage.NbtWriteView;
import net.minecraft.text.Text;
import net.minecraft.util.ErrorReporter;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.GlobalPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/** Real owner chat, item interaction and personal NBT, with an independently advancing world clock. */
public final class MemoryCheck {
    private static <T> T allocate(Class<T> type) throws ReflectiveOperationException {
        var unsafe = Class.forName("sun.misc.Unsafe");
        var field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), type));
    }

    private static final class Level extends ServerWorld {
        @Override public net.minecraft.registry.RegistryKey<net.minecraft.world.World> getRegistryKey() { return net.minecraft.world.World.OVERWORLD; }
        Level() { super(null, null, null, null, null, null, false, 0, List.of(), false, null); }
        long time;
        Companion current;
        @Override public long getTime() { return time; }
        @Override public long getTimeOfDay() { return time; }
        @Override public <T extends Entity> List<T> getEntitiesByClass(Class<T> type, Box box, Predicate<? super T> filter) {
            return type.isInstance(current) && filter.test(type.cast(current)) ? List.of(type.cast(current)) : List.of();
        }
        @Override public <T extends ParticleEffect> int spawnParticles(T effect, double x, double y, double z,
                int count, double dx, double dy, double dz, double speed) { return count; }
    }

    private static final class Owner extends ServerPlayerEntity {
        @Override public boolean isOnFire() { return false; }

        Owner() { super(null, null, null, null); }
        Level level;
        Text reply;
        ItemStack held;
        @Override public ServerWorld getEntityWorld() { return level; }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSpectator() { return false; }
        @Override public boolean isCreative() { return false; }
        @Override public boolean isSleeping() { return false; }
        @Override public boolean isSneaking() { return false; }
        @Override public ItemStack getStackInHand(Hand hand) { return held; }
        @Override public void sendMessage(Text text, boolean overlay) { if (!overlay) reply = text; }

        void chat(String line) {
            reply = null;
            ServerMessageEvents.CHAT_MESSAGE.invoker().onChatMessage(SignedMessage.ofUnsigned(line), this, null);
        }

        void ask(String line, String key) {
            level.current.age += 80; // Reply cooldown is independent of the world clock under test.
            chat(line);
            expect(reply != null && reply.toString().contains("chat.tetogotchi." + key), line + " -> " + reply);
        }
    }

    private static final class Companion extends TetoEntity {
        @Override public boolean canSee(net.minecraft.entity.Entity other) { return true; }
        @Override public boolean isOnFire() { return false; }

        final Owner owner;
        Companion(Owner owner) {
            super(EntityType.WOLF, null);
            this.owner = owner;
            owner.level.current = this;
            setWorld(owner.level);
            setOwnerUuid(owner.getUuid());
            setSilent(true);
        }
        @Override public LivingEntity getOwner() { return owner; }
        @Override public boolean isOwner(LivingEntity player) { return player == owner; }
        @Override public boolean buildingPen() { return false; }
        @Override public void sayChat(String key, Object... args) { }
        @Override public List<ProgressNode> refreshProgressTree() { return List.of(); }

        NbtCompound save() {
            var out = NbtWriteView.create(ErrorReporter.EMPTY);
            writeRespawnData(out);
            return out.getNbt();
        }

        void load(NbtCompound saved) {
            readRespawnData(NbtReadView.create(ErrorReporter.EMPTY, DynamicRegistryManager.EMPTY, saved));
        }
    }

    private static void expect(boolean ok, String why) {
        if (!ok) throw new AssertionError("Memory: " + why);
    }

    public static void run() throws Exception {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        var owner = allocate(Owner.class);
        var level = owner.level = allocate(Level.class);
        level.time = 3_000_000_000L;
        var pos = Entity.class.getDeclaredField("pos");
        pos.setAccessible(true);
        pos.set(owner, Vec3d.ZERO);
        owner.setUuid(UUID.randomUUID());
        owner.setBoundingBox(new Box(0, 0, 0, 1, 2, 1));
        // As in DiaryClickCheck, Bootstrap has not loaded a world's item tags.
        for (var item : List.of(Items.COOKIE, Items.CARROT, Items.BAKED_POTATO)) {
            var entry = new ItemStack(item).getRegistryEntry();
            var tags = entry.getClass().getDeclaredField("tags");
            tags.setAccessible(true);
            if (tags.get(entry) == null) tags.set(entry, java.util.Set.of());
        }
        var teto = new Companion(owner);
        // AngerCheck may already have registered this listener in the same FabricProbe process.
        owner.chat("Тето, привет!");
        if (owner.reply == null) TetoAttention.registerChat();
        owner.chat("помнишь печенье?");
        expect(owner.reply == null, "unaddressed chat");
        owner.held = new ItemStack(Items.COOKIE);
        owner.held.set(DataComponentTypes.CUSTOM_NAME, Text.literal("PRIVATE_ITEM"));
        expect(teto.interactMob(owner, Hand.MAIN_HAND).isAccepted() && owner.held.isEmpty(), "single cookie");
        owner.ask("Тето, что я тебе подарил?", "memory_gift");
        expect(owner.reply.toString().contains("item.minecraft.cookie") && !owner.reply.toString().contains("PRIVATE_ITEM"), "cookie identity");
        owner.held = new ItemStack(Items.CARROT);
        expect(!teto.interactMob(owner, Hand.MAIN_HAND).isAccepted(), "cooldown");
        owner.ask("Teto, do you remember the carrot?", "memory_missing");
        teto.feedCooldown = 0;
        owner.held = new ItemStack(Items.BAKED_POTATO);
        expect(teto.interactMob(owner, Hand.MAIN_HAND).isAccepted(), "baked potato");
        owner.ask("Тето, чем я тебя угощал?", "memory_favorite");
        teto.progression().setSkillXp(SkillBranch.FRIENDSHIP, SkillBranch.FRIENDSHIP.xpForLevel(8));
        for (String key : List.of("garden", "mining", "pen", "animals", "hurt")) teto.attention.record(key);
        teto.clearMemory(); // A spontaneous remark must not consume the owner's recall history.
        owner.ask("Тето, помнишь печенье?", "memory_gift");
        expect(owner.reply.toString().contains("item.minecraft.cookie"), "older, specific gift");
        owner.ask("Teto, remember the garden?", "memory_garden");
        owner.ask("Тето, помнишь свадьбу?", "memory_unmarried");
        owner.ask("Тето, где наш дом?", "memory_no_home");
        owner.ask("Тето, помнишь PRIVATE_CHAT?", "memory_missing");
        teto.attention.received(Items.COOKED_BEEF);
        teto.attention.kissed(true);
        teto.attention.hugged();
        teto.attention.cooked();
        teto.attention.listened();
        teto.attention.played();
        var today = java.util.Arrays.asList(teto.save().getString("DiaryToday", "").split(","));
        expect(today.containsAll(List.of("date", "cooking", "music", "game")), "activity diary: " + today);
        teto.remember("trip");
        teto.remember("bashful");
        teto.remember("spoiled");
        teto.remember("heartbreak");
        owner.ask("Тето, что я тебе подарил?", "memory_gift");
        expect(owner.reply.toString().contains("item.minecraft.cooked_beef"), "last dish despite newer events");
        owner.ask("Тето, помнишь наш поцелуй?", "memory_kiss");
        owner.ask("Тето, помнишь объятия?", "memory_hug");
        owner.ask("Тето, помнишь музыку?", "memory_music");
        owner.ask("Тето, помнишь игру?", "memory_game");
        teto.remember("PRIVATE_EVENT");
        level.time += 12_000;
        var save = teto.save();
        expect(!save.toString().contains("PRIVATE_"), "chat, arbitrary keys or custom names in NBT");
        var home = GlobalPos.create(World.OVERWORLD, new BlockPos(-45, 72, 14));
        save.put("TetoHome", GlobalPos.CODEC.encodeStart(NbtOps.INSTANCE, home).getOrThrow());
        teto.progression().addUnlock(TetogotchiData.UNLOCK_WEDDING);
        var restored = new Companion(owner);
        restored.applyProgressionData(TetogotchiData.fromNbt(teto.progression().toNbt()));
        level.time += 11_999; // Unloaded chunk; the new entity's age starts at zero.
        restored.load(save);
        owner.ask("Тето, помнишь путешествие?", "memory_trip");
        owner.ask("Тето, помнишь, как смутилась?", "memory_bashful");
        owner.ask("Тето, помнишь промах?", "memory_spoiled");
        owner.ask("Тето, помнишь отказ от брака?", "memory_heartbreak");
        expect(restored.attention.canMention("trip"), "autonomous recall at 23999");
        owner.ask("Тето, помнишь свидание?", "memory_date");
        owner.ask("Тето, помнишь готовку?", "memory_cooking");
        owner.ask("Teto, remember the steak?", "memory_gift");
        expect(owner.reply.toString().contains("item.minecraft.cooked_beef"), "dish after reload");
        owner.ask("Teto, remember the cookie?", "memory_gift");
        expect(owner.reply.toString().contains("item.minecraft.cookie"), "gift at 23999");
        expect(restored.save().getInt("ExperienceLeft0", 0) == 1, "elapsed game time on reload");
        level.time++;
        expect(!restored.attention.canMention("trip"), "autonomous recall expired at 24000");
        owner.ask("Тето, помнишь путешествие?", "memory_missing");
        owner.ask("Тето, помнишь печенье?", "memory_missing");
        expect(!restored.attention.hasMemory() && !restored.save().contains("Experience0"), "expiry at 24000 before entity tick");
        restored.load(save);
        expect(!restored.attention.hasMemory(), "reload resurrected old experiences");
        owner.ask("Тето, мы женаты?", "memory_married");
        owner.ask("Teto, do you remember our wedding?", "memory_married");
        owner.ask("Тето, помнишь наш дом?", "memory_home");
        expect(owner.reply.toString().contains(home.pos().toShortString()), "home coordinates");
        var legacy = new NbtCompound();
        legacy.putString("Experience0", "PRIVATE_FORGED");
        legacy.putInt("ExperienceLeft0", 24_000);
        legacy.putString("Experience1", "garden");
        legacy.putInt("ExperienceLeft1", 2);
        legacy.putString("Experience2", "garden");
        legacy.putInt("ExperienceLeft2", 900);
        restored.load(legacy);
        owner.ask("Тето, помнишь грядки?", "memory_garden");
        expect(!restored.save().contains("Experience1"), "unknown or duplicate legacy key");
        level.time += 2;
        expect(!restored.attention.hasMemory(), "legacy expiry");
        System.out.println("MemoryCheck: owner chat, gifts, NBT, 23999/24000, permanent facts, legacy OK");
    }
}
