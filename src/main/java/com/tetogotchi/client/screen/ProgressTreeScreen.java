package com.tetogotchi.client.screen;

import com.tetogotchi.client.ClientTetoState;
import com.tetogotchi.client.TetoGauges;
import com.tetogotchi.network.ClaimNodePayload;
import com.tetogotchi.progression.ProgressNode;
import com.tetogotchi.progression.ProgressTree;
import com.tetogotchi.progression.SkillBranch;
import com.tetogotchi.progression.TetogotchiData;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import org.joml.Matrix3x2fStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Teto progress tree: compact left tabs for the visible Teto branches, a large pannable/zoomable node
 * graph in the middle and a mission panel on the right. Everything animates: nodes pop in with a
 * stagger, completed links carry flowing light, claimable nodes pulse, hover and selection ease in,
 * tab highlight slides and the mission panel slides in when the selection changes. A client-side
 * Menu scale applies to the entire screen; scrolling zooms the graph independently.
 */
public final class ProgressTreeScreen extends TetoMenuScreen {
    private static final int NODE_WIDTH = 92;
    private static final int NODE_HEIGHT = 36;
    private static final double NODE_SPACING_X = 190.0D;
    private static final double NODE_SPACING_Y = 92.0D;
    private static final int HEADER_HEIGHT = 25;
    private static final int BOTTOM_BAR = 22;
    private static final int CLAIM_HEIGHT = 14;
    private static final int CLAIM_WIDTH = 128;
    private static final int ACCENT = 0xFFF06A8B;
    private static final int ACCENT_LIGHT = 0xFFF8A7BC;
    private static final int COMPLETED = 0xFF49C98B;
    private static final int CLAIMABLE = 0xFFF5C451;
    private static final int AVAILABLE = 0xFF6BC7F0;
    private static final int LOCKED = 0xFF6E637A;
    private static final int PANEL = 0xE61A1320;
    private static final int PANEL_LIGHT = 0xF0241B2E;
    private static final int PANEL_EDGE = 0xFF423453;
    private static final int TEXT_MAIN = 0xFFF7EFF8;
    private static final int TEXT_DIM = 0xFFB8A8C8;
    private static final double MIN_ZOOM = 0.25D;
    private static final double MAX_ZOOM = 1.8D;

    private final ProgressTree tree = ProgressTree.get();
    private SkillBranch selectedBranch = SkillBranch.COMBAT;
    private String selectedNodeId;
    private double panX;
    private double panY;
    private double zoom = 1.0D;
    private boolean initializedView;
    private boolean dragging;
    private int hoveredNodeIndex = -1;

    private long openedAt;
    private long branchChangedAt;
    private long panelChangedAt;
    private long lastFrameMs;
    private float[] hoverAnim = new float[0];
    private float tabBarY = -1.0F;
    private float progressAnim;
    private String progressAnimNode;
    private String claimFeedback;
    private long claimFeedbackAt;

    private ButtonWidget skillsButton;
    private ButtonWidget centerButton;
    private ButtonWidget closeButton;

    public ProgressTreeScreen() {
        super(Text.translatable("screen.tetogotchi.tree.title"));
        List<ProgressNode> nodes = this.tree.nodesForBranch(this.selectedBranch);
        if (!nodes.isEmpty()) {
            this.selectedNodeId = nodes.getFirst().id();
        }
    }

    @Override protected float density() { return 0.85F; }

