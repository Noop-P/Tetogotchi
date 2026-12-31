package com.tetogotchi.entity;

import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import com.tetogotchi.registry.TetoSound;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/**
 * Living mind subsystem: wishes, emotional memory, loneliness/reunion, offerings, shared days and curiosity reactions.
 * Server-side subsystem extracted from {@link TetoEntity}; all state lives on the entity.
 */
final class TetoMind {
    private final TetoEntity teto;

    TetoMind(TetoEntity teto) {
        this.teto = teto;
    }

    /** Timers and autonomous inner life that do not depend on a specific goal. */
    void tickLivingMind() {
        if (teto.curioCooldown > 0) {
            teto.curioCooldown--;
        }
        if (teto.offeringCooldown > 0) {
            teto.offeringCooldown--;
        }
        if (teto.attentionChatCooldown > 0) {
            teto.attentionChatCooldown--;
        }
        if (teto.wishCooldown > 0) {
            teto.wishCooldown--;
        }
        if (teto.reunionCooldown > 0) {
            teto.reunionCooldown--;
        }
        if (teto.affectionAge < 200000) {
            teto.affectionAge++;
        }
        if (!teto.memory.isEmpty() && (++teto.memoryAge >= TetoEntity.MEMORY_DURATION_TICKS
                || !teto.attention.canMention(teto.memory))) {
            teto.clearMemory();
        }
        if (!teto.wish.isEmpty() && ++teto.wishAge > TetoEntity.WISH_DURATION_TICKS) {
            teto.wish = "";
            teto.wishAge = 0;
            teto.wishCooldown = TetoEntity.WISH_COOLDOWN_MIN_TICKS + teto.getRandom().nextInt(TetoEntity.WISH_COOLDOWN_EXTRA_TICKS);
            teto.addEmotion(0, 2, 0, 0);
            if (!teto.dialogue.busy() && !teto.isSleeping()) {
                teto.dialogue.pause();
                teto.sayChat("wish_expired");
            }
            if (teto.getOwner() instanceof ServerPlayerEntity owner) {
                teto.syncToOwner(owner);
            }
        }
        teto.tickLoneliness();
        teto.tickMoodAura();
    }

    /**
     * She notices being left alone: sends missing-you lines while the owner is far away, greets
     * the owner on return, and asks for attention if nobody has cared for her for a long while.
     */
    void tickLoneliness() {
        LivingEntity owner = teto.getOwner();
        if (owner == null) {
            teto.awayTicks = 0;
            return;
        }
        boolean sameWorld = owner.isAlive() && owner.getEntityWorld() == teto.getEntityWorld();
        if (sameWorld) {
            if (teto.squaredDistanceTo(owner) > 576.0D) {
                tickAway();
            } else {
                if (teto.awayTicks >= TetoEntity.REUNION_AWAY_TICKS && teto.reunionCooldown <= 0 && !teto.isSleeping()
                        && !teto.isOffended() && !teto.isFrightened()) {
                    teto.reunionCooldown = 4000;
                    teto.awayTicks = 0;
                    if (!teto.dialogue.busy()) {
                        teto.dialogue.pause();
                        teto.sayChat("reunion");
                    }
                    teto.attention.greet();
                    teto.addEmotion(8, -4, -2, -2);
                    if (teto.getEntityWorld() instanceof ServerWorld world) {
                        world.spawnParticles(ParticleTypes.HEART, teto.getX(), teto.getY() + 1.4D, teto.getZ(),
                                6, 0.3D, 0.3D, 0.3D, 0.02D);
                    }
                    teto.audio.soft(TetoSound.CHUCKLE);
                }
                teto.awayTicks = 0;
            }
        } else {
            tickAway();
        }
        if (!teto.attentionAsked && teto.affectionAge > TetoEntity.AFFECTION_ASK_TICKS && !teto.isSleeping()
                && !teto.isOffended() && !teto.isFrightened() && teto.attentionChatCooldown <= 0
                && sameWorld && !owner.isSleeping() && teto.squaredDistanceTo(owner) <= 256.0D
                && !teto.dialogue.busy() && teto.wish.isEmpty() && teto.getTarget() == null) {
            teto.attentionAsked = true;
            teto.attentionChatCooldown = 2400;
            teto.addEmotion(-2, 3, 0, 0);
            if (teto.wishCooldown <= 0 && owner instanceof ServerPlayerEntity ownerPlayer) {
                teto.startWish(teto.getRandom().nextBoolean() ? "pet" : "hug", ownerPlayer);
            } else {
                teto.dialogue.pause();
                teto.sayRandom("attention_ask_1", "attention_ask_2", "attention_ask_3");
            }
        }
    }

