package com.tetogotchi.client.screen;

import com.tetogotchi.client.ClientTetoState;
import com.tetogotchi.client.TetoGauges;
import com.tetogotchi.client.TetogotchiClientConfig;
import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.network.OreUpgradePayload;
import com.tetogotchi.network.SyncTetoStatePayload;
import com.tetogotchi.network.TetoActionPayload;
import com.tetogotchi.progression.OreUpgradeTable;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.TetogotchiData;
import com.tetogotchi.registry.TetogotchiEntities;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.CheckboxWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Util;
import org.joml.Matrix3x2fStack;

import java.util.EnumMap;

/**
 * Radial "Навыки Тето" screen inspired by reference 1: a 3D companion preview in the center, branch
 * cards placed in a radial layout, a selected-branch details line, and an ore upgrade action.
 * Animated with a staggered card entrance, hover/selection easing, a swirling ring beneath the
 * preview, an energy link to the selected card and smoothly filling XP bars.
 */
public final class RadialSkillScreen extends TetoMenuScreen {
    private static final int ACCENT = 0xFFF06A8B;
    private static final int ACCENT_LIGHT = 0xFFF8A7BC;
    private static final int PANEL_EDGE = 0xFF4A3B5C;
    private static final int CARD = 0xF0231B30;
    private static final int CARD_SELECTED = 0xF03A2338;
    private static final int TEXT_MAIN = 0xFFF7EFF8;
    private static final int TEXT_DIM = 0xFFB8A8C8;

    private SkillBranch[] branches = new SkillBranch[0];
    private SkillBranch selected = SkillBranch.FRIENDSHIP;
    private boolean commands;
    private CheckboxWidget hudToggle;
    private ButtonWidget switchPage;
    private TetoEntity preview;
    private ButtonWidget upgradeButton;
    private ButtonWidget treeButton;
    private ButtonWidget doneButton;
    private ButtonWidget callButton;
    private ButtonWidget stopButton;
    private ButtonWidget apologizeButton;
    private ButtonWidget signButton;
    private ButtonWidget flirtButton;
    private ButtonWidget penButton;
    private ButtonWidget kissButton;
    private ButtonWidget cookButton;
    private ButtonWidget hugButton;
    private ButtonWidget ringButton;
    private ButtonWidget homeButton;
    private ButtonWidget roomButton;
    private ButtonWidget returnButton;
    private final EnumMap<TetoGauges, ButtonWidget> gaugeButtons = new EnumMap<>(TetoGauges.class);
    private Text statusText;
    private long statusUntil;

    private long openedAt;
    private long selectedChangedAt;
    private long lastFrameMs;
    private final float[] hoverAnim = new float[SkillBranch.values().length];
    private final float[] selectAnim = new float[SkillBranch.values().length];
    private final float[] barAnim = new float[SkillBranch.values().length];
    private final boolean[] barStarted = new boolean[SkillBranch.values().length];

    public RadialSkillScreen() {
        super(Text.translatable("screen.tetogotchi.skills.title"));
    }

    @Override protected float density() {
        var window = client.getWindow();
        float preferred = TetogotchiClientConfig.menuScale(window.getScaledWidth(), window.getScaledHeight());
        return Math.min(1, Math.min(window.getScaledWidth() / 504F, window.getScaledHeight() / 314F) / preferred);
    }

