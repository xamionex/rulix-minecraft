package com.rulix.game;

import com.rulix.RuleServer;
import com.rulix.Rulix;
import com.rulix.engine.Engine;
import com.rulix.engine.Event;
import com.rulix.engine.NodeList;
import com.rulix.engine.Val;
import net.fabricmc.fabric.api.entity.event.v1.EntitySleepEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.player.*;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** Tells the rules what happens in the game. Everything here runs on the thread of the server. */
public final class GameEvents {
    /** After a rule saved someone from dying, until which tick nothing hurts them. */
    private static final Map<UUID, Integer> SAFE = new HashMap<>();
    /** When a rule last stopped a click on a block, because the game tries the other hand right after. */
    private static final Map<UUID, Integer> STOPPED_CLICKS = new HashMap<>();

    /** What a player was like on the last tick. */
    private record Seen(int level, boolean sneaking) {}

    private static final Map<UUID, Seen> SEEN = new HashMap<>();
    private static long clock = -1;

    private GameEvents() {}

    public static void reset() {
        SAFE.clear();
        STOPPED_CLICKS.clear();
        SEEN.clear();
        clock = -1;
    }

    // ------------------------------------------------------------------ helpers

    private static int number(Entity entity) { return entity == null ? -1 : entity.getId(); }

    private static ServerPlayer player(Entity entity) { return entity instanceof ServerPlayer p ? p : null; }

    /** @return the event after all rules ran, or null if there are none for it */
    private static Event fire(String name, Level level, Entity player, Consumer<Event> values) {
        RuleServer rules = Rulix.server();
        if (rules == null || level.isClientSide() || !rules.engine().listens(name)) return null;
        Event event = new Event(name);
        event.player = number(player(player));
        event.level = Characters.name(level);
        values.accept(event);
        return rules.engine().fire(event);
    }

    private static boolean stopped(Event event) { return event != null && event.cancelled; }

    private static void place(Event e, Entity at) { e.with("x", at.getX()).with("y", at.getY()).with("z", at.getZ()); }

    private static void place(Event e, Block block, BlockPos pos) {
        e.with("block", Characters.name(BuiltInRegistries.BLOCK, block)).with("x", pos.getX()).with("y", pos.getY()).with("z", pos.getZ());
    }

    private static String item(ItemStack stack) { return Characters.name(BuiltInRegistries.ITEM, stack.getItem()); }

    /** The void and /kill always work, or players could be stuck forever. */
    private static boolean always(DamageSource source) { return source.is(DamageTypeTags.BYPASSES_INVULNERABILITY); }

    private static int tick() { return Rulix.server().server().getTickCount(); }

    // ------------------------------------------------------------------ settings of the starters

    /** @see Engine.Host#matches */
    public static boolean matches(net.minecraft.server.MinecraftServer server, Event event, Val[] settings) {
        if (settings.length == 0) return true;
        String first = settings[0].string();
        return switch (event.name) {
            case "signal" -> event.values.get("name").string().equals(first);
            case "key_pressed" -> event.values.get("key").string().equals(keys(first));
            case "on_chat" -> event.values.get("message").string().toLowerCase(Locale.ROOT).contains(first.toLowerCase(Locale.ROOT));
            case "on_break", "before_break", "on_place", "before_use_block" -> first.equals("anything") || Characters.same(event.values.get("block").string(), first);
            case "on_item", "on_craft", "on_use_item" -> first.equals("anything") || Characters.same(event.values.get("item").string(), first);
            case "hp_below" -> who(server, event, first) && event.hidden.get("before") >= settings[1].number() && event.values.get("percent").number() < settings[1].number();
            default -> who(server, event, first);
        };
    }

    /** The way keys are sent and compared, for example left shift+r. */
    public static String keys(String text) { return text.toLowerCase(Locale.ROOT).replaceAll("\\s*\\+\\s*", "+").trim(); }

    private static boolean who(net.minecraft.server.MinecraftServer server, Event event, String who) {
        Entity target = Characters.find(server, event.values.get("target"));
        return target != null && Characters.fits(target, who);
    }

    // ------------------------------------------------------------------ called by the mixins

    public interface Hurt { boolean call(float amount); }

