package com.rulix.game;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.rulix.engine.Engine;
import com.rulix.engine.RuleException;
import com.rulix.engine.Run;
import com.rulix.engine.Val;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * What the nodes of the game do. If someone is gone already, things that would happen to them just don't,
 * because rules with a Wait would have to check that all the time otherwise.
 */
public final class GameFunctions {
    private static final int MAX_ITEMS = 6400, MAX_PARTICLES = 500, MAX_TICKS = 20 * 60 * 60 * 24;
    /** The game calculates with 4 times this for Absorption, which just fits into a number. */
    private static final int MAX_STRENGTH = 499_999_999;
    private static final double MAX_SPEED = 20, MAX_DISTANCE = 128;

    /** Above 0 while rules do these themselves, so that the starters for them can tell. */
    static int damaging, healing, spawning;
    /** Who is about to die while Before Death runs. They have no health any more, but can still get some. */
    static LivingEntity dying;

    private final MinecraftServer server;
    private final Together together;
    private final Consumer<String> log;
    private int lastSpawned = -1;

    public static void register(Engine engine, MinecraftServer server, Together together, Consumer<String> log) { new GameFunctions(server, together, log).register(engine); }

    private GameFunctions(MinecraftServer server, Together together, Consumer<String> log) {
        this.server = server;
        this.together = together;
        this.log = log;
    }

    // ------------------------------------------------------------------ reading values

    /** Positions are in the dimension where the rule started. */
    private ServerLevel level(Run run) {
        for (ServerLevel level : server.getAllLevels()) if (Characters.name(level).equals(run.event.level)) return level;
        return server.overworld();
    }

    private ServerPlayer starter(Run run) { return run.event.player >= 0 && Characters.find(server, Val.of(run.event.player)) instanceof ServerPlayer p ? p : null; }

    private void living(Val who, Consumer<LivingEntity> action) {
        if (Characters.find(server, who) instanceof LivingEntity entity && (entity.isAlive() || entity == dying)) action.accept(entity);
    }

    private void entity(Val who, Consumer<Entity> action) {
        Entity entity = Characters.find(server, who);
        if (entity != null) action.accept(entity);
    }

    private void player(Val who, Consumer<ServerPlayer> action) {
        if (Characters.find(server, who) instanceof ServerPlayer p) action.accept(p);
    }

    private Entity need(Val who) {
        Entity entity = Characters.find(server, who);
        if (entity == null) throw new RuleException(who.number() < 0 ? "there is nobody here" : "they are gone. Check with Is Alive first");
        return entity;
    }

    private ServerPlayer needPlayer(Val who) {
        if (need(who) instanceof ServerPlayer p) return p;
        throw new RuleException("this only works for players");
    }

    private static Vec3 place(Val[] a, int at) {
        double x = a[at].finite(), y = a[at + 1].finite(), z = a[at + 2].finite();
        if (Math.abs(x) > 3e7 || Math.abs(y) > 1e5 || Math.abs(z) > 3e7) throw new RuleException("this place is outside of the world");
        return new Vec3(x, y, z);
    }

    /** Rules never load or make new parts of the world, because that could take very long. */
    private static BlockPos block(ServerLevel level, Val[] a, int at) {
        BlockPos pos = BlockPos.containing(place(a, at));
        if (!level.isInWorldBounds(pos)) throw new RuleException("this place is outside of the world");
        if (!level.isLoaded(pos)) throw new RuleException("this place is too far away from everyone");
        return pos;
    }

    private static Vec3 loaded(ServerLevel level, Val[] a, int at) {
        Vec3 place = place(a, at);
        if (!level.isLoaded(BlockPos.containing(place))) throw new RuleException("this place is too far away from everyone");
        return place;
    }

    private static <T> Holder<T> thing(Registry<T> registry, Val name, String what) {
        Identifier id = Identifier.tryParse(name.string());
        Optional<Holder.Reference<T>> found = id == null ? Optional.empty() : registry.get(id);
        return found.orElseThrow(() -> new RuleException("there is no " + what + " called " + name.display()));
    }

    /** air is fine for blocks, but not for items. */
    private static Item item(Val name) { return thing(BuiltInRegistries.ITEM, name, "item").value(); }

    private static int whole(Val value, int min, int max) { return (int) Math.clamp(Math.round(value.finite()), min, max); }