    private void tickAway() {
        if (teto.awayTicks < 3600) teto.awayTicks++;
        if (teto.awayTicks != 3600 || teto.dialogue.busy() || teto.attentionChatCooldown > 0 || teto.isSleeping()) return;
        teto.awayTicks++;
        teto.attentionChatCooldown = 7200;
        teto.dialogue.pause();
        teto.sayRandom("miss_you_1", "miss_you_2", "miss_you_3");
        teto.addEmotion(0, 2, 0, 0);
    }

    /** Subtle particles above her head reflect strong emotions even without opening the radial menu. */
    void tickMoodAura() {
        if (teto.age % 50 != 0 || teto.isSleeping() || teto.weddingPending || teto.isBusyWithAction()
                || !(teto.getEntityWorld() instanceof ServerWorld world)) {
            return;
        }
        if (teto.joy >= 75 && teto.getRandom().nextFloat() < 0.35F) {
            world.spawnParticles(teto.progression.isRomanceUnlocked() ? ParticleTypes.HEART : ParticleTypes.NOTE,
                    teto.getX(), teto.getY() + 1.85D, teto.getZ(), 1, 0.25D, 0.1D, 0.25D, 0.0D);
        } else if (teto.anger >= 65 && teto.getRandom().nextFloat() < 0.6F) {
            world.spawnParticles(ParticleTypes.ANGRY_VILLAGER, teto.getX(), teto.getY() + 2.0D, teto.getZ(),
                    1, 0.2D, 0.05D, 0.2D, 0.0D);
        } else if (teto.sadness >= 60 && teto.sadness >= teto.joy && teto.getRandom().nextFloat() < 0.35F) {
            world.spawnParticles(ParticleTypes.CLOUD, teto.getX(), teto.getY() + 1.95D, teto.getZ(),
                    1, 0.1D, 0.0D, 0.1D, 0.0D);
        }
    }

    /** Wishes appear while she is calm next to her owner: new little requests with real conditions. */
    void tickWish(ServerPlayerEntity owner) {
        if (teto.age % 100 != 0 || !teto.wish.isEmpty() || teto.wishCooldown > 0 || owner.isSleeping()
                || teto.isBusyWithAction() || teto.visualAction().isWork() || teto.dialogue.busy() || teto.weddingPending) {
            return;
        }
        if (teto.isSleeping() || teto.isOffended() || teto.isResting() || teto.isFrightened() || teto.isBoosting()
                || teto.hasPassengers() || teto.getTarget() != null || teto.isCalled() || teto.isBedLocked()) {
            return;
        }
        if (owner.getEntityWorld() != teto.getEntityWorld() || teto.squaredDistanceTo(owner) > 196.0D) {
            return;
        }
        if (teto.getRandom().nextFloat() > 0.08F) {
            return;
        }
        teto.startWish(teto.chooseWishType(), owner);
    }

    String chooseWishType() {
        if (teto.companionHunger() <= 9 && teto.getRandom().nextFloat() < 0.55F) {
            return "food";
        }
        if (teto.dialogue.canKiss() && teto.shyness >= 45 && teto.getRandom().nextFloat() < 0.4F) {
            return "kiss";
        }
        if (teto.sadness >= 45 && teto.sadness >= teto.joy && teto.getRandom().nextFloat() < 0.5F) {
            return "hug";
        }
        if (teto.sadness >= 30 && teto.getRandom().nextFloat() < 0.35F) {
            return "pet";
        }
        boolean canFlower = teto.progression.getLevel(SkillBranch.FRIENDSHIP) >= SkillBranch.MAX_LEVEL;
        if (teto.dialogue.canKiss()) {
            String[] pool = canFlower ? new String[]{"pet", "hug", "flower", "food", "kiss", "kiss"}
                    : new String[]{"pet", "hug", "food", "kiss", "kiss"};
            return pool[teto.getRandom().nextInt(pool.length)];
        }
        if (canFlower) {
            String[] pool = {"pet", "hug", "flower", "food", "flower"};
            return pool[teto.getRandom().nextInt(pool.length)];
        }
        String[] pool = {"pet", "hug", "food", "pet"};
        return pool[teto.getRandom().nextInt(pool.length)];
    }

