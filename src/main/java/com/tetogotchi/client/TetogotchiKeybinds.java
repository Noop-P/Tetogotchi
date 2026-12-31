package com.tetogotchi.client;

import com.tetogotchi.client.screen.ProgressTreeScreen;
import com.tetogotchi.client.screen.RadialSkillScreen;
import com.tetogotchi.entity.TetoEntity;
import com.tetogotchi.network.TetoActionPayload;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public final class TetogotchiKeybinds {
    private static final KeyBinding.Category CATEGORY = KeyBinding.Category.create(Identifier.of("tetogotchi", "main"));
    private static KeyBinding radialSkillsKey;
    private static KeyBinding progressTreeKey;
    private static KeyBinding companionMenuKey;
    private static KeyBinding sonicBoostKey;
    private static KeyBinding summonInfoKey;
    private static KeyBinding mountKey;
    private static KeyBinding flightModeKey;
    private static KeyBinding askKissKey;
    private static int kissHeld;
    private static KeyBinding hugKey;
    private static KeyBinding callKey;
    private static KeyBinding stopKey;
    private static KeyBinding effectsKey;

    /** Konami-style dev sequence: Up, Up, Down, Down, Left, Right, Left, Right, B, A. */
    private static final int[] DEV_SEQUENCE = {GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_DOWN,
            GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_B, GLFW.GLFW_KEY_A};
    private static final int[] TRACKED_KEYS = {GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_RIGHT,
            GLFW.GLFW_KEY_B, GLFW.GLFW_KEY_A, GLFW.GLFW_KEY_1, GLFW.GLFW_KEY_2, GLFW.GLFW_KEY_3, GLFW.GLFW_KEY_4};
    private static final boolean[] KEY_WAS_DOWN = new boolean[TRACKED_KEYS.length];
    private static boolean devToolsEnabled;
    private static int devSequenceIndex;

    private TetogotchiKeybinds() {
    }

    public static void register() {
        effectsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.tetogotchi.effects", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_O, CATEGORY));
        radialSkillsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.tetogotchi.radial_skills", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, CATEGORY));
        progressTreeKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.tetogotchi.progress_tree", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_P, CATEGORY));
        companionMenuKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.tetogotchi.companion_menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY));
        sonicBoostKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.tetogotchi.sonic_boost", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_V, CATEGORY));
        summonInfoKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.tetogotchi.companion_mode", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_B, CATEGORY));
        mountKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.tetogotchi.mount", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_H, CATEGORY));
        flightModeKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.tetogotchi.flight_mode", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_X, CATEGORY));
        askKissKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.tetogotchi.ask_kiss", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, CATEGORY));
        hugKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.tetogotchi.hug", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, CATEGORY));
        callKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.tetogotchi.call", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_C, CATEGORY));
        stopKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.tetogotchi.stop", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_Z, CATEGORY));

        SkateControls.register(CATEGORY);
        ClientTickEvents.END_CLIENT_TICK.register(TetogotchiKeybinds::onClientTick);
    }

    private static void onClientTick(MinecraftClient client) {
        if (client.player == null) {
            kissHeld = 0;
            return;
        }
        tickDevTools(client);
        while (effectsKey.wasPressed()) {
            TetogotchiClientConfig.toggleEffects();
            AffectionOverlay.reset();
            client.player.sendMessage(net.minecraft.text.Text.translatable(TetogotchiClientConfig.pinkEffects()
                    ? "message.tetogotchi.effects_on" : "message.tetogotchi.effects_off"), true);
        }
        while (radialSkillsKey.wasPressed()) {
            if (com.tetogotchi.client.screen.DepartureScreen.open(client)) continue;
            if (client.currentScreen != null) {
                continue;
            }
            if (ClientTetoState.hasData()) {
                client.setScreen(new RadialSkillScreen());
            } else {
                requestDataThenOpen(client, ClientTetoState.SCREEN_RADIAL);
            }
        }
        while (progressTreeKey.wasPressed()) {
            if (com.tetogotchi.client.screen.DepartureScreen.open(client)) continue;
            if (client.currentScreen != null) {
                continue;
            }
            if (ClientTetoState.hasData()) {
                client.setScreen(new ProgressTreeScreen());
            } else {
                requestDataThenOpen(client, ClientTetoState.SCREEN_TREE);
            }
        }
        while (companionMenuKey.wasPressed()) {
            if (client.currentScreen != null) {
                continue;
            }
            if (client.player.getVehicle() != null) {
                client.player.sendMessage(net.minecraft.text.Text.translatable("message.tetogotchi.mode_dismount_only").formatted(net.minecraft.util.Formatting.GRAY), true);
                continue;
            }
            int entityId = resolveCompanionId(client);
            if (entityId >= 0) {
                sendAction(entityId, TetoActionPayload.Action.OPEN_INVENTORY);
            }
        }
        while (sonicBoostKey.wasPressed()) {
            if (client.player.getVehicle() instanceof TetoEntity teto) {
                sendAction(teto.getId(), TetoActionPayload.Action.SONIC_BOOST);
            } else {
                client.player.sendMessage(net.minecraft.text.Text.translatable("message.tetogotchi.need_ride").formatted(net.minecraft.util.Formatting.GRAY), true);
            }
        }
        while (summonInfoKey.wasPressed()) {
            TetoEntity teto = ClientTetoState.findClientTeto();
            if (teto != null) {
                if (client.player.getVehicle() != null) {
                    client.player.sendMessage(net.minecraft.text.Text.translatable("message.tetogotchi.mode_dismount_only").formatted(net.minecraft.util.Formatting.GRAY), true);
                    continue;
                }
                sendAction(teto.getId(), TetoActionPayload.Action.CYCLE_MODE);
            }
        }
        while (mountKey.wasPressed()) {
            if (client.currentScreen != null) {
                continue;
            }
            if (client.player.getVehicle() instanceof TetoEntity teto) {
                sendAction(teto.getId(), TetoActionPayload.Action.TOGGLE_MOUNT);
            } else if (client.player.getVehicle() == null) {
                TetoEntity teto = ClientTetoState.findClientTeto();
                if (teto != null) {
                    sendAction(teto.getId(), TetoActionPayload.Action.TOGGLE_MOUNT);
                } else {
                    client.player.sendMessage(net.minecraft.text.Text.translatable("message.tetogotchi.no_teto").formatted(net.minecraft.util.Formatting.GRAY), true);
                }
            }
        }
        while (flightModeKey.wasPressed()) {
            if (client.player.getVehicle() instanceof TetoEntity teto) {
                sendAction(teto.getId(), TetoActionPayload.Action.TOGGLE_FLIGHT);
            } else {
                client.player.sendMessage(net.minecraft.text.Text.translatable("message.tetogotchi.need_ride").formatted(net.minecraft.util.Formatting.GRAY), true);
            }
        }
        boolean tapped = false;
        while (askKissKey.wasPressed()) tapped = true;
        if (client.currentScreen != null || !client.isWindowFocused()) kissHeld = 0;
        else if (askKissKey.isPressed()) {
            if (kissHeld < 12 && ++kissHeld == 12) sendCompanionAction(client, TetoActionPayload.Action.LONG_KISS);
        } else {
            if (kissHeld < 12 && (kissHeld > 0 || tapped)) sendCompanionAction(client, TetoActionPayload.Action.ASK_KISS);
            kissHeld = 0;
        }
        while (hugKey.wasPressed()) {
            sendCompanionAction(client, TetoActionPayload.Action.HUG);
        }
        while (callKey.wasPressed()) {
            sendCompanionAction(client, TetoActionPayload.Action.CALL);
        }
        while (stopKey.wasPressed()) {
            sendCompanionAction(client, TetoActionPayload.Action.STOP);
        }
    }

    /** Quick-action hotkeys resolve the nearest owned companion and fall back to a chat hint. */
    static void sendCompanionAction(MinecraftClient client, TetoActionPayload.Action action) {
        TetoEntity teto = ClientTetoState.findClientTeto();
        if (teto != null) {
            sendAction(teto.getId(), action);
            return;
        }
        if (client.player != null) {
            client.player.sendMessage(net.minecraft.text.Text.translatable("message.tetogotchi.no_teto")
                    .formatted(net.minecraft.util.Formatting.GRAY), true);
        }
    }

    /** Konami-like sequence toggles dev tools; keys 1-4 then script quests and phrases. */
    private static void tickDevTools(MinecraftClient client) {
        if (client.getWindow() == null || client.currentScreen != null) {
            java.util.Arrays.fill(KEY_WAS_DOWN, false);
            return;
        }
        for (int index = 0; index < TRACKED_KEYS.length; index++) {
            int key = TRACKED_KEYS[index];
            boolean down = InputUtil.isKeyPressed(client.getWindow(), key);
            boolean pressed = down && !KEY_WAS_DOWN[index];
            KEY_WAS_DOWN[index] = down;
            if (!pressed) {
                continue;
            }
            if (key == GLFW.GLFW_KEY_1 || key == GLFW.GLFW_KEY_2 || key == GLFW.GLFW_KEY_3 || key == GLFW.GLFW_KEY_4) {
                if (!devToolsEnabled) {
                    continue;
                }
                TetoEntity teto = ClientTetoState.findClientTeto();
                if (teto != null) {
                    TetoActionPayload.Action action = switch (key) {
                        case GLFW.GLFW_KEY_1 -> TetoActionPayload.Action.DEV_PHRASE;
                        case GLFW.GLFW_KEY_2 -> TetoActionPayload.Action.DEV_READY_NEXT;
                        case GLFW.GLFW_KEY_3 -> TetoActionPayload.Action.DEV_COMPLETE_NEXT;
                        default -> TetoActionPayload.Action.DEV_GRANT_STATS;
                    };
                    sendAction(teto.getId(), action);
                }
                continue;
            }
            if (key == DEV_SEQUENCE[devSequenceIndex]) {
                devSequenceIndex++;
                if (devSequenceIndex >= DEV_SEQUENCE.length) {
                    devSequenceIndex = 0;
                    devToolsEnabled = !devToolsEnabled;
                    client.player.sendMessage(net.minecraft.text.Text.translatable(
                                    devToolsEnabled ? "screen.tetogotchi.devtools.on" : "screen.tetogotchi.devtools.off")
                            .formatted(devToolsEnabled ? net.minecraft.util.Formatting.GOLD : net.minecraft.util.Formatting.GRAY), false);
                }
            } else {
                devSequenceIndex = key == DEV_SEQUENCE[0] ? 1 : 0;
            }
        }
    }

    /** Keyboard toggle used only from the dev-tools hotkeys (kept for clarity of state). */
    public static boolean devToolsEnabled() {
        return devToolsEnabled;
    }

    private static void requestDataThenOpen(MinecraftClient client, int screen) {
        TetoEntity teto = ClientTetoState.findClientTeto();
        if (teto == null) {
            if (client.player != null) {
                client.player.sendMessage(net.minecraft.text.Text.translatable("message.tetogotchi.no_teto"), true);
            }
            return;
        }
        ClientTetoState.requestScreen(screen, teto.getId());
        sendAction(teto.getId(), TetoActionPayload.Action.REQUEST_DATA);
    }

    private static int resolveCompanionId(MinecraftClient client) {
        if (ClientTetoState.hasData()) {
            return ClientTetoState.companionEntityId();
        }
        TetoEntity teto = ClientTetoState.findClientTeto();
        return teto != null ? teto.getId() : -1;
    }

    private static void sendAction(int entityId, TetoActionPayload.Action action) {
        if (ClientPlayNetworking.canSend(TetoActionPayload.ID)) {
            ClientPlayNetworking.send(new TetoActionPayload(entityId, action));
        }
    }

}