    private static int ticks(Val seconds) { return (int) Math.clamp(Math.round(seconds.finite() * 20), 0, MAX_TICKS); }

    private static Component text(Val value) { return Component.literal(value.string()); }

    // ------------------------------------------------------------------ the functions

    private void register(Engine e) {
        spawning(e);
        characters(e);
        reading(e);
        items(e);
        together(e);
        world(e);
        screen(e);
    }

    private void spawning(Engine e) {
        e.handle("spawn_mob", (a, run) -> {
            run.cost(150);
            ServerLevel level = level(run);
            EntityType<?> type = thing(BuiltInRegistries.ENTITY_TYPE, a[0], "mob").value();
            Vec3 at = loaded(level, a, 1);
            Entity entity = type.canSummon() && type != EntityTypes.PLAYER ? type.create(level, EntitySpawnReason.EVENT) : null;
            if (entity == null) throw new RuleException(a[0].display() + " can't be spawned");
            entity.snapTo(at.x, at.y, at.z, level.getRandom().nextFloat() * 360, 0);
            if (entity instanceof Mob mob) mob.finalizeSpawn(level, level.getCurrentDifficultyAt(entity.blockPosition()), EntitySpawnReason.EVENT, null);
            spawning++;
            try {
                level.tryAddFreshEntityWithPassengers(entity);
            } finally {
                spawning--;
            }
            lastSpawned = entity.getId();
            return null;
        });
        e.handle("last_spawned", (a, run) -> Val.of(lastSpawned));
        e.handle("drop_item", (a, run) -> {
            ServerLevel level = level(run);
            Vec3 at = loaded(level, a, 2);
            for (ItemStack stack : stacks(item(a[0]), whole(a[1], 0, MAX_ITEMS))) drop(run, level, at, stack);
            return null;
        });
        e.handle("lightning", (a, run) -> {
            run.cost(150);
            ServerLevel level = level(run);
            Vec3 at = loaded(level, a, 0);
            LightningBolt bolt = EntityTypes.LIGHTNING_BOLT.create(level, EntitySpawnReason.EVENT);
            if (bolt == null) return null;
            bolt.snapTo(at);
            bolt.setVisualOnly(a[3].truthy());
            bolt.setCause(starter(run));
            level.addFreshEntity(bolt);
            return null;
        });
        e.handle("explode", (a, run) -> {
            run.cost(1500);
            ServerLevel level = level(run);
            Vec3 at = loaded(level, a, 0);
            level.explode(null, level.damageSources().explosion(null, starter(run)), null, at.x, at.y, at.z, (float) Math.clamp(a[3].finite(), 0, 10), false,
                    a[4].truthy() ? Level.ExplosionInteraction.BLOCK : Level.ExplosionInteraction.NONE);
            return null;
        });
    }