    @Override
    protected void init() {
        super.init();
        if (this.panX == 0 && this.panY == 0) this.zoom = this.fitZoom();
        if (!this.initializedView) {
            this.initializedView = true;
            long now = Util.getMeasuringTimeMs();
            this.openedAt = now;
            this.branchChangedAt = now;
            this.panelChangedAt = now;
            this.lastFrameMs = now;
        }
        this.hoverAnim = new float[this.tree.nodesForBranch(this.selectedBranch).size()];
        int y = this.height - 18;
        this.skillsButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.tree.to_skills"), button ->
                this.client.setScreen(new RadialSkillScreen())).dimensions(7, y, 72, 14).build());
        this.centerButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.tree.center"), button -> {
            this.panX = 0.0D;
            this.panY = 0.0D;
            this.zoom = this.fitZoom();
        }).dimensions(83, y, 46, 14).build());
        this.closeButton = this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.tetogotchi.tree.close"), button -> this.close())
                .dimensions(this.width - 61, y, 54, 14).build());
        var scaleTooltip = net.minecraft.client.gui.tooltip.Tooltip.of(Text.translatable("screen.tetogotchi.ui.scale_hint"));
        this.addDrawableChild(ButtonWidget.builder(Text.literal("-"), button -> adjustScale(-1))
                .dimensions(this.width - 96, y, 14, 14).tooltip(scaleTooltip).build());
        this.addDrawableChild(ButtonWidget.builder(Text.literal("+"), button -> adjustScale(1))
                .dimensions(this.width - 80, y, 14, 14).tooltip(scaleTooltip).build());
    }

    private TetogotchiData data() {
        return ClientTetoState.snapshot();
    }

    private int leftWidth() {
        return 105;
    }

    private int rightWidth() {
        return Math.clamp((int) (this.width * 0.235D), 156, 180);
    }

    private int graphLeft() {
        return this.leftWidth();
    }

    private int graphRight() {
        return this.width - this.rightWidth();
    }

    private int graphTop() {
        return HEADER_HEIGHT;
    }

    private int graphBottom() {
        return this.height - BOTTOM_BAR;
    }

    private double fitZoom() {
        int graphWidth = Math.max(120, this.graphRight() - this.graphLeft());
        double spanX = 3.15D * NODE_SPACING_X + NODE_WIDTH;
        return clamp((graphWidth - 18.0D) / spanX, MIN_ZOOM, 1.0D);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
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

    private double graphCenterX() {
        return (this.graphLeft() + this.graphRight()) / 2.0D + this.panX;
    }

    private double graphCenterY() {
        return (this.graphTop() + this.graphBottom()) / 2.0D + this.panY;
    }

    private double[] nodeCenter(ProgressNode node) {
        double span = this.zoom;
        double offsetX = (node.x() - 1.575D) * NODE_SPACING_X * span;
        double offsetY = (node.y() - 0.45D) * NODE_SPACING_Y * span;
        return new double[]{this.graphCenterX() + offsetX, this.graphCenterY() + offsetY};
    }

    private int tabTop() {
        return HEADER_HEIGHT + 8;
    }

    private int tabHeight() {
        return 19;
    }

    private int tabTop(int index) {
        return this.tabTop() + index * this.tabHeight();
    }

    private boolean isPointInNode(double mouseX, double mouseY, ProgressNode node) {
        double[] center = this.nodeCenter(node);
        double size = this.zoom;
        return Math.abs(mouseX - center[0]) <= NODE_WIDTH * size / 2.0D
                && Math.abs(mouseY - center[1]) <= NODE_HEIGHT * size / 2.0D;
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
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            TetogotchiData data = this.data();
            if (!this.selectedBranch.isVisible(data)) return false;
            if (this.handleClaimClick(mouseX, mouseY, data)) {
                return true;
            }
            if (mouseX < this.graphLeft() && mouseY >= this.tabTop()) {
                int index = (int) ((mouseY - this.tabTop()) / this.tabHeight());
                List<SkillBranch> branches = SkillBranch.visibleBranches(data);
                if (index >= 0 && index < branches.size()) {
                    this.selectBranch(branches.get(index));
                    return true;
                }
            }
            if (this.isInGraph(mouseX, mouseY)) {
                List<ProgressNode> nodes = this.tree.nodesForBranch(this.selectedBranch);
                for (int index = nodes.size() - 1; index >= 0; index--) {
                    if (this.isPointInNode(mouseX, mouseY, nodes.get(index))) {
                        this.selectNode(nodes.get(index).id());
                        return true;
                    }
                }
                this.dragging = true;
                return true;
            }
        }
        return false;
    }

    /** Click on the bottom mission-panel button: confirms the reward claim for a ready node on the server. */
    private boolean handleClaimClick(double mouseX, double mouseY, TetogotchiData data) {
        int panelX = this.width - (this.rightWidth() + CLAIM_WIDTH) / 2;
        int buttonTop = this.graphBottom() - CLAIM_HEIGHT - 5;
        if (mouseX < panelX || mouseX >= panelX + CLAIM_WIDTH || mouseY < buttonTop || mouseY >= buttonTop + CLAIM_HEIGHT) {
            return false;
        }
        ProgressNode node = this.selectedNodeId == null ? null : this.tree.node(this.selectedNodeId);
        if (node == null) {
            return false;
        }
        if (data.isCompleted(node.id()) || !this.tree.isClaimable(data, node)) {
            return false;
        }
        int entityId = ClientTetoState.companionEntityId();
        if (entityId >= 0 && ClientPlayNetworking.canSend(ClaimNodePayload.ID)) {
            ClientPlayNetworking.send(new ClaimNodePayload(entityId, node.id()));
            this.claimFeedback = "screen.tetogotchi.tree.claim_sent";
            this.claimFeedbackAt = Util.getMeasuringTimeMs();
        }
        return true;
    }

    private static Text nodeStateText(TetogotchiData data, ProgressTree tree, ProgressNode node, boolean completed,
                                      boolean claimable, boolean unlocked) {
        if (completed) {
            return Text.translatable("screen.tetogotchi.tree.state.completed");
        }
        if (data.isReady(node.id())) {
            return Text.translatable("screen.tetogotchi.tree.state.claim_ready");
        }
        if (claimable) {
            return Text.translatable("screen.tetogotchi.tree.state.claimable");
        }
        return unlocked ? Text.translatable("screen.tetogotchi.tree.state.available")
                : Text.translatable("screen.tetogotchi.tree.state.locked");
    }

    @Override
    public boolean mouseDragged(Click click, double offsetX, double offsetY) {
        click = local(click);
        offsetX /= scale;
        offsetY /= scale;
        if (this.dragging && click.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            this.panX += offsetX;
            this.panY += offsetY;
            return true;
        }
        return super.mouseDragged(click, offsetX, offsetY);
    }

    @Override
    public boolean mouseReleased(Click click) {
        if (click.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            this.dragging = false;
        }
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        mouseX /= scale;
        mouseY /= scale;
        if (this.isInGraph(mouseX, mouseY) && verticalAmount != 0.0D) {
            double oldZoom = this.zoom;
            double newZoom = clamp(this.zoom * (verticalAmount > 0.0D ? 1.12D : 1.0D / 1.12D), MIN_ZOOM, MAX_ZOOM);
            double centerX = (this.graphLeft() + this.graphRight()) / 2.0D;
            double centerY = (this.graphTop() + this.graphBottom()) / 2.0D;
            this.panX = mouseX - centerX - (mouseX - centerX - this.panX) * (newZoom / oldZoom);
            this.panY = mouseY - centerY - (mouseY - centerY - this.panY) * (newZoom / oldZoom);
            this.zoom = newZoom;
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    private boolean isInGraph(double mouseX, double mouseY) {
        return mouseX >= this.graphLeft() && mouseX < this.graphRight() && mouseY >= this.graphTop() && mouseY < this.graphBottom();
    }

    private void selectBranch(SkillBranch branch) {
        this.selectedBranch = branch;
        this.panX = 0.0D;
        this.panY = 0.0D;
        this.zoom = this.fitZoom();
        List<ProgressNode> nodes = this.tree.nodesForBranch(branch);
        this.selectedNodeId = nodes.isEmpty() ? null : nodes.getFirst().id();
        this.claimFeedback = null;
        long now = Util.getMeasuringTimeMs();
        this.branchChangedAt = now;
        this.panelChangedAt = now;
        this.hoverAnim = new float[nodes.size()];
        this.progressAnimNode = null;
        this.progressAnim = 0.0F;
    }

    private void selectNode(String nodeId) {
        if (nodeId != null && nodeId.equals(this.selectedNodeId)) {
            return;
        }
        this.selectedNodeId = nodeId;
        this.panelChangedAt = Util.getMeasuringTimeMs();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    protected void drawPanel(DrawContext context, int mouseX, int mouseY, float delta) {
        long now = Util.getMeasuringTimeMs();
        float dt = Math.clamp((now - this.lastFrameMs) / 1000.0F, 0.004F, 0.1F);
        this.lastFrameMs = now;
        context.fillGradient(0, 0, this.width, this.height, 0xF20D0A14, 0xF21C1326);
        TetogotchiData data = this.data();
        if (!this.selectedBranch.isVisible(data)) this.selectBranch(SkillBranch.COMBAT);
        this.hoveredNodeIndex = -1;
        this.drawLeftTabs(context, data, mouseY, now, dt);
        this.drawHeader(context, now);
        this.drawGraph(context, data, mouseX, mouseY, now, dt);
        this.drawMissionPanel(context, data, now, dt);
    }

    private void drawHeader(DrawContext context, long now) {
        context.fill(0, 0, this.width, HEADER_HEIGHT, 0xE6181122);
        context.fill(0, HEADER_HEIGHT - 2, this.width, HEADER_HEIGHT, withAlpha(ACCENT, 0.7F));
        int highlightX = (int) ((now % 2800L) / 2800.0D * (this.width + 160)) - 160;
        int y = HEADER_HEIGHT - 2;
        this.drawShimmerHalf(context, y, highlightX, highlightX + 80, true);
        this.drawShimmerHalf(context, y, highlightX + 80, highlightX + 160, false);
        context.drawTextWithShadow(this.textRenderer, this.title, 12, 9, TEXT_MAIN);
        Text hint = Text.translatable("screen.tetogotchi.tree.controls_hint");
        int hintX = this.width - TetoGauges.WIDTH - 30 - this.textRenderer.getWidth(hint);
        if (hintX > 180) context.drawTextWithShadow(this.textRenderer, hint, hintX, 11, TEXT_DIM);
    }

    private void drawShimmerHalf(DrawContext context, int y, int from, int to, boolean rising) {
        int x1 = Math.clamp(from, 0, this.width);
        int x2 = Math.clamp(to, 0, this.width);
        if (x1 >= x2) {
            return;
        }
        int leftColor = rising ? 0x00F06A8B : ACCENT_LIGHT;
        int rightColor = rising ? ACCENT_LIGHT : 0x00F06A8B;
        int span = Math.max(1, x2 - x1);
        for (int x = x1; x < x2; x += 4) {
            float t = (float) (x - x1) / span;
            int rgb = lerpColor(leftColor, rightColor, t);
            context.fill(x, y, Math.min(x2, x + 4), y + 2, rgb);
        }
    }

    private static int lerpColor(int from, int to, float t) {
        int a = Math.round(((from >>> 24) & 0xFF) + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * t);
        int r = Math.round(((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t);
        int g = Math.round(((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t);
        int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private void drawLeftTabs(DrawContext context, TetogotchiData data, int mouseY, long now, float dt) {
        int width = this.leftWidth();
        int top = HEADER_HEIGHT;
        int bottom = this.graphBottom();
        context.fill(0, top, width, bottom, PANEL);
        context.fill(width - 1, top, width, bottom, PANEL_EDGE);
        SkillBranch[] branches = SkillBranch.visibleBranches(data).toArray(new SkillBranch[0]);
        int tabHeight = this.tabHeight();
        int selectedIndex = 0;
        for (int index = 0; index < branches.length; index++) {
            if (branches[index] == this.selectedBranch) {
                selectedIndex = index;
                break;
            }
        }
        float targetY = this.tabTop(selectedIndex);
        if (this.tabBarY < 0.0F) {
            this.tabBarY = targetY;
        }
        this.tabBarY = approach(this.tabBarY, targetY, dt, 16.0F);
        float pulse = 0.5F + 0.5F * (float) Math.sin(now / 230.0D);
        for (int index = 0; index < branches.length; index++) {
            SkillBranch branch = branches[index];
            int tabTop = this.tabTop(index);
            int tabBottom = tabTop + tabHeight - 2;
            boolean selected = branch == this.selectedBranch;
            boolean hovered = mouseY >= tabTop && mouseY < tabBottom;
            boolean locked = branch == SkillBranch.SONIC && data.sonicTier() <= 0;
            context.fill(4, tabTop, width - 4, tabBottom, selected ? PANEL_LIGHT : (hovered ? 0xD02C2138 : 0xB01E162A));
            context.drawStrokedRectangle(4, tabTop, width - 8, tabBottom - tabTop, PANEL_EDGE);
            if (this.hasClaimableBranch(data, branch)) {
                context.fill(width - 13, tabTop + 4, width - 8, tabTop + 9, withAlpha(CLAIMABLE, 0.35F + 0.65F * pulse));
            }
            var matrices = context.getMatrices();
            matrices.pushMatrix();
            matrices.translate(8, tabTop + 2);
            matrices.scale(0.75F, 0.75F);
            context.drawItem(new ItemStack(locked ? net.minecraft.item.Items.BARRIER : branch.icon()), 0, 0);
            matrices.popMatrix();
            String level = Integer.toString(data.getLevel(branch));
            int levelX = width - 8 - textRenderer.getWidth(level);
            String name = this.textRenderer.trimToWidth(branch.displayName().getString(), levelX - 25);
            context.drawText(this.textRenderer, name, 22, tabTop + 5, locked ? LOCKED : (selected ? TEXT_MAIN : TEXT_DIM), false);
            context.drawText(this.textRenderer, level, levelX, tabTop + 5, locked ? LOCKED : 0xFFFFE08A, false);
        }
        int markerTop = Math.round(this.tabBarY);
        context.fill(3, markerTop, 7, markerTop + tabHeight - 2, ACCENT);
        context.fill(3, markerTop, width - 4, markerTop + 1, withAlpha(ACCENT_LIGHT, 0.8F));
    }

    private boolean hasClaimableBranch(TetogotchiData data, SkillBranch branch) {
        for (ProgressNode node : this.tree.nodesForBranch(branch)) {
            if (this.tree.isClaimable(data, node)) {
                return true;
            }
        }
        return false;
    }

    private void drawGraph(DrawContext context, TetogotchiData data, int mouseX, int mouseY, long now, float dt) {
        int left = this.graphLeft();
        int top = this.graphTop();
        int right = this.graphRight();
        int bottom = this.graphBottom();
        context.fill(left, top, right, bottom, 0xC21A1424);
        context.fill(left, top, right, top + 1, PANEL_EDGE);
        context.fill(left, bottom - 1, right, bottom, PANEL_EDGE);
        context.enableScissor(left + 1, top + 1, right - 1, bottom - 1);
        List<ProgressNode> nodes = this.tree.nodesForBranch(this.selectedBranch);
        if (this.hoverAnim.length != nodes.size()) {
            this.hoverAnim = new float[nodes.size()];
        }
        for (int index = 0; index < nodes.size(); index++) {
            ProgressNode node = nodes.get(index);
            double[] child = this.nodeCenter(node);
            float childAppear = this.appear(node, index, now);
            for (String requirementId : node.requires()) {
                ProgressNode parent = this.tree.node(requirementId);
                if (parent == null || parent.branch() != this.selectedBranch) {
                    continue;
                }
                double[] parentCenter = this.nodeCenter(parent);
                boolean done = data.isCompleted(requirementId);
                int color = done ? COMPLETED : 0xFF4A3B5C;
                this.drawConnector(context, parentCenter[0], parentCenter[1], child[0], child[1], color,
                        easeOutCubic(childAppear), done, now, parent.x() * 0.37D);
            }
        }
        int hovered = -1;
        for (int index = 0; index < nodes.size(); index++) {
            if (this.isPointInNode(mouseX, mouseY, nodes.get(index))) {
                hovered = index;
            }
        }
        this.hoveredNodeIndex = hovered;
        for (int index = 0; index < nodes.size(); index++) {
            ProgressNode node = nodes.get(index);
            this.hoverAnim[index] = approach(this.hoverAnim[index], index == hovered ? 1.0F : 0.0F, dt, 18.0F);
            this.drawNode(context, nodes.get(index), index, data, now);
        }
        context.disableScissor();
        Text zoomText = Text.translatable("screen.tetogotchi.tree.zoom", Math.round(this.zoom * 100.0D));
        context.fill(left + 4, bottom - 16, left + 10 + this.textRenderer.getWidth(zoomText), bottom - 4, 0xB0150F1E);
        context.drawTextWithShadow(this.textRenderer, zoomText, left + 8, bottom - 13, TEXT_DIM);
    }

    private float appear(ProgressNode node, int index, long now) {
        float delay = index * 65.0F;
        return clamp01((now - this.branchChangedAt - delay) / 280.0F);
    }

    private void drawConnector(DrawContext context, double x1, double y1, double x2, double y2, int color,
                               float reveal, boolean flowing, long now, double phase) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double length = Math.max(1.0D, Math.hypot(dx, dy));
        int steps = (int) Math.ceil(length / 3.0D);
        int lastStep = (int) Math.floor(steps * reveal);
        for (int step = 0; step <= lastStep; step++) {
            double t = (double) step / steps;
            int x = (int) Math.round(x1 + dx * t);
            int y = (int) Math.round(y1 + dy * t);
            context.fill(x - 1, y - 1, x + 1, y + 1, color);
        }
        if (flowing && reveal >= 1.0F) {
            double t = ((now % 1600L) / 1600.0D + phase) % 1.0D;
            int x = (int) Math.round(x1 + dx * t);
            int y = (int) Math.round(y1 + dy * t);
            context.fill(x - 2, y - 2, x + 1, y + 1, 0xCCB9FFE0);
            context.fill(x - 1, y - 1, x, y, 0xFFF2FFF9);
        }
    }

    private void drawNode(DrawContext context, ProgressNode node, int index, TetogotchiData data, long now) {
        double[] center = this.nodeCenter(node);
        float appear = this.appear(node, index, now);
        if (appear <= 0.0F) {
            return;
        }
        float alpha = clamp01(appear * 1.35F);
        float pop = easeOutBack(appear);
        float scale = (float) this.zoom * (0.82F + 0.18F * pop) * (1.0F + 0.05F * this.hoverAnim[index]);
        float pulse = 0.5F + 0.5F * (float) Math.sin(now / 220.0D + index * 1.3D);
        boolean completed = data.isCompleted(node.id());
        boolean claimable = this.tree.isClaimable(data, node);
        boolean unlocked = this.tree.isAvailable(data, node);
        boolean chosen = node.id().equals(this.selectedNodeId);
        int border = completed ? COMPLETED : (claimable ? CLAIMABLE : (unlocked ? AVAILABLE : LOCKED));
        int background = completed ? 0xF01C332B : (claimable ? 0xF03A2F1C : (unlocked ? 0xF0222438 : 0xE81E1A26));
        int halfW = NODE_WIDTH / 2;
        int halfH = NODE_HEIGHT / 2;

        Matrix3x2fStack matrices = context.getMatrices();
        matrices.pushMatrix();
        matrices.translate((float) center[0], (float) center[1]);
        matrices.scale(scale, scale);

        if (chosen || claimable) {
            int glowColor = chosen ? ACCENT : CLAIMABLE;
            float glow = (chosen ? 0.35F + 0.35F * pulse : 0.2F + 0.45F * pulse) * alpha;
            int spread = 2 + Math.round(pulse);
            context.drawStrokedRectangle(-halfW - spread, -halfH - spread, NODE_WIDTH + spread * 2, NODE_HEIGHT + spread * 2,
                    withAlpha(glowColor, glow));
        }
        context.fill(-halfW, -halfH, halfW, halfH, withAlpha(background, alpha));
        context.drawStrokedRectangle(-halfW, -halfH, NODE_WIDTH, NODE_HEIGHT,
                withAlpha(chosen || this.hoverAnim[index] > 0.5F ? ACCENT : border, alpha));
        context.fill(-halfW + 1, -halfH + 1, -halfW + 4, halfH - 1, withAlpha(border, alpha));
        context.drawItem(this.nodeIcon(node), -halfW + 6, -halfH + 5);
        String title = this.textRenderer.trimToWidth(Text.translatable(node.nameKey()).getString(), NODE_WIDTH - 30);
        context.drawText(this.textRenderer, title, -halfW + 25, -halfH + 4, withAlpha(TEXT_MAIN, alpha), false);
        Text status = nodeStateText(data, this.tree, node, completed, claimable, unlocked);
        context.drawText(this.textRenderer, status, -halfW + 25, -halfH + 15, withAlpha(border, alpha), false);

        int barLeft = -halfW + 6;
        int barRight = halfW - 6;
        int barY = halfH - 9;
        int progress = this.tree.progress(data, node);
        context.fill(barLeft, barY, barRight, barY + 4, withAlpha(0xFF100B16, alpha));
        int fillWidth = Math.round((barRight - barLeft) * clamp01((float) progress / Math.max(1, node.missionTarget())));
        if (fillWidth > 0) {
            context.fill(barLeft, barY, barLeft + fillWidth, barY + 4, withAlpha(border, alpha));
            if (claimable) {
                context.fill(barLeft + fillWidth - 2, barY, barLeft + fillWidth, barY + 4, withAlpha(0xFFFFFFFF, alpha * (0.35F + 0.45F * pulse)));
            }
        }
        matrices.popMatrix();
    }

    private static List<Text> rewards(ProgressNode node, TetogotchiData data) {
        List<Text> lines = new java.util.ArrayList<>();
        node.xpRewards().forEach((branch, xp) -> lines.add(Text.translatable(
                "screen.tetogotchi.tree.reward_xp", xp, branch.displayName())));
        int xp = node.xpRewards().values().stream().mapToInt(Integer::intValue).sum();
        if (xp > 0) lines.add(Text.translatable("screen.tetogotchi.tree.reward_player_xp", xp));
        node.itemRewards().forEach((id, count) -> lines.add(Text.translatable(
                "screen.tetogotchi.tree.reward_item", count, Registries.ITEM.get(id).getName())));
        for (String key : node.unlocks()) {
            if (data.romanceRejected() && (TetogotchiData.UNLOCK_ROMANCE.equals(key) || TetogotchiData.UNLOCK_WEDDING.equals(key))) continue;
            lines.add(Text.translatable("screen.tetogotchi.tree.reward_unlock", Text.translatable("unlock.tetogotchi." + key)));
        }
        if (lines.isEmpty()) lines.add(Text.translatable("screen.tetogotchi.tree.no_rewards"));
        return lines;
    }

    /** Small item icon for a node (its first item reward, or the branch icon as a fallback). */
    private ItemStack nodeIcon(ProgressNode node) {
        for (Identifier itemId : node.itemRewards().keySet()) {
            var item = Registries.ITEM.get(itemId);
            if (item != null && item != net.minecraft.item.Items.AIR) {
                return new ItemStack(item);
            }
        }
        return new ItemStack(node.branch().icon());
    }

    private void drawMissionPanel(DrawContext context, TetogotchiData data, long now, float dt) {
        int left = this.width - this.rightWidth();
        int top = HEADER_HEIGHT;
        int bottom = this.graphBottom();
        float panelIn = easeOutCubic(clamp01((now - this.panelChangedAt) / 200.0F));
        int offsetX = Math.round((1.0F - panelIn) * 16.0F);
        int panelLeft = left - offsetX;
        context.fill(panelLeft, top, this.width, bottom, PANEL);
        context.fill(panelLeft, top, panelLeft + 1, bottom, PANEL_EDGE);
        int panelX = panelLeft + 10;
        int contentWidth = this.rightWidth() - 20;
        int y = top + 8;
        ProgressNode node = this.selectedNodeId == null ? null : this.tree.node(this.selectedNodeId);
        if (node == null) {
            context.drawWrappedText(this.textRenderer, Text.translatable("screen.tetogotchi.tree.select_node"), panelX, y, contentWidth, TEXT_DIM, true);
            return;
        }
        context.enableScissor(Math.max(0, panelLeft + 1), top + 1, this.width, bottom - 32);
        boolean completed = data.isCompleted(node.id());
        boolean ready = data.isReady(node.id());
        boolean claimable = this.tree.isClaimable(data, node);
        boolean unlocked = this.tree.isAvailable(data, node);
        int stateColor = completed || ready ? COMPLETED : (claimable ? CLAIMABLE : (unlocked ? AVAILABLE : LOCKED));
        if (ready) {
            stateColor = CLAIMABLE;
        }

        Text title = Text.translatable(node.nameKey());
        context.drawItem(this.nodeIcon(node), panelX + contentWidth - 16, y - 2);
        y = this.drawWrapped(context, title.copy().formatted(Formatting.BOLD), panelX, y, contentWidth - 20, TEXT_MAIN) + 1;
        Text branchAndState = Text.translatable("screen.tetogotchi.tree.branch_state", node.branch().displayName(),
                nodeStateText(data, this.tree, node, completed, claimable, unlocked));
        y = this.drawWrapped(context, branchAndState, panelX, y, contentWidth, stateColor) + 4;
        context.fill(panelX, y, panelX + contentWidth, y + 1, PANEL_EDGE);
        y += 6;

        y = this.drawSectionTitle(context, "screen.tetogotchi.tree.mission", panelX, y);
        y = this.drawWrapped(context, Text.translatable(node.missionKey()), panelX, y, contentWidth, TEXT_MAIN) + 2;
        int progress = this.tree.progress(data, node);
        Text progressText = Text.translatable("screen.tetogotchi.tree.progress", progress, node.missionTarget());
        context.drawText(this.textRenderer, progressText, panelX, y, 0xFFFFE08A, false);
        if (!node.id().equals(this.progressAnimNode)) {
            this.progressAnimNode = node.id();
            this.progressAnim = 0.0F;
        }
        float targetProgress = clamp01((float) progress / Math.max(1, node.missionTarget()));
        this.progressAnim = approach(this.progressAnim, targetProgress, dt, 6.0F);
        int barY = y + 11;
        context.fill(panelX, barY, panelX + contentWidth, barY + 6, 0xFF100B16);
        int barFill = panelX + Math.round(contentWidth * this.progressAnim);
        if (barFill > panelX) {
            context.fill(panelX, barY, barFill, barY + 6, stateColor);
            context.fill(barFill - 2, barY, barFill, barY + 6, withAlpha(0xFFFFFFFF, 0.45F));
        }
        if (claimable) {
            float pulse = 0.5F + 0.5F * (float) Math.sin(now / 200.0D);
            context.drawStrokedRectangle(panelX - 1, barY - 1, contentWidth + 2, 8, withAlpha(CLAIMABLE, 0.3F + 0.5F * pulse));
        }
        y = barY + 12;

        y = this.drawSectionTitle(context, "screen.tetogotchi.tree.rewards", panelX, y);
        for (Text reward : rewards(node, data)) {
            y = this.drawWrapped(context, reward, panelX, y, contentWidth, TEXT_MAIN);
        }
        y = this.drawSectionTitle(context, "screen.tetogotchi.tree.requirements", panelX, y);
        if (node.requires().isEmpty()) {
            y = this.drawWrapped(context, Text.translatable("screen.tetogotchi.tree.no_requirements"), panelX, y, contentWidth, TEXT_DIM) + 3;
        } else {
            for (String requirementId : node.requires()) {
                ProgressNode requirement = this.tree.node(requirementId);
                boolean met = data.isCompleted(requirementId);
                Text line = Text.translatable("screen.tetogotchi.tree.requirement_line",
                        met ? "✔" : "✘", requirement == null ? requirementId : Text.translatable(requirement.nameKey()));
                y = this.drawWrapped(context, line, panelX, y, contentWidth, met ? COMPLETED : 0xFFF08A8A);
            }
            y += 3;
        }
        context.disableScissor();

        int buttonTop = bottom - CLAIM_HEIGHT - 5;
        int buttonX = panelLeft + (this.rightWidth() - CLAIM_WIDTH) / 2;
        Text actionText = completed ? Text.translatable("screen.tetogotchi.tree.claim_done")
                : (claimable ? Text.translatable("screen.tetogotchi.tree.claim_ready")
                : (unlocked ? Text.translatable("screen.tetogotchi.tree.claim_in_progress") : Text.translatable("screen.tetogotchi.tree.claim_locked")));
        context.fill(buttonX, buttonTop, buttonX + CLAIM_WIDTH, buttonTop + CLAIM_HEIGHT, completed ? 0xFF1C332B : (claimable ? 0xFF4A3818 : PANEL_LIGHT));
        context.drawStrokedRectangle(buttonX, buttonTop, CLAIM_WIDTH, CLAIM_HEIGHT, stateColor);
        if (claimable) {
            float pulse = 0.5F + 0.5F * (float) Math.sin(now / 200.0D);
            context.drawStrokedRectangle(buttonX - 1, buttonTop - 1, CLAIM_WIDTH + 2, CLAIM_HEIGHT + 2, withAlpha(CLAIMABLE, 0.25F + 0.5F * pulse));
        }
        context.drawCenteredTextWithShadow(this.textRenderer, actionText, buttonX + CLAIM_WIDTH / 2, buttonTop + 3, stateColor);
        long feedbackAge = now - this.claimFeedbackAt;
        if (ready && this.claimFeedback != null && feedbackAge < 2500L) {
            context.drawCenteredTextWithShadow(this.textRenderer, Text.translatable(this.claimFeedback),
                    panelX + contentWidth / 2, buttonTop - 12, 0xFFFFE08A);
        } else if (ready && (now % 1200L) < 800L) {
            context.drawCenteredTextWithShadow(this.textRenderer, Text.translatable("screen.tetogotchi.tree.claim_click_hint"),
                    panelX + contentWidth / 2, buttonTop - 12, 0xFFFFE08A);
        }
    }

    private int drawSectionTitle(DrawContext context, String key, int x, int y) {
        context.drawTextWithShadow(this.textRenderer, Text.translatable(key).formatted(Formatting.BOLD), x, y, ACCENT);
        return y + 11;
    }

    private int drawWrapped(DrawContext context, Text text, int x, int y, int width, int color) {
        List<net.minecraft.text.OrderedText> lines = new ArrayList<>(this.textRenderer.wrapLines(text, width));
        int lineY = y;
        for (var line : lines) {
            context.drawText(this.textRenderer, line, x, lineY, color, false);
            lineY += 10;
        }
        return lineY;
    }

    @Override
    protected void drawControls(DrawContext context, int mouseX, int mouseY, float delta) {
        drawWidgets(context, mouseX, mouseY, delta);
        TetoGauges.fatigue(context, textRenderer, width - TetoGauges.WIDTH - 10, 7, mouseX, mouseY);
        if (this.width >= 520) {
            Text scaleText = Text.translatable("screen.tetogotchi.ui.scale", Math.round(scale * 100.0F));
            context.drawTextWithShadow(this.textRenderer, scaleText, 140, this.height - 15, TEXT_DIM);
        }
        if (this.hoveredNodeIndex >= 0) {
            List<ProgressNode> nodes = this.tree.nodesForBranch(this.selectedBranch);
            if (this.hoveredNodeIndex < nodes.size()) {
                ProgressNode node = nodes.get(this.hoveredNodeIndex);
                TetogotchiData data = this.data();
                int progress = this.tree.progress(data, node);
                context.drawTooltip(this.textRenderer,
                        List.of(Text.translatable(node.nameKey()).formatted(Formatting.BOLD),
                                Text.translatable("screen.tetogotchi.tree.progress", progress, node.missionTarget()).formatted(Formatting.YELLOW),
                                Text.translatable("screen.tetogotchi.tree.click_node_hint").formatted(Formatting.GRAY)),
                        Math.round(mouseX * scale), Math.round(mouseY * scale));
            }
        }
    }
}
