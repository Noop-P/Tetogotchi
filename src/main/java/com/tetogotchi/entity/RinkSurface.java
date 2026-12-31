package com.tetogotchi.entity;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.tetogotchi.Tetogotchi;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Uuids;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.rule.GameRules;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Marks travel with the chunk. Only construction commits create permission to break or resurface ice. */
public final class RinkSurface {
    public static final int WARN = 36, CRACK = 60, BREAK = 96;
    private static final int LIMIT = 64;
    private record Claim(BlockPos pos, UUID owner) {
        static final Codec<Claim> CODEC = RecordCodecBuilder.create(i -> i.group(
                BlockPos.CODEC.fieldOf("pos").forGetter(Claim::pos), Uuids.INT_STREAM_CODEC.fieldOf("owner").forGetter(Claim::owner)
        ).apply(i,Claim::new));
    }
    public record Tile(BlockPos pos, int wear, List<Integer> strokes) {
        static final Codec<Tile> CODEC = RecordCodecBuilder.create(i -> i.group(
                BlockPos.CODEC.fieldOf("pos").forGetter(Tile::pos), Codec.intRange(0,BREAK).fieldOf("wear").forGetter(Tile::wear),
                Codec.INT_STREAM.xmap(stream -> stream.limit(LIMIT).boxed().toList(), (List<Integer> values) -> values.stream().mapToInt(Integer::intValue))
                        .fieldOf("cuts").forGetter(Tile::strokes)).apply(i,Tile::new));

        Tile add(int stroke, int amount) {
            var cuts = strokes;
            if (cuts.size() < LIMIT && !cuts.contains(stroke)) {
                var next = new ArrayList<>(cuts);
                next.add(stroke);
                cuts = List.copyOf(next);
            }
            return new Tile(pos, Math.min(BREAK,wear + amount),cuts);
        }
    }
    private static final Codec<List<Tile>> CODEC = Tile.CODEC.listOf();
    private static AttachmentType<List<Claim>> CLAIMS;
    private static AttachmentType<List<Tile>> MARKS;
    private static AttachmentType<Map<BlockPos,Object>> STAGED;

    static void register() {
        CLAIMS = AttachmentRegistry.createPersistent(Tetogotchi.id("rink_cells"),Claim.CODEC.listOf());
        STAGED = AttachmentRegistry.create(Tetogotchi.id("rink_construction"), b -> {});
        MARKS = AttachmentRegistry.create(Tetogotchi.id("skate_tracks"),
                b -> b.persistent(CODEC).syncWith(PacketCodecs.codec(CODEC), AttachmentSyncPredicate.all()));
    }

    private RinkSurface() {}
    public static List<Tile> tiles(WorldChunk chunk) { return chunk.getAttachedOrElse(MARKS,List.of()); }

    /** Only uninterrupted air -> water -> ice transitions in this build can become permanent claims. */
    static final class Construction {
        private final Object stamp = new Object();
        private final Map<BlockPos,WorldChunk> placed = new HashMap<>();

        boolean poured(BlockPos pos) { return placed.containsKey(pos); }

        boolean intact(ServerWorld world, BlockPos pos) {
            var chunk = placed.get(pos);
            return chunk != null && world.isChunkLoaded(pos) && world.getWorldChunk(pos) == chunk
                    && chunk.getAttachedOrElse(STAGED,Map.of()).get(pos) == stamp;
        }

        boolean place(ServerWorld world, BlockPos pos, boolean freeze, int flags) {
            if (freeze ? !intact(world,pos) || world.getBlockState(pos) != Blocks.WATER.getDefaultState()
                    : poured(pos) || !world.isAir(pos)) return false;
            var state = (freeze ? Blocks.BLUE_ICE : Blocks.WATER).getDefaultState();
            if (!world.setBlockState(pos,state,flags) || world.getBlockState(pos) != state) return false;
            var chunk = world.getWorldChunk(pos);
            var cells = chunk.getAttached(STAGED);
            if (cells == null) {
                cells = new HashMap<>();
                chunk.setAttached(STAGED,cells);
            }
            cells.put(pos,stamp);
            placed.put(pos,chunk);
            return true;
        }