    private void characters(Engine e) {
        e.handle("kill", (a, run) -> {
            run.cost(20);
            entity(a[0], entity -> kill(run, entity));
            return null;
        });
        e.handle("damage", (a, run) -> {
            run.cost(20);
            float amount = (float) Math.clamp(a[1].finite(), 0, 1e6);
            if (amount > 0) living(a[0], entity -> hurt(run, entity, amount));
            return null;
        });
        e.handle("heal", (a, run) -> {
            float amount = (float) Math.clamp(a[1].finite(), 0, 1e6);
            living(a[0], entity -> {
                healing++;
                try {
                    // the game doesn't heal anyone who has no health
                    if (entity == dying && entity.getHealth() <= 0) entity.setHealth(amount);
                    else entity.heal(amount);
                } finally {
                    healing--;
                }
            });
            return null;
        });
        e.handle("set_hp", (a, run) -> {
            double health = a[1].finite();
            living(a[0], entity -> {
                if (health <= 0) kill(run, entity);
                else entity.setHealth((float) health);
            });
            return null;
        });
        e.handle("teleport", (a, run) -> {
            run.cost(50);
            Vec3 at = place(a, 1);
            ServerLevel level = level(run);
            entity(a[0], entity -> {
                if (!(entity instanceof ServerPlayer) && !level.isLoaded(BlockPos.containing(at))) throw new RuleException("this place is too far away from everyone");
                entity.stopRiding();
                entity.teleportTo(level, at.x, at.y, at.z, Set.of(), entity.getYRot(), entity.getXRot(), true);
            });
            return null;
        });
        e.handle("push", (a, run) -> {
            Vec3 by = new Vec3(speed(a[1]), speed(a[2]), speed(a[3]));
            entity(a[0], entity -> push(entity, by));
            return null;
        });
        e.handle("push_forward", (a, run) -> {
            double speed = speed(a[1]);
            entity(a[0], entity -> push(entity, entity.getLookAngle().scale(speed)));
            return null;
        });
        e.handle("set_effect", (a, run) -> {
            var effect = thing(BuiltInRegistries.MOB_EFFECT, a[1], "effect");
            int strength = whole(a[2], 0, MAX_STRENGTH), ticks = a[3].finite() < 0 ? MobEffectInstance.INFINITE_DURATION : ticks(a[3]);
            living(a[0], entity -> {
                if (ticks == 0) entity.removeEffect(effect);
                // the normal way keeps a stronger one that they have already
                else {
                    entity.forceAddEffect(new MobEffectInstance(effect, ticks, strength), null);
                    // some can't get every effect. Absorption only gives its hearts here
                    MobEffectInstance given = entity.getEffect(effect);
                    if (given != null) given.onEffectStarted(entity);
                }
            });
            return null;
        });
        e.handle("clear_effects", (a, run) -> {
            living(a[0], LivingEntity::removeAllEffects);
            return null;
        });
        e.handle("set_fire", (a, run) -> {
            int ticks = ticks(a[1]);
            entity(a[0], entity -> {
                if (ticks == 0) entity.clearFire();
                else entity.igniteForTicks(ticks);
            });
            return null;
        });
        e.handle("set_attribute", (a, run) -> {
            Holder<Attribute> attribute = attribute(a[1]);
            double value = attribute.value().sanitizeValue(a[2].finite());
            living(a[0], entity -> setAttribute(entity, attribute, value));
            return null;
        });
        e.handle("reset_attribute", (a, run) -> {
            Holder<Attribute> attribute = attribute(a[1]);
            living(a[0], entity -> {
                @SuppressWarnings("unchecked") var normal = DefaultAttributes.getSupplier((EntityType<? extends LivingEntity>) entity.getType());
                if (normal.hasAttribute(attribute)) setAttribute(entity, attribute, normal.getBaseValue(attribute));
            });
            return null;
        });
        e.handle("set_name", (a, run) -> {
            String name = a[1].string();
            entity(a[0], entity -> {
                if (!(entity instanceof Player)) entity.setCustomName(name.isBlank() ? null : Component.literal(name));
            });
            return null;
        });
    }

    private void reading(Engine e) {
        e.handle("player", (a, run) -> {
            if (run.event.player < 0) throw new RuleException("no player has started this rule. All Players and Nearest still work");
            return Val.of(run.event.player);
        });
        e.handle("player_list", (a, run) -> Val.of(server.getPlayerList().getPlayers().stream().map(p -> Val.of(p.getId())).toList()));
        e.handle("characters_near", (a, run) -> Val.of(near(run, a).stream().map(entity -> Val.of(entity.getId())).toList()));
        e.handle("nearest", (a, run) -> {
            Vec3 at = place(a, 1);
            return near(run, a).stream().filter(entity -> entity.getId() != run.event.player).min(Comparator.comparingDouble(entity -> entity.position().distanceToSqr(at)))
                    .map(entity -> Val.of(entity.getId())).orElse(Val.NOBODY);
        });
        e.handle("is_alive", (a, run) -> Val.of(Characters.find(server, a[0]) instanceof LivingEntity entity && entity.isAlive()));
        e.handle("char_is", (a, run) -> {
            Entity entity = Characters.find(server, a[0]);
            return Val.of(entity != null && Characters.fits(entity, a[1].string()));
        });
        e.handle("char_name", (a, run) -> Val.of(need(a[0]).getName().getString()));
        e.handle("char_type", (a, run) -> Val.of(Characters.type(need(a[0]))));
        number(e, "x_of", entity -> entity.getX());
        number(e, "y_of", entity -> entity.getY());
        number(e, "z_of", entity -> entity.getZ());
        number(e, "look_x", entity -> entity.getLookAngle().x);
        number(e, "look_y", entity -> entity.getLookAngle().y);
        number(e, "look_z", entity -> entity.getLookAngle().z);
        e.handle("hp", (a, run) -> Val.of(Characters.find(server, a[0]) instanceof LivingEntity entity ? entity.getHealth() : 0));
        e.handle("max_hp", (a, run) -> Val.of(need(a[0]) instanceof LivingEntity entity ? entity.getMaxHealth() : 0));
        e.handle("attribute", (a, run) -> {
            AttributeInstance found = need(a[0]) instanceof LivingEntity entity ? entity.getAttribute(attribute(a[1])) : null;
            if (found == null) throw new RuleException("they don't have " + a[1].display());
            return Val.of(found.getValue());
        });
        e.handle("distance", (a, run) -> Val.of(need(a[0]).position().distanceTo(need(a[1]).position())));
        e.handle("is_sneaking", (a, run) -> Val.of(need(a[0]).isShiftKeyDown()));
        e.handle("on_ground", (a, run) -> Val.of(need(a[0]).onGround()));
        e.handle("in_water", (a, run) -> Val.of(need(a[0]).isInWater()));
        e.handle("on_fire", (a, run) -> Val.of(need(a[0]).isOnFire()));
        e.handle("dimension", (a, run) -> Val.of(Characters.name(need(a[0]).level())));
    }