    /** @param counts whether they aren't still invulnerable from the last hit */
    public static boolean hurt(LivingEntity target, ServerLevel level, DamageSource source, float amount, boolean counts, Hurt original) {
        if (Rulix.server() == null || target.isDeadOrDying()) return original.call(amount);
        Entity attacker = source.getEntity();
        if (GameFunctions.damaging == 0 && !always(source)) {
            if (SAFE.getOrDefault(target.getUUID(), 0) > tick()) return false;
            boolean burns = !source.is(DamageTypeTags.IS_FIRE) || !target.hasEffect(MobEffects.FIRE_RESISTANCE);
            if (counts && burns && amount > 0 && !target.isInvulnerableTo(level, source)) {
                float planned = amount;
                Event event = fire("before_damage", level, target instanceof ServerPlayer ? target : attacker, e -> {
                    e.with("target", number(target)).with("attacker", number(attacker)).with("amount", planned);
                    place(e, target);
                });
                if (stopped(event) || target.isDeadOrDying()) return false;
                if (event != null) amount = (float) event.values.get("amount").number();
            }
        }
        float before = target.getHealth() + target.getAbsorptionAmount(), percent = percent(target);
        boolean result = original.call(amount);
        float lost = before - target.getHealth() - target.getAbsorptionAmount();
        if (lost < 0.001f) return result;
        fire("on_hurt", level, target instanceof ServerPlayer ? target : attacker, e -> {
            e.with("target", number(target)).with("attacker", number(attacker)).with("amount", lost);
            place(e, target);
        });
        if (attacker instanceof ServerPlayer && attacker != target) {
            fire("on_deal_damage", level, attacker, e -> {
                e.with("target", number(target)).with("amount", lost);
                place(e, target);
            });
        }
        if (target.isAlive()) {
            fire("hp_below", level, target instanceof ServerPlayer ? target : attacker, e -> {
                e.with("target", number(target)).with("percent", percent(target));
                e.hidden.put("before", (double) percent);
            });
        }
        return result;
    }

    private static Event beforeDeath(LivingEntity entity, DamageSource source) {
        return fire("before_death", entity.level(), entity instanceof ServerPlayer ? entity : source.getEntity(), e -> {
            e.with("target", number(entity)).with("killer", number(source.getEntity()));
            place(e, entity);
        });
    }

    private static float percent(LivingEntity entity) { return 100 * entity.getHealth() / entity.getMaxHealth(); }

    public static void heal(LivingEntity target, Runnable original) {
        float before = target.getHealth();
        original.run();
        float more = target.getHealth() - before;
        if (more > 0.001f && GameFunctions.healing == 0) fire("on_heal", target.level(), target, e -> e.with("target", number(target)).with("amount", more));
    }

    public static void spawned(Entity entity) {
        if (entity instanceof Mob && GameFunctions.spawning == 0) {
            fire("on_spawn", entity.level(), null, e -> {
                e.with("target", number(entity));
                place(e, entity);
            });
        }
    }

    public static void jumped(LivingEntity entity) {
        if (entity instanceof ServerPlayer) fire("on_jump", entity.level(), entity, e -> place(e, entity));
    }

    public static void pickedUp(Player player, String item, int amount) { fire("on_item", player.level(), player, e -> e.with("item", item).with("amount", amount)); }

    public static void crafted(Player player, ItemStack stack, int amount) { fire("on_craft", player.level(), player, e -> e.with("item", item(stack)).with("amount", amount)); }

    public static void placed(Player player, Level level, Block block, BlockPos pos) { fire("on_place", level, player, e -> place(e, block, pos)); }

    // ------------------------------------------------------------------ from the network and the server

    public static void key(ServerPlayer player, String key) {
        if (!player.isSpectator()) fire("key_pressed", player.level(), player, e -> e.with("key", key));
    }

    public static void joined(ServerPlayer player) {
        Rulix.server().engine().joined(new Engine.Player(player.getId(), Characters.name(player.level())));
        fire("on_join", player.level(), player, e -> e.with("name", player.getName().getString()));
    }

    public static void left(ServerPlayer player) {
        SEEN.remove(player.getUUID());
        fire("on_leave", player.level(), player, e -> {
            e.with("name", player.getName().getString());
            place(e, player);
        });
    }

    public static void tick(RuleServer rules) {
        long now = rules.server().overworld().getOverworldClockTime();
        if (clock >= 0) rules.engine().clock(clock, now);
        clock = now;
        for (ServerPlayer p : java.util.List.copyOf(rules.server().getPlayerList().getPlayers())) {
            Seen seen = SEEN.put(p.getUUID(), new Seen(p.experienceLevel, p.isShiftKeyDown()));
            if (seen == null) continue;
            if (p.experienceLevel > seen.level) fire("on_level_up", p.level(), p, e -> e.with("level", p.experienceLevel));
            if (p.isShiftKeyDown() && !seen.sneaking) fire("on_sneak", p.level(), p, e -> place(e, p));
        }
    }

