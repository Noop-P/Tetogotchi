package com.tetogotchi.entity;

import com.tetogotchi.compat.TetoCompat;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FlowerPotBlock;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.GlobalPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.rule.GameRules;

import java.util.List;
import java.util.function.Predicate;

/** Local observations and transfers. Nothing here searches unloaded chunks or opens a container. */
final class TetoHouse {
    private final TetoEntity teto;

    TetoHouse(TetoEntity teto) { this.teto = teto; }

    private ServerWorld world() { return (ServerWorld) teto.getEntityWorld(); }

    BlockPos pillow(ServerPlayerEntity owner, BlockPos room) {
        var spawn = owner.getRespawn();
        BlockPos head = owner.getSleepingPosition().orElse(null);
        if (head == null && spawn != null && spawn.respawnData().getDimension().equals(world().getRegistryKey()))
            head = spawn.respawnData().getPos();
        if (head == null || head.getSquaredDistance(room) > 24 * 24 || !world().isChunkLoaded(ChunkPos.toLong(head))) return null;
        var state = world().getBlockState(head);
        if (!(state.getBlock() instanceof BedBlock)) return null;
        if (!teto.rest.valid(head, false)) head = head.offset(state.get(BedBlock.FACING));
        return teto.rest.valid(head, false) ? head : null;
    }

    boolean sheltered(Entity entity) {
        var pos = entity.getBlockPos();
        return world().getTopY(Heightmap.Type.MOTION_BLOCKING, pos.getX(), pos.getZ()) > entity.getEyeY() + 1;
    }

    private boolean visible(Entity from, BlockPos pos) {
        var hit = world().raycast(new RaycastContext(from.getEyePos(), Vec3d.ofCenter(pos),
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, from));
        return hit.getType() == HitResult.Type.MISS || pos.equals(hit.getBlockPos());
    }

    private BlockPos near(Entity from, int radius, Predicate<Block> test) {
        BlockPos origin = from.getBlockPos(), nearest = null;
        double best = radius * radius + 1;
        for (var p : BlockPos.iterate(origin.add(-radius, -1, -radius), origin.add(radius, 2, radius))) {
            double distance = origin.getSquaredDistance(p);
            if (distance >= best || !world().isChunkLoaded(ChunkPos.toLong(p)) || !test.test(world().getBlockState(p).getBlock())
                    || !visible(from, p)) continue;
            nearest = p.toImmutable();
            best = distance;
        }
        return nearest;
    }

    boolean threshold(ServerPlayerEntity owner) {
        return near(owner, 4, block -> block instanceof DoorBlock) != null;
    }

    BlockPos window() {
        return near(teto, 3, block -> block == Blocks.GLASS || block == Blocks.GLASS_PANE
                || block instanceof net.minecraft.block.StainedGlassBlock || block instanceof net.minecraft.block.StainedGlassPaneBlock);
    }

    BlockPos desk() {
        return near(teto, 3, block -> block == Blocks.CRAFTING_TABLE || block == Blocks.LECTERN || block == Blocks.BOOKSHELF);
    }

    private static boolean plain(ItemStack stack) {
        return !stack.isEmpty() && ItemStack.areItemsAndComponentsEqual(stack, stack.getItem().getDefaultStack());
    }

    static boolean meal(ItemStack stack) {
        return stack.contains(DataComponentTypes.FOOD) && plain(stack) && !TetoFeeding.isDislikedFood(stack)
                && !TetoFeeding.isSweet(stack) && (stack.isOf(Items.BREAD) || stack.isOf(Items.BAKED_POTATO)
                || stack.isOf(Items.APPLE) || stack.isOf(Items.CARROT) || TetoKitchen.isCooked(stack)
                || TetoCompat.isFarmerDelightDish(stack));
    }

    record Portions(ItemStack mine, ItemStack yours) {}

    /** Borrow references for this tick only. A promise never locks a backpack slot. */
    Portions portions(Item preferred) {
        var bag = teto.tetoInventory();
        ItemStack mine = bag.findBackpack(s -> (preferred == null || s.isOf(preferred)) && meal(s));
        if (mine.isEmpty()) return null;
        ItemStack yours = mine.getCount() >= 2 ? mine : bag.findBackpack(s -> s != mine && meal(s));
        return yours.isEmpty() ? null : new Portions(mine, yours);
    }