    @Override
    protected void init() {
        super.init();
        if (this.client == null || this.client.world == null) {
            return;
        }
        if (this.preview == null) {
            this.preview = new TetoEntity(TetogotchiEntities.TETO, this.client.world);
        }
        if (this.openedAt == 0L) {
            long now = Util.getMeasuringTimeMs();
            this.openedAt = now;
            this.selectedChangedAt = now;
            this.lastFrameMs = now;
        }
        this.gaugeButtons.clear();
        this.switchPage = addDrawableChild(ButtonWidget.builder(Text.empty(), button -> {
            commands = !commands;
            statusText = null;
            refreshButtons(data());
        }).dimensions(width - 128, 6, 120, 18).build());
        int buttonWidth = Math.min(124, Math.max(90, (this.width - 56) / 3));
        int total = buttonWidth * 3 + 16;
        int startX = (this.width - total) / 2;
        int buttonY = this.height - 26;
        this.upgradeButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.upgrade"), button -> this.upgradeSelected())
                .dimensions(startX, buttonY, buttonWidth, 18).build());
        this.treeButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.tree"), button ->
                this.client.setScreen(new ProgressTreeScreen())).dimensions(startX + buttonWidth + 8, buttonY, buttonWidth, 18).build());
        this.doneButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.done"), button -> this.close())
                .dimensions(startX + (buttonWidth + 8) * 2, buttonY, buttonWidth, 18).build());
        this.treeButton.setTooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.translatable("screen.tetogotchi.skills.tree_hint")));
        var scaleTooltip = net.minecraft.client.gui.tooltip.Tooltip.of(Text.translatable("screen.tetogotchi.ui.scale_hint"));
        this.addDrawableChild(ButtonWidget.builder(Text.literal("-"), button -> adjustScale(-1))
                .dimensions(8, 6, 18, 18).tooltip(scaleTooltip).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal("+"), button -> adjustScale(1))
                .dimensions(28, 6, 18, 18).tooltip(scaleTooltip).build());
        this.callButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.call"),
                button -> this.sendAction(TetoActionPayload.Action.CALL, "message.tetogotchi.called")).dimensions(0, 44, 92, 18).build());
        this.stopButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.stop"),
                button -> this.sendAction(TetoActionPayload.Action.STOP, "message.tetogotchi.stopped")).dimensions(0, 44, 92, 18).build());
        this.apologizeButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.apologize"),
                button -> this.sendAction(TetoActionPayload.Action.APOLOGIZE, "message.tetogotchi.apologize_sent"))
                .dimensions(0, 44, 92, 18).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(
                        Text.translatable("screen.tetogotchi.skills.apologize_hint"))).build());
        this.flirtButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.flirt"),
                button -> this.sendAction(TetoActionPayload.Action.FLIRT, "message.tetogotchi.flirt_sent"))
                .dimensions(0, 44, 92, 18).build());
        this.signButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.sign"),
                button -> this.sendAction(TetoActionPayload.Action.SIGN_WEDDING, "screen.tetogotchi.skills.sign_hint"))
                .dimensions(0, 44, 92, 18).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(
                        Text.translatable("screen.tetogotchi.skills.sign_hint"))).build());
        this.penButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.build_pen"),
                button -> this.sendAction(TetoActionPayload.Action.BUILD_PEN, "message.tetogotchi.pen_requested"))
                .dimensions(0, 44, 92, 18).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(
                        Text.translatable("screen.tetogotchi.skills.build_pen_hint"))).build());
        this.kissButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.ask_kiss"),
                button -> this.sendAction(TetoActionPayload.Action.ASK_KISS, "message.tetogotchi.kiss_asked"))
                .dimensions(0, 44, 92, 18).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(
                        Text.translatable("screen.tetogotchi.skills.ask_kiss_hint"))).build());
        this.cookButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.cook"),
                button -> this.sendAction(TetoActionPayload.Action.COOK, "screen.tetogotchi.skills.cook_hint"))
                .dimensions(0, 44, 92, 18).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(
                        Text.translatable("screen.tetogotchi.skills.cook_hint"))).build());
        this.homeButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.define_home"),
                button -> this.sendAction(TetoActionPayload.Action.DEFINE_HOME, "message.tetogotchi.home_sent"))
                .dimensions(0, 44, 92, 18).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(
                        Text.translatable("screen.tetogotchi.skills.define_home_hint"))).build());
        this.roomButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.room"),
                button -> sendAction(TetoActionPayload.Action.DEFINE_ROOM, "message.tetogotchi.home_sent"))
                .dimensions(0, 44, 92, 18).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(
                        Text.translatable("screen.tetogotchi.skills.room_hint"))).build());
        this.returnButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.home"),
                button -> sendAction(TetoActionPayload.Action.GO_HOME, "message.tetogotchi.home_sent"))
                .dimensions(0, 44, 92, 18).build());
        int gaugesX = width - TetoGauges.WIDTH - 8;
        hudToggle = this.addDrawableChild(CheckboxWidget.builder(Text.translatable("screen.tetogotchi.hud"), textRenderer)
                .pos(gaugesX - 16, 43).checked(TetogotchiClientConfig.showHud())
                .callback((box, checked) -> TetogotchiClientConfig.showHud(checked)).build());
        this.hugButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.hug"),
                button -> this.sendAction(TetoActionPayload.Action.HUG, "message.tetogotchi.hug_sent"))
                .dimensions(0, 44, 92, 18).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(
                        Text.translatable("screen.tetogotchi.skills.hug_hint"))).build());
        this.ringButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.skills.give_ring"),
                button -> this.sendAction(TetoActionPayload.Action.GIVE_RING, "message.tetogotchi.ring_offered"))
                .dimensions(0, 44, 92, 18).tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(
                        Text.translatable("screen.tetogotchi.skills.give_ring_hint"))).build());
        this.refreshButtons(this.data());
    }

    private void sendAction(TetoActionPayload.Action action, String statusKey) {
        int entityId = ClientTetoState.companionEntityId();
        if (entityId < 0 || !ClientPlayNetworking.canSend(TetoActionPayload.ID)) {
            this.setStatus(Text.translatable("screen.tetogotchi.skills.no_connection").formatted(Formatting.RED));
            return;
        }
        ClientPlayNetworking.send(new TetoActionPayload(entityId, action));
        if (action == TetoActionPayload.Action.COOK) { close(); return; }
        this.setStatus(Text.translatable(statusKey).formatted(Formatting.AQUA));
    }

    private void refreshGauges(SyncTetoStatePayload state, boolean romanceUnlocked) {
        int x = width - TetoGauges.WIDTH - 24;
        for (var gauge : TetoGauges.values()) {
            boolean available = gauge.available(state) && (gauge != TetoGauges.LOVE || romanceUnlocked);
            if (available == gaugeButtons.containsKey(gauge)) continue;
            if (!available) {
                remove(gaugeButtons.remove(gauge));
                continue;
            }
            var toggle = ButtonWidget.builder(Text.literal(gauge.visible() ? "+" : "−"), button -> {
                TetogotchiClientConfig.toggleGauge(gauge.ordinal());
                button.setMessage(Text.literal(gauge.visible() ? "+" : "−"));
            }).dimensions(x, 64 + gauge.ordinal() * TetoGauges.STEP, 13, 13)
                    .tooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.translatable("screen.tetogotchi.hud_gauge", gauge.label()))).build();
            gaugeButtons.put(gauge, addDrawableChild(toggle));
        }
    }

    private int indexOf(SkillBranch branch) {
        for (int index = 0; index < this.branches.length; index++) {
            if (this.branches[index] == branch) {
                return index;
            }
        }
        return -1;
    }

    private TetogotchiData data() {
        return ClientTetoState.snapshot();
    }

    private void refreshButtons(TetogotchiData data) {
        boolean romanceUnlocked = data.isRomanceUnlocked();
        if (branches.length == 0 || (indexOf(SkillBranch.ROMANCE) >= 0) != romanceUnlocked) {
            branches = SkillBranch.visibleBranches(data).toArray(new SkillBranch[0]);
            if (!selected.isVisible(data)) {
                selected = SkillBranch.FRIENDSHIP;
                selectedChangedAt = Util.getMeasuringTimeMs();
            }
            statusText = null;
        }
        boolean maxed = data.getLevel(this.selected) >= SkillBranch.MAX_LEVEL;
        boolean canUpgrade = this.selected.isOreUpgradeable() && !maxed;
        if (this.upgradeButton != null) {
            this.upgradeButton.active = canUpgrade;
            if (!this.selected.isOreUpgradeable()) {
                this.upgradeButton.setMessage(Text.translatable(this.selected == SkillBranch.SONIC
                        ? "screen.tetogotchi.skills.sonic_only" : "screen.tetogotchi.skills.romance_only"));
            } else if (maxed) {
                this.upgradeButton.setMessage(Text.translatable("screen.tetogotchi.skills.maxed"));
            } else {
                this.upgradeButton.setMessage(Text.translatable("screen.tetogotchi.skills.upgrade"));
            }
        }
        SyncTetoStatePayload state = ClientTetoState.state();
        this.refreshGauges(state, romanceUnlocked);
        switchPage.setMessage(Text.translatable(commands ? "screen.tetogotchi.skills.title" : "screen.tetogotchi.skills.actions"));
        upgradeButton.visible = !commands;
        hudToggle.visible = commands;
        for (var button : gaugeButtons.values()) button.visible = commands;
        boolean hasState = state != null;
        boolean offended = hasState && (state.offense() >= 60 || state.anger() >= com.tetogotchi.entity.TetoEntity.APOLOGY_ANGER);
        boolean weddingReady = romanceUnlocked && hasState && state.weddingPending() > 0;
        boolean ringGiven = hasState && state.ringGiven() > 0;
        boolean penUnlocked = data.getLevel(SkillBranch.HUSBANDRY) >= 3;
        boolean hasHome = hasState && state.hasHome();
        this.layoutCommand(0, this.callButton, true);
        int slot = 1;
        this.layoutCommand(slot, this.stopButton, true);
        slot++;
        this.layoutCommand(slot, this.hugButton, true);
        slot++;
        this.layoutCommand(slot, this.apologizeButton, offended);
        if (offended) {
            slot++;
        }
        boolean kissReady = romanceUnlocked && (data.hasDeepBond() || data.getLevel(SkillBranch.FRIENDSHIP) >= 10 && data.getLevel(SkillBranch.ROMANCE) >= 2);
        this.layoutCommand(slot, this.kissButton, kissReady);
        if (kissReady) {
            slot++;
        }
        boolean canFlirt = romanceUnlocked && data.getLevel(SkillBranch.ROMANCE) >= 1;
        this.layoutCommand(slot, this.flirtButton, canFlirt);
        if (canFlirt) slot++;
        this.layoutCommand(slot, this.ringButton, weddingReady && !ringGiven);
        if (weddingReady && !ringGiven) {
            slot++;
        }
        this.layoutCommand(slot, this.signButton, weddingReady && ringGiven);
        if (weddingReady && ringGiven) {
            slot++;
        }
        this.layoutCommand(slot, this.penButton, penUnlocked);
        if (penUnlocked) {
            slot++;
        }
        this.layoutCommand(slot++, this.cookButton, true);
        this.layoutCommand(slot++, this.homeButton, true);
        this.layoutCommand(slot++, this.roomButton, hasHome);
        this.layoutCommand(slot, this.returnButton, hasHome);
    }

    private void layoutCommand(int slot, ButtonWidget button, boolean visible) {
        if (button == null) {
            return;
        }
        button.visible = commands && visible;
        button.active = button.visible;
        int available = width - TetoGauges.WIDTH - 36;
        int columns = Math.clamp(available / 83, 3, 5);
        int step = Math.min(90, available / columns);
        button.setDimensions(step - 3, 19);
        button.setX(8 + (available - columns * step) / 2 + (slot % columns) * step);
        button.setY(45 + (slot / columns) * 23);
    }

    private void upgradeSelected() {
        if (this.client == null || this.client.player == null) {
            return;
        }
        OreUpgradeTable.OreChoice choice = OreUpgradeTable.findBest(this.client.player.getInventory());
        if (choice == null) {
            this.setStatus(Text.translatable("screen.tetogotchi.skills.no_ore").formatted(Formatting.RED));
            return;
        }
        int entityId = ClientTetoState.companionEntityId();
        if (entityId < 0 || !ClientPlayNetworking.canSend(OreUpgradePayload.ID)) {
            this.setStatus(Text.translatable("screen.tetogotchi.skills.no_connection").formatted(Formatting.RED));
            return;
        }
        ClientPlayNetworking.send(new OreUpgradePayload(entityId, choice.slot(), com.tetogotchi.Tetogotchi.id(this.selected.id())));
        this.setStatus(Text.translatable("screen.tetogotchi.skills.upgrade_sent", new ItemStack(choice.item()).getName(), this.selected.displayName())
                .formatted(Formatting.AQUA));
    }

    private void setStatus(Text text) {
        this.statusText = text;
        this.statusUntil = Util.getMeasuringTimeMs() + 4000L;
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        click = local(click);
        if (super.mouseClicked(click, doubled)) {
            return true;
        }
        double mouseX = click.x();
        double mouseY = click.y();
        int button = click.button();
        if (button == 0 && !commands) {
            for (int index = 0; index < this.branches.length; index++) {
                double[] center = this.nodeCenter(index);
                double halfWidth = this.nodeHalfWidth();
                double halfHeight = this.nodeHalfHeight();
                if (Math.abs(mouseX - center[0]) <= halfWidth && Math.abs(mouseY - center[1]) <= halfHeight) {
                    if (this.selected != this.branches[index]) {
                        this.selected = this.branches[index];
                        this.selectedChangedAt = Util.getMeasuringTimeMs();
                    }
                    this.refreshButtons(this.data());
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private double nodeHalfWidth() {
        return Math.clamp(width * .072, 56, 72);
    }

    private double nodeHalfHeight() {
        return Math.clamp(height * .057, 18, 25);
    }

    private int ringY() { return (height - 26) / 2; }

    private double radiusY() {
        return Math.min(140, Math.min(height * .236, ringY() - 46 - nodeHalfHeight()));
    }

    private double[] nodeCenter(int index) {
        double centerX = this.width / 2.0D;
        double centerY = ringY();
        double radiusX = Math.min(236, centerX - nodeHalfWidth() - 12);
        double radiusY = radiusY();
        int count = Math.max(1, this.branches.length);
        double angle = Math.toRadians(-90.0D + index * (360.0D / count));
        if (index >= 0 && index < this.branches.length && this.branches[index] == this.selected) {
            angle += Math.sin(Util.getMeasuringTimeMs() / 900.0D) * 0.02D;
        }
        return new double[]{centerX + Math.cos(angle) * radiusX, centerY + Math.sin(angle) * radiusY};
    }

    private static float clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    private static float easeOutCubic(float t) {
        float p = 1.0F - clamp01(t);
        return 1.0F - p * p * p;
    }

    private static float easeOutBack(float t) {
        float p = clamp01(t) - 1.0F;
        return 1.0F + p * p * (2.4F * p + 1.4F);
    }

    private static float approach(float current, float target, float dt, float speed) {
        return current + (target - current) * (1.0F - (float) Math.exp(-dt * speed));
    }

    private static int withAlpha(int color, float alpha) {
        int a = Math.round(clamp01(alpha) * ((color >>> 24) & 0xFF));
        return (a << 24) | (color & 0xFFFFFF);
    }

    private void drawSoftGlow(DrawContext context, int centerX, int centerY, int radiusX, int radiusY, int color, float alpha) {
        for (int dy = -radiusY; dy <= radiusY; dy++) {
            float f = 1.0F - (float) (dy * dy) / (float) (radiusY * radiusY);
            if (f <= 0.0F) {
                continue;
            }
            int halfWidth = Math.round(radiusX * (float) Math.sqrt(f));
            if (halfWidth <= 0) {
                continue;
            }
            float falloff = alpha * (1.0F - Math.abs(dy) / (float) (radiusY + 1));
            context.fill(centerX - halfWidth, centerY + dy, centerX + halfWidth, centerY + dy + 1, withAlpha(color, falloff));
        }
    }

    @Override
    protected void drawPanel(DrawContext context, int mouseX, int mouseY, float delta) {
        long now = Util.getMeasuringTimeMs();
        float dt = Math.clamp((now - this.lastFrameMs) / 1000.0F, 0.004F, 0.1F);
        this.lastFrameMs = now;
        float entrance = clamp01((now - this.openedAt) / 700.0F);
        context.fillGradient(0, 0, this.width, this.height, 0xD90B0910, 0xF21C1224);
        context.fill(0, 0, this.width, 2, withAlpha(ACCENT, 0.35F + 0.25F * entrance));

        TetogotchiData data = this.data();
        this.refreshButtons(data);
        int centerX = commands ? (width - TetoGauges.WIDTH - 28) / 2 : width / 2;
        int centerY = commands ? height * 2 / 3 : ringY();
        float pulse = 0.5F + 0.5F * (float) Math.sin(now / 650.0D);
        this.drawSoftGlow(context, centerX, centerY + 24, (int) (108 + 6 * pulse), (int) (64 + 4 * pulse), ACCENT, 0.10F + 0.08F * pulse);
        int size = (int) Math.min(58, (radiusY() - nodeHalfHeight() - 6) * .87);
        this.drawSonicRing(context, centerX, centerY + size, size * 2, size / 3, now, entrance);
        this.drawPreview(context, mouseX, mouseY, entrance, centerX, centerY, size);
        if (commands) return;
        boolean anyHovered = false;
        for (int index = 0; index < this.branches.length; index++) {
            double[] center = this.nodeCenter(index);
            boolean hovered = !anyHovered && Math.abs(mouseX - center[0]) <= this.nodeHalfWidth()
                    && Math.abs(mouseY - center[1]) <= this.nodeHalfHeight();
            if (hovered) {
                anyHovered = true;
            }
            int ordinal = this.branches[index].ordinal();
            this.hoverAnim[ordinal] = approach(this.hoverAnim[ordinal], hovered ? 1.0F : 0.0F, dt, 18.0F);
            this.selectAnim[ordinal] = approach(this.selectAnim[ordinal], this.branches[index] == this.selected ? 1.0F : 0.0F, dt, 14.0F);
        }
        this.drawSelectionLink(context, centerX, centerY, now);
        for (int index = 0; index < this.branches.length; index++) {
            this.drawBranchCard(context, index, data, now, dt);
        }
    }

    private void drawSonicRing(DrawContext context, int centerX, int centerY, int radiusX, int radiusY, long now, float entrance) {
        int dots = 64;
        double head = (now / 900.0D) % (Math.PI * 2.0D);
        for (int i = 0; i < dots; i++) {
            double angle = i * (Math.PI * 2.0D) / dots;
            double behind = (head - angle + Math.PI * 2.0D) % (Math.PI * 2.0D);
            float alpha;
            int color;
            if (behind < 1.6D) {
                alpha = (1.0F - (float) (behind / 1.6D)) * 0.95F;
                color = ACCENT_LIGHT;
            } else {
                alpha = 0.22F;
                color = ACCENT;
            }
            alpha *= entrance;
            if (alpha <= 0.02F) {
                continue;
            }
            int x = (int) Math.round(centerX + Math.cos(angle) * radiusX);
            int y = (int) Math.round(centerY + Math.sin(angle) * radiusY);
            context.fill(x - 1, y - 1, x + 2, y + 2, withAlpha(color, alpha));
        }
    }

    private void drawPreview(DrawContext context, int mouseX, int mouseY, float entrance, int centerX, int centerY, int size) {
        if (this.preview == null) {
            return;
        }
        this.preview.age = (int) (Util.getMeasuringTimeMs() / 50L % 200_000L);
        int bob = Math.round((float) Math.sin(Util.getMeasuringTimeMs() / 700.0D) * 2.0F * entrance);
        InventoryScreen.drawEntity(context, Math.round((centerX - 72) * scale), Math.round((centerY - 94 + bob) * scale),
                Math.round((centerX + 72) * scale), Math.round((centerY + 88 + bob) * scale), Math.round(size * scale), 0.0625F,
                mouseX * scale, mouseY * scale, this.preview);
    }

    private void drawSelectionLink(DrawContext context, int centerX, int centerY, long now) {
        int visibleIndex = this.indexOf(this.selected);
        if (visibleIndex < 0) {
            return;
        }
        float strength = this.selectAnim[this.selected.ordinal()];
        if (strength <= 0.05F) {
            return;
        }
        double[] from = this.nodeCenter(visibleIndex);
        double dx = centerX - from[0];
        double dy = centerY - from[1];
        double length = Math.max(1.0D, Math.hypot(dx, dy));
        int steps = (int) (length / 5.0D);
        long phase = (now / 45L) % 3L;
        for (int step = 2; step < steps; step++) {
            if ((step + phase) % 3L != 0L) {
                continue;
            }
            double t = (double) step / steps;
            int x = (int) Math.round(from[0] + dx * t);
            int y = (int) Math.round(from[1] + dy * t);
            float fade = (float) Math.sin(Math.PI * t);
            context.fill(x - 1, y - 1, x + 1, y + 1, withAlpha(ACCENT_LIGHT, 0.7F * strength * fade));
        }
    }

    private void drawBranchCard(DrawContext context, int index, TetogotchiData data, long now, float dt) {
        SkillBranch branch = this.branches[index];
        double[] center = this.nodeCenter(index);
        float appear = clamp01((now - this.openedAt - index * 60.0F) / 320.0F);
        if (appear <= 0.0F) {
            return;
        }
        int ordinal = branch.ordinal();
        int halfW = (int) nodeHalfWidth();
        int halfH = (int) nodeHalfHeight();
        float scale = (0.82F + 0.18F * easeOutBack(appear)) * (1.0F + 0.045F * this.hoverAnim[ordinal] + 0.035F * this.selectAnim[ordinal]);
        boolean isSelected = branch == this.selected;
        boolean locked = branch == SkillBranch.SONIC && data.sonicTier() <= 0;
        float pulse = 0.5F + 0.5F * (float) Math.sin(now / 220.0D);

        Matrix3x2fStack matrices = context.getMatrices();
        matrices.pushMatrix();
        matrices.translate((float) center[0], (float) center[1]);
        matrices.scale(scale, scale);

        if (isSelected) {
            context.drawStrokedRectangle(-halfW - 2, -halfH - 2, halfW * 2 + 4, halfH * 2 + 4,
                    withAlpha(ACCENT, 0.25F + 0.45F * pulse * this.selectAnim[ordinal]));
            context.drawStrokedRectangle(-halfW - 4, -halfH - 4, halfW * 2 + 8, halfH * 2 + 8,
                    withAlpha(ACCENT_LIGHT, 0.12F + 0.2F * (1.0F - pulse) * this.selectAnim[ordinal]));
        }
        context.fill(-halfW, -halfH, halfW, halfH, isSelected ? CARD_SELECTED : CARD);
        context.drawStrokedRectangle(-halfW, -halfH, halfW * 2, halfH * 2, isSelected ? ACCENT : (locked ? 0xFF5A4A66 : PANEL_EDGE));
        context.fill(-halfW, -halfH, -halfW + 4, halfH, isSelected ? ACCENT : ACCENT_LIGHT);
        ItemStack iconStack = new ItemStack(locked ? net.minecraft.item.Items.BARRIER : branch.icon());
        context.drawItem(iconStack, -halfW + 8, -halfH + 7);
        Text name = branch.displayName();
        float nameScale = Math.min(1, (halfW * 2 - 32F) / Math.max(1, textRenderer.getWidth(name)));
        matrices.pushMatrix();
        matrices.translate(-halfW + 27, -halfH + 5);
        matrices.scale(nameScale, nameScale);
        context.drawText(this.textRenderer, name, 0, 0, TEXT_MAIN, false);
        matrices.popMatrix();
        int level = data.getLevel(branch);
        Text levelText = locked
                ? Text.translatable("screen.tetogotchi.skills.locked").formatted(Formatting.RED)
                : Text.translatable("screen.tetogotchi.skills.level", level, SkillBranch.MAX_LEVEL).formatted(Formatting.GOLD);
        context.drawText(this.textRenderer, levelText, -halfW + 27, -halfH + 16, 0xFFFFE08A, false);

        int barLeft = -halfW + 10;
        int barRight = halfW - 10;
        int barY = halfH - 8;
        int xp = data.getXp(branch);
        int next = branch.xpForNextLevel(xp);
        float target = branch.levelFromXp(xp) >= SkillBranch.MAX_LEVEL ? 1.0F
                : (next > 0 ? Math.min(1.0F, (float) branch.xpIntoLevel(xp) / next) : 0.0F);
        if (!this.barStarted[ordinal]) {
            this.barStarted[ordinal] = true;
            this.barAnim[ordinal] = 0.0F;
        }
        this.barAnim[ordinal] = approach(this.barAnim[ordinal], target, dt, 5.0F);
        context.fill(barLeft, barY, barRight, barY + 5, 0xFF120D18);
        int fillRight = barLeft + Math.round((barRight - barLeft) * this.barAnim[ordinal]);
        if (fillRight > barLeft) {
            context.fill(barLeft, barY, fillRight, barY + 5, locked ? 0xFF6B5B7A : ACCENT);
            if (isSelected && !locked) {
                int shineX = barLeft + (int) (((now / 12L) % Math.max(1, fillRight - barLeft)));
                context.fill(Math.max(barLeft, Math.min(fillRight - 2, shineX)), barY, Math.max(barLeft + 2, Math.min(fillRight, shineX + 3)), barY + 2, withAlpha(0xFFFFFFFF, 0.55F));
            }
        }
        if (locked) {
            context.fill(-halfW, -halfH, halfW, halfH, 0x55331122);
        }
        matrices.popMatrix();
    }

    @Override
    protected void drawControls(DrawContext context, int mouseX, int mouseY, float delta) {
        drawWidgets(context, mouseX, mouseY, delta);
        long now = Util.getMeasuringTimeMs();
        float headerIn = easeOutCubic(clamp01((now - this.openedAt) / 300.0F));
        int headerShift = Math.round((1.0F - headerIn) * -8.0F);
        context.drawCenteredTextWithShadow(this.textRenderer, commands ? Text.translatable("screen.tetogotchi.skills.actions") : this.title,
                width / 2, 14 + headerShift, TEXT_MAIN);
        if (!commands) context.drawCenteredTextWithShadow(this.textRenderer,
                Text.translatable("screen.tetogotchi.skills.subtitle", ClientTetoState.companionName()), this.width / 2, 28 + headerShift, TEXT_DIM);

        Text scaleText = Text.translatable("screen.tetogotchi.ui.scale", Math.round(scale * 100.0F));
        context.drawTextWithShadow(this.textRenderer, scaleText, 50, 11, TEXT_DIM);

        TetogotchiData data = this.data();
        if (commands) this.drawEmotions(context, mouseX, mouseY, data);
        else this.drawSelectedInfo(context, now, data);

        if (this.statusText != null && now < this.statusUntil) {
            context.drawCenteredTextWithShadow(this.textRenderer, this.statusText, this.width / 2, this.height - 44, TEXT_MAIN);
        }
        if (!commands) this.drawHoverTip(context, mouseX, mouseY);
    }

    private void drawSelectedInfo(DrawContext context, long now, TetogotchiData data) {
        int level = data.getLevel(this.selected);
        int xp = data.getXp(this.selected);
        int next = this.selected.xpForNextLevel(xp);
        Text header = Text.translatable("screen.tetogotchi.skills.selected", this.selected.displayName(), level, SkillBranch.MAX_LEVEL,
                next <= 0 ? Text.translatable("screen.tetogotchi.skills.maxed_short") : Text.literal(branchXpText(xp, next)));
        float reveal = easeOutCubic(clamp01((now - this.selectedChangedAt) / 220.0F));
        int shiftY = Math.round((1.0F - reveal) * 5.0F);
        int textY = this.height - (height < 380 ? 71 : 83) + shiftY;
        context.drawCenteredTextWithShadow(this.textRenderer, header, this.width / 2, textY, 0xFFFFE08A);
        Text description = Text.translatable(this.selected.descriptionKey()).formatted(Formatting.GRAY);
        int maxWidth = Math.min(520, this.width - 40);
        var lines = this.textRenderer.wrapLines(description, maxWidth);
        int y = textY + 14;
        for (var line : lines) {
            context.drawCenteredTextWithShadow(this.textRenderer, line, this.width / 2, y, TEXT_DIM);
            y += 11;
        }
        if (ClientTetoState.companionEntityId() >= 0 && data.sonicTier() > 0) {
            context.drawCenteredTextWithShadow(this.textRenderer,
                    Text.translatable("screen.tetogotchi.skills.sonic_tier", data.sonicTier()).formatted(Formatting.AQUA),
                    this.width / 2, y + 2, 0xFF8FE8FF);
        }
    }

    private void drawEmotions(DrawContext context, int mouseX, int mouseY, TetogotchiData data) {
        SyncTetoStatePayload state = ClientTetoState.state();
        if (state == null) {
            return;
        }
        int left = width - TetoGauges.WIDTH - 8;
        int statusY = 65;
        for (var gauge : gaugeButtons.keySet()) {
            if (gauge == TetoGauges.FATIGUE) TetoGauges.fatigue(context, textRenderer, left, statusY, mouseX, mouseY);
            else gauge.draw(context, textRenderer, state, left, statusY, TetoGauges.WIDTH);
            statusY += TetoGauges.STEP;
        }
        int lineStep = 12;
        if (state.diabetesTicks() > 0) {
            context.drawTextWithShadow(this.textRenderer, Text.translatable("screen.tetogotchi.emotion.diabetes",
                    (state.diabetesTicks() + 19) / 20), left, statusY, 0xFFFF6A8B);
            statusY += lineStep;
        }
        boolean romanticWish = state.wish().equals("kiss") || state.wish().equals("flower");
        if (!state.wish().isEmpty() && !(romanticWish && data.romanceRejected())) {
            Text wish = Text.translatable("screen.tetogotchi.emotion.wish", Text.translatable("wish.tetogotchi." + state.wish()));
            for (var line : textRenderer.wrapLines(wish, TetoGauges.WIDTH)) {
                context.drawTextWithShadow(textRenderer, line, left, statusY, 0xFFFF9EC7);
                statusY += lineStep;
            }
        }
        if (state.togetherDays() > 0) {
            context.drawTextWithShadow(this.textRenderer, Text.translatable("screen.tetogotchi.emotion.days",
                    state.togetherDays()), left, statusY, TEXT_DIM);
        }
    }

    private String branchXpText(int xp, int next) {
        int into = this.selected.xpIntoLevel(xp);
        return into + "/" + next + " XP";
    }

    private void drawHoverTip(DrawContext context, int mouseX, int mouseY) {
        for (int index = 0; index < this.branches.length; index++) {
            double[] center = this.nodeCenter(index);
            if (Math.abs(mouseX - center[0]) <= this.nodeHalfWidth() && Math.abs(mouseY - center[1]) <= this.nodeHalfHeight()) {
                var tip = Text.translatable(this.branches[index].descriptionKey()).formatted(Formatting.GRAY)
                        .append("\n").append(Text.translatable("screen.tetogotchi.skills.click_hint").formatted(Formatting.AQUA));
        context.drawOrderedTooltip(textRenderer, textRenderer.wrapLines(tip, Math.min(250, width / 2 - 24)), Math.round(mouseX * scale), Math.round(mouseY * scale));
                return;
            }
        }
    }
}