        boolean commit(ServerPlayerEntity owner, IceRink site) {
            var world = owner.getEntityWorld();
            Map<WorldChunk,List<Claim>> claims = new HashMap<>();
            for (var offset : IceRink.BASIN) {
                var pos = site.cell(offset);
                if (!intact(world,pos) || !world.getBlockState(pos).isOf(Blocks.BLUE_ICE)) return false;
                var cells = claims.computeIfAbsent(placed.get(pos), c -> new ArrayList<>(c.getAttachedOrElse(CLAIMS,List.of())));
                cells.removeIf(c -> c.pos.equals(pos));
                cells.add(new Claim(pos,owner.getUuid()));
            }
            claims.forEach((chunk, cells) -> chunk.setAttached(CLAIMS,List.copyOf(cells)));
            discard();
            return true;
        }

        void discard() {
            placed.forEach((pos, chunk) -> {
                var cells = chunk.getAttached(STAGED);
                if (cells != null) cells.remove(pos,stamp);
            });
            placed.clear();
        }
    }

    public static void replaced(WorldChunk chunk, BlockPos pos) {
        var staged = chunk.getAttached(STAGED);
        if (staged != null) staged.remove(pos);
        var claims = chunk.getAttached(CLAIMS);
        if (claims != null && claims.stream().anyMatch(c -> c.pos.equals(pos)))
            chunk.setAttached(CLAIMS,claims.stream().filter(c -> !c.pos.equals(pos)).toList());
        var marks = chunk.getAttached(MARKS);
        if (marks != null && marks.stream().anyMatch(t -> t.pos.equals(pos)))
            chunk.setAttached(MARKS,marks.stream().filter(t -> !t.pos.equals(pos)).toList());
    }

    private static boolean owned(WorldChunk chunk, BlockPos pos, ServerPlayerEntity owner) {
        return chunk.getAttachedOrElse(CLAIMS,List.of()).stream().anyMatch(c -> c.pos.equals(pos) && c.owner.equals(owner.getUuid()));
    }

    private static boolean change(ServerPlayerEntity owner, TetoEntity pet, BlockPos pos, boolean opening) {
        var world = owner.getEntityWorld();
        if (!pet.newYear.host(owner) || !owner.canModifyBlocks() || !world.getGameRules().getValue(GameRules.DO_MOB_GRIEFING)
                || !IceRink.allowed(owner,pet,pos) || !world.isAir(pos.up()) || !owned(world.getWorldChunk(pos),pos,owner)) return false;
        if (opening) {
            if (!world.getBlockState(pos).isOf(Blocks.BLUE_ICE)) return false;
            for (var side : Direction.values()) if (side != Direction.UP) {
                var p = pos.offset(side);
                if (!world.isChunkLoaded(p) || !world.getBlockState(p).isSideSolidFullSquare(world,p,side.getOpposite())) return false;
            }
        } else if (world.getBlockState(pos) != Blocks.WATER.getDefaultState() || !world.isSpaceEmpty(null, new Box(pos))) return false;
        var chunk = world.getWorldChunk(pos);
        if (!world.setBlockState(pos,(opening ? Blocks.WATER : Blocks.BLUE_ICE).getDefaultState(),Block.NOTIFY_ALL)) return false;
        // The replacement hook retires the old block. Retain ownership only for this verified transition.
        var cells = new ArrayList<>(chunk.getAttachedOrElse(CLAIMS,List.of()));
        cells.removeIf(c -> c.pos.equals(pos));
        cells.add(new Claim(pos,owner.getUuid()));
        chunk.setAttached(CLAIMS,List.copyOf(cells));
        if (opening) world.playSound(null,pos,SoundEvents.BLOCK_GLASS_BREAK,SoundCategory.BLOCKS,.7F,.8F);
        return true;
    }

