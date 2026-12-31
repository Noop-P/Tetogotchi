package com.tetogotchi.entity;

import com.tetogotchi.TetogotchiConfig;
import com.tetogotchi.compat.TetoCompat;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import com.tetogotchi.progression.TetogotchiData;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import com.tetogotchi.registry.TetoSound;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;

/**
 * Feeding and interaction subsystem: food rules, cookies/diabetes, treats, bread and empty-hand interaction.
 * Server-side subsystem extracted from {@link TetoEntity}; all state lives on the entity.
 */
final class TetoFeeding {
    private final TetoEntity teto;

    TetoFeeding(TetoEntity teto) {
        this.teto = teto;
    }

    ActionResult interactMob(PlayerEntity player, Hand hand) {
        if (teto.getEntityWorld().isClient()) {
            return (teto.isOwner(player) || !teto.isTamed()) ? ActionResult.CONSUME : ActionResult.PASS;
        }
        if (!(player instanceof ServerPlayerEntity serverPlayer)) {
            return ActionResult.FAIL;
        }
        if (!teto.isTamed()) {
            teto.setOwner(serverPlayer);
            teto.audio.soft(TetoSound.NOTICE);
            serverPlayer.sendMessage(Text.translatable("message.tetogotchi.tamed").formatted(Formatting.GREEN), true);
            serverPlayer.sendMessage(Text.translatable("message.tetogotchi.controls").formatted(Formatting.GRAY), false);
            teto.sayChat("greeting");
            return ActionResult.SUCCESS;
        }
        if (!teto.isOwner(player)) {
            player.sendMessage(Text.translatable("message.tetogotchi.not_owner").formatted(Formatting.RED), true);
            return ActionResult.FAIL;
        }
        if (!teto.isAlive()) {
            return ActionResult.FAIL;
        }
        ItemStack held = player.getStackInHand(hand);
        if (teto.outfit.interact(serverPlayer, held)) return ActionResult.SUCCESS;
        if (teto.romance.answerBook(serverPlayer, held)) return ActionResult.SUCCESS;
        if (teto.diary.owns(held)) return teto.depositHeldItem(serverPlayer, held);
        if (!player.isSneaking() && teto.life.offerApple(serverPlayer, held)) {
            return ActionResult.SUCCESS;
        }
        if (player.isSneaking()) {
            if (teto.isSleeping()) {
                teto.wakeUpFromBed();
                return ActionResult.SUCCESS;
            }
            if (held.isEmpty()) {
                return teto.mountPlayer(serverPlayer) ? ActionResult.SUCCESS : ActionResult.FAIL;
            }
            teto.openInventoryScreen(serverPlayer);
            return ActionResult.SUCCESS;
        }
        boolean friendshipMaxed = !teto.progression.romanceRejected() && teto.progression.getLevel(SkillBranch.FRIENDSHIP) >= SkillBranch.MAX_LEVEL;
        if (held.isIn(ItemTags.FLOWERS) && friendshipMaxed) {
            return teto.giveFlower(serverPlayer, held);
        }
        if (TetoCompat.isPotionRing(held) || teto.weddingPending && TetoCompat.isWeddingRing(held)) {
            return teto.giveWeddingRing(serverPlayer, held);
        }
        if (teto.care.firmBoundary() && (held.contains(DataComponentTypes.FOOD) || isSweet(held))
                && !(isGoldenApple(held) && teto.isDiabetic()) && teto.care.refusesFood(serverPlayer)) return ActionResult.FAIL;
        if (isGoldenApple(held) && (teto.isDiabetic() || teto.progression.isRomanceUnlocked() || friendshipMaxed)) {
            return teto.feedGoldenApple(serverPlayer, held);
        }
        if (held.isOf(Items.COOKIE) && !teto.progression.isRomanceUnlocked() && !friendshipMaxed) {
            // Cookies are always accepted, so even an early companion can get temporary diabetes.
            return teto.isDiabetic() ? teto.giveSweetsWhileDiabetic(serverPlayer, held)
                    : teto.feedPlainCookie(serverPlayer, held);
        }
        // Disliked food is checked before treats and vegetables so it is never eaten by accident.
        if (isDislikedFood(held)) {
            return teto.feedDislikedFood(serverPlayer, held);
        }
        if (TetoCompat.isFarmerDelightDish(held) || TetoKitchen.isCooked(held)) {
            return teto.feedFarmerDelight(serverPlayer, held);
        }
        if (isRomanticTreat(held)) {
            if (teto.isDiabetic() && isSweet(held)) {
                return teto.giveSweetsWhileDiabetic(serverPlayer, held);
            }
            if (teto.progression.isRomanceUnlocked() || friendshipMaxed) {
                return teto.giveRomanticTreat(serverPlayer, held);
            }
        }
        if (held.isOf(Items.BREAD)) {
            return teto.feedBread(serverPlayer, held);
        }
        if (isVegetable(held)) {
            return teto.feedVegetable(serverPlayer, held);
        }
        if (TetoInventory.isWeapon(held) || TetoInventory.isTool(held)) {
            return teto.giveWeapon(serverPlayer, held);
        }
        EquipmentSlot armorSlot = TetoInventory.equipmentSlotFor(held);
        if (TetoInventory.isArmorSlot(armorSlot) && teto.canEquip(held, armorSlot)) {
            return teto.equipArmor(serverPlayer, held, armorSlot);
        }
        if (held.isEmpty()) {
            return teto.emptyHandInteract(serverPlayer);
        }
        return teto.depositHeldItem(serverPlayer, held);
    }

