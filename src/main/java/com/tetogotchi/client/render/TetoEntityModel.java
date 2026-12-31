package com.tetogotchi.client.render;

import net.minecraft.client.model.Dilation;
import net.minecraft.client.model.ModelData;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.ModelPartBuilder;
import net.minecraft.client.model.ModelPartData;
import net.minecraft.client.model.ModelTransform;
import net.minecraft.client.model.TexturedModelData;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.util.math.Direction;

import java.util.Set;

/**
 * Procedural Kasane Teto model built on the vanilla classic player model (no external assets)
 * with twin drill twintails as the only 3D accessory. Drill panels live in the right half of the
 * 128x128 skin ({@code assets/tetogotchi/textures/entity/teto.png}) and are painted red by
 * {@code tools/apply_root_skin.py}; the upper-left 64x64 quadrant stays a standard player-skin
 * layout so the root skin can be swapped in easily.
 * All motion lives in {@link TetoPoseAnimator}: keyframe clips evaluated from synced render state.
 */
public class TetoEntityModel extends PlayerEntityModel {
    public final ModelPart leftDrill;
    public final ModelPart rightDrill;
    final ModelPart mouth, leftTear, rightTear, partyHat;
    private final TetoPoseAnimator.Drill poseDrill = new TetoPoseAnimator.Drill();

    public TetoEntityModel(ModelPart root) {
        super(root, true);
        this.leftDrill = this.head.getChild("left_drill");
        this.rightDrill = this.head.getChild("right_drill");
        this.partyHat = this.head.getChild("party_hat");
        this.partyHat.visible = false;
        this.mouth = this.head.getChild("mouth");
        this.leftTear = this.head.getChild("left_tear");
        this.rightTear = this.head.getChild("right_tear");
    }

    public static TexturedModelData getTexturedModelData() {
        ModelData modelData = PlayerEntityModel.getTexturedModelData(Dilation.NONE, true);
        ModelPartData root = modelData.getRoot();
        ModelPartData head = root.getChild("head");
        // The back of a zero-thickness cuboid samples a different texel at the exact same depth.
        head.addChild("party_hat", ModelPartBuilder.create()
                .uv(68, 68).cuboid(-3, -1, -3, 6, 1, 6)
                .uv(68, 32).cuboid(-2.5F, -2, -2.5F, 5, 1, 5)
                .uv(68, 44).cuboid(-2, -3, -2, 4, 1, 4)
                .uv(68, 56).cuboid(-1.5F, -4, -1.5F, 3, 1, 3)
                .uv(68, 32).cuboid(-1, -5, -1, 2, 1, 2)
                .uv(68, 44).cuboid(-.5F, -6, -.5F, 1, 1, 1)
                .uv(68, 68).cuboid(-1, -8, -1, 2, 2, 2), ModelTransform.origin(0, -8.45F, 0));
        var face = Set.of(Direction.NORTH);
        head.addChild("mouth", ModelPartBuilder.create().uv(8, 13)
                .cuboid(-0.5F, -0.5F, 0, 1, 1, 0, face), ModelTransform.origin(0, -0.56F, -4.025F));
        for (int side : new int[]{-1, 1}) {
            // The stream, rounded lower bead and tiny glint follow the tilted face even with particles off.
            head.addChild(side < 0 ? "right_tear" : "left_tear", ModelPartBuilder.create()
                    .uv(120, 120).cuboid(-.24F, 0, 0, .48F, .94F, 0, face)
                    .uv(121, 120).cuboid(-.34F, .62F, -.014F, .68F, .41F, 0, face)
                    .uv(122, 120).cuboid(-.16F, .67F, -.025F, .26F, .2F, 0, face),
                    ModelTransform.origin(2.15F * side, -1.12F, -4.08F));
        }

        // Twin drills are children of the head so they follow head yaw/pitch. Pivots are head-local.
        head.addChild("left_drill", ModelPartBuilder.create()
                        .uv(64, 0).cuboid("base", -2.5F, 0.0F, -2.5F, 5.0F, 6.0F, 5.0F)
                        .uv(84, 0).cuboid("mid", -2.0F, 6.0F, -2.0F, 4.0F, 4.0F, 4.0F)
                        .uv(100, 0).cuboid("tip", -1.0F, 10.0F, -1.0F, 2.0F, 4.0F, 2.0F)
                        .uv(64, 12).cuboid("cuff", -3.0F, -1.0F, -3.0F, 6.0F, 1.0F, 6.0F),
                ModelTransform.origin(5.5F, -4.5F, 0.8F).withScale(.9F));
        head.addChild("right_drill", ModelPartBuilder.create().mirrored()
                        .uv(64, 0).cuboid("base", -2.5F, 0.0F, -2.5F, 5.0F, 6.0F, 5.0F)
                        .uv(84, 0).cuboid("mid", -2.0F, 6.0F, -2.0F, 4.0F, 4.0F, 4.0F)
                        .uv(100, 0).cuboid("tip", -1.0F, 10.0F, -1.0F, 2.0F, 4.0F, 2.0F)
                        .uv(64, 12).cuboid("cuff", -3.0F, -1.0F, -3.0F, 6.0F, 1.0F, 6.0F),
                ModelTransform.origin(-5.5F, -4.5F, 0.8F).withScale(.9F));
        return TexturedModelData.of(modelData, 128, 128);
    }

    @Override
    public void setAngles(PlayerEntityRenderState state) {
        super.setAngles(state);
        if (state instanceof TetoEntityRenderState teto) {
            this.pose(teto);
        }
    }

    /** Evaluates the active clip for {@code state} and writes it onto this model. */
    public void pose(TetoEntityRenderState state) {
        TetoPoseAnimator.apply(this, state, this.poseDrill);
        partyHat.visible = state.partyHat;
    }

    @Override
    public void setVisible(boolean visible) {
        super.setVisible(visible);
        this.leftDrill.visible = visible;
        this.rightDrill.visible = visible;
    }
}
