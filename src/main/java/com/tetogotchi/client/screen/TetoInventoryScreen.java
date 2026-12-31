package com.tetogotchi.client.screen;

import com.tetogotchi.client.ClientTetoState;
import com.tetogotchi.client.TetoGauges;
import com.tetogotchi.client.TetogotchiClientConfig;

import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.screen.TetoInventoryScreenHandler;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.text.Text;

/** Custom companion inventory: weapon, four armor slots, 27-slot backpack and the player inventory. */
public final class TetoInventoryScreen extends HandledScreen<TetoInventoryScreenHandler> {
    private float scale = 1;
    private static final int PANEL_COLOR = 0xE0201822;
    private static final int PANEL_BORDER = 0xFFD94F6B;
    private static final int SLOT_COLOR = 0xFF302838;
    private static final int SLOT_BORDER = 0xFF6B5B7A;
    private static final String[] TOP_SLOT_KEYS = {
            "screen.tetogotchi.inventory.slot.weapon",
            "screen.tetogotchi.inventory.slot.head",
            "screen.tetogotchi.inventory.slot.chest",
            "screen.tetogotchi.inventory.slot.legs",
            "screen.tetogotchi.inventory.slot.feet"
    };

    public TetoInventoryScreen(TetoInventoryScreenHandler handler, PlayerInventory inventory, Text title) {
        super(handler, inventory, title);
        this.backgroundWidth = 190;
        this.backgroundHeight = 214;
        this.playerInventoryTitleY = 116;
    }

    @Override
    protected void init() {
        var window = client.getWindow();
        scale = TetogotchiClientConfig.menuScale(window.getScaledWidth(), window.getScaledHeight());
        width = Math.round(window.getScaledWidth() / scale);
        height = Math.round(window.getScaledHeight() / scale);
        super.init();
    }

    private Click local(Click click) {
        return new Click(click.x() / scale, click.y() / scale, click.buttonInfo());
    }

    @Override public boolean mouseClicked(Click click, boolean doubled) { return super.mouseClicked(local(click), doubled); }
    @Override public boolean mouseReleased(Click click) { return super.mouseReleased(local(click)); }
    @Override public boolean mouseDragged(Click click, double dx, double dy) {
        return super.mouseDragged(local(click), dx / scale, dy / scale);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.getMatrices().pushMatrix();
        context.getMatrices().scale(scale, scale);
        mouseX = (int) (mouseX / scale);
        mouseY = (int) (mouseY / scale);
        super.render(context, mouseX, mouseY, delta);
        if (handler.teto() != null && handler.teto().getId() == ClientTetoState.companionEntityId()) {
            TetoGauges.fatigue(context, textRenderer, x + 74, y + 4, mouseX, mouseY);
        }
        context.getMatrices().popMatrix();
        this.drawMouseoverTooltip(context, Math.round(mouseX * scale), Math.round(mouseY * scale));
        for (int index = 0; index < TOP_SLOT_KEYS.length; index++) {
            var slot = this.handler.slots.get(index);
            if (slot.hasStack()) {
                continue;
            }
            int slotX = this.x + slot.x;
            int slotY = this.y + slot.y;
            if (mouseX >= slotX && mouseX < slotX + 16 && mouseY >= slotY && mouseY < slotY + 16) {
                context.drawTooltip(this.textRenderer, Text.translatable(TOP_SLOT_KEYS[index]), Math.round(mouseX * scale), Math.round(mouseY * scale));
                break;
            }
        }
    }

    @Override
    protected void drawBackground(DrawContext context, float delta, int mouseX, int mouseY) {
        context.getMatrices().pushMatrix();
        context.getMatrices().scale(scale, scale);
        int left = this.x;
        int top = this.y;
        context.fill(left, top, left + this.backgroundWidth, top + this.backgroundHeight, PANEL_COLOR);
        context.drawStrokedRectangle(left, top, this.backgroundWidth, this.backgroundHeight, PANEL_BORDER);
        for (int index = 0; index < TetoInventoryScreenHandler.COMPANION_SLOTS + 36; index++) {
            var slot = this.handler.slots.get(index);
            int slotX = left + slot.x - 1;
            int slotY = top + slot.y - 1;
            context.fill(slotX, slotY, slotX + 18, slotY + 18, SLOT_COLOR);
            context.drawStrokedRectangle(slotX, slotY, 18, 18, SLOT_BORDER);
        }
        context.drawStrokedRectangle(left + 9, top + 19, 18, 18, 0xFFF3C6D3);
        context.getMatrices().popMatrix();
        TetoEntity teto = this.handler.teto();
        if (teto != null && teto.getEntityWorld() != null) {
            InventoryScreen.drawEntity(context, Math.round((left - 62) * scale), Math.round((top + 8) * scale),
                    Math.round((left - 4) * scale), Math.round((top + 88) * scale), Math.round(44 * scale), 0.0625F,
                    (left - 36) * scale, (top + 42) * scale, teto);
        }
    }

    @Override
    protected void drawForeground(DrawContext context, int mouseX, int mouseY) {
        context.drawText(this.textRenderer, this.textRenderer.trimToWidth(this.title.getString(), 64), 6, 6, 0xFFF3C6D3, false);
        context.drawText(this.textRenderer, Text.translatable("screen.tetogotchi.inventory.backpack"), 16, 40, 0xFFB8A8C8, false);
        context.drawText(this.textRenderer, Text.translatable("container.inventory"), 16, 116, 0xFFD0C8DC, false);
        TetoEntity teto = this.handler.teto();
        if (teto != null) {
            int hunger = teto.companionHunger();
            Text hungerText = Text.translatable("screen.tetogotchi.inventory.hunger", hunger, TetoEntity.MAX_HUNGER);
            int hungerX = Math.max(110, 186 - this.textRenderer.getWidth(hungerText));
            context.drawText(this.textRenderer, hungerText, hungerX, 25, hunger <= TetoEntity.LOW_HUNGER ? 0xFFFF7A7A : 0xFFFFD3A1, false);
        }
    }
}
