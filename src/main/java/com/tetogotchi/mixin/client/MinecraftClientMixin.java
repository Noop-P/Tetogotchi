package com.tetogotchi.mixin.client;

import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.network.TetoActionPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.util.hit.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Middle mouse button (default pick-item key) mounts an owned Teto when the player aims at her
 * with an empty main hand. Vanilla pick-item behaviour is only skipped in that exact case.
 */
@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
    @Inject(method = "doItemUse", at = @At("HEAD"), cancellable = true)
    private void tetogotchi$throwSnow(CallbackInfo ci) {
        var client = MinecraftClient.getInstance();
        if (client.player == null || client.world == null || client.currentScreen != null || client.player.isSpectator()
                || !com.tetogotchi.entity.WinterGames.canThrow(client.player)) return;
        int id = com.tetogotchi.client.ClientTetoState.companionEntityId();
        if (client.world.getEntityById(id) instanceof TetoEntity pet && pet.isOwner(client.player)
                && com.tetogotchi.entity.WinterGames.snowballFight(pet)) {
            ClientPlayNetworking.send(new TetoActionPayload(id, TetoActionPayload.Action.THROW_SNOW));
            ci.cancel();
        }
    }

    @Inject(method = "doItemPick", at = @At("HEAD"), cancellable = true)
    private void tetogotchi$middleClickMount(CallbackInfo ci) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.currentScreen != null || client.player.getVehicle() != null
                || !client.player.getMainHandStack().isEmpty()) {
            return;
        }
        if (client.crosshairTarget instanceof EntityHitResult hit) {
            Entity target = hit.getEntity();
            if (target instanceof TetoEntity teto && teto.isOwner(client.player)
                    && client.player.squaredDistanceTo(teto) <= 36.0D) {
                if (ClientPlayNetworking.canSend(TetoActionPayload.ID)) {
                    ClientPlayNetworking.send(new TetoActionPayload(teto.getId(), TetoActionPayload.Action.TOGGLE_MOUNT));
                }
                ci.cancel();
            }
        }
    }
}