    static boolean isGoldenApple(ItemStack stack) {
        return stack.isOf(Items.GOLDEN_APPLE) || stack.isOf(Items.ENCHANTED_GOLDEN_APPLE);
    }

    static boolean isSweet(ItemStack stack) {
        return stack.isOf(Items.COOKIE) || stack.isOf(Items.SWEET_BERRIES) || stack.isOf(Items.GLOW_BERRIES)
                || stack.isOf(Items.CAKE) || stack.isOf(Items.PUMPKIN_PIE) || stack.isOf(Items.HONEY_BOTTLE);
    }

    // The generic compatibility check matches "pie" and "honey" anywhere in a recipe name.
    private static boolean sweetDish(ItemStack stack) {
        if (!TetoCompat.isFarmerDelightItem(stack)) return false;
        return switch (Registries.ITEM.getId(stack.getItem()).getPath()) {
            case "shepherds_pie", "honey_glazed_ham" -> false;
            case "melon_popsicle" -> true;
            default -> TetoCompat.isSweetFarmerDelight(stack);
        };
    }

    static boolean isVegetable(ItemStack stack) {
        return stack.isOf(Items.CARROT) || stack.isOf(Items.BAKED_POTATO);
    }

    static boolean isRomanticTreat(ItemStack stack) {
        return isSweet(stack) || isGoldenApple(stack);
    }

    /** Foods Teto refuses to eat: beetroot, raw potato, raw meat/fish, poisonous things and raw FD goods. */
    static boolean isDislikedFood(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        if (stack.isOf(Items.BEETROOT) || stack.isOf(Items.POTATO)) {
            return true;
        }
        if (stack.isOf(Items.BEEF) || stack.isOf(Items.PORKCHOP) || stack.isOf(Items.CHICKEN) || stack.isOf(Items.MUTTON)
                || stack.isOf(Items.RABBIT) || stack.isOf(Items.COD) || stack.isOf(Items.SALMON)
                || stack.isOf(Items.TROPICAL_FISH)) {
            return true;
        }
        return isPoisonousFood(stack) || TetoCompat.isRawFarmerDelight(stack);
    }

    static boolean isPoisonousFood(ItemStack stack) {
        return stack.isOf(Items.POISONOUS_POTATO) || stack.isOf(Items.SPIDER_EYE) || stack.isOf(Items.PUFFERFISH)
                || stack.isOf(Items.ROTTEN_FLESH) || stack.isOf(Items.FERMENTED_SPIDER_EYE);
    }

