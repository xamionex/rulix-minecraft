package com.rulix.client;

import com.rulix.client.style.StyleScreen;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import java.util.Arrays;

/** Opens once when the game starts, to choose a style. */
final class SetupScreen {
    /** For automated tests and the like. */
    static final boolean SKIP = Arrays.asList(FabricLoader.getInstance().getLaunchArguments(false)).contains("--skip-onboarding");

    private SetupScreen() {}

    static Screen create(Screen parent) { return new StyleScreen(Component.translatable("rulix.setup"), parent, () -> Minecraft.getInstance().gui.setScreen(parent)); }

    /** Every tick. Other mods can have something like this too, so it waits until nothing else covers the title screen. */
    static void openOnce(Minecraft client) {
        if (SKIP || PersonalOptions.setupDone || client.gui.overlay() != null || !(client.gui.screen() instanceof TitleScreen title)) return;
        PersonalOptions.setupDone = true;
        PersonalOptions.save();
        client.gui.setScreen(create(title));
    }
}