    static int resurface(ServerPlayerEntity owner,TetoEntity pet,IceRink rink) {
        var world = owner.getEntityWorld();
        var bag = pet.tetoInventory();
        int fixed = 0;
        if (!pet.newYear.host(owner) || !world.getGameRules().getValue(GameRules.DO_MOB_GRIEFING)) return 0;
        for (int slot=TetoInventory.BACKPACK_START;slot<TetoInventory.SIZE;slot++) {
            ItemStack bucket = bag.getStack(slot);
            if (bucket.getCount()!=1 || !ItemStack.areItemsAndComponentsEqual(bucket,Items.WATER_BUCKET.getDefaultStack())) continue;
            int count = 0;
            for (var local : IceRink.BASIN) {
                var pos = rink.cell(local);
                if (!owner.canModifyBlocks() || !IceRink.allowed(owner,pet,pos)) continue;
                var chunk = world.getWorldChunk(pos);
                if (!owned(chunk,pos,owner)) continue;
                if (world.getBlockState(pos).isOf(Blocks.BLUE_ICE)) {
                    var marks = tiles(chunk);
                    if (marks.stream().noneMatch(t -> t.pos.equals(pos))) continue;
                    chunk.setAttached(MARKS,marks.stream().filter(t -> !t.pos.equals(pos)).toList());
                } else if (!change(owner,pet,pos,false)) continue;
                if (++count == 70) break;
            }
            if (count==0) break;
            bag.setStack(slot,new ItemStack(Items.BUCKET));
            fixed += count;
            if (count < 70) break;
        }
        return fixed;
    }

    private static int unit(double value) { return Math.clamp(Math.round(value*127),0,127); }
    static int stroke(BlockPos pos,Vec3d from,Vec3d to,boolean brake) {
        return unit(from.x-pos.getX()) | unit(from.z-pos.getZ())<<7 | unit(to.x-pos.getX())<<14
                | unit(to.z-pos.getZ())<<21 | (brake ? 1<<28 : 0);
    }

    static final class Blades {
        private Vec3d last, axis;
        private int spin;
        private long warning;
        void spin() { if (spin==0 && last!=null) spin=22; }
        void reset() { last=axis=null; spin=0; }

        void sample(ServerPlayerEntity owner,TetoEntity pet,LivingEntity skater,boolean active) {
            if (!active || !skater.isOnGround() || skater.hasVehicle() || skater.isTouchingWater()) { reset(); return; }
            var at = skater.getEntityPos();
            if (last == null || Math.abs(last.y-at.y)>.15 || last.squaredDistanceTo(at)>1.44) {
                reset(); last=at; return;
            }
            var delta = at.subtract(last).multiply(1,0,1);
            boolean turning=spin>0;
            boolean braking=skater.isSneaking();
            if (!turning && delta.horizontalLengthSquared() < (braking ? .0025 : .0324)) return;
            var previous = axis;
            if (turning && previous!=null) {
                axis = previous.rotateY((float)(Math.PI*2/22));
                spin--;
            } else {
                if (delta.horizontalLengthSquared()<.0001) { reset(); return; }
                axis = new Vec3d(delta.z,0,-delta.x).normalize();
            }
            if (previous == null) previous=axis;
            var world=owner.getEntityWorld();
            for (double side : new double[]{-.14,.14}) {
                var from=last.add(previous.multiply(side));
                var to=at.add(axis.multiply(side));
                var start=BlockPos.ofFloored(from.add(0,-.08,0));
                var end=BlockPos.ofFloored(to.add(0,-.08,0));
                int amount=turning ? 3 : braking ? 4 : 1;
                cut(world,owner,pet,start,from,to,amount,braking);
                if (!end.equals(start)) cut(world,owner,pet,end,from,to,amount,braking);
            }
            last=at;
        }

        private void cut(ServerWorld world, ServerPlayerEntity owner,TetoEntity pet, BlockPos pos,Vec3d from,Vec3d to,int amount,boolean brake) {
            if (!world.isChunkLoaded(pos) || !SkatingTrack.ice(world.getBlockState(pos))) return;
            var chunk=world.getWorldChunk(pos);
            var marks=tiles(chunk);
            var old=marks.stream().filter(t -> t.pos.equals(pos)).findFirst().orElse(new Tile(pos,0,List.of()));
            var tile=old.add(stroke(pos,from,to,brake),amount);
            boolean own=owned(chunk,pos,owner);
            if (own && old.wear < WARN && tile.wear >= WARN && world.getTime() >= warning) {
                TetoDialogue.tell(owner,"rink_warn");
                warning=world.getTime()+600;
            }
            if (own && tile.wear >= BREAK && change(owner,pet,pos,true)) {
                pet.diary.exchange("rink_wear","diary.tetogotchi.rink_hole");
                TetoDialogue.tell(owner,"rink_hole");
                return;
            }
            if (tile.equals(old)) return;
            var next=new ArrayList<>(marks);
            next.remove(old);
            next.add(tile);
            chunk.setAttached(MARKS,List.copyOf(next));
        }
    }
}
