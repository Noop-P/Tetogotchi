package com.tetogotchi.item;

import com.tetogotchi.Tetogotchi;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.ItemStack;
import net.minecraft.item.equipment.ArmorMaterials;
import net.minecraft.item.equipment.EquipmentType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;

public final class WinterWear extends Item {
    public enum Color {
        OLIVE, RED, BLUE, YELLOW, GREEN;
        public final String id=name().toLowerCase(java.util.Locale.ROOT);
        public final Identifier texture=Tetogotchi.id("textures/entity/winter_"+id+".png");
    }
    private final Color color;
    private final boolean gloves;

    private WinterWear(Settings settings,Color color,boolean gloves) {
        super(settings);
        this.color=color;
        this.gloves=gloves;
    }

    public static void register() {
        for (var shade:Color.values()) for(boolean gloves:new boolean[]{false,true}) {
            var key=RegistryKey.of(RegistryKeys.ITEM,Tetogotchi.id(shade.id+(gloves?"_gloves":"_puffer")));
            var settings=new Settings().registryKey(key).maxCount(1);
            if(gloves) settings.equippable(EquipmentSlot.OFFHAND);
            else settings.armor(ArmorMaterials.LEATHER,EquipmentType.CHESTPLATE).equippable(EquipmentSlot.CHEST);
            var item=Registry.register(Registries.ITEM,key,new WinterWear(settings,shade,gloves));
            ItemGroupEvents.modifyEntriesEvent(ItemGroups.COMBAT).register(entries->entries.add(item));
        }
    }

    public static Color color(ItemStack stack,boolean gloves) {
        return stack.getItem() instanceof WinterWear wear && wear.gloves==gloves ? wear.color : null;
    }

    @Override public void inventoryTick(ItemStack stack,ServerWorld world,Entity entity,EquipmentSlot slot) {
        if(!gloves || slot!=EquipmentSlot.OFFHAND || !(entity instanceof ServerPlayerEntity player)
                || player.isSpectator() || !player.isAlive() || player.getOffHandStack()!=stack) return;
        // Regeneration ticks at multiples of 50. Never reset its timer or replace another source.
        if(!player.hasStatusEffect(StatusEffects.REGENERATION))
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.REGENERATION,50,0,true,false,true));
        if(!player.hasStatusEffect(StatusEffects.RESISTANCE))
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE,20,0,true,false,true));
        if(!player.hasStatusEffect(StatusEffects.HASTE))
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.HASTE,20,0,true,false,true));
    }
}
