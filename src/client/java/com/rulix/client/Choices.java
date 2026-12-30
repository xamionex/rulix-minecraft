package com.rulix.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.rulix.engine.Expr;
import com.rulix.engine.Script;
import com.rulix.engine.Validator;
import com.rulix.game.Characters;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.world.entity.EntityTypes;

import java.lang.reflect.Field;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;

/** What can go in the fields of nodes, by their type. */
final class Choices {
    /** @param expression what goes in the field, with quotes if it's a text */
    record Choice(String expression, String label) {}

    private static final Map<String, List<Choice>> KNOWN = new HashMap<>();
    /** The labels depend on it. */
    private static Language language;

    private Choices() {}

    /** Types where a list opens when the field is clicked. */
    static boolean has(String type) { return type.equals("character") || type.equals("list") || !known(type).isEmpty(); }

    static List<Choice> of(String type, Script script) {
        if (!type.equals("character") && !type.equals("list")) return known(type);
        List<Choice> out = new ArrayList<>();
        Set<String> variables = new TreeSet<>(Validator.variables(script));
        if (type.equals("list")) {
            out.add(new Choice("player_list()", "All Players"));
            out.add(new Choice("characters_near(\"monster\", x_of(player()), y_of(player()), z_of(player()), 10)", "Monsters Near Player"));
            out.add(new Choice("characters_near(\"player\", x_of(player()), y_of(player()), z_of(player()), 10)", "Players Near Player"));
            variables.forEach(v -> out.add(new Choice(v, v)));
            return out;
        }
        out.add(new Choice("player()", "Player"));
        for (String name : List.of("target", "attacker", "killer")) if (variables.remove(name)) out.add(new Choice(name, name));
        out.add(new Choice("last_spawned()", "Last Spawned"));
        out.add(new Choice("nearest(\"monster\", x_of(player()), y_of(player()), z_of(player()), 32)", "Nearest Monster"));
        out.add(new Choice("nearest(\"player\", x_of(player()), y_of(player()), z_of(player()), 32)", "Nearest Other Player"));
        variables.forEach(v -> out.add(new Choice(v, v)));
        return out;
    }

    /** How the field shows this, or null if it's nothing from the list. */
    static String label(String type, String expression) {
        if (type.equals("character")) return expression.equals("player()") ? "Player" : expression.equals("last_spawned()") ? "Last Spawned" : null;
        if (type.equals("list")) return expression.equals("player_list()") ? "All Players" : null;
        for (Choice c : known(type)) if (c.expression.equals(expression)) return c.label;
        return null;
    }

    private static List<Choice> known(String type) {
        if (language != Language.getInstance()) {
            language = Language.getInstance();
            KNOWN.clear();
        }
        List<Choice> found = KNOWN.get(type);
        if (found == null) KNOWN.put(type, found = List.copyOf(load(type)));
        return found;
    }

    private static List<Choice> load(String type) {
        return switch (type) {
            case "bool" -> List.of(new Choice("true", "Yes"), new Choice("false", "No"));
            case "mob" -> mobs();
            case "who" -> with(mobs(), "anyone", "Anyone", "player", "Any Player", "mob", "Any Mob", "monster", "Any Monster", "animal", "Any Animal", "boss", "Any Boss");
            case "item" -> items();
            case "any_item" -> with(items(), "anything", "Anything");
            case "block" -> blocks();
            case "any_block" -> with(blocks(), "anything", "Anything");
            case "effect" -> from(BuiltInRegistries.MOB_EFFECT, e -> true, e -> e.getDisplayName().getString());
            case "attribute" -> from(BuiltInRegistries.ATTRIBUTE, a -> true, a -> Language.getInstance().getOrDefault(a.getDescriptionId()));
            case "sound" -> from(BuiltInRegistries.SOUND_EVENT, s -> true, null);
            case "particle" -> from(BuiltInRegistries.PARTICLE_TYPE, p -> p instanceof SimpleParticleType, null);
            case "weather" -> with(List.of(), "clear", "Clear", "rain", "Rain", "thunder", "Thunder");
            case "time" -> List.of(new Choice("0", "Morning"), new Choice("6000", "Noon"), new Choice("12000", "Evening"), new Choice("13000", "Night"), new Choice("18000", "Midnight"), new Choice("23000", "Sunrise"));
            case "key" -> keys();
            default -> List.of();
        };
    }

    private static List<Choice> mobs() {
        // everything that is alive has attributes, and the rest would only clutter the list
        return from(BuiltInRegistries.ENTITY_TYPE, t -> t.canSummon() && t != EntityTypes.PLAYER && net.minecraft.world.entity.ai.attributes.DefaultAttributes.hasSupplier(t), t -> t.getDescription().getString());
    }

    private static List<Choice> items() { return from(BuiltInRegistries.ITEM, i -> i != net.minecraft.world.item.Items.AIR, i -> i.getDefaultInstance().getHoverName().getString()); }

    private static List<Choice> blocks() { return from(BuiltInRegistries.BLOCK, b -> true, b -> b.getName().getString()); }

    /** @param label null if things like this only have an id */
    private static <T> List<Choice> from(Registry<T> registry, Predicate<T> filter, Function<T, String> label) {
        return registry.stream().filter(filter).map(t -> {
            String name = Characters.name(registry, t);
            return new Choice(Expr.quote(name), label == null ? name : label.apply(t));
        }).sorted(Comparator.comparing(Choice::label)).toList();
    }

    private static List<Choice> with(List<Choice> rest, String... first) {
        List<Choice> out = new ArrayList<>();
        for (int i = 0; i < first.length; i += 2) out.add(new Choice(Expr.quote(first[i]), first[i + 1]));
        out.addAll(rest);
        return out;
    }

    /** All keys that the game has a name for. */
    private static List<Choice> keys() {
        Map<String, Choice> out = new TreeMap<>();
        for (Field field : InputConstants.class.getFields()) {
            if (!field.getName().startsWith("KEY_") || field.getType() != int.class) continue;
            try {
                InputConstants.Key key = InputConstants.Type.KEYBOARD.getOrCreate(field.getInt(null));
                String name = KeyWatcher.name(key);
                if (!name.equals("escape")) out.put(name, new Choice(Expr.quote(name.length() == 1 ? name.toUpperCase(Locale.ROOT) : name), key.getDisplayName().getString()));
            } catch (IllegalAccessException e) {
                // then it's not in the list, but it can still be typed
            }
        }
        return List.copyOf(out.values());
    }
}
