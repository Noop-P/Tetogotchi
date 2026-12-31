package com.tetogotchi.mixin.client;

import com.tetogotchi.client.screen.DreamScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.fog.FogRenderer;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(FogRenderer.class)
abstract class DreamFogMixin {
    @ModifyArgs(method="applyFog(Lnet/minecraft/client/render/Camera;ILnet/minecraft/client/render/RenderTickCounter;FLnet/minecraft/client/world/ClientWorld;)Lorg/joml/Vector4f;",
            at=@At(value="INVOKE", target="Lnet/minecraft/client/render/fog/FogRenderer;applyFog(Ljava/nio/ByteBuffer;ILorg/joml/Vector4f;FFFFFF)V"))
    private void tetogotchi$mist(Args args) {
        if (!(MinecraftClient.getInstance().currentScreen instanceof DreamScreen)) return;
        // The same color is used to clear the framebuffer and to blend distant geometry.
        args.<Vector4f>get(2).set(.205F, .265F, .30F, 1F);
        args.set(3, 1.25F);
        args.set(4, 10.5F);
        args.set(5, 1.25F);
        args.set(6, 10.5F);
        args.set(7, 10.5F);
        args.set(8, 10.5F);
    }
}