    /** Disliked food is not eaten: Teto gets angry, and poisonous items may poison her. */
    ActionResult feedDislikedFood(ServerPlayerEntity player, ItemStack held) {
        if (teto.feedCooldown > 0) {
            return ActionResult.FAIL;
        }
        teto.feedCooldown = TetogotchiConfig.get().feedCooldownTicks;
        teto.setVisualAction(TetoAction.ANGRY, 45);
        teto.addEmotion(-16, 6, 22, 28);
        teto.addShyness(2);
        teto.remember("dislike");
        if (isPoisonousFood(held) && teto.getRandom().nextFloat() < 0.65F) {
            teto.addStatusEffect(new StatusEffectInstance(StatusEffects.POISON, 100, 0), teto);
            teto.sayChat("dislike_food_poison");
            teto.diary.exchange("food", "chat.tetogotchi.dislike_food_poison", held.getItem());
        } else {
            teto.sayChat("dislike_food");
            teto.diary.exchange("food", "chat.tetogotchi.dislike_food", held.getItem());
        }
        player.sendMessage(Text.translatable("message.tetogotchi.disliked_food", held.getName()).formatted(Formatting.RED), true);
        teto.audio.soft(TetoSound.PROTEST);
        teto.getLookControl().lookAt(player, 30.0F, 30.0F);
        teto.getNavigation().stop();
        teto.refreshProgressTree();
        return ActionResult.SUCCESS;
    }

    private void finishFood(ServerPlayerEntity player, boolean reward) {
        if (!reward) return;
        teto.fulfillWish("food", player);
        teto.noteAffection();
        teto.care.affection();
        teto.refreshProgressTree();
    }

    /** Farmer's Delight dishes and meals from Teto's kitchen share portion rules. */
    ActionResult feedFarmerDelight(ServerPlayerEntity player, ItemStack held) {
        if (teto.feedCooldown > 0) {
            return ActionResult.FAIL;
        }
        boolean sweet = sweetDish(held);
        if (sweet && teto.isDiabetic()) {
            return teto.giveSweetsWhileDiabetic(player, held);
        }
        if (!sweet && teto.care.refusesFood(player)) return ActionResult.FAIL;
        ItemStack dish = held.copyWithCount(1);
        teto.attention.received(dish.getItem());
        teto.feedCooldown = TetogotchiConfig.get().feedCooldownTicks;
        teto.setVisualAction(TetoAction.FEED, TetoEntity.FEED_TICKS);
        if (!player.isCreative()) {
            held.decrement(1);
        }
        var food = dish.get(DataComponentTypes.FOOD);
        int size = food == null ? 6 : Math.clamp(food.nutrition(), 2, 12);
        if (sweet) teto.trackCookie(player);
        boolean moderate = sweet ? teto.recentCookies == 1 : teto.care.portion(size);
        boolean reward = moderate && teto.care.rewardFood();
        teto.setCompanionHunger(teto.companionHunger() + size);
        if (moderate) {
            teto.heal(4.0F);
            teto.sayChat("feed_fd_dish");
            teto.diary.exchange("food", "chat.tetogotchi.feed_fd_dish", dish.getItem());
            player.sendMessage(Text.translatable("message.tetogotchi.fed_fd_dish", dish.getName()).formatted(Formatting.GREEN), true);
        }
        if (reward) {
            teto.progression.addSkillXp(SkillBranch.FRIENDSHIP, 8);
            teto.addEmotion(10, -4, -2, -2);
            player.getEntityWorld().spawnParticles(ParticleTypes.HEART, teto.getX(), teto.getY() + 1.4D, teto.getZ(),
                    4, 0.25D, 0.25D, 0.25D, 0.01D);
        }
        if (reward && teto.progression.isRomanceUnlocked()) {
            teto.addProgressionStat(StatType.ROMANCE_GIFTS, 1);
            teto.addProgressionStat(StatType.ROMANCE_MOMENTS, 1);
            teto.progression.addSkillXp(SkillBranch.ROMANCE, 6);
        }
        teto.applySkillAttributes();
        var remainder = dish.get(DataComponentTypes.USE_REMAINDER);
        if (!player.isCreative() && remainder != null) {
            player.getInventory().offerOrDrop(remainder.convertInto().copy());
        }
        teto.playSound(SoundEvents.ENTITY_GENERIC_EAT.value(), 0.8F, 1.1F);
        finishFood(player, reward);
        return ActionResult.SUCCESS;
    }

