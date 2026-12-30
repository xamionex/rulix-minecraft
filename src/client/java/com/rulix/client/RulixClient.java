package com.rulix.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.rulix.Rulix;
import com.rulix.net.Payloads;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingContext;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public class RulixClient implements ClientModInitializer {
    private static KeyMapping openKey;

    /** All rules of this world, with the changes that aren't saved yet. */
    public static java.util.Collection<com.rulix.engine.Rule> rules() { return ClientRules.all(); }

    @Override
    public void onInitializeClient() {
        PersonalOptions.load();
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(Rulix.MOD_ID, "rulix"));
        openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.rulix.open", InputConstants.Type.KEYBOARD, InputConstants.KEY_J, category), KeyMappingContext.IN_GAME);

        ClientPlayNetworking.registerGlobalReceiver(Payloads.Options.ID, (p, ctx) -> {
            ClientOptions.accept(p);
            if (ctx.client().gui.screen() instanceof RulesScreen screen) screen.onChanged(null);
        });
        ClientPlayNetworking.registerGlobalReceiver(Payloads.SyncRule.ID, (p, ctx) -> ClientRules.accept(p));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.RemoveRule.ID, (p, ctx) -> ClientRules.remove(p.rule()));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.Live.ID, (p, ctx) -> ClientRules.accept(p));
        ClientPlayNetworking.registerGlobalReceiver(Payloads.Imports.ID, (p, ctx) -> {
            if (ctx.client().gui.screen() instanceof ImportScreen screen) screen.accept(p.sources());
        });
        ClientPlayNetworking.registerGlobalReceiver(Payloads.ImportDone.ID, (p, ctx) -> {
            if (ctx.client().gui.screen() instanceof ImportScreen screen) screen.accept(p);
        });

        // when joining instead of leaving, because the game drops everything that's scheduled while it leaves a world
        ClientPlayConnectionEvents.INIT.register((handler, client) -> {
            ClientOptions.reset();
            ClientRules.reset();
        });
        ClientTickEvents.END_CLIENT_TICK.register(KeyWatcher::tick);
        ClientTickEvents.END_CLIENT_TICK.register(ClientRules::tick);
        ClientTickEvents.END_CLIENT_TICK.register(SetupScreen::openOnce);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openKey.consumeClick()) if (client.gui.screen() == null && ClientOptions.isActive()) client.gui.setScreen(new RulesScreen(null));
        });
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof PauseScreen pause && pause.showsPauseMenu() && ClientOptions.isActive()) addButton(client, pause);
        });
    }

    /** Below all other buttons of the pause menu, or in a corner that Void Paint and Void Record don't use if there's no space. */
    private static void addButton(Minecraft client, PauseScreen screen) {
        int bottom = 0;
        for (AbstractWidget widget : Screens.getWidgets(screen))
            if (widget.getX() < screen.width / 2 + 102 && widget.getX() + widget.getWidth() > screen.width / 2 - 102) bottom = Math.max(bottom, widget.getY() + widget.getHeight());
        int x = screen.width / 2 - 102, y = bottom + 4, w = 204;
        if (y + 20 > screen.height) {
            w = 98;
            x = screen.width - w - 4;
            y = 4;
        }
        Screens.getWidgets(screen).add(Button.builder(Component.translatable("rulix.pause_button"), b -> client.gui.setScreen(new RulesScreen(screen))).bounds(x, y, w, 20).build());
    }
}
