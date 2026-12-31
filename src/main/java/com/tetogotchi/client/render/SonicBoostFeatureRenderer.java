package com.tetogotchi.client.render;

import com.tetogotchi.Tetogotchi;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

/**
 * Purely visual "sonic wake" for the stylized Mach 2 boost: a translucent tapered cone, travelling
 * shockwave rings and twin helical slipstream ribbons, all animated from the render state and
 * stretched behind the companion along her motion vector. Purely cosmetic: no collision or physics.
 */
public final class SonicBoostFeatureRenderer extends FeatureRenderer<TetoEntityRenderState, TetoEntityModel> {
    private static final Identifier CONE_TEXTURE = Tetogotchi.id("textures/entity/sonic_cone.png");
    private static final RenderLayer CONE_LAYER = RenderLayers.entityTranslucentEmissive(CONE_TEXTURE);
    private static final int CONE_SEGMENTS = 14;
    private static final int RING_SEGMENTS = 14;
    private static final int HELIX_SAMPLES = 16;
    private static final float BASE_Z = 1.05F;

    public SonicBoostFeatureRenderer(FeatureRendererContext<TetoEntityRenderState, TetoEntityModel> context) {
        super(context);
    }

    @Override
    public void render(MatrixStack matrices, OrderedRenderCommandQueue queue, int light, TetoEntityRenderState state,
                       float limbAngle, float limbDistance) {
        if (!state.boosting) {
            return;
        }
        boolean tier2 = state.boostTier >= 2;
        float pulse = 0.86F + MathHelper.sin(state.boostProgress * 0.6F) * 0.14F;
        float length = (tier2 ? 5.4F : 3.2F) * pulse;
        float radius = (tier2 ? 0.72F : 0.48F) * pulse;
        queue.submitCustom(matrices, CONE_LAYER, (entry, consumer) -> {
            drawCone(consumer, entry, light, tier2, radius, length);
            if (tier2) {
                drawCone(consumer, entry, light, true, radius * 0.55F, length * 0.72F, 0.0F, 0.0F);
                drawCone(consumer, entry, light, true, radius * 0.30F, length * 0.50F, 0.0F, 0.0F);
            }
            drawShockwaveRings(consumer, entry, light, state, tier2, radius, length);
            drawHelix(consumer, entry, light, state, tier2, radius, length);
        });
    }

    /** Tapered wake cone; tier 2 adds a brighter inner glow core. */
    private static void drawCone(VertexConsumer consumer, MatrixStack.Entry entry, int light, boolean tier2,
                                 float radius, float length) {
        drawCone(consumer, entry, light, tier2, radius, length, 0.0F, 0.0F);
    }

    private static void drawCone(VertexConsumer consumer, MatrixStack.Entry entry, int light, boolean tier2,
                                 float radius, float length, float offsetX, float offsetZ) {
        float tipRadius = radius * 0.16F;
        int baseAlpha = tier2 ? 150 : 120;
        for (int i = 0; i < CONE_SEGMENTS; i++) {
            float a = (float) (Math.PI * 2.0D * i / CONE_SEGMENTS);
            float b = (float) (Math.PI * 2.0D * (i + 1) / CONE_SEGMENTS);
            float uA = (float) i / CONE_SEGMENTS;
            float uB = (float) (i + 1) / CONE_SEGMENTS;
            float ca = MathHelper.cos(a);
            float sa = MathHelper.sin(a);
            float cb = MathHelper.cos(b);
            float sb = MathHelper.sin(b);
            vertex(consumer, entry, light, offsetX + ca * radius, offsetZ + sa * radius, BASE_Z, uA, 0.0F, 175, 245, 255, baseAlpha);
            vertex(consumer, entry, light, offsetX + cb * radius, offsetZ + sb * radius, BASE_Z, uB, 0.0F, 175, 245, 255, baseAlpha);
            vertex(consumer, entry, light, offsetX + cb * tipRadius, offsetZ + sb * tipRadius, BASE_Z + length, uB, 1.0F, 70, 165, 255, 0);
            vertex(consumer, entry, light, offsetX + ca * tipRadius, offsetZ + sa * tipRadius, BASE_Z + length, uA, 1.0F, 70, 165, 255, 0);
        }
    }