    /**
     * Feeds a golden apple: it is the only cure for temporary diabetes. Outside diabetes it is a
     * regular romantic treat when the Romance branch is unlocked (or Friendship is maxed).
     */
    ActionResult feedGoldenApple(ServerPlayerEntity player, ItemStack held) {
        if (!teto.isDiabetic()) {
            return teto.giveRomanticTreat(player, held);
        }
        if (teto.feedCooldown > 0) {
            return ActionResult.FAIL;
        }
        teto.feedCooldown = TetogotchiConfig.get().feedCooldownTicks;
        teto.setVisualAction(TetoAction.FEED, TetoEntity.FEED_TICKS);
        teto.attention.received(held.getItem());
        if (!player.isCreative()) {
            held.decrement(1);
        }
        teto.cureDiabetes();
        teto.remember("cured");
        teto.setCompanionHunger(teto.companionHunger() + 8);
        teto.applySkillAttributes();
        teto.heal(8.0F);
        teto.addEmotion(16, -12, -8, -8);
        teto.addShyness(-25);
        teto.sayChat("golden_apple_cure");
        teto.diary.exchange("cure", "chat.tetogotchi.golden_apple_cure");
        player.sendMessage(Text.translatable("message.tetogotchi.diabetes_cured").formatted(Formatting.GREEN), true);
        teto.audio.soft(TetoSound.CHUCKLE);
        teto.noteAffection();
        teto.refreshProgressTree();
        return ActionResult.SUCCESS;
    }

    void cureDiabetes() {
        teto.diabetesTicks = 0;
        teto.tracker().set(TetoEntity.DIABETES_TICKS, 0);
        teto.recentCookies = 0;
    }

    /** Further sweets during diabetes still cause the existing poison reaction. */
    ActionResult giveSweetsWhileDiabetic(ServerPlayerEntity player, ItemStack held) {
        if (teto.feedCooldown > 0) {
            return ActionResult.FAIL;
        }
        teto.feedCooldown = TetogotchiConfig.get().feedCooldownTicks;
        teto.setVisualAction(TetoAction.FEED, TetoEntity.FEED_TICKS);
        teto.attention.received(held.getItem());
        if (!player.isCreative()) {
            held.decrement(1);
        }
        teto.addStatusEffect(new StatusEffectInstance(StatusEffects.POISON, 120, 0), teto);
        teto.addEmotion(-12, 10, 8, 10);
        teto.addShyness(10);
        teto.remember("sweets");
        teto.sayChat("diabetes_sweets_poison");
        teto.diary.exchange("sweet", "chat.tetogotchi.diabetes_sweets_poison");
        player.sendMessage(Text.translatable("message.tetogotchi.diabetes_only_veggies").formatted(Formatting.RED), true);
        teto.playSound(SoundEvents.ENTITY_GENERIC_EAT.value(), 0.5F, 0.7F);
        teto.refreshProgressTree();
        return ActionResult.SUCCESS;
    }

    ActionResult feedVegetable(ServerPlayerEntity player, ItemStack held) {
        if (teto.feedCooldown > 0 || teto.care.refusesFood(player)) {
            return ActionResult.FAIL;
        }
        teto.feedCooldown = TetogotchiConfig.get().feedCooldownTicks;
        teto.setVisualAction(TetoAction.FEED, TetoEntity.FEED_TICKS);
        ItemStack vegetable = held.copyWithCount(1);
        boolean favorite = held.isOf(Items.BAKED_POTATO);
        if (!favorite) teto.attention.received(held.getItem());
        if (!player.isCreative()) {
            held.decrement(1);
        }
        int size = favorite ? 6 : 4;
        boolean moderate = teto.care.portion(size);
        boolean reward = moderate && teto.care.rewardFood();
        teto.setCompanionHunger(teto.companionHunger() + size);
        if (moderate) {
            teto.heal(favorite ? 3.0F : 2.0F);
            if (teto.isDiabetic()) teto.addShyness(-2);
            teto.sayChat(favorite ? "favorite_food" : "feed_vegetable");
            teto.diary.exchange("food", favorite ? "chat.tetogotchi.favorite_food" : "chat.tetogotchi.feed_vegetable", vegetable.getItem());
            player.sendMessage(Text.translatable("message.tetogotchi.fed_vegetable", vegetable.getName()).formatted(Formatting.GREEN), true);
            if (favorite) teto.remember("favorite");
        }
        if (reward) {
            teto.progression.addSkillXp(SkillBranch.FRIENDSHIP, favorite ? 8 : 4);
            teto.addEmotion(favorite ? 10 : 5, favorite ? -4 : -2, -1, -1);
        }
        teto.applySkillAttributes();
        teto.playSound(SoundEvents.ENTITY_GENERIC_EAT.value(), 0.7F, 1.05F);
        finishFood(player, reward);
        return ActionResult.SUCCESS;
    }