    void serve(ServerPlayerEntity owner, Portions pair) {
        ItemStack mine = pair.mine().copyWithCount(1), yours = pair.yours().copyWithCount(1);
        pair.mine().decrement(1);
        pair.yours().decrement(1);
        teto.tetoInventory().markDirty();
        owner.getInventory().offerOrDrop(yours);
        var remainder = mine.get(DataComponentTypes.USE_REMAINDER);
        if (remainder != null) owner.getInventory().offerOrDrop(teto.tetoInventory().insertBackpack(remainder.convertInto().copy()));
        int nutrition = Math.clamp(mine.get(DataComponentTypes.FOOD).nutrition(), 1, 12);
        teto.setCompanionHunger(teto.companionHunger() + nutrition);
        teto.attention.received(mine.getItem());
        teto.noteAffection();
        teto.care.affection();
        teto.addEmotion(9, -4, 0, 0);
        teto.showWork(TetoAction.SHARE_MEAL, 68, mine);
    }

    boolean bringFood(ServerPlayerEntity owner) {
        var stack = teto.tetoInventory().findBackpack(TetoHouse::meal);
        if (stack.isEmpty()) return false;
        ItemStack serving = stack.split(1);
        teto.tetoInventory().markDirty();
        teto.showWork(TetoAction.SHARE_MEAL, 42, serving);
        owner.getInventory().offerOrDrop(serving);
        return true;
    }

    static Block planted(Item item) {
        if (item == null || item == Items.WITHER_ROSE || !item.getDefaultStack().isIn(ItemTags.FLOWERS)) return null;
        var id = Registries.ITEM.getId(item);
        if (!id.getNamespace().equals("minecraft")) return null;
        Block block = Registries.BLOCK.getOptionalValue(Identifier.ofVanilla("potted_" + id.getPath())).orElse(null);
        return block instanceof FlowerPotBlock pot && pot.getContent().asItem() == item ? block : null;
    }

    boolean keep(ItemStack held) {
        return plain(held) && planted(held.getItem()) != null && teto.tetoInventory().insertBackpack(held.copyWithCount(1)).isEmpty();
    }

    private ItemStack flower(Item item) {
        return teto.tetoInventory().findBackpack(s -> s.isOf(item) && plain(s));
    }

    BlockPos pot(ServerPlayerEntity owner, Item item) {
        var pos = near(teto, 3, block -> block == Blocks.FLOWER_POT);
        return pos != null && canPlant(owner, pos, item) ? pos : null;
    }

    // The seasonal request is separate from the ordinary flower conversation.
    BlockPos treePot(ServerPlayerEntity owner) {
        for (var pos : BlockPos.iterateOutwards(teto.getBlockPos(), 1, 1, 1)) {
            if (!world().isChunkLoaded(ChunkPos.toLong(pos))) continue;
            boolean empty = world().getBlockState(pos).isOf(Blocks.FLOWER_POT);
            if (treeReady(owner, pos, empty)) return pos.toImmutable();
        }
        return null;
    }

    boolean treeReady(ServerPlayerEntity owner, BlockPos pos, boolean empty) {
        var world = world();
        if (!world.isChunkLoaded(ChunkPos.toLong(pos)) || !world.isInBuildLimit(pos.up())
                || !world.isAir(pos.up()) || !world.getWorldBorder().contains(pos)
                || !owner.canInteractWithBlockAt(pos, 0) || !pos.isWithinDistance(teto.getEntityPos(), 2.25)
                || !visible(owner, pos) || !visible(teto, pos)) return false;
        var delta = Vec3d.ofBottomCenter(pos).subtract(teto.getEntityPos());
        if (delta.y < -.1 || delta.y > 1.1 || delta.horizontalLength() < .55 || delta.horizontalLength() > 1.55) return false;
        if (!empty) return world.getBlockState(pos).isOf(Blocks.POTTED_SPRUCE_SAPLING);
        return canPlant(owner, pos, Items.SPRUCE_SAPLING, Blocks.POTTED_SPRUCE_SAPLING);
    }

    boolean decorate(ServerPlayerEntity owner, BlockPos pos, boolean empty) {
        if (!treeReady(owner, pos, empty)) return false;
        if (empty) return place(owner, pos, Items.SPRUCE_SAPLING, Blocks.POTTED_SPRUCE_SAPLING);
        point(owner, pos);
        return true;
    }

