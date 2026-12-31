package com.tetogotchi.item;

import com.tetogotchi.entity.TetoCompanionManager;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.SpawnEggItem;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;

/**
 * Spawn egg for the player's single Teto companion. Instead of spawning an arbitrary extra mob, it
 * restores/calls the user's existing companion (or spawns the first one) at the clicked block and
 * binds it to the player who used the egg. Ownership is assigned server-side only.
 */
public final class TetoSpawnEggItem extends SpawnEggItem {
    public TetoSpawnEggItem(Settings settings) {
        super(settings);
    }

    @Override
    public ActionResult useOnBlock(ItemUsageContext context) {
        PlayerEntity player = context.getPlayer();
        if (player == null || !(context.getWorld() instanceof ServerWorld serverWorld)) {
            return ActionResult.PASS;
        }
        if (!(player instanceof ServerPlayerEntity serverPlayer)) {
            return ActionResult.FAIL;
        }
        if (serverPlayer.isSpectator()) {
            return ActionResult.FAIL;
        }
        if (TetoCompanionManager.spawnOrRestoreForEgg(serverPlayer, serverWorld, context.getBlockPos().up()) == null) {
            return ActionResult.FAIL;
        }
        if (!serverPlayer.isCreative()) {
            context.getStack().decrement(1);
        }
        return ActionResult.SUCCESS;
    }
}