    /** Romantic candy/cake gift: raises romance stats and gives a sweet line. Cookies can cause diabetes. */
    ActionResult giveRomanticTreat(ServerPlayerEntity player, ItemStack held) {
        if (teto.feedCooldown > 0 || teto.progression.romanceRejected()) {
            return ActionResult.FAIL;
        }
        boolean sweet = isSweet(held);
        if (sweet && teto.isDiabetic()) return teto.giveSweetsWhileDiabetic(player, held);
        if (!sweet) {
            if (teto.care.refusesFood(player)) return ActionResult.FAIL;
            // Don't spend a rare apple when the gift cannot be accepted. A cure takes a separate path.
            if (!teto.care.rewardFood()) {
                player.sendMessage(Text.translatable("chat.tetogotchi.care_gift_pause"), true);
                return ActionResult.FAIL;
            }
        }
        boolean unlocking = !teto.progression.isRomanceUnlocked();
        boolean meltPayoff = !unlocking && "melt".equals(teto.promise);
        ItemStack gift = held.copyWithCount(1);
        Text itemName = gift.getName();
        teto.attention.received(gift.getItem());
        teto.feedCooldown = TetogotchiConfig.get().feedCooldownTicks;
        teto.setVisualAction(TetoAction.FEED, TetoEntity.FEED_TICKS);
        if (!player.isCreative()) {
            held.decrement(1);
        }
        teto.setCompanionHunger(teto.companionHunger() + 3);
        if (sweet) teto.trackCookie(player);
        // Decide after tracking sugar: even the portion causing diabetes must not pay out a promise or wish.
        if (sweet && (teto.recentCookies > 1 || !teto.care.rewardFood())) {
            if (teto.recentCookies == 1) {
                teto.sayChat("care_gift_pause");
                teto.diary.exchange("gift", "chat.tetogotchi.care_gift_pause", gift.getItem());
            }
            teto.playSound(SoundEvents.ENTITY_GENERIC_EAT.value(), 0.6F, 1.3F);
            teto.applySkillAttributes();
            return ActionResult.SUCCESS;
        }
        if (!unlocking) teto.bond.gain(1);
        if (unlocking) {
            teto.progression.addUnlock(TetogotchiData.UNLOCK_ROMANCE);
            teto.addProgressionStat(StatType.ROMANCE_GIFTS, 1);
            teto.addProgressionStat(StatType.ROMANCE_MOMENTS, 1);
            teto.progression.addSkillXp(SkillBranch.ROMANCE, 25);
            teto.addEmotion(18, -6, -4, -4);
            teto.sayChat("gift_unlock");
            teto.diary.exchange("gift", "chat.tetogotchi.gift_unlock", gift.getItem());
            player.sendMessage(Text.translatable("message.tetogotchi.romance_unlocked").formatted(Formatting.LIGHT_PURPLE), true);
        } else if (meltPayoff) {
            // Kept promise: "One more gift and I'll melt completely~" now really happens.
            teto.clearPromise();
            teto.remember("promise");
            teto.addProgressionStat(StatType.ROMANCE_GIFTS, 1);
            teto.addProgressionStat(StatType.ROMANCE_MOMENTS, 2);
            teto.progression.addSkillXp(SkillBranch.ROMANCE, 28);
            teto.addEmotion(26, -14, -8, -8);
            teto.addShyness(18);
            teto.setVisualAction(TetoAction.MELT, TetoEntity.MELT_TICKS);
            teto.getNavigation().stop();
            teto.sayChat("promise_melt");
            teto.diary.exchange("gift", "chat.tetogotchi.promise_melt", gift.getItem());
            player.sendMessage(Text.translatable("message.tetogotchi.promise_melt").formatted(Formatting.LIGHT_PURPLE), true);
        } else {
            teto.addProgressionStat(StatType.ROMANCE_GIFTS, 1);
            teto.addProgressionStat(StatType.ROMANCE_MOMENTS, 1);
            teto.progression.addSkillXp(SkillBranch.ROMANCE, 14);
            teto.addEmotion(14, -6, -4, -4);
            teto.addShyness(1);
            String line = teto.giftLineFor(gift);
            teto.sayChat(line);
            teto.diary.exchange("gift", "chat.tetogotchi." + line, gift.getItem());
            if ("gift_3".equals(line)) {
                teto.setPromise("melt");
            }
            player.sendMessage(Text.translatable("message.tetogotchi.gift_given", itemName).formatted(Formatting.LIGHT_PURPLE), true);
        }
        ServerWorld world = player.getEntityWorld();
        world.spawnParticles(ParticleTypes.HEART, teto.getX(), teto.getY() + 1.4D, teto.getZ(),
                6, 0.3D, 0.3D, 0.3D, 0.01D);
        if (meltPayoff) {
            world.spawnParticles(ParticleTypes.HEART, teto.getX(), teto.getY() + 1.4D, teto.getZ(),
                    14, 0.5D, 0.45D, 0.5D, 0.03D);
            world.spawnParticles(ParticleTypes.NOTE, teto.getX(), teto.getY() + 1.6D, teto.getZ(),
                    6, 0.3D, 0.3D, 0.3D, 0.02D);
            teto.audio.soft(TetoSound.GIFT);
        }
        teto.playSound(SoundEvents.ENTITY_GENERIC_EAT.value(), 0.6F, 1.3F);
        teto.getLookControl().lookAt(player, 30.0F, 30.0F);
        teto.getNavigation().stop();
        teto.applySkillAttributes();
        finishFood(player, true);
        return ActionResult.SUCCESS;
    }

