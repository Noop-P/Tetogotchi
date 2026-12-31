package com.tetogotchi.client.screen;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import java.util.ArrayList;
import java.util.List;

/** Render-only blocks anchored above the loaded terrain. No chunk or collision changes. */
final class DreamPath {
    private record Piece(BlockPos pos, BlockState state, int light) {}
    private final List<Piece> pieces = new ArrayList<>();
    private final BlockPos origin;
    private final int story;

    DreamPath(ClientWorld world, BlockPos bed, int story) {
        this.story = story;
        // A bed may be inside a house: keep the entire camera track clear of its roof and walls.
        BlockPos start = bed.north(3);
        int floor = bed.getY();
        for (int z = 0; z <= (story == 1 ? 18 : 10); z++) {
            for (int x = -2; x <= 2; x++) {
                var p = start.add(x, 0, -z);
                if (world.isChunkLoaded(p)) floor = Math.max(floor, world.getTopY(Heightmap.Type.WORLD_SURFACE, p.getX(), p.getZ()));
            }
        }
        origin = start.withY(floor);
    }

    Vec3d eye(double x, double z, double bob) {
        return Vec3d.ofBottomCenter(origin).add(x, 1.62 + bob, -z);
    }

    void build(int stage, int lane, int length) {
        pieces.clear();
        int side = stage == 1 ? -1 : 1;
        for (int z = -1; z <= length + 3; z++) {
            for (int x = -1; x <= 1; x++) {
                int wear = Math.floorMod(13 * x + 7 * z + stage, 9);
                block(x, -1, z, wear < 2 ? Blocks.MOSSY_STONE_BRICKS : wear < 5 ? Blocks.CRACKED_STONE_BRICKS : Blocks.STONE_BRICKS);
            }
            if (z > 0 && z % 3 == 0) {
                int edge = (z % 2 == 0 ? -2 : 2) * side;
                block(edge, -1, z, Blocks.COBBLED_DEEPSLATE);
                block(edge, 0, z, Blocks.DEEPSLATE_BRICK_SLAB);
            }
        }
        // A broken gate, with a cold light dangling from one end of the lintel.
        for (int z = 5; z <= length; z += 6) {
            for (int x : new int[]{-2, 2}) {
                for (int y = -1; y <= 4; y++) block(x, y, z, y == 1 ? Blocks.CHISELED_DEEPSLATE : Blocks.DEEPSLATE_BRICKS);
                if (x == -2 * side) block(x, 5, z, Blocks.DEEPSLATE_BRICK_WALL);
            }
            for (int x = -1; x <= 1; x++) block(x, 4, z, x == 0 ? Blocks.CRACKED_DEEPSLATE_BRICKS : Blocks.DEEPSLATE_BRICKS);
            block(-side, 3, z, Blocks.IRON_CHAIN);
            pieces.add(new Piece(origin.add(-side, 2, -z), Blocks.SOUL_LANTERN.getDefaultState().with(Properties.HANGING, true), 0xf000f0));
            block(side, 3, z, Blocks.COBWEB);
            block(side * 2, 0, z - 1, Blocks.MOSSY_STONE_BRICK_WALL);
        }
        // Unmarked graves and a second, empty doorway beyond the light.
        for (int z : new int[]{4, 8, length + 3}) {
            int x = z == 8 ? -3 * side : 4 * side;
            for (int y = -1; y <= 2; y++) block(x, y, z, Blocks.POLISHED_BLACKSTONE_BRICKS);
            block(x - 1, 1, z, Blocks.POLISHED_BLACKSTONE_BRICKS);
            block(x + 1, 1, z, Blocks.POLISHED_BLACKSTONE_BRICKS);
            block(x, 0, z - 1, Blocks.WITHER_ROSE);
        }
        for (int x = -1; x <= 1; x++) {
            if (x != 0) for (int y = 0; y <= 2; y++) block(x, y, length + 3, Blocks.DARK_OAK_LOG);
            block(x, 3, length + 3, Blocks.DARK_OAK_LOG);
        }
        block(lane, 0, length + 1, story == 0 || story == 3 ? Blocks.BOOKSHELF : Blocks.CHISELED_STONE_BRICKS);
        Block light = story == 1 ? Blocks.TORCH : story == 2 ? Blocks.REDSTONE_TORCH : Blocks.LANTERN;
        pieces.add(new Piece(origin.add(lane, 1, -length - 1), light.getDefaultState(), 0xf000f0));
    }

    private void block(int x, int y, int z, Block block) {
        pieces.add(new Piece(origin.add(x, y, -z), block.getDefaultState(), 0x900080));
    }

    void draw(WorldRenderContext context) {
        var camera = context.worldState().cameraRenderState.pos;
        var blocks = MinecraftClient.getInstance().getBlockRenderManager();
        var matrices = context.matrices();
        for (var piece : pieces) {
            var p = piece.pos();
            if (!p.isWithinDistance(camera, 13)) continue;
            matrices.push();
            // Lift the paving slightly above real terrain to avoid coincident faces.
            matrices.translate(p.getX() - camera.x, p.getY() - camera.y + .015, p.getZ() - camera.z);
            blocks.renderBlockAsEntity(piece.state(), matrices, context.consumers(), piece.light(), OverlayTexture.DEFAULT_UV);
            matrices.pop();
        }
    }
}