    /** Only fill an existing vanilla pot. Its footprint, support and collision shape stay the same. */
    private boolean canPlant(ServerPlayerEntity owner, BlockPos pos, Item item) {
        return canPlant(owner, pos, item, planted(item));
    }

    private boolean canPlant(ServerPlayerEntity owner, BlockPos pos, Item item, Block result) {
        ServerWorld world = world();
        if (result == null || !world.isChunkLoaded(ChunkPos.toLong(pos)) || !world.isInBuildLimit(pos)
                || !world.getWorldBorder().contains(pos) || !pos.isWithinDistance(teto.getEyePos(), 4)
                || !owner.canInteractWithBlockAt(pos, 0) || !owner.canModifyBlocks() || !owner.canModifyAt(world, pos)
                || !world.canEntityModifyAt(owner, pos) || !world.canEntityModifyAt(teto, pos)
                || !world.getGameRules().getValue(GameRules.DO_MOB_GRIEFING)
                || !world.getBlockState(pos).isOf(Blocks.FLOWER_POT) || !world.getFluidState(pos).isEmpty()
                || !world.getBlockState(pos.down()).isSideSolidFullSquare(world, pos.down(), Direction.UP)
                || !visible(owner, pos) || !visible(teto, pos)) return false;
        var supply = flower(item);
        return !supply.isEmpty() && owner.canPlaceOn(pos.down(), Direction.UP, supply)
                && result.getDefaultState().canPlaceAt(world, pos);
    }

    void point(ServerPlayerEntity owner, BlockPos pos) {
        teto.getLookControl().lookAt(pos.getX() + .5, pos.getY() + .3, pos.getZ() + .5, 35, 25);
        world().spawnParticles(owner, ParticleTypes.HAPPY_VILLAGER, false, false,
                pos.getX() + .5, pos.getY() + .6, pos.getZ() + .5, 6, .14, .12, .14, 0);
    }

    boolean plant(ServerPlayerEntity owner, BlockPos pos, Item item) {
        if (!canPlant(owner, pos, item)) return false;
        return place(owner, pos, item, planted(item));
    }

    private boolean place(ServerPlayerEntity owner, BlockPos pos, Item item, Block result) {
        var supply = flower(item);
        var state = result.getDefaultState();
        if (!world().setBlockState(pos, state) || !world().getBlockState(pos).isOf(state.getBlock())) return false;
        supply.decrement(1);
        teto.tetoInventory().markDirty();
        world().playSound(null, pos, state.getSoundGroup().getPlaceSound(), SoundCategory.BLOCKS, .7F, 1F);
        point(owner, pos);
        return true;
    }

    boolean tend(ServerPlayerEntity owner, GlobalPos corner, Item item) {
        if (corner == null || !corner.dimension().equals(world().getRegistryKey()) || planted(item) == null) return false;
        var pos = corner.pos();
        if (!pos.isWithinDistance(teto.getEntityPos(), 3) || !world().isChunkLoaded(ChunkPos.toLong(pos))
                || !world().getBlockState(pos).isOf(planted(item)) || !visible(teto, pos)) return false;
        point(owner, pos);
        teto.setVisualAction(TetoAction.TEND_FLOWER, 64);
        return true;
    }

    boolean leaveNote(ServerPlayerEntity owner, BlockPos bed, String key) {
        if (bed == null || !bed.isWithinDistance(teto.getEntityPos(), 4) || !visible(teto, bed)
                || !world().isAir(bed.up()) || !world().canEntityModifyAt(owner, bed)) return false;
        var sheet = teto.tetoInventory().findBackpack(s -> s.isOf(Items.PAPER) && plain(s));
        if (sheet.isEmpty()) return false;
        var note = sheet.copyWithCount(1);
        note.set(DataComponentTypes.CUSTOM_NAME, Text.translatable("item.tetogotchi.home_letter"));
        note.set(DataComponentTypes.LORE, new LoreComponent(List.of(Text.translatable(key))));
        var drop = new ItemEntity(world(), bed.getX() + .5, bed.getY() + .65, bed.getZ() + .5, note, 0, 0, 0);
        drop.setOwner(owner.getUuid());
        drop.setPickupDelay(40);
        if (!world().spawnEntity(drop)) return false;
        sheet.decrement(1);
        teto.tetoInventory().markDirty();
        return true;
    }
}