    /** Gift-specific reaction lines; the generic set still contains the "next gift I'll melt" promise. */
    String giftLineFor(ItemStack held) {
        if (teto.sadness >= 50 && teto.sadness >= teto.joy) {
            return "gift_comfort";
        }
        if (held.isOf(Items.CAKE)) {
            return "gift_cake";
        }
        if (held.isOf(Items.COOKIE)) {
            return "gift_cookie";
        }
        if (held.isOf(Items.SWEET_BERRIES) || held.isOf(Items.GLOW_BERRIES)) {
            return "gift_berries";
        }
        if (isGoldenApple(held)) {
            return "gift_golden";
        }
        return teto.pickRandom("gift_1", "gift_2", "gift_3");
    }

    /** All accepted sweets share the same diabetes window. */
    void trackCookie(ServerPlayerEntity player) {
        if (teto.age - teto.recentCookieAge > TetoEntity.COOKIE_WINDOW_TICKS) {
            teto.recentCookies = 0;
        }
        teto.recentCookieAge = teto.age;
        teto.recentCookies++;
        if (teto.recentCookies == 2 || teto.recentCookies == 3) {
            String line = teto.recentCookies == 2 ? "sweet_again" : "sweet_enough";
            teto.sayChat(line);
            teto.diary.exchange("sweet", "chat.tetogotchi." + line);
        }
        if (teto.recentCookies >= TetoEntity.COOKIE_DIABETES_THRESHOLD && !teto.isDiabetic()) {
            teto.diabetesTicks = TetoEntity.DIABETES_DURATION_TICKS;
            teto.attention.diabetesStarted();
            teto.tracker().set(TetoEntity.DIABETES_TICKS, teto.diabetesTicks);
            teto.addShyness(15);
            teto.addEmotion(-6, 6, 4, 4);
            teto.sayChat("diabetes_onset");
            teto.diary.exchange("sweet", "chat.tetogotchi.diabetes_onset");
            player.sendMessage(Text.translatable("message.tetogotchi.diabetes_started").formatted(Formatting.RED), true);
        }
    }

    /** A plain cookie before romance: tasty, raises friendship a little, counts toward diabetes. */
    ActionResult feedPlainCookie(ServerPlayerEntity player, ItemStack held) {
        if (teto.feedCooldown > 0) {
            return ActionResult.FAIL;
        }
        teto.feedCooldown = TetogotchiConfig.get().feedCooldownTicks;
        teto.setVisualAction(TetoAction.FEED, TetoEntity.FEED_TICKS);
        teto.attention.received(held.getItem());
        if (!player.isCreative()) {
            held.decrement(1);
        }
        teto.setCompanionHunger(teto.companionHunger() + 2);
        teto.trackCookie(player);
        boolean reward = teto.recentCookies == 1 && teto.care.rewardFood();
        if (reward) {
            teto.progression.addSkillXp(SkillBranch.FRIENDSHIP, 3);
            teto.addEmotion(6, -2, 0, 0);
            teto.sayChat("feed");
            teto.diary.exchange("sweet", "chat.tetogotchi.feed", Items.COOKIE);
        }
        teto.applySkillAttributes();
        teto.playSound(SoundEvents.ENTITY_GENERIC_EAT.value(), 0.6F, 1.3F);
        finishFood(player, reward);
        return ActionResult.SUCCESS;
    }