    void startWish(String type, @Nullable ServerPlayerEntity owner) {
        if (type == null || type.isEmpty()) {
            return;
        }
        teto.wish = type;
        teto.wishAge = 0;
        teto.dialogue.pause();
        teto.sayChat(wishAskKey(type));
        if (owner != null) {
            owner.sendMessage(Text.translatable("message.tetogotchi.wish_new", Text.translatable(wishNameKey(type)))
                    .formatted(Formatting.LIGHT_PURPLE), true);
            teto.syncToOwner(owner);
        }
    }

    static String wishChatKey(String kind, String type) {
        return switch (kind) {
            case "ask" -> switch (type) {
                case "hug" -> "chat.tetogotchi.wish_ask_hug";
                case "flower" -> "chat.tetogotchi.wish_ask_flower";
                case "food" -> "chat.tetogotchi.wish_ask_food";
                case "kiss" -> "chat.tetogotchi.wish_ask_kiss";
                default -> "chat.tetogotchi.wish_ask_pet";
            };
            case "remember" -> switch (type) {
                case "hug" -> "chat.tetogotchi.wish_remember_hug";
                case "flower" -> "chat.tetogotchi.wish_remember_flower";
                case "food" -> "chat.tetogotchi.wish_remember_food";
                case "kiss" -> "chat.tetogotchi.wish_remember_kiss";
                default -> "chat.tetogotchi.wish_remember_pet";
            };
            default -> switch (type) {
                case "hug" -> "chat.tetogotchi.wish_done_hug";
                case "flower" -> "chat.tetogotchi.wish_done_flower";
                case "food" -> "chat.tetogotchi.wish_done_food";
                case "kiss" -> "chat.tetogotchi.wish_done_kiss";
                default -> "chat.tetogotchi.wish_done_pet";
            };
        };
    }

    static String wishAskKey(String type) {
        return wishChatKey("ask", type);
    }

    static String wishRememberKey(String type) {
        return wishChatKey("remember", type);
    }

    static String wishDoneKey(String type) {
        return wishChatKey("done", type);
    }

    static String wishNameKey(String type) {
        return switch (type) {
            case "hug" -> "wish.tetogotchi.hug";
            case "flower" -> "wish.tetogotchi.flower";
            case "food" -> "wish.tetogotchi.food";
            case "kiss" -> "wish.tetogotchi.kiss";
            default -> "wish.tetogotchi.pet";
        };
    }

    /** Called by every accepted care action; fulfills a matching wish with a visible payoff. */
    void fulfillWish(String type, ServerPlayerEntity player) {
        if (teto.isOffended() || !type.equals(teto.wish)) {
            return;
        }
        teto.wish = "";
        teto.wishAge = 0;
        teto.wishCooldown = TetoEntity.WISH_COOLDOWN_MIN_TICKS + teto.getRandom().nextInt(TetoEntity.WISH_COOLDOWN_EXTRA_TICKS);
        teto.addEmotion(8, -4, -2, -2);
        teto.progression.addSkillXp(SkillBranch.FRIENDSHIP, 8);
        if (teto.progression.isRomanceUnlocked()) {
            teto.addProgressionStat(StatType.ROMANCE_MOMENTS, 1);
            teto.progression.addSkillXp(SkillBranch.ROMANCE, 6);
        }
        teto.sayChat(wishDoneKey(type));
        player.sendMessage(Text.translatable("message.tetogotchi.wish_done", Text.translatable(wishNameKey(type)))
                .formatted(Formatting.GREEN), true);
        if (teto.getEntityWorld() instanceof ServerWorld world) {
            world.spawnParticles(ParticleTypes.HEART, teto.getX(), teto.getY() + 1.4D, teto.getZ(),
                    8, 0.3D, 0.3D, 0.3D, 0.02D);
            if (teto.visualAction().contact() == 0) teto.audio.soft(TetoSound.GIFT);
        }
        teto.refreshProgressTree();
        teto.syncToOwner(player);
    }

