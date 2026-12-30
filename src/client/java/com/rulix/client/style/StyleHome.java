package com.rulix.client.style;

import com.rulix.client.PersonalOptions;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;

/** The only part of this package that isn't the same in all three mods. */
final class StyleHome {
    static final String MOD = "rulix";
    /** The options of one of the other mods. */
    static final String OTHER_FILE = Files.exists(FabricLoader.getInstance().getConfigDir().resolve("paintedvoid.properties")) ? "paintedvoid.properties" : "voidrecord.properties";

    private StyleHome() {}

    static void save() { PersonalOptions.save(); }
}