    private void items(Engine e) {
        e.handle("give_item", (a, run) -> {
            List<ItemStack> stacks = stacks(item(a[1]), whole(a[2], 0, MAX_ITEMS));
            player(a[0], p -> {
                for (ItemStack stack : stacks) if (!p.getInventory().add(stack) && !stack.isEmpty()) drop(run, (ServerLevel) p.level(), p.position(), stack);
            });
            return null;
        });
        e.handle("take_item", (a, run) -> {
            Item item = item(a[1]);
            int count = whole(a[2], 0, MAX_ITEMS);
            player(a[0], p -> {
                Inventory inventory = p.getInventory();
                int left = count;
                for (int i = 0; i < inventory.getContainerSize() && left > 0; i++) {
                    ItemStack stack = inventory.getItem(i);
                    if (stack.getItem() != item) continue;
                    int taken = Math.min(left, stack.getCount());
                    left -= taken;
                    inventory.removeItem(i, taken);
                }
            });
            return null;
        });
        e.handle("item_count", (a, run) -> Val.of(needPlayer(a[0]).getInventory().countItem(item(a[1]))));
        e.handle("held_item", (a, run) -> Val.of(need(a[0]) instanceof LivingEntity entity ? Characters.name(BuiltInRegistries.ITEM, entity.getMainHandItem().getItem()) : "air"));
        e.handle("give_xp", (a, run) -> {
            int points = whole(a[1], -1_000_000, 1_000_000);
            player(a[0], p -> p.giveExperiencePoints(points));
            return null;
        });
        e.handle("give_levels", (a, run) -> {
            int levels = whole(a[1], -10_000, 10_000);
            player(a[0], p -> p.giveExperienceLevels(levels));
            return null;
        });
        e.handle("level", (a, run) -> Val.of(needPlayer(a[0]).experienceLevel));
        e.handle("food", (a, run) -> Val.of(needPlayer(a[0]).getFoodData().getFoodLevel()));
        e.handle("set_food", (a, run) -> {
            int food = whole(a[1], 0, 20);
            player(a[0], p -> p.getFoodData().setFoodLevel(food));
            return null;
        });
    }

    private void together(Engine e) {
        e.handle("share_inventory", (a, run) -> {
            run.cost(20);
            together.shareInventory();
            return null;
        });
        e.handle("share_food", (a, run) -> {
            together.shareFood();
            return null;
        });
        e.handle("chain", (a, run) -> {
            double length = Math.clamp(a[1].finite(), 1, MAX_DISTANCE);
            List<LivingEntity> links = new ArrayList<>();
            for (Val who : a[0].list()) living(who, links::add);
            run.cost(20 * links.size());
            together.chain(links, length, a[2].truthy());
            return null;
        });
    }

