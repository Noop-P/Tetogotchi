package com.tetogotchi.mixin.client;

import com.tetogotchi.client.render.TetoEntityRenderState;
import net.minecraft.client.render.entity.EntityRenderManager;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.state.EntityRenderState;
import net.minecraft.entity.EntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/**
 * Vanilla picks the player renderer for every {@code PlayerEntityRenderState}. Teto's render state
 * extends it to reuse biped animations, so the registered Teto renderer must be resolved explicitly
 * or the game would draw the default Steve skin instead.
 */
@Mixin(EntityRenderManager.class)
public abstract class EntityRenderManagerMixin {
    @Shadow
    private Map<EntityType<?>, EntityRenderer<?, ?>> renderers;

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Inject(method = "getRenderer(Lnet/minecraft/client/render/entity/state/EntityRenderState;)Lnet/minecraft/client/render/entity/EntityRenderer;",
            at = @At("HEAD"), cancellable = true)
    private void tetogotchi$useTetoRenderer(EntityRenderState state, CallbackInfoReturnable<EntityRenderer<?, ?>> cir) {
        if (state instanceof TetoEntityRenderState) {
            cir.setReturnValue((EntityRenderer) this.renderers.get(state.entityType));
        }
    }
}
