package com.tetogotchi.client.screen;

import com.tetogotchi.client.TetogotchiClientConfig;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/** Layout and hit testing share the same units independently of Minecraft's GUI scale. */
abstract class TetoMenuScreen extends Screen {
    protected float scale = 1;

    TetoMenuScreen(Text title) { super(title); }

    @Override protected void init() {
        var window = client.getWindow();
        scale = TetogotchiClientConfig.menuScale(window.getScaledWidth(), window.getScaledHeight()) * density();
        width = (int) Math.ceil(window.getScaledWidth() / scale);
        height = (int) Math.ceil(window.getScaledHeight() / scale);
    }

    protected float density() { return 1; }

    protected void adjustScale(int direction) {
        TetogotchiClientConfig.stepScale(direction);
        clearAndInit();
    }

    protected Click local(Click click) {
        return new Click(click.x() / scale, click.y() / scale, click.buttonInfo());
    }

    @Override public boolean mouseReleased(Click click) { return super.mouseReleased(local(click)); }

    @Override public final void renderBackground(DrawContext context, int mx, int my, float delta) {
        renderScaled(context, mx, my, delta, true);
    }

    @Override public final void render(DrawContext context, int mx, int my, float delta) {
        renderScaled(context, mx, my, delta, false);
    }

    private void renderScaled(DrawContext context, int mx, int my, float delta, boolean background) {
        var matrices = context.getMatrices();
        matrices.pushMatrix();
        try {
            matrices.scale(scale, scale);
            if (background) drawPanel(context, (int) (mx / scale), (int) (my / scale), delta);
            else drawControls(context, (int) (mx / scale), (int) (my / scale), delta);
        } finally {
            matrices.popMatrix();
        }
    }

    protected abstract void drawPanel(DrawContext context, int mx, int my, float delta);
    protected abstract void drawControls(DrawContext context, int mx, int my, float delta);

    protected void drawWidgets(DrawContext context, int mx, int my, float delta) {
        super.render(context, mx, my, delta);
    }
}
