package com.tetogotchi.progression;

import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.entity.TetoGuard;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.block.BlockState;
import net.minecraft.block.CropBlock;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Server-side hooks that feed companion progression from normal player actions. */
public final class ProgressionHooks {
    private static final double COMPANION_RADIUS = 16.0D;

    private ProgressionHooks() {
    }

    public static void register() {
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
            if (!(world instanceof ServerWorld serverWorld) || !(player instanceof ServerPlayerEntity serverPlayer)) {
                return;
            }
            Optional<TetoEntity> companion = findNearbyOwned(serverPlayer, COMPANION_RADIUS);
            if (companion.isEmpty()) {
                return;
            }
            TetoEntity teto = companion.get();
            if (teto.isSleeping()) {
                return;
            }
            teto.onOwnerMinedBlock(state, serverPlayer.getMainHandStack());
            if (state.getBlock() instanceof CropBlock crop && crop.isMature(state)) {
                grantGardeningBonus(serverWorld, serverPlayer, pos, state, teto);
            }
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((victim, source) -> {
            if (!(victim instanceof Monster)) return;
            if (source.getAttacker() instanceof TetoEntity pet) {
                TetoGuard.afterDeath(victim, source, pet);
            } else if (source.getAttacker() instanceof ServerPlayerEntity player) {
                findNearbyOwned(player, COMPANION_RADIUS).ifPresent(pet -> TetoGuard.afterDeath(victim, source, pet));
            }
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> server.execute(() -> {
            ServerPlayerEntity player = handler.player;
            findNearbyOwned(player, 48.0D).ifPresent(teto -> teto.syncToOwner(player));
        }));
    }

    private static void grantGardeningBonus(ServerWorld world, ServerPlayerEntity player, net.minecraft.util.math.BlockPos pos,
                                            BlockState state, TetoEntity teto) {
        int level = teto.progression().getLevel(SkillBranch.GARDENING);
        if (level <= 0) {
            return;
        }
        double chance = Math.min(0.5D, level * 0.04D);
        if (world.random.nextDouble() >= chance) {
            return;
        }
        Item bonus = bonusCrop(state);
        if (bonus == null) {
            return;
        }
        ItemStack stack = new ItemStack(bonus, 1);
        ItemEntity drop = new ItemEntity(world, pos.getX() + 0.5D, pos.getY() + 0.4D, pos.getZ() + 0.5D, stack);
        drop.setPickupDelay(10);
        world.spawnEntity(drop);
        teto.progression().addSkillXp(SkillBranch.GARDENING, 2);
    }

    private static Item bonusCrop(BlockState state) {
        if (state.isOf(net.minecraft.block.Blocks.WHEAT)) {
            return Items.WHEAT;
        }
        if (state.isOf(net.minecraft.block.Blocks.CARROTS)) {
            return Items.CARROT;
        }
        if (state.isOf(net.minecraft.block.Blocks.POTATOES)) {
            return Items.POTATO;
        }
        if (state.isOf(net.minecraft.block.Blocks.BEETROOTS)) {
            return Items.BEETROOT;
        }
        return null;
    }

    public static Optional<TetoEntity> findNearbyOwned(ServerPlayerEntity player, double radius) {
        ServerWorld world = player.getEntityWorld();
        Box box = player.getBoundingBox().expand(radius, 8.0D, radius);
        List<TetoEntity> candidates = world.getEntitiesByClass(TetoEntity.class, box,
                teto -> teto.isAlive() && teto.isOwner(player) && player.squaredDistanceTo(teto) <= radius * radius);
        return candidates.stream().min(Comparator.comparingDouble(player::squaredDistanceTo));
    }
}