    /** An event for the Test button, with something that makes sense in all of its values. */
    public static Event test(String starter, ServerPlayer player) {
        Event event = new Event(starter);
        event.player = player.getId();
        event.level = Characters.name(player.level());
        Entity near = player.level().getEntities(player, player.getBoundingBox().inflate(24), e -> e instanceof Mob m && m.isAlive()).stream()
                .min(java.util.Comparator.comparingDouble(player::distanceToSqr)).orElse(player);
        for (String output : NodeList.ALL.events.get(starter).outputs()) {
            event.with(output, switch (output) {
                case "target" -> Val.of(number(starter.equals("on_hurt") || starter.startsWith("before_d") || starter.equals("hp_below") || starter.equals("on_heal") ? player : near));
                case "attacker", "killer" -> Val.of(number(near == player ? null : near));
                case "x" -> Val.of(player.getX());
                case "y" -> Val.of(player.getY());
                case "z" -> Val.of(player.getZ());
                case "name" -> Val.of(player.getName().getString());
                case "item" -> Val.of(player.getMainHandItem().isEmpty() ? "stone" : item(player.getMainHandItem()));
                case "block" -> Val.of("stone");
                case "message" -> Val.of("test");
                case "dimension" -> Val.of(event.level);
                case "level" -> Val.of(player.experienceLevel);
                case "percent" -> Val.of(percent(player));
                default -> Val.of(1);
            });
        }
        return event;
    }

    // ------------------------------------------------------------------ from Fabric

    public static void register() {
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (always(source)) return true;
            LivingEntity before = GameFunctions.dying;
            GameFunctions.dying = entity;
            Event event;
            try {
                event = beforeDeath(entity, source);
            } finally {
                GameFunctions.dying = before;
            }
            if (!stopped(event)) {
                // health from a rule that didn't cancel it doesn't help
                entity.setHealth(0);
                return true;
            }
            if (entity.getHealth() <= 0) entity.setHealth(1);
            SAFE.put(entity.getUUID(), tick() + 20);
            return false;
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            Entity killer = source.getEntity() != null ? source.getEntity() : entity.getKillCredit();
            Consumer<Event> values = e -> {
                e.with("target", number(entity)).with("killer", number(killer));
                place(e, entity);
            };
            if (killer instanceof ServerPlayer && killer != entity) {
                fire("on_kill", entity.level(), killer, e -> {
                    e.with("target", number(entity));
                    place(e, entity);
                });
            }
            if (entity instanceof ServerPlayer) {
                fire("player_death", entity.level(), entity, e -> {
                    e.with("killer", number(killer));
                    place(e, entity);
                });
            }
            fire("on_death", entity.level(), killer instanceof ServerPlayer ? killer : entity, values);
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((old, player, alive) -> {
            if (Rulix.server() != null) Rulix.server().together().join(player);
            if (!alive) fire("on_respawn", player.level(), player, e -> {});
        });
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, from, to) -> fire("on_dimension", to, player, e -> e.with("dimension", Characters.name(to))));
        EntitySleepEvents.STOP_SLEEPING.register((entity, pos) -> {
            if (entity instanceof ServerPlayer) fire("on_wake", entity.level(), entity, e -> {});
        });
        ServerMessageEvents.CHAT_MESSAGE.register((message, player, type) -> fire("on_chat", player.level(), player, e -> e.with("message", message.signedContent())));

        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) -> !stopped(fire("before_break", level, player, e -> place(e, state.getBlock(), pos))));
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, entity) -> fire("on_break", level, player, e -> place(e, state.getBlock(), pos)));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player instanceof ServerPlayer) || player.isSpectator() || Rulix.server() == null) return InteractionResult.PASS;
            if (hand != InteractionHand.MAIN_HAND) return tick() - STOPPED_CLICKS.getOrDefault(player.getUUID(), -100) <= 1 ? InteractionResult.FAIL : InteractionResult.PASS;
            if (!stopped(fire("before_use_block", level, player, e -> place(e, level.getBlockState(hit.getBlockPos()).getBlock(), hit.getBlockPos())))) return InteractionResult.PASS;
            STOPPED_CLICKS.put(player.getUUID(), tick());
            return InteractionResult.FAIL;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            ItemStack stack = player.getItemInHand(hand);
            if (!stack.isEmpty() && !player.isSpectator()) fire("on_use_item", level, player, e -> e.with("item", item(stack)));
            return InteractionResult.PASS;
        });
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (hand == InteractionHand.MAIN_HAND && !player.isSpectator() && hit == null) fire("on_use_entity", level, player, e -> e.with("target", number(entity)));
            return InteractionResult.PASS;
        });
    }
}
