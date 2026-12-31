package com.tetogotchi.entity;

import com.tetogotchi.TetogotchiConfig;
import com.tetogotchi.progression.ProgressNode;
import com.tetogotchi.progression.ProgressTree;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.StatType;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttributeModifiersComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import com.tetogotchi.registry.TetoSound;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import org.jetbrains.annotations.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Progression subsystem: stats, progress tree nodes, rewards, dev tools and skill attributes.
 * Server-side subsystem extracted from {@link TetoEntity}; all state lives on the entity.
 */
final class TetoProgression {
    private final TetoEntity teto;

    TetoProgression(TetoEntity teto) {
        this.teto = teto;
    }

    void addProgressionStat(StatType type, int amount) {
        if (amount > 0) {
            teto.progression.addStat(type, amount);
        }
    }

    /**
     * Marks every available node whose mission counter has reached its target as "ready": Teto gets
     * her rewards automatically, the owner sees a full-screen notice and confirms the claim in the
     * progress tree (which grants the player rewards and completes the node).
     */
    List<ProgressNode> refreshProgressTree() {
        ProgressTree tree = ProgressTree.get();
        List<ProgressNode> newlyCompleted = new ArrayList<>();
        for (ProgressNode node : tree.nodes().values()) {
            if (!tree.isAvailable(teto.progression, node)) {
                continue;
            }
            if (tree.progress(teto.progression, node) == node.missionTarget() && teto.progression.markReady(node.id())) {
                teto.grantNodeRewards(node);
                newlyCompleted.add(node);
            }
        }
        if (!newlyCompleted.isEmpty()) {
            ProgressNode latest = newlyCompleted.getLast();
            teto.sayChat("node_complete", Text.translatable(latest.nameKey()));
            teto.notifyQuestComplete(latest);
            if (teto.getOwner() instanceof ServerPlayerEntity owner) {
                teto.syncToOwner(owner);
            }
        }
        return newlyCompleted;
    }

    /** Full-screen title notice telling the owner a mission is done and awaits confirmation in the tree. */
    void notifyQuestComplete(ProgressNode node) {
        // The chat message is enough during the vows. A full-screen title would hide her face.
        if (teto.romance.celebrating()) return;
        teto.attention.celebrate();
        teto.audio.progress(TetoSound.UNLOCK);
        if (!(teto.getOwner() instanceof ServerPlayerEntity owner)) {
            return;
        }
        owner.networkHandler.sendPacket(new TitleFadeS2CPacket(10, 70, 20));
        owner.networkHandler.sendPacket(new TitleS2CPacket(
                Text.translatable("screen.tetogotchi.toast.quest_complete").formatted(Formatting.LIGHT_PURPLE)));
        owner.networkHandler.sendPacket(new SubtitleS2CPacket(
                Text.translatable("screen.tetogotchi.toast.claim_in_tree", Text.translatable(node.nameKey())).formatted(Formatting.GOLD)));
    }

    /** Player-confirmed reward claim from the progress tree: validates the ready node and pays the owner. */
    void claimNode(ServerPlayerEntity player, String nodeId) {
        if (!teto.isOwner(player) || !teto.isAlive() || nodeId == null) {
            return;
        }
        ProgressTree tree = ProgressTree.get();
        ProgressNode node = tree.node(nodeId);
        if (node == null || !teto.progression.isReady(nodeId) || teto.progression.isCompleted(nodeId)) {
            player.sendMessage(Text.translatable("message.tetogotchi.claim_not_ready").formatted(Formatting.GRAY), true);
            return;
        }
        teto.progression.complete(nodeId);
        teto.grantPlayerRewards(player, node);
        player.sendMessage(Text.translatable("message.tetogotchi.claim_success", Text.translatable(node.nameKey()))
                .formatted(Formatting.GREEN), false);
        teto.audio.progress(TetoSound.CLAIM);
        teto.syncToOwner(player);
        teto.refreshProgressTree();
    }

    /** Pays the player's share of a claimed node: experience points and reward items. */
    void grantPlayerRewards(ServerPlayerEntity player, ProgressNode node) {
        int xp = 0;
        for (int amount : node.xpRewards().values()) {
            xp += amount;
        }
        if (xp > 0) {
            player.addExperience(xp);
        }
        node.itemRewards().forEach((itemId, amount) -> {
            Item item = Registries.ITEM.get(itemId);
            if (item == null || item == Items.AIR) {
                return;
            }
            ItemStack reward = new ItemStack(item, amount);
            if (!player.giveItemStack(reward)) {
                player.dropItem(reward, false);
            }
        });
    }