    /** Empty-hand click: rest/spam handling while resting, refusal while offended, daily rest or petting. */
    ActionResult emptyHandInteract(ServerPlayerEntity player) {
        if (teto.isSleeping()) {
            teto.wakeUpFromBed();
            return ActionResult.SUCCESS;
        }
        if (teto.isResting()) {
            return teto.handleRestSpam(player);
        }
        if (teto.isOffended()) {
            if (teto.apologyCooldown <= 0 && teto.getRandom().nextFloat() < 0.4F) {
                teto.apologyCooldown = 80;
                teto.sayChat("apology_not_ready");
            }
            return ActionResult.FAIL;
        }
        if (teto.rest.manual()) return ActionResult.SUCCESS;
        if (teto.needsRest()) {
            return teto.startRest(player);
        }
        return teto.pet(player);
    }

    /** Teto is tired enough to accept a daytime rest request (after fights, chores or when weak). */
    boolean needsRest() {
        return teto.getEntityWorld().isDay()
                && (teto.isTired() || teto.isWeakFromHunger() || teto.companionHunger() <= 10
                || teto.fatigue >= 80 || teto.getHealth() < teto.getMaxHealth() * 0.6F);
    }

    int fatigue() {
        return teto.fatigue;
    }

    ActionResult feedBread(ServerPlayerEntity player, ItemStack held) {
        if (teto.feedCooldown > 0) {
            player.sendMessage(Text.translatable("message.tetogotchi.feed_cooldown").formatted(Formatting.GRAY), true);
            return ActionResult.FAIL;
        }
        boolean apology = teto.canApologize() && !teto.breadWhileOffended;
        if (!apology && teto.care.refusesFood(player)) return ActionResult.FAIL;
        if (!apology && !teto.care.fullAfterWarning() && teto.companionHunger() >= TetoEntity.MAX_HUNGER && teto.getHealth() >= teto.getMaxHealth()) {
            player.sendMessage(Text.translatable("message.tetogotchi.not_hungry").formatted(Formatting.GRAY), true);
            return ActionResult.FAIL;
        }
        teto.feedCooldown = TetogotchiConfig.get().feedCooldownTicks;
        teto.setVisualAction(TetoAction.FEED, TetoEntity.FEED_TICKS);
        boolean moderate = apology || teto.care.portion(6);
        boolean reward = moderate && !apology && teto.care.rewardFood();
        teto.setCompanionHunger(teto.companionHunger() + 6);
        teto.applySkillAttributes();
        if (moderate) teto.heal(6.0F);
        if (reward) {
            teto.progression.addSkillXp(SkillBranch.FRIENDSHIP, 10);
            teto.addProgressionStat(StatType.FEED_BREAD, 1);
            teto.addEmotion(6, -3, -2, 0);
        }
        teto.attention.received(held.getItem());
        if (!player.isCreative()) {
            held.decrement(1);
        }
        teto.playSound(SoundEvents.ENTITY_GENERIC_EAT.value(), 0.7F, 1.2F);
        player.getEntityWorld().spawnParticles(ParticleTypes.CRIT, teto.getX(), teto.getY() + 1.2D, teto.getZ(),
                5, 0.2D, 0.2D, 0.2D, 0.02D);
        if (apology) {
            teto.breadWhileOffended = true;
            teto.sayChat("bread_received");
            teto.diary.exchange("food", "chat.tetogotchi.bread_received", Items.BREAD);
        } else if (moderate) {
            player.sendMessage(Text.translatable("message.tetogotchi.fed").formatted(Formatting.GREEN), true);
            teto.sayChat("feed");
            teto.diary.exchange("food", "chat.tetogotchi.feed", Items.BREAD);
        }
        finishFood(player, reward);
        return ActionResult.SUCCESS;
    }
}
