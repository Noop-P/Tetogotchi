package com.tetogotchi.entity;

import com.tetogotchi.entity.ai.TetoFluidEscapeGoal;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.ai.pathing.PathNode;
import net.minecraft.entity.ai.pathing.PathNodeType;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.biome.BiomeKeys;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** A bounded flood from her feet. Unloaded columns, jumps over gaps and drops are never edges. */
final class TetoPicnicSite {
    private static final int RANGE = 40;
    private final BlockPos start, resume;
    private final ArrayDeque<BlockPos> frontier = new ArrayDeque<>();
    private final Map<BlockPos, BlockPos> previous = new HashMap<>();
    private BlockPos closest;

    TetoPicnicSite(BlockPos start, BlockPos resume) {
        this.start = start.toImmutable();
        this.resume = resume;
        frontier.add(this.start);
        previous.put(this.start, null);
    }

    static boolean safe(ServerWorld world, BlockPos feet) {
        if (!world.isChunkLoaded(feet) || !world.getWorldBorder().contains(feet)
                || !world.isInBuildLimit(feet.down()) || !world.isInBuildLimit(feet.up())) return false;
        var floor = world.getBlockState(feet.down());
        return floor.isSolidBlock(world, feet.down()) && floor.getFluidState().isEmpty()
                && !TetoFluidEscapeGoal.hazardous(floor) && !floor.isIn(BlockTags.LEAVES)
                && clear(world, feet) && clear(world, feet.up());
    }

    private static boolean clear(ServerWorld world, BlockPos pos) {
        var state = world.getBlockState(pos);
        return state.getFluidState().isEmpty() && state.getCollisionShape(world, pos).isEmpty()
                && !TetoFluidEscapeGoal.hazardous(state) && !state.isOf(Blocks.WITHER_ROSE)
                && !state.isOf(Blocks.COBWEB) && !state.isOf(Blocks.NETHER_PORTAL) && !state.isOf(Blocks.END_PORTAL);
    }

    static boolean cherry(ServerWorld world, BlockPos pos) {
        return world.getBiome(pos).matchesKey(BiomeKeys.CHERRY_GROVE);
    }

    static boolean scenic(ServerWorld world, BlockPos pos) {
        if (!safe(world, pos) || !world.getBlockState(pos.down()).isOf(Blocks.GRASS_BLOCK)) return false;
        boolean grove = cherry(world, pos);
        var biome = world.getBiome(pos);
        if (!grove && (!world.isSkyVisible(pos.up()) || !(biome.matchesKey(BiomeKeys.PLAINS)
                || biome.matchesKey(BiomeKeys.SUNFLOWER_PLAINS) || biome.matchesKey(BiomeKeys.MEADOW)))) return false;
        int space = 0;
        for (var side : Direction.Type.HORIZONTAL) if (safe(world, pos.offset(side))) space++;
        if (space < 3) return false;
        int flowers = 0;
        for (var p : BlockPos.iterate(pos.add(-2, 0, -2), pos.add(2, 0, 2))) {
            if (!world.isChunkLoaded(p)) return false;
            var block = world.getBlockState(p);
            if (grove) {
                if (block.isOf(Blocks.PINK_PETALS) || block.isOf(Blocks.CHERRY_LOG)
                        || world.getBlockState(p.up(4)).isOf(Blocks.CHERRY_LEAVES)) return true;
            } else if (block.isIn(BlockTags.FLOWERS) && !block.isOf(Blocks.WITHER_ROSE) && ++flowers >= 3) return true;
        }
        return false;
    }

    boolean step(ServerWorld world) {
        for (int n = 0; n < 80 && !frontier.isEmpty(); n++) {
            BlockPos pos = frontier.removeFirst();
            if (!safe(world, pos)) continue;
            if (resume != null) {
                if (resume.equals(pos)) {
                    if (scenic(world, pos)) closest = pos;
                    return true;
                }
            } else if ((closest == null || pos.getSquaredDistance(start) < closest.getSquaredDistance(start))
                    && scenic(world, pos) && !TetoOuting.danger(world, pos)) {
                closest = pos;
                if (pos.equals(start)) return true;
            }
            for (var side : Direction.Type.HORIZONTAL) {
                BlockPos next = pos.offset(side);
                if (previous.containsKey(next) || !world.isChunkLoaded(next)) continue;
                if (!safe(world, next)) {
                    if (clear(world, pos.up(2)) && safe(world, next.up())) next = next.up();
                    else if (clear(world, next.up()) && safe(world, next.down())) next = next.down();
                    else continue;
                }
                if (next.getSquaredDistance(start) > RANGE * RANGE || previous.containsKey(next)) continue;
                previous.put(next, pos);
                frontier.addLast(next);
            }
        }
        return frontier.isEmpty() || previous.size() >= 6000;
    }

    Path route() {
        if (closest == null) return null;
        var nodes = new ArrayList<PathNode>();
        for (BlockPos p = closest; p != null; p = previous.get(p)) {
            PathNode node = new PathNode(p.getX(), p.getY(), p.getZ());
            node.type = PathNodeType.WALKABLE;
            nodes.add(node);
        }
        Collections.reverse(nodes);
        return new Path(nodes, closest, true);
    }
}
