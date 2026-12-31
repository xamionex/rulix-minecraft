package com.rulix.client;

import com.rulix.Rulix;
import com.rulix.client.style.Styles;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** What only matters for the player at this computer, in every world. */
public final class PersonalOptions {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("rulix.properties");

    /** Has this player chosen a style already? */
    static boolean setupDone;
    /** Has this player finished or skipped the tutorial? */
    static boolean tutorialDone;
    /** Is a world of one player paused while the rules are open? */
    static boolean pause = true;
    /** Is the list of formulas on the right open? */
    static boolean formulas;

    private PersonalOptions() {}

    static void load() {
        if (!Files.exists(FILE)) return;
        Properties saved = new Properties();
        try (var in = Files.newBufferedReader(FILE)) {
            saved.load(in);
            setupDone = Boolean.parseBoolean(saved.getProperty("setup_done", "false"));
            tutorialDone = Boolean.parseBoolean(saved.getProperty("tutorial_done", "false"));
            formulas = Boolean.parseBoolean(saved.getProperty("formulas", "false"));
            pause = Boolean.parseBoolean(saved.getProperty("pause", "true"));
            Styles.read(saved);
        } catch (IOException | IllegalArgumentException e) {
            Rulix.LOGGER.warn("Could not read {}", FILE, e);
        }
    }

    public static void save() {
        Properties saved = new Properties();
        saved.setProperty("setup_done", String.valueOf(setupDone));
        saved.setProperty("tutorial_done", String.valueOf(tutorialDone));
        saved.setProperty("formulas", String.valueOf(formulas));
        saved.setProperty("pause", String.valueOf(pause));
        Styles.write(saved);
        try {
            Files.createDirectories(FILE.getParent());
            try (var out = Files.newBufferedWriter(FILE)) {
                saved.store(out, "Rulix options of this player");
            }
        } catch (IOException e) {
            Rulix.LOGGER.error("Could not save {}", FILE, e);
        }
    }
}