    private void world(Engine e) {
        e.handle("set_block", (a, run) -> {
            run.cost(10);
            ServerLevel level = level(run);
            BlockState state;
            try {
                state = BlockStateParser.parseForBlock(level.registryAccess().lookupOrThrow(Registries.BLOCK), a[0].string(), false).blockState();
            } catch (CommandSyntaxException ex) {
                throw new RuleException("there is no block called " + a[0].display());
            }
            level.setBlock(block(level, a, 1), state, Block.UPDATE_ALL);
            return null;
        });
        e.handle("get_block", (a, run) -> {
            ServerLevel level = level(run);
            return Val.of(Characters.name(BuiltInRegistries.BLOCK, level.getBlockState(block(level, a, 0)).getBlock()));
        });
        e.handle("break_block", (a, run) -> {
            run.cost(20);
            ServerLevel level = level(run);
            BlockPos pos = block(level, a, 0);
            if (level.getBlockState(pos).getDestroySpeed(level, pos) >= 0) level.destroyBlock(pos, a[3].truthy(), starter(run), 512);
            return null;
        });
        e.handle("time_of_day", (a, run) -> Val.of(Math.floorMod(server.overworld().getOverworldClockTime(), 24000L)));
        e.handle("set_time", (a, run) -> {
            long now = server.overworld().getOverworldClockTime(), wanted = Math.floorMod(Math.round(a[0].finite()), 24000L);
            var clock = server.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD);
            server.overworld().clockManager().setTotalTicks(clock, now + Math.floorMod(wanted - now, 24000L));
            return null;
        });
        e.handle("weather", (a, run) -> Val.of(server.getWeatherData().isThundering() && server.getWeatherData().isRaining() ? "thunder" : server.getWeatherData().isRaining() ? "rain" : "clear"));
        e.handle("set_weather", (a, run) -> {
            int ticks = ticks(a[1]);
            switch (a[0].string()) {
                case "clear" -> server.setWeatherParameters(ticks, 0, false, false);
                case "rain" -> server.setWeatherParameters(0, ticks, true, false);
                case "thunder" -> server.setWeatherParameters(0, ticks, true, true);
                default -> throw new RuleException("the weather can be clear, rain or thunder");
            }
            return null;
        });
        e.handle("run_command", (a, run) -> {
            run.cost(200);
            ServerPlayer player = starter(run);
            CommandSourceStack source = server.createCommandSourceStack().withLevel(level(run)).withSuppressedOutput();
            if (player != null) source = source.withEntity(player).withLevel((ServerLevel) player.level()).withPosition(player.position()).withRotation(player.getRotationVector());
            server.getCommands().performPrefixedCommand(source.withPermission(LevelBasedPermissionSet.GAMEMASTER), a[0].string());
            return null;
        });
    }

    private void screen(Engine e) {
        e.handle("message", (a, run) -> {
            player(a[0], p -> p.sendOverlayMessage(text(a[1])));
            return null;
        });
        e.handle("title", (a, run) -> {
            player(a[0], p -> {
                p.connection.send(new ClientboundSetTitlesAnimationPacket(10, 60, 15));
                p.connection.send(new ClientboundSetSubtitleTextPacket(text(a[2])));
                p.connection.send(new ClientboundSetTitleTextPacket(text(a[1])));
            });
            return null;
        });
        e.handle("chat", (a, run) -> {
            run.cost(20);
            player(a[0], p -> p.sendSystemMessage(text(a[1])));
            return null;
        });
        e.handle("broadcast", (a, run) -> {
            run.cost(50);
            server.getPlayerList().broadcastSystemMessage(text(a[0]), false);
            return null;
        });
        e.handle("play_sound", (a, run) -> {
            run.cost(10);
            // resource packs can have sounds that the game doesn't know
            Identifier id = Identifier.tryParse(a[1].string());
            if (id == null) throw new RuleException("there is no sound called " + a[1].display());
            Holder<SoundEvent> sound = BuiltInRegistries.SOUND_EVENT.get(id).<Holder<SoundEvent>>map(h -> h).orElseGet(() -> Holder.direct(SoundEvent.createVariableRangeEvent(id)));
            float volume = (float) Math.clamp(a[2].finite(), 0, 10), pitch = (float) Math.clamp(a[3].finite(), 0.5, 2);
            entity(a[0], entity -> entity.level().playSound(null, entity.getX(), entity.getY(), entity.getZ(), sound, SoundSource.PLAYERS, volume, pitch));
            return null;
        });
        e.handle("particles", (a, run) -> {
            run.cost(10);
            if (!(thing(BuiltInRegistries.PARTICLE_TYPE, a[0], "particle").value() instanceof SimpleParticleType particle)) throw new RuleException(a[0].display() + " needs more than a name, so it doesn't work here");
            Vec3 at = place(a, 1);
            double spread = Math.clamp(a[5].finite(), 0, 50);
            level(run).sendParticles(particle, at.x, at.y, at.z, whole(a[4], 0, MAX_PARTICLES), spread, spread, spread, 0);
            return null;
        });
        e.handle("log", (a, run) -> {
            log.accept(a[0].string());
            return null;
        });
    }

    // ------------------------------------------------------------------ helpers

    private void number(Engine e, String name, Function<Entity, Double> read) { e.handle(name, (a, run) -> Val.of(read.apply(need(a[0])))); }

    private List<Entity> near(Run run, Val[] a) {
        run.cost(20);
        String who = a[0].string();
        Vec3 at = place(a, 1);
        double blocks = Math.clamp(a[4].finite(), 0, MAX_DISTANCE);
        List<Entity> found = level(run).getEntities((Entity) null, AABB.ofSize(at, 2 * blocks, 2 * blocks, 2 * blocks),
                entity -> entity instanceof LivingEntity l && l.isAlive() && !entity.isSpectator() && Characters.fits(entity, who) && entity.position().distanceToSqr(at) <= blocks * blocks);
        run.cost(found.size());
        return found;
    }

    /** The player who started the rule gets the credit, so that drops and advancements work. */
    private DamageSource source(Run run, Entity victim) {
        ServerPlayer player = starter(run);
        return player == null || player == victim ? victim.level().damageSources().magic() : victim.level().damageSources().indirectMagic(player, player);
    }

    private void hurt(Run run, LivingEntity entity, float amount) {
        entity.damageCooldownTime = 0;
        damaging++;
        try {
            entity.hurtServer((ServerLevel) entity.level(), source(run, entity), amount);
        } finally {
            damaging--;
        }
    }

    private void kill(Run run, Entity entity) {
        ServerPlayer player = starter(run);
        if (player != null && player != entity && entity instanceof LivingEntity living) living.setLastHurtByPlayer(player, 100);
        damaging++;
        try {
            entity.kill((ServerLevel) entity.level());
        } finally {
            damaging--;
        }
    }

    private static double speed(Val value) { return Math.clamp(value.finite(), -MAX_SPEED, MAX_SPEED); }

    /** Players move themselves, so their game has to know. */
    private static void push(Entity entity, Vec3 by) {
        Vec3 now = entity.getDeltaMovement();
        // the server doesn't keep how fast they walk, and they would stop in the air
        if (entity instanceof ServerPlayer p) now = new Vec3(p.getKnownMovement().x, now.y, p.getKnownMovement().z);
        entity.setDeltaMovement(now.add(by));
        entity.needsSync = true;
        if (entity instanceof ServerPlayer p) p.connection.send(new ClientboundSetEntityMotionPacket(p));
    }

    private static Holder<Attribute> attribute(Val name) { return thing(BuiltInRegistries.ATTRIBUTE, name, "attribute"); }

    private static void setAttribute(LivingEntity entity, Holder<Attribute> attribute, double value) {
        AttributeInstance found = entity.getAttribute(attribute);
        if (found == null) return;
        found.setBaseValue(value);
        if (entity.getHealth() > entity.getMaxHealth()) entity.setHealth(entity.getMaxHealth());
    }

    private static List<ItemStack> stacks(Item item, int count) {
        List<ItemStack> stacks = new ArrayList<>();
        int most = Math.max(1, new ItemStack(item).getMaxStackSize());
        // tools would be thousands of stacks
        for (int left = Math.min(count, most * 100); left > 0; left -= most) stacks.add(new ItemStack(item, Math.min(left, most)));
        return stacks;
    }

    private static void drop(Run run, ServerLevel level, Vec3 at, ItemStack stack) {
        run.cost(50);
        ItemEntity item = new ItemEntity(level, at.x, at.y, at.z, stack);
        item.setDefaultPickUpDelay();
        level.addFreshEntity(item);
    }
}
