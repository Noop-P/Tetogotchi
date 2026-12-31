package com.tetogotchi.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.tetogotchi.entity.TetoCompanionManager;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerWorld.class)
abstract class SleepSkipMixin {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/world/SleepManager;canResetTime(ILjava/util/List;)Z"))
    private boolean tetogotchi$dream(net.minecraft.server.world.SleepManager manager, int percent,
            java.util.List<net.minecraft.server.network.ServerPlayerEntity> players, Operation<Boolean> original) {
        return original.call(manager,percent,players) && (players.size() != 1 || !TetoCompanionManager.dreaming(players.getFirst()));
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/world/ServerWorld;setTimeOfDay(J)V"))
    private void tetogotchi$skipNight(ServerWorld world, long time, Operation<Void> original) {
        long before = world.getTimeOfDay();
        original.call(world, time);
        long after = world.getTimeOfDay();
        for (var player : world.getPlayers()) TetoCompanionManager.slept(player, before, after);
    }
}