    /** She sometimes offers small gifts on her own: flowers, a snack, or comfort food when sad. */
    void tickOffering(ServerPlayerEntity owner) {
        if (teto.offeringCooldown > 0 || teto.age % 20 != 0 || teto.dialogue.busy() || owner.isSleeping()) {
            return;
        }
        if (teto.isSleeping() || teto.isOffended() || teto.isResting() || teto.isFrightened() || teto.isBoosting()
                || teto.hasPassengers() || teto.getTarget() != null || teto.isBusyWithAction() || teto.isCalled()) {
            return;
        }
        if (owner.getEntityWorld() != teto.getEntityWorld() || teto.squaredDistanceTo(owner) > 36.0D) {
            return;
        }
        if (teto.getRandom().nextFloat() > 0.25F) {
            return;
        }
        ItemStack gift;
        String line;
        boolean comfort = teto.sadness >= 50 && teto.sadness >= teto.joy;
        if (comfort) {
            gift = new ItemStack(Items.BAKED_POTATO);
            line = "offering_comfort";
        } else if (teto.progression.isRomanceUnlocked() && teto.getRandom().nextBoolean()) {
            Item[] flowers = {Items.POPPY, Items.DANDELION, Items.CORNFLOWER, Items.OXEYE_DAISY,
                    Items.PINK_TULIP, Items.LILY_OF_THE_VALLEY};
            gift = new ItemStack(flowers[teto.getRandom().nextInt(flowers.length)]);
            line = "offering_flower";
        } else if (teto.joy >= 55 && teto.getRandom().nextFloat() < 0.5F) {
            gift = new ItemStack(teto.getRandom().nextBoolean() ? Items.SWEET_BERRIES : Items.APPLE);
            line = "offering_snack";
        } else {
            Item[] flowers = {Items.POPPY, Items.DANDELION, Items.CORNFLOWER, Items.OXEYE_DAISY};
            gift = new ItemStack(flowers[teto.getRandom().nextInt(flowers.length)]);
            line = "offering_gift";
        }
        if (!(teto.getEntityWorld() instanceof ServerWorld world)) {
            return;
        }
        teto.offeringCooldown = 7200 + teto.getRandom().nextInt(7200);
        teto.dialogue.pause();
        Vec3d from = new Vec3d(teto.getX(), teto.getY() + 1.2D, teto.getZ());
        Vec3d toward = owner.getEntityPos().add(0.0D, 0.8D, 0.0D).subtract(from);
        if (toward.lengthSquared() < 1.0E-4D) {
            toward = teto.getRotationVector();
        }
        Vec3d velocity = toward.normalize().multiply(0.28D).add(0.0D, 0.16D, 0.0D);
        ItemEntity item = new ItemEntity(world, from.x, from.y, from.z, gift, velocity.x, velocity.y, velocity.z);
        item.setToDefaultPickupDelay();
        world.spawnEntity(item);
        world.spawnParticles(ParticleTypes.HEART, from.x, from.y + 0.2D, from.z, 4, 0.2D, 0.2D, 0.2D, 0.01D);
        teto.audio.soft(TetoSound.GIFT);
        teto.addEmotion(2, 0, 0, 0);
        teto.getLookControl().lookAt(owner, 30.0F, 30.0F);
        teto.sayChat(line);
    }

    /** Shared-time counter: quiet daily notes and brighter milestone anniversaries. */
    void onDayTogether() {
        boolean milestone = teto.daysTogether == 1 || teto.daysTogether == 7 || teto.daysTogether == 30
                || teto.daysTogether % 100 == 0;
        if (milestone) {
            teto.sayChat("anniversary", teto.daysTogether);
            teto.addEmotion(10, -4, -2, -2);
            if (teto.progression.isRomanceUnlocked()) {
                teto.addProgressionStat(StatType.ROMANCE_MOMENTS, 1);
            }
            if (teto.getEntityWorld() instanceof ServerWorld world) {
                world.spawnParticles(ParticleTypes.HEART, teto.getX(), teto.getY() + 1.6D, teto.getZ(),
                        8, 0.35D, 0.35D, 0.35D, 0.02D);
            }
        } else if (teto.getRandom().nextFloat() < 0.4F) {
            teto.sayChat("day_together", teto.daysTogether);
            teto.addEmotion(2, 0, 0, 0);
        }
    }

