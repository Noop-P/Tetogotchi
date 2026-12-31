package com.tetogotchi.mixin.client;

import com.tetogotchi.client.WinterEffects;
import net.minecraft.client.render.WeatherRendering;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(WeatherRendering.class)
abstract class WinterWeatherMixin {
    @Redirect(method = "buildPrecipitationPieces", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getRainGradient(F)F"))
    private float tetogotchi$flurries(World world, float delta) {
        float original = world.getRainGradient(delta);
        return WinterEffects.snowy() && world.getRegistryKey() == World.OVERWORLD ? Math.max(.38F, original) : original;
    }

    @Redirect(method = "getPrecipitationAt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/biome/Biome;getPrecipitation(Lnet/minecraft/util/math/BlockPos;I)Lnet/minecraft/world/biome/Biome$Precipitation;"))
    private Biome.Precipitation tetogotchi$snow(Biome biome, BlockPos pos, int seaLevel, World world, BlockPos at) {
        return WinterEffects.snowy() && world.getRegistryKey() == World.OVERWORLD ? Biome.Precipitation.SNOW : biome.getPrecipitation(pos, seaLevel);
    }
}
