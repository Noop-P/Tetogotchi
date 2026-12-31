package com.tetogotchi.registry;

import com.tetogotchi.Tetogotchi;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;

public final class SurpriseTree extends Block {
    private static final VoxelShape SHAPE=createCuboidShape(3,0,3,13,15,13);
    private SurpriseTree(Settings settings) { super(settings); }

    public static final Item ITEM=register();
    private static Item register() {
        var id=Tetogotchi.id("last_surprise");
        var block=RegistryKey.of(RegistryKeys.BLOCK,id);
        var item=RegistryKey.of(RegistryKeys.ITEM,id);
        var tree=Registry.register(Registries.BLOCK,block,new SurpriseTree(Settings.create().registryKey(block)
                .sounds(net.minecraft.sound.BlockSoundGroup.WOOD).strength(.4F).nonOpaque().noCollision().luminance(s->10)));
        return Registry.register(Registries.ITEM,item,new BlockItem(tree,new Item.Settings().registryKey(item).maxCount(1).useBlockPrefixedTranslationKey()));
    }

    @Override protected VoxelShape getOutlineShape(BlockState state,BlockView world,BlockPos pos,ShapeContext context) { return SHAPE; }
}
