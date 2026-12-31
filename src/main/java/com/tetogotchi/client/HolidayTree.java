package com.tetogotchi.client;

import com.tetogotchi.entity.TetoEntity;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

/** The vanilla pot owns the sapling. The seasonal silhouette, garland and lights are removable. */
final class HolidayTree {
    private record Point(float x, float y, float z, int rgb) {}
    private static final List<Point> MESH = build();
    private HolidayTree() {}

    private static void box(List<Point> mesh, float x, float y, float z, float halfWidth, float height, int rgb) {
        float h = halfWidth;
        for (int face = 0; face < 4; face++) {
            int color = switch (face) {
                case 0 -> rgb;
                case 1, 3 -> rgb - ((rgb & 0xf8f8f8) >>> 3);
                default -> rgb - ((rgb & 0xfcfcfc) >>> 2);
            };
            float dx = face == 0 ? h : face == 2 ? -h : 0;
            float dz = face == 1 ? h : face == 3 ? -h : 0;
            mesh.add(new Point(x + dx - dz, y, z + dz + dx, color));
            mesh.add(new Point(x + dx + dz, y, z + dz - dx, color));
            mesh.add(new Point(x + dx + dz, y + height, z + dz - dx, color));
            mesh.add(new Point(x + dx - dz, y + height, z + dz + dx, color));
        }
        for (float plane : new float[]{y, y + height}) {
            mesh.add(new Point(x - h, plane, z - h, rgb));
            mesh.add(new Point(x + h, plane, z - h, rgb));
            mesh.add(new Point(x + h, plane, z + h, rgb));
            mesh.add(new Point(x - h, plane, z + h, rgb));
        }
    }

    private static List<Point> build() {
        var mesh = new ArrayList<Point>();
        box(mesh, 0, .32F, 0, .072F, .4F, 0x865134);
        int[] lights = {0xffdb70, 0xef3850, 0xfff3bc, 0x78eaff};
        for (int tier = 0; tier < 3; tier++) {
            float y = .55F + tier * .34F;
            float radius = .404F - tier * .091F;
            box(mesh, 0, y, 0, radius, .17F, 0x145042);
            box(mesh, 0, y + .17F, 0, radius * .78F, .115F, 0x1a6c51);
            box(mesh, 0, y + .285F, 0, radius * .53F, .104F, 0x318666);
            for (int face = 0; face < 4; face++) {
                int count = 10 - 2 * tier;
                for (int i = 0; i < count; i++) {
                    float u = (i + .5F) / count * 2 - 1;
                    boolean lamp = (i + tier + face) % 3 == 0;
                    float d = (radius + .01F) * (face < 2 ? 1 : -1);
                    float x = (face & 1) == 0 ? u * d : d;
                    float z = (face & 1) == 0 ? d : -u * d;
                    box(mesh, x, y + .057F + .095F * u * u - (lamp ? .023F : 0), z,
                            lamp ? .037F : radius / count, lamp ? .073F : .022F,
                            lamp ? lights[(face + tier + i) % lights.length] : 0xe0a242);
                }
            }
        }
        box(mesh, 0, 1.619F, 0, .059F, .268F, 0xffc24c);
        box(mesh, 0, 1.704F, 0, .135F, .086F, 0xffdf76);
        box(mesh, 0, 1.79F, 0, .087F, .04F, 0xfff0a0);
        return List.copyOf(mesh);
    }

    static void draw(WorldRenderContext context) {
        var world = MinecraftClient.getInstance().world;
        if (world == null || world.getRegistryKey() != World.OVERWORLD
                || !(world.getEntityById(ClientTetoState.companionEntityId()) instanceof TetoEntity pet)) return;
        var pos = pet.newYearTree().orElse(null);
        var camera = context.worldState().cameraRenderState.pos;
        if (pos == null || !pos.isWithinDistance(camera, 48) || !world.isChunkLoaded(pos)
                || !world.getBlockState(pos).isOf(Blocks.POTTED_SPRUCE_SAPLING) || !world.isAir(pos.up())) return;
        var matrices = context.matrices();
        matrices.push();
        matrices.translate(pos.getX() + .5 - camera.x, pos.getY() - camera.y, pos.getZ() + .5 - camera.z);
        var buffer = context.consumers().getBuffer(RenderLayers.debugQuads());
        var entry = matrices.peek();
        for (var p : MESH) buffer.vertex(entry, p.x, p.y, p.z).color(0xff000000 | p.rgb);
        matrices.pop();
    }
}
