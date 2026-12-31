package com.tetogotchi.mixin.client;

import com.tetogotchi.client.WinterEffects;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.render.chunk.ChunkRendererRegion;
import net.minecraft.client.render.chunk.SectionBuilder;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.LightType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Only the terrain mesh sees the powder. Never changes blocks, collisions or crop lighting. */
@Mixin(SectionBuilder.class)
abstract class WinterGroundMixin {
    @Redirect(method = "build", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/chunk/ChunkRendererRegion;getBlockState(Lnet/minecraft/util/math/BlockPos;)Lnet/minecraft/block/BlockState;"))
    private BlockState tetogotchi$powder(ChunkRendererRegion region, BlockPos pos) {
        var state = region.getBlockState(pos);
        if (!WinterEffects.snowy() || !state.isOf(Blocks.AIR)) return state;
        var below = region.getBlockState(pos.down());
        if (below.isAir() || !(below.isIn(BlockTags.SAND) || below.isIn(BlockTags.DIRT) || below.isIn(BlockTags.LEAVES)
                || below.isOf(Blocks.STONE) || below.isOf(Blocks.GRAVEL) || below.isOf(Blocks.SANDSTONE))) return state;
        if (region.getLightLevel(LightType.SKY, pos) < 15 || !below.isFullCube(region, pos.down()) && !below.isIn(BlockTags.LEAVES)) return state;
        return Blocks.SNOW.getDefaultState();
    }
}
