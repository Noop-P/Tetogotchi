package com.tetogotchi.item;

import com.tetogotchi.entity.WinterGames;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.world.World;

public final class HotChocolateItem extends Item {
    public HotChocolateItem(Settings settings) { super(settings); }

    @Override public ItemStack finishUsing(ItemStack stack, World world, LivingEntity user) {
        boolean shared = user instanceof ServerPlayerEntity && user.getActiveItem()==stack
                && user.getItemUseTimeLeft()<=0 && stack.isOf(this);
        var result = super.finishUsing(stack, world, user);
        if (shared && user instanceof ServerPlayerEntity owner) WinterGames.finishedCocoa(owner, stack);
        return result;
    }
}
