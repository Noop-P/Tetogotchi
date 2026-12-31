package com.tetogotchi.entity;

import com.tetogotchi.compat.TetoCompat;
import com.tetogotchi.progression.SkillBranch;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.passive.BeeEntity;
import net.minecraft.entity.passive.CatEntity;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Chatter subsystem: distress lines, random ambient chatter and context-aware lines.
 * Server-side subsystem extracted from {@link TetoEntity}; all state lives on the entity.
 */
final class TetoChatter {
    private final TetoEntity teto;

    TetoChatter(TetoEntity teto) {
        this.teto = teto;
    }

    void requestDistressChat(String key) {
        if (teto.distressChatCooldown > 0) {
            return;
        }
        teto.distressChatCooldown = 240;
        teto.sayChat(key);
    }

    void tickChatter() {
        if (teto.dialogue.busy() || teto.isBusyWithAction() || teto.visualAction().isWork() || teto.weddingPending) return;
        if (teto.chatCooldown > 0) {
            teto.chatCooldown--;
            return;
        }
        teto.chatCooldown = 2400 + teto.getRandom().nextInt(2401);
        if (teto.isSleeping() || teto.frightened || teto.regroupTicks > 0 || teto.getTarget() != null
                || teto.hasPassengers() || !teto.isAlive() || teto.isResting() || teto.isOffended() || teto.isCalled()) {
            return;
        }
        LivingEntity owner = teto.getOwner();
        if (owner == null || owner.isSleeping() || owner.squaredDistanceTo(teto) > TetoEntity.CHAT_RADIUS * TetoEntity.CHAT_RADIUS) {
            return;
        }
        teto.dialogue.pause();
        if (teto.isDiabetic() && teto.getRandom().nextFloat() < 0.35F) {
            teto.sayRandom("diabetic_1", "diabetic_2", "diabetic_3");
            return;
        }
        if (teto.shyness >= 60 && teto.getRandom().nextFloat() < 0.35F) {
            teto.sayRandom("shy_1", "shy_2", "shy_3");
            return;
        }
        if (teto.sadness >= 55 && teto.sadness >= teto.joy && teto.getRandom().nextFloat() < 0.45F) {
            teto.sayRandom("mood_sad_1", "mood_sad_2");
            return;
        }
        if (teto.anger >= 55 && teto.getRandom().nextFloat() < 0.45F) {
            teto.sayRandom("mood_angry_1", "mood_angry_2");
            return;
        }
        if (teto.joy >= 60 && teto.getRandom().nextFloat() < 0.35F) {
            teto.sayRandom("mood_happy_1", "mood_happy_2");
            return;
        }
        if (teto.dialogue.personal() && !teto.memory.isEmpty() && teto.getRandom().nextFloat() < 0.35F) {
            String memoryKey = "memory_" + teto.memory;
            teto.clearMemory();
            teto.sayChat(memoryKey);
            return;
        }
        if (owner instanceof ServerPlayerEntity player
                && teto.getRandom().nextInt(4) == 0 && teto.dialogue.tenderLine(player)) return;
        if (teto.tickContextChat(owner)) {
            return;
        }
        if (teto.getRandom().nextFloat() < 0.3F && teto.getEntityWorld() instanceof ServerWorld serverWorld) {
            if (serverWorld.isThundering()) {
                teto.sayChat(teto.anger >= 40 || teto.joy >= 60 ? "weather_thunder_brave" : "weather_thunder");
                return;
            }
            if (serverWorld.isRaining()) {
                if (teto.sadness >= 50 && teto.sadness >= teto.joy) {
                    teto.sayChat("weather_rain_sad");
                } else if (teto.progression.isRomanceUnlocked() && teto.joy >= 40) {
                    teto.sayChat("weather_rain_cozy");
                } else {
                    teto.sayChat("weather_rain");
                }
                return;
            }
            if (serverWorld.isDay()) {
                if (teto.joy >= 60) {
                    teto.sayChat("weather_sun_happy");
                } else {
                    teto.sayRandom("weather_sun", "weather_clear");
                }
            } else if (teto.progression.isRomanceUnlocked() && teto.shyness >= 35) {
                teto.sayChat("weather_night_shy");
            } else {
                teto.sayRandom("weather_night", "weather_stars");
            }
            return;
        }
        if (teto.progression.isRomanceUnlocked()) {
            boolean maxRomance = teto.progression.isMarried()
                    || teto.progression.getLevel(SkillBranch.ROMANCE) >= SkillBranch.MAX_LEVEL;
            if (maxRomance && teto.getRandom().nextFloat() < 0.6F) {
                teto.sayRandom("tease_1", "tease_2", "tease_3", "tease_4", "tease_5", "tease_6", "tease_7", "tease_8");
                return;
            }
            if (teto.getRandom().nextFloat() < 0.3F) {
                teto.sayRandom("pickup_1", "pickup_2", "pickup_3", "pickup_4", "pickup_5", "pickup_6");
                return;
            }
            teto.sayRandom("romance_1", "romance_2", "romance_3", "romance_4", "romance_5", "romance_6",
                    "romance_7", "romance_8", "romance_9", "romance_10", "romance_11", "romance_12",
                    "romance_13", "romance_14");
            return;
        }
        int roll = teto.getRandom().nextInt(100);
        if (roll < 18) {
            teto.sayRandom("hobby_1", "hobby_2", "hobby_3", "hobby_4", "hobby_5");
        } else if (roll < 32) {
            teto.sayRandom("food_1", "food_2", "food_3", "food_4", "food_5");
        } else if (roll < 52) {
            teto.sayRandom("joke_1", "joke_2", "joke_3", "joke_4", "joke_5", "joke_6");
        } else if (roll < 66) {
            teto.sayRandom("pickup_1", "pickup_2", "pickup_3", "pickup_4", "pickup_5", "pickup_6");
        } else {
            String key = teto.pickRandom("idle_1", "idle_2", "idle_3", "idle_4", "idle_5", "idle_6", "idle_7", "idle_8",
                    "idle_9", "idle_10", "idle_11", "idle_12", "idle_13", "idle_14", "idle_15", "idle_16");
            teto.sayChat(key);
            // "If you get lost, shout. I'll come running" is a real promise she keeps on the next Call.
            if ("idle_9".equals(key)) {
                teto.setPromise("call");
            }
        }
    }