    /** Dev-tools key 1: makes Teto say a random line from her whole phrase book. */
    void devTriggerPhrase(ServerPlayerEntity player) {
        if (!teto.isOwner(player) || !teto.isAlive()) {
            return;
        }
        String[] keys = {"idle_1", "idle_5", "joke_1", "joke_2", "joke_3", "pickup_1", "pickup_2", "pickup_3",
                "hobby_1", "food_1", "weather_sun", "romance_1", "romance_5", "tease_1", "tease_2",
                "kiss_ask", "chore_mine", "chore_farm", "hungry", "level_up", "gift_1", "battle_cry"};
        String key = keys[teto.getRandom().nextInt(keys.length)];
        if (key.equals("level_up")) {
            teto.sayChat(key, SkillBranch.FRIENDSHIP.displayName());
        } else {
            teto.sayChat(key);
        }
        player.sendMessage(Text.translatable("message.tetogotchi.dev_phrase", key).formatted(Formatting.GOLD), false);
    }

    /** Dev-tools key 2: marks the next mission as ready (Teto reward + full-screen notice). */
    void devReadyNextNode(ServerPlayerEntity player) {
        if (!teto.isOwner(player) || !teto.isAlive() || !(teto.getEntityWorld() instanceof ServerWorld)) {
            return;
        }
        ProgressTree tree = ProgressTree.get();
        for (ProgressNode node : tree.nodes().values()) {
            if (!tree.isAvailable(teto.progression, node) || node.missionType() == StatType.WEDDING_PLANS) {
                continue;
            }
            if (teto.progression.markReady(node.id())) {
                teto.grantNodeRewards(node);
                teto.sayChat("node_complete", Text.translatable(node.nameKey()));
                teto.notifyQuestComplete(node);
                player.sendMessage(Text.translatable("message.tetogotchi.dev_ready", Text.translatable(node.nameKey()))
                        .formatted(Formatting.GOLD), false);
                teto.refreshProgressTree();
                teto.syncToOwner(player);
            }
            return;
        }
        player.sendMessage(Text.translatable("message.tetogotchi.dev_nothing").formatted(Formatting.GRAY), true);
    }

    /** Dev-tools key 3: confirms/claims the first ready node for the player, like pressing Confirm in the tree. */
    void devCompleteNextNode(ServerPlayerEntity player) {
        if (!teto.isOwner(player) || !teto.isAlive()) {
            return;
        }
        for (String nodeId : teto.progression.readyNodes()) {
            if (!teto.progression.isCompleted(nodeId)) {
                teto.claimNode(player, nodeId);
                return;
            }
        }
        player.sendMessage(Text.translatable("message.tetogotchi.dev_nothing").formatted(Formatting.GRAY), true);
    }

    /** Dev-tools key 4: grants a burst of stats and skill XP to test several nodes at once. */
    void devGrantStats(ServerPlayerEntity player) {
        if (!teto.isOwner(player) || !teto.isAlive()) {
            return;
        }
        for (StatType type : StatType.values()) {
            if (type != StatType.WEDDING_PLANS) teto.addProgressionStat(type, 5);
        }
        for (SkillBranch branch : SkillBranch.values()) {
            teto.progression.addSkillXp(branch, 60);
        }
        teto.applySkillAttributes();
        teto.refreshProgressTree();
        teto.syncToOwner(player);
        player.sendMessage(Text.translatable("message.tetogotchi.dev_stats").formatted(Formatting.GOLD), true);
    }

    /** Chore helper used by autonomous work goals: stat + skill XP + emotional lift + progress refresh. */
    boolean addChoreProgress(@Nullable StatType statType, int statAmount, SkillBranch branch, int xp, String chatKey) {
        if (branch == SkillBranch.MINING) teto.attention.record("mining");
        if (branch == SkillBranch.GARDENING) teto.attention.record("garden");
        if (statType == StatType.BUILD_PENS) teto.attention.record("pen");
        if (statType == StatType.BREED_ANIMALS) teto.attention.record("animals");
        if (statType != null) {
            teto.addProgressionStat(statType, statAmount);
        }
        boolean leveled = xp > 0 && teto.progression.addSkillXp(branch, xp);
        teto.fatigue = Math.min(100, teto.fatigue + 8);
        teto.addEmotion(4, -2, -4, -4);
        teto.sayChat(chatKey);
        if (leveled) {
            teto.sayChat("level_up", branch.displayName());
        }
        teto.applySkillAttributes();
        teto.refreshProgressTree();
        return leveled;
    }

    void grantNodeRewards(ProgressNode node) {
        node.xpRewards().forEach(teto.progression::addSkillXp);
        node.itemRewards().forEach((itemId, amount) -> {
            Item item = Registries.ITEM.get(itemId);
            if (item == null || item == Items.AIR) {
                return;
            }
            ItemStack reward = new ItemStack(item, amount);
            teto.tryEquipRewardWeapon(reward);
            if (reward.isEmpty()) {
                return;
            }
            ItemStack remainder = teto.inventory.insertBackpack(reward);
            if (!remainder.isEmpty() && teto.getEntityWorld() instanceof ServerWorld serverWorld) {
                serverWorld.spawnEntity(new ItemEntity(serverWorld, teto.getX(), teto.getY() + 1.0D, teto.getZ(), remainder));
            }
        });
        // Only signWedding may establish marriage, even with legacy counters or custom rewards.
        node.unlocks().stream().filter(key -> !com.tetogotchi.progression.TetogotchiData.UNLOCK_WEDDING.equals(key))
                .forEach(teto.progression::addUnlock);
        teto.tracker().set(TetoEntity.SONIC_TIER, teto.progression.sonicTier());
        teto.applySkillAttributes();
    }

