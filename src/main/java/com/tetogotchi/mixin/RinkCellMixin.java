package com.tetogotchi.mixin;

import com.tetogotchi.entity.RinkSurface;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.WorldChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WorldChunk.class)
abstract class RinkCellMixin {
    @Inject(method="setBlockState", at=@At("RETURN"))
    private void tetogotchi$forgetSurface(BlockPos pos, BlockState state, int flags, CallbackInfoReturnable<BlockState> ci) {
        var old=ci.getReturnValue();
        if (old==null || old.isOf(state.getBlock()) || !(old.isOf(Blocks.ICE) || old.isOf(Blocks.PACKED_ICE)
                || old.isOf(Blocks.BLUE_ICE) || old.isOf(Blocks.WATER))) return;
        var chunk=(WorldChunk)(Object)this;
        if (chunk.getWorld() instanceof ServerWorld) RinkSurface.replaced(chunk,pos);
    }
}
