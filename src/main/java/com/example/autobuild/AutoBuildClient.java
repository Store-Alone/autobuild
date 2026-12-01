package com.example.autobuild;

import com.example.autobuild.gui.BuildScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public final class AutoBuildClient implements ClientModInitializer {
    public static final String MOD_ID = "autobuild";

    private static KeyBinding guiKey;
    private static KeyBinding pauseKey;
    private static KeyBinding panicKey;

    @Override
    public void onInitializeClient() {
        BuildConfig.load();

        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of(MOD_ID, "main"));

        guiKey = KeyBindingHelper.registerKeyBinding(
                new KeyBinding("key.autobuild.gui", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_B, category));
        pauseKey = KeyBindingHelper.registerKeyBinding(
                new KeyBinding("key.autobuild.pause", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_N, category));
        panicKey = KeyBindingHelper.registerKeyBinding(
                new KeyBinding("key.autobuild.panic", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_END, category));

        ClientTickEvents.END_CLIENT_TICK.register(AutoBuildClient::onTick);
        ClientPlayConnectionEvents.DISCONNECT.register(
                (handler, client) -> BuildBot.INSTANCE.stop(client, "Terputus dari server", false));
    }

    private static void onTick(MinecraftClient mc) {
        BuildBot bot = BuildBot.INSTANCE;
        while (panicKey.wasPressed()) {
            bot.panic(mc);
        }
        while (pauseKey.wasPressed()) {
            if (mc.currentScreen == null) bot.togglePause(mc);
        }
        while (guiKey.wasPressed()) {
            if (mc.currentScreen == null && mc.player != null) {
                mc.setScreen(new BuildScreen());
            }
        }
        bot.tick(mc);
    }
}
