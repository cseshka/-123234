package com.jumpresetpredict;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public class JrClient implements ClientModInitializer {
    private static KeyBinding openSettings;

    @Override
    public void onInitializeClient() {
        JrConfig.load();

        openSettings = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.jumpresetpredict.settings", GLFW.GLFW_KEY_O, KeyBinding.Category.MISC));

        HudElementRegistry.attachElementAfter(
                VanillaHudElements.MISC_OVERLAYS,
                Identifier.of("jumpresetpredict", "hud"),
                (ctx, tickCounter) -> JrHud.render(ctx, tickCounter.getDynamicDeltaTicks(), null));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openSettings.wasPressed()) {
                client.setScreen(new JrConfigScreen());
            }
            JrTracker.tick(client);
        });
    }
}
