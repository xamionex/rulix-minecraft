package com.rulix.compat;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
//? if <1.21.2
/*import net.minecraft.core.registries.BuiltInRegistries;*/
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;

import java.util.Map;
import java.util.Optional;

/** Names that were changed by the game. Rules get the newest ones, so that they work in every version, and can also have older ones that someone typed. */
public final class Names {
    private static final Map<String, String> THINGS = Map.of("chain", "iron_chain");
    /** Every kind of wood has boats of its own since 1.21.2. */
    private static final Map<String, String> ENTITIES = Map.of("boat", "oak_boat", "chest_boat", "oak_chest_boat", "potion", "splash_potion");
    //? if <1.21.2
    /*private static final String[] KINDS = {"generic.", "player.", "zombie."};*/

    private Names() {}

    /** The old names of this registry with the ones that came after them. */
    private static Map<String, String> renamed(Registry<?> registry) {
        if (registry.key().equals(Registries.BLOCK) || registry.key().equals(Registries.ITEM)) return THINGS;
        return registry.key().equals(Registries.ENTITY_TYPE) ? ENTITIES : Map.of();
    }

    public static <T> Optional<Holder.Reference<T>> find(Registry<T> registry, Identifier name) {
        Optional<Holder.Reference<T>> found = Compat.holder(registry, name);
        //? if <1.21.2 {
        /*if (registry == BuiltInRegistries.ATTRIBUTE) for (String kind : KINDS) if (found.isEmpty()) found = Compat.holder(registry, name.withPrefix(kind));
        *///?}
        if (found.isPresent() || !isVanilla(name)) return found;
        for (var names : renamed(registry).entrySet()) {
            if (name.getPath().equals(names.getKey())) return Compat.holder(registry, name.withPath(names.getValue()));
            if (name.getPath().equals(names.getValue())) return Compat.holder(registry, name.withPath(names.getKey()));
        }
        return found;
    }

    private static boolean isVanilla(Identifier name) { return name.getNamespace().equals(Identifier.DEFAULT_NAMESPACE); }

    public static Identifier newest(Registry<?> registry, Identifier name) {
        //? if <1.21.2 {
        /*if (registry == BuiltInRegistries.ATTRIBUTE) for (String kind : KINDS) if (name.getPath().startsWith(kind)) return name.withPath(name.getPath().substring(kind.length()));
        *///?}
        return isVanilla(name) ? name.withPath(renamed(registry).getOrDefault(name.getPath(), name.getPath())) : name;
    }

    /** @param block the name of a block, which can have properties after it, like "iron_chain[axis=x]" @return the same with the name that it has in this version */
    public static String block(Registry<?> registry, String block) {
        int end = block.indexOf('[') < 0 ? block.length() : block.indexOf('[');
        Identifier name = Identifier.tryParse(block.substring(0, end));
        return name == null ? block : find(registry, name).map(found -> Compat.id(found.key()) + block.substring(end)).orElse(block);
    }
}
