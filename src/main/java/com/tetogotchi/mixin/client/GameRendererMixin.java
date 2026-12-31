package com.tetogotchi.mixin.client;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.tetogotchi.client.screen.DreamScreen;
import com.tetogotchi.entity.TetoEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Adds a subtle client-only FOV kick while riding a boosting Teto. No gameplay effect. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final private net.minecraft.client.util.memory.ObjectPool pool;

    // Vanilla's sleep overlay is nearly opaque. Leave HUD settings untouched when the dream ends.
    @WrapWithCondition(method="render", at=@At(value="INVOKE", target="Lnet/minecraft/client/gui/hud/InGameHud;render(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V"))
    private boolean tetogotchi$showHud(net.minecraft.client.gui.hud.InGameHud hud, net.minecraft.client.gui.DrawContext context, net.minecraft.client.render.RenderTickCounter ticks) {
        return !(MinecraftClient.getInstance().currentScreen instanceof DreamScreen);
    }

    @Inject(method="renderWorld",at=@At("TAIL"))
    private void tetogotchi$farewell(net.minecraft.client.render.RenderTickCounter ticks,org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        com.tetogotchi.client.FarewellScene.shade(pool);
    }

    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    private void tetogotchi$boostFov(Camera camera, float tickDelta, boolean changingFov, CallbackInfoReturnable<Float> cir) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) {
            return;
        }
        if (changingFov && !camera.isThirdPerson() && camera.getFocusedEntity()==client.player) {
            float zoom = com.tetogotchi.client.AffectionOverlay.zoom(client,tickDelta);
            if (zoom<1) cir.setReturnValue(cir.getReturnValueF()*zoom);
        }
        if (client.player.getVehicle() instanceof TetoEntity teto && teto.isBoosting()) {
            float multiplier = teto.boostTier() >= 2 ? 1.22F : 1.10F;
            cir.setReturnValue(cir.getReturnValueF() * multiplier);
        }
    }
}
