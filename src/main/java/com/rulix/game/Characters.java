package com.rulix.game;

import com.rulix.compat.Compat;
import com.rulix.compat.Names;
import com.rulix.engine.Val;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/** Names and numbers of what is in the world, the way rules use them. */
public final class Characters {
    private Characters() {}

    /** Without minecraft: in front, because almost everything has that. */
    public static String name(Identifier id) { return id.getNamespace().equals("minecraft") ? id.getPath() : id.toString(); }

    public static <T> String name(Registry<T> registry, T thing) { return name(Names.newest(registry, registry.getKey(thing))); }

    public static String name(Level level) { return name(Compat.id(level.dimension())); }

    static boolean same(String name, String wanted) { return name.equals(wanted.startsWith("minecraft:") ? wanted.substring(10) : wanted); }

    public static String type(Entity entity) { return name(BuiltInRegistries.ENTITY_TYPE, entity.getType()); }

    /** @return null if it's gone */
    static Entity find(MinecraftServer server, Val number) {
        double id = number.number();
        if (!(id >= 0 && id <= Integer.MAX_VALUE)) return null;
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity((int) id);
            if (entity != null) return entity;
        }
        return null;
    }

    static boolean fits(Entity entity, String who) {
        return switch (who) {
            case "anyone" -> entity instanceof LivingEntity;
            case "player" -> entity instanceof Player;
            case "mob" -> entity instanceof Mob;
            case "monster" -> entity instanceof Enemy;
            case "animal" -> entity instanceof Mob && !(entity instanceof Enemy) && entity.getType().getCategory().isFriendly() && entity.getType().getCategory() != MobCategory.MISC;
            case "boss" -> entity instanceof EnderDragon || entity instanceof WitherBoss;
            default -> entity instanceof Player ? entity.getName().getString().equalsIgnoreCase(who) : same(type(entity), who);
        };
    }
}