    /** She reacts to what the owner is doing or holding, and to cute critters nearby. */
    boolean tickContextChat(LivingEntity owner) {
        if (!(teto.getEntityWorld() instanceof ServerWorld world)) {
            return false;
        }
        if (owner instanceof PlayerEntity player) {
            if (player.getHealth() < player.getMaxHealth() * 0.4F && teto.getRandom().nextFloat() < 0.5F) {
                teto.sayChat("notice_owner_hurt");
                return true;
            }
            if (teto.getRandom().nextFloat() < 0.35F) {
                ItemStack held = player.getStackInHand(Hand.MAIN_HAND);
                if (teto.weddingPending && TetoCompat.isWeddingRing(held)) {
                    teto.sayChat("notice_hold_ring");
                    return true;
                }
                if (teto.progression.isRomanceUnlocked() && held.isIn(ItemTags.FLOWERS) && teto.getRandom().nextFloat() < 0.6F) {
                    teto.sayChat("notice_hold_flower");
                    return true;
                }
                if (held.contains(DataComponentTypes.FOOD)) {
                    teto.sayChat("notice_hold_food");
                    return true;
                }
                if (TetoInventory.isWeapon(held)) {
                    teto.sayChat("notice_hold_weapon");
                    return true;
                }
                if (TetoInventory.isTool(held)) {
                    teto.sayChat("notice_hold_tool");
                    return true;
                }
            }
        }
        if (teto.getRandom().nextFloat() < 0.25F) {
            Box box = teto.getBoundingBox().expand(8.0D, 4.0D, 8.0D);
            List<PassiveEntity> critters = world.getEntitiesByClass(PassiveEntity.class, box,
                    e -> e != teto && e.isAlive());
            if (!critters.isEmpty()) {
                PassiveEntity critter = critters.get(teto.getRandom().nextInt(critters.size()));
                if (critter.isBaby()) {
                    teto.sayChat("notice_baby");
                    return true;
                }
                if (critter instanceof CatEntity) {
                    teto.sayChat("notice_cat");
                    return true;
                }
                if (critter instanceof BeeEntity) {
                    teto.sayChat("notice_bee");
                    return true;
                }
            }
        }
        return false;
    }

    String pickRandom(String... keys) {
        return keys[teto.getRandom().nextInt(keys.length)];
    }

    /** Says one of the given chat keys at random. */
    void sayRandom(String... keys) {
        teto.sayChat(teto.pickRandom(keys));
    }

    static String translationKey(String key) {
        return key.startsWith("chat.tetogotchi.") ? key : "chat.tetogotchi." + key;
    }

    void sayChat(String key, Object... args) {
        if (!(teto.getEntityWorld() instanceof ServerWorld world)) {
            return;
        }
        Text line = Text.translatable("chat.tetogotchi.format", Text.translatable(translationKey(key), args))
                .formatted(Formatting.LIGHT_PURPLE);
        Set<ServerPlayerEntity> recipients = new LinkedHashSet<>(
                world.getPlayers(player -> !player.isSpectator() && player.squaredDistanceTo(teto) <= TetoEntity.CHAT_RADIUS * TetoEntity.CHAT_RADIUS));
        if (teto.getOwner() instanceof ServerPlayerEntity owner && !owner.isSpectator()) {
            recipients.add(owner);
        }
        for (ServerPlayerEntity player : recipients) {
            player.sendMessage(line, false);
        }
    }
}
