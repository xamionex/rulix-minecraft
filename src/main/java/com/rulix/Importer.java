package com.rulix;

import com.rulix.engine.Rule;
import com.rulix.net.Payloads;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/** Finds the rules of other worlds. It only ever reads them. */
final class Importer {
    /** On a server there are no other worlds, so rules to bring over go in this folder of its world. */
    private static final String IMPORT_FOLDER = "rulix_import";

    /** Folders with rules by the name they are shown with, in that order. */
    private final Map<String, Path> worlds = new LinkedHashMap<>();
    private final String current;

    /** @param withOthers whether to also look at the worlds next to this one */
    Importer(Path world, boolean withOthers) {
        Path root = world.toAbsolutePath().normalize();
        current = root.getFileName().toString();
        add(root, IMPORT_FOLDER);
        if (!withOthers || root.getParent() == null) return;
        try (Stream<Path> others = Files.list(root.getParent())) {
            others.filter(other -> !other.equals(root)).sorted().forEach(other -> add(other, Storage.FOLDER));
        } catch (IOException e) {
            Rulix.LOGGER.warn("Could not look for other worlds", e);
        }
    }

    private void add(Path world, String folder) {
        if (new Storage(world.resolve(folder)).hasRules()) worlds.put(world.getFileName().toString(), world.resolve(folder));
    }

    /** @param taken what the rules that are here already do */
    List<Payloads.Source> sources(Set<String> taken) {
        List<Payloads.Source> sources = new ArrayList<>();
        for (String world : worlds.keySet()) {
            try {
                List<Rule> rules = new Storage(worlds.get(world)).read();
                if (!rules.isEmpty()) sources.add(new Payloads.Source(world, world.equals(current), rules.size(), fresh(rules, taken).size()));
            } catch (IOException e) {
                Rulix.LOGGER.warn("Could not read the rules of {}", world, e);
            }
        }
        return sources;
    }

    /** @param world one of the names from sources, so nobody can ask for any other folder */
    List<Rule> read(String world, Set<String> taken) throws IOException {
        Path folder = worlds.get(world);
        return folder == null ? List.of() : fresh(new Storage(folder).read(), taken);
    }

    private static List<Rule> fresh(List<Rule> rules, Set<String> taken) {
        Set<String> seen = new HashSet<>(taken);
        return rules.stream().filter(r -> seen.add(r.canonical())).toList();
    }
}