    /** Remembers a recent significant event and brings it up in a later chat line. */
    void remember(String key) {
        if (!teto.attention.record(key)) return;
        teto.memory = key;
        teto.memoryAge = 0;
    }

    void clearMemory() {
        teto.memory = "";
        teto.memoryAge = 0;
    }

    /** Any accepted care action resets the neglect timer and payoffs a pending attention request. */
    void noteAffection() {
        teto.affectionAge = 0;
        if (teto.attentionAsked) {
            teto.attentionAsked = false;
            if (!teto.isOffended()) {
                teto.addEmotion(6, -3, -1, -1);
                teto.sayChat("attention_met");
                if (teto.getEntityWorld() instanceof ServerWorld world) {
                    world.spawnParticles(ParticleTypes.HEART, teto.getX(), teto.getY() + 1.4D, teto.getZ(),
                            4, 0.25D, 0.25D, 0.25D, 0.01D);
                }
            }
        }
    }

    String currentWish() {
        return teto.wish;
    }

    int daysTogether() {
        return teto.daysTogether;
    }

    boolean canStartCuriosity() {
        if (teto.curioCooldown > 0 || teto.age < 200) {
            return false;
        }
        if (teto.isSleeping() || teto.isBusyWithAction() || teto.isBoosting() || teto.hasPassengers()
                || teto.getTarget() != null || teto.isFrightened() || teto.isRegrouping() || teto.isEscapingFluid()
                || teto.isHeadingToBed() || teto.isResting() || teto.isOffended() || teto.isCalled()
                || teto.isBedLocked() || teto.isWeakFromHunger() || teto.mode() == TetoMode.STAY) {
            return false;
        }
        LivingEntity owner = teto.getOwner();
        if (owner == null || teto.squaredDistanceTo(owner) > 196.0D) {
            return false;
        }
        if (teto.mode() == TetoMode.FOLLOW) {
            if (teto.squaredDistanceTo(owner) > 25 || !teto.getNavigation().isIdle()) return false;
            double speedSq = owner.getVelocity().x * owner.getVelocity().x + owner.getVelocity().z * owner.getVelocity().z;
            if (owner.isSprinting() || owner.hasVehicle() || speedSq > 0.02D) {
                return false;
            }
        }
        return true;
    }

    boolean canContinueCuriosity() {
        if (teto.isSleeping() || teto.isBusyWithAction() || teto.isBoosting() || teto.hasPassengers()
                || teto.getTarget() != null || teto.isFrightened() || teto.isRegrouping() || teto.isEscapingFluid()
                || teto.isHeadingToBed() || teto.isResting() || teto.isOffended() || teto.isCalled()
                || teto.isBedLocked() || teto.isWeakFromHunger() || teto.mode() == TetoMode.STAY) {
            return false;
        }
        LivingEntity owner = teto.getOwner();
        return teto.mode() == TetoMode.WANDER || owner != null && teto.squaredDistanceTo(owner) <= 36.0D
                && !owner.isSprinting() && !owner.hasVehicle() && owner.getVelocity().horizontalLengthSquared() <= 0.02D;
    }

    void noCuriosityFound() {
        teto.curioCooldown = 60 + teto.getRandom().nextInt(80);
    }

    void abandonCuriosity() {
        teto.curioCooldown = 600 + teto.getRandom().nextInt(600);
    }

    BlockPos findCuriosityTarget() {
        if (!(teto.getEntityWorld() instanceof ServerWorld world)) {
            return null;
        }
        LivingEntity owner = teto.getOwner();
        for (int attempt = 0; attempt < 16; attempt++) {
            int dx = teto.getRandom().nextInt(9) - 4;
            int dz = teto.getRandom().nextInt(9) - 4;
            int dy = teto.getRandom().nextInt(4) - 1;
            if (dx == 0 && dz == 0) {
                continue;
            }
            BlockPos pos = teto.getBlockPos().add(dx, dy, dz);
            if (teto.curiosityKind(world.getBlockState(pos)) == null || !world.isAir(pos.up())) {
                continue;
            }
            if (owner != null && teto.mode() == TetoMode.FOLLOW) {
                double ox = pos.getX() + 0.5D - owner.getX();
                double oz = pos.getZ() + 0.5D - owner.getZ();
                if (ox * ox + oz * oz > 42.0D) {
                    continue;
                }
            }
            return pos;
        }
        return null;
    }