    /** Equips a better weapon reward directly into Teto's weapon slot; older weapons move to the backpack. */
    boolean tryEquipRewardWeapon(ItemStack reward) {
        if (!TetoInventory.isWeapon(reward) || reward.isEmpty()) {
            return false;
        }
        ItemStack current = teto.inventory.getWeapon();
        if (!current.isEmpty() && weaponAttackDamage(reward) <= weaponAttackDamage(current)) {
            return false;
        }
        ItemStack equipped = reward.copyWithCount(1);
        if (!current.isEmpty()) {
            ItemStack leftover = teto.inventory.insertBackpack(current.copy());
            if (!leftover.isEmpty() && teto.getEntityWorld() instanceof ServerWorld serverWorld) {
                serverWorld.spawnEntity(new ItemEntity(serverWorld, teto.getX(), teto.getY() + 1.0D, teto.getZ(), leftover));
            }
        }
        teto.inventory.setWeapon(equipped);
        teto.superEquipStack(EquipmentSlot.MAINHAND, equipped.copy());
        teto.tracker().set(TetoEntity.WEAPON_STACK, equipped.copy());
        reward.decrement(1);
        return true;
    }

    static double weaponAttackDamage(ItemStack stack) {
        AttributeModifiersComponent modifiers = stack.getOrDefault(DataComponentTypes.ATTRIBUTE_MODIFIERS, AttributeModifiersComponent.DEFAULT);
        return modifiers.applyOperations(EntityAttributes.ATTACK_DAMAGE, 0.0D, EquipmentSlot.MAINHAND);
    }

    void onOreUpgrade(SkillBranch branch, int xp, ServerPlayerEntity player) {
        int before = teto.progression.getXp(branch);
        boolean leveled = teto.progression.addSkillXp(branch, xp);
        int gained = teto.progression.getXp(branch) - before;
        if (gained <= 0) return;
        teto.addProgressionStat(StatType.ORE_UPGRADES, 1);
        teto.applySkillAttributes();
        teto.refreshProgressTree();
        player.sendMessage(Text.translatable("message.tetogotchi.ore_upgrade", gained, branch.displayName()).formatted(Formatting.AQUA), true);
        if (leveled) {
            teto.sayChat("level_up", branch.displayName());
        }
    }

    void applySkillAttributes() {
        int combat = teto.progression.getLevel(SkillBranch.COMBAT);
        applyModifier(EntityAttributes.MAX_HEALTH, TetoEntity.MAX_HEALTH_BONUS_ID, combat * 2.0D);
        applyModifier(EntityAttributes.ATTACK_DAMAGE, TetoEntity.ATTACK_BONUS_ID, combat * 0.8D);
        applyModifier(EntityAttributes.ATTACK_KNOCKBACK, TetoEntity.KNOCKBACK_BONUS_ID, combat * 0.05D);
        applyModifier(EntityAttributes.MOVEMENT_SPEED, TetoEntity.SPEED_BONUS_ID,
                teto.progression.getLevel(SkillBranch.MINING) * 0.0075D);
        applyModifier(EntityAttributes.MOVEMENT_SPEED, TetoEntity.COMBAT_SPEED_BONUS_ID, combat * 0.005D);
        boolean moving = teto.isSleepy() && !teto.isSleeping();
        applyModifier(EntityAttributes.MOVEMENT_SPEED, TetoEntity.SLEEPY_SPEED_ID, moving ? -0.35D : 0.0D,
                EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        applyModifier(EntityAttributes.MOVEMENT_SPEED, TetoEntity.HUNGER_WEAK_SPEED_ID, teto.isWeakFromHunger() ? -0.25D : 0.0D,
                EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        double tiredFactor = teto.tiredTicks > 0 ? TetogotchiConfig.get().tiredSpeedMultiplier - 1.0D : 0.0D;
        applyModifier(EntityAttributes.MOVEMENT_SPEED, TetoEntity.TIRED_SPEED_ID, tiredFactor,
                EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        float max = teto.getMaxHealth();
        if (teto.getHealth() > max) {
            teto.setHealth(max);
        }
    }

    void applyModifier(RegistryEntry<EntityAttribute> attribute, Identifier id, double amount) {
        applyModifier(attribute, id, amount, EntityAttributeModifier.Operation.ADD_VALUE);
    }

    void applyModifier(RegistryEntry<EntityAttribute> attribute, Identifier id, double amount,
                               EntityAttributeModifier.Operation operation) {
        EntityAttributeInstance instance = teto.getAttributeInstance(attribute);
        if (instance == null) {
            return;
        }
        instance.removeModifier(id);
        if (amount != 0.0D) {
            instance.addPersistentModifier(new EntityAttributeModifier(id, amount, operation));
        }
    }
}
