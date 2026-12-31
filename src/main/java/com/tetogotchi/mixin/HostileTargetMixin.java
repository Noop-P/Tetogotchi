package com.tetogotchi.mixin;

import com.tetogotchi.entity.TetoEntity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ai.goal.ActiveTargetGoal;
import net.minecraft.entity.mob.AbstractSkeletonEntity;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.PillagerEntity;
import net.minecraft.entity.mob.SpiderEntity;
import net.minecraft.entity.mob.VindicatorEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.entity.mob.ZombifiedPiglinEntity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ZombieEntity.class, AbstractSkeletonEntity.class, SpiderEntity.class, CreeperEntity.class,
        PillagerEntity.class, VindicatorEntity.class})
abstract class HostileTargetMixin extends HostileEntity {
    protected HostileTargetMixin(EntityType<? extends HostileEntity> type, World world) {
        super(type, world);
    }

    @Inject(method = "initGoals", at = @At("TAIL"))
    private void tetogotchi$targetCompanion(CallbackInfo ci) {
        HostileEntity mob = this;
        if (mob instanceof ZombifiedPiglinEntity) return;
        // Keep vanilla target selection, visibility, team checks and higher priority targets.
        targetSelector.add(6, new ActiveTargetGoal<>(this, TetoEntity.class, 10, true, false,
                (target, world) -> squaredDistanceTo(target) <= 144 && (!(mob instanceof SpiderEntity) || getBrightnessAtEyes() < 0.5F)));
    }
}