    String curiosityKind(BlockState state) {
        if (state.isIn(BlockTags.SMALL_FLOWERS) || state.isOf(Blocks.SUNFLOWER) || state.isOf(Blocks.LILAC)
                || state.isOf(Blocks.ROSE_BUSH) || state.isOf(Blocks.PEONY)) {
            return "flower";
        }
        if (state.isOf(Blocks.JUKEBOX) || state.isOf(Blocks.NOTE_BLOCK) || state.isOf(Blocks.BELL)) {
            return "music";
        }
        if (state.isOf(Blocks.CHEST) || state.isOf(Blocks.TRAPPED_CHEST) || state.isOf(Blocks.BARREL)
                || state.isOf(Blocks.CRAFTING_TABLE) || state.isOf(Blocks.SMITHING_TABLE) || state.isOf(Blocks.LOOM)) {
            return "treasure";
        }
        if (state.isOf(Blocks.CAMPFIRE) || state.isOf(Blocks.SOUL_CAMPFIRE) || state.isOf(Blocks.CAKE)
                || state.isOf(Blocks.PUMPKIN)) {
            return "cozy";
        }
        if (state.isIn(BlockTags.LEAVES)) {
            return "leaves";
        }
        if (state.isOf(Blocks.AMETHYST_CLUSTER) || state.isOf(Blocks.GLOWSTONE) || state.isOf(Blocks.SEA_LANTERN)
                || state.isOf(Blocks.SHROOMLIGHT) || state.isOf(Blocks.GOLD_BLOCK) || state.isOf(Blocks.DIAMOND_BLOCK)) {
            return "shiny";
        }
        return null;
    }

    String curioKey(String kind, boolean first) {
        return switch (kind) {
            case "music" -> first ? "chat.tetogotchi.curio_music_1" : "chat.tetogotchi.curio_music_2";
            case "treasure" -> first ? "chat.tetogotchi.curio_treasure_1" : "chat.tetogotchi.curio_treasure_2";
            case "cozy" -> first ? "chat.tetogotchi.curio_cozy_1" : "chat.tetogotchi.curio_cozy_2";
            case "leaves" -> first ? "chat.tetogotchi.curio_leaves_1" : "chat.tetogotchi.curio_leaves_2";
            case "shiny" -> first ? "chat.tetogotchi.curio_shiny_1" : "chat.tetogotchi.curio_shiny_2";
            default -> first ? "chat.tetogotchi.curio_flower_1" : "chat.tetogotchi.curio_flower_2";
        };
    }

    /** Finishes a curiosity inspection with a mood boost and a fitting comment. */
    void completeCuriosity(BlockPos pos, String kind) {
        if (kind.equals("favorite_spot")) {
            if (teto.life.atFavoriteSpot(pos) && !teto.dialogue.busy()) {
                teto.sayChat("favorite_spot");
                teto.dialogue.pause();
                teto.addEmotion(4, -2, 0, 0);
            }
            teto.curioCooldown = 1200;
            return;
        }
        if (teto.getEntityWorld() instanceof ServerWorld world) {
            String actual = teto.curiosityKind(world.getBlockState(pos));
            if (kind.equals(actual)) {
                if (!teto.dialogue.busy() && teto.getRandom().nextInt(3) == 0) {
                    teto.dialogue.pause();
                    teto.sayChat(teto.curioKey(kind, teto.getRandom().nextBoolean()));
                }
                teto.addEmotion(3, -1, 0, 0);
                if ("flower".equals(kind)) {
                    teto.life.rememberSpot(false);
                    teto.addShyness(2);
                }
                world.spawnParticles(ParticleTypes.NOTE, teto.getX(), teto.getY() + 1.8D, teto.getZ(),
                        2, 0.15D, 0.1D, 0.15D, 0.0D);
                teto.audio.soft(TetoSound.NOTICE);
            }
        }
        teto.curioCooldown = 600 + teto.getRandom().nextInt(1400);
    }
}
