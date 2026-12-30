package com.rulix;

import com.google.gson.*;
import com.rulix.engine.Rule;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** The folder "rulix" of a world, with its rules and options. */
final class Storage {
    static final String FOLDER = "rulix";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path dir;

    /** @param dir the folder itself, which can also be the one of another world */
    Storage(Path dir) { this.dir = dir; }

    private Path rulesFile() { return dir.resolve("rules.json"); }

    private Path optionsFile() { return dir.resolve("options.properties"); }

    boolean hasRules() { return Files.isRegularFile(rulesFile()); }

    int[] loadOptions() {
        int[] values = RuleOption.defaults();
        Path file = optionsFile();
        if (!Files.exists(file)) return values;
        Properties saved = new Properties();
        try (var in = Files.newBufferedReader(file)) {
            saved.load(in);
            for (RuleOption o : RuleOption.values()) values[o.ordinal()] = o.clamp(Integer.parseInt(saved.getProperty(o.id(), String.valueOf(o.byDefault)).trim()));
        } catch (IOException | IllegalArgumentException e) {
            Rulix.LOGGER.warn("Could not read {}", file, e);
        }
        return values;
    }

    void saveOptions(int[] values) {
        Properties saved = new Properties();
        for (RuleOption o : RuleOption.values()) saved.setProperty(o.id(), String.valueOf(values[o.ordinal()]));
        try {
            Files.createDirectories(dir);
            try (var out = Files.newBufferedWriter(optionsFile())) {
                saved.store(out, "Rulix options of this world");
            }
        } catch (IOException e) {
            Rulix.LOGGER.error("Could not save the options", e);
        }
    }

    /**
     * Rules that can't be read are left out.
     * @throws IOException if the whole file is broken
     */
    List<Rule> read() throws IOException {
        List<Rule> rules = new ArrayList<>();
        if (!hasRules()) return rules;
        try {
            for (JsonElement e : JsonParser.parseString(Files.readString(rulesFile())).getAsJsonObject().getAsJsonArray("rules")) {
                try {
                    rules.add(Rule.fromJson(e.getAsJsonObject()));
                } catch (RuntimeException ex) {
                    Rulix.LOGGER.warn("Could not read a rule in {}: {}", rulesFile(), ex.toString());
                }
            }
        } catch (RuntimeException e) {
            throw new IOException("It is broken", e);
        }
        return rules;
    }

    /** For the world itself. The next change replaces the file, so a copy of a broken one is kept. */
    List<Rule> load() {
        List<Rule> rules = List.of();
        boolean broken = false;
        try {
            rules = read();
            broken = hasRules() && JsonParser.parseString(Files.readString(rulesFile())).getAsJsonObject().getAsJsonArray("rules").size() > rules.size();
        } catch (IOException | RuntimeException e) {
            Rulix.LOGGER.error("Could not read {}", rulesFile(), e);
            broken = true;
        }
        if (broken) {
            Path copy = dir.resolve("rules.broken-" + System.currentTimeMillis() + ".json");
            try {
                Files.copy(rulesFile(), copy);
                Rulix.LOGGER.warn("Kept a copy of the broken rules in {}", copy);
            } catch (IOException e) {
                Rulix.LOGGER.error("Could not copy {}", rulesFile(), e);
            }
        }
        return rules;
    }

    /** Written next to it first, so that a crash never leaves half a file. */
    void save(Collection<Rule> rules) {
        JsonArray all = new JsonArray();
        rules.forEach(r -> all.add(r.toJson()));
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        root.add("rules", all);
        try {
            Files.createDirectories(dir);
            Path fresh = dir.resolve("rules.json.new");
            Files.writeString(fresh, GSON.toJson(root));
            Files.move(fresh, rulesFile(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Rulix.LOGGER.error("Could not save the rules", e);
        }
    }
}