    /** Shockwave rings sliding backwards along the wake, expanding and fading out. */
    private static void drawShockwaveRings(VertexConsumer consumer, MatrixStack.Entry entry, int light,
                                           TetoEntityRenderState state, boolean tier2, float radius, float length) {
        int rings = tier2 ? 7 : 4;
        float speed = tier2 ? 0.075F : 0.055F;
        float span = length * 1.2F;
        for (int ring = 0; ring < rings; ring++) {
            float t = (state.age * speed + (float) ring / rings) % 1.0F;
            float radiusOut = radius * (0.30F + 0.95F * t);
            float radiusIn = radiusOut * 0.80F;
            float z = BASE_Z + t * span;
            int alpha = (int) ((1.0F - t) * (tier2 ? 165.0F : 135.0F));
            if (alpha <= 2) {
                continue;
            }
            int red = tier2 ? 255 : 190;
            int green = tier2 ? 150 : 240;
            int blue = 255;
            for (int i = 0; i < RING_SEGMENTS; i++) {
                float a = (float) (Math.PI * 2.0D * i / RING_SEGMENTS);
                float b = (float) (Math.PI * 2.0D * (i + 1) / RING_SEGMENTS);
                float ca = MathHelper.cos(a);
                float sa = MathHelper.sin(a);
                float cb = MathHelper.cos(b);
                float sb = MathHelper.sin(b);
                vertex(consumer, entry, light, ca * radiusIn, sa * radiusIn, z, 0.0F, 0.0F, red, green, blue, alpha);
                vertex(consumer, entry, light, ca * radiusOut, sa * radiusOut, z, 1.0F, 0.0F, 255, 255, 255, alpha);
                vertex(consumer, entry, light, cb * radiusOut, sb * radiusOut, z, 1.0F, 1.0F, 255, 255, 255, alpha);
                vertex(consumer, entry, light, cb * radiusIn, sb * radiusIn, z, 0.0F, 1.0F, red, green, blue, alpha);
            }
        }
    }

    /** Helical slipstream ribbons spiralling around the cone towards the tip. */
    private static void drawHelix(VertexConsumer consumer, MatrixStack.Entry entry, int light,
                                  TetoEntityRenderState state, boolean tier2, float radius, float length) {
        int ribbons = tier2 ? 3 : 2;
        float turns = tier2 ? 2.4F : 1.7F;
        float spin = state.age * (tier2 ? 0.55F : 0.34F);
        float width = tier2 ? 0.045F : 0.035F;
        float span = length * 1.05F;
        for (int ribbon = 0; ribbon < ribbons; ribbon++) {
            float phase = ribbon * (float) (Math.PI * 2.0D / ribbons);
            for (int i = 0; i < HELIX_SAMPLES; i++) {
                float t0 = (float) i / HELIX_SAMPLES;
                float t1 = (float) (i + 1) / HELIX_SAMPLES;
                float angle0 = spin + phase + t0 * turns * (float) (Math.PI * 2.0D);
                float angle1 = spin + phase + t1 * turns * (float) (Math.PI * 2.0D);
                float r0 = radius * (1.05F - 0.78F * t0) + width;
                float r1 = radius * (1.05F - 0.78F * t1) + width;
                float r0i = Math.max(0.02F, r0 - width * 2.0F);
                float r1i = Math.max(0.02F, r1 - width * 2.0F);
                float z0 = BASE_Z + t0 * span;
                float z1 = BASE_Z + t1 * span;
                int alpha0 = (int) ((1.0F - t0) * (tier2 ? 210.0F : 175.0F));
                int alpha1 = (int) ((1.0F - t1) * (tier2 ? 210.0F : 175.0F));
                float c0 = MathHelper.cos(angle0);
                float s0 = MathHelper.sin(angle0);
                float c1 = MathHelper.cos(angle1);
                float s1 = MathHelper.sin(angle1);
                vertex(consumer, entry, light, c0 * r0, s0 * r0, z0, t0, 0.0F, 255, 120, 215, alpha0);
                vertex(consumer, entry, light, c0 * r0i, s0 * r0i, z0, t0, 1.0F, 255, 205, 240, alpha0);
                vertex(consumer, entry, light, c1 * r1i, s1 * r1i, z1, t1, 1.0F, 255, 205, 240, alpha1);
                vertex(consumer, entry, light, c1 * r1, s1 * r1, z1, t1, 0.0F, 255, 120, 215, alpha1);
            }
        }
    }

    private static void vertex(VertexConsumer consumer, MatrixStack.Entry entry, int light,
                               float x, float y, float z, float u, float v, int r, int g, int b, int a) {
        consumer.vertex(entry, x, y, z).color(r, g, b, a).texture(u, v).overlay(0).light(light).normal(0.0F, 0.0F, 1.0F);
    }
}
