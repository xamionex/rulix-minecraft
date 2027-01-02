package com.rulix.client;

import com.rulix.RuleOption;
import com.rulix.Rulix;
import com.rulix.client.compat.ClientCompat;
import com.rulix.engine.*;
import com.rulix.game.GameEvents;
import com.rulix.net.Payloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

import java.util.*;

/** The rules of this world, with the changes of this player before the server has them, and what they are doing right now. */
public final class ClientRules {
    /** Changes are sent once nothing has changed for this long, in milliseconds. */
    private static final long SAVE_DELAY = 400;
    private static final int MAX_LOG = 200;

    /** @param at when the node last ran, in milliseconds */
    record Mark(long at, String error) {}

    private static final Map<String, Rule> RULES = new LinkedHashMap<>();
    private static final Map<String, Long> UNSAVED = new HashMap<>();
    private static final Map<String, Mark> MARKS = new HashMap<>();
    private static final Map<String, String> STOPPED = new HashMap<>();
    private static final Deque<String> LOG = new ArrayDeque<>();
    /** Null when it has to be read again. */
    private static Set<String> keys;

    private ClientRules() {}

    static Collection<Rule> all() { return RULES.values(); }

    static Rule get(String id) { return id == null ? null : RULES.get(id); }

    // ------------------------------------------------------------------ from the server

    private static UUID self() { return Minecraft.getInstance().player == null ? null : Minecraft.getInstance().player.getUUID(); }

    static void accept(Payloads.SyncRule p) {
        Rule rule;
        try {
            rule = Rule.parse(p.json());
        } catch (RuntimeException e) {
            Rulix.LOGGER.warn("Could not read a rule of the server", e);
            return;
        }
        Rule mine = RULES.get(rule.id);
        // it can be older than what's on the screen
        if (mine != null && p.by().equals(self())) {
            mine.owner = rule.owner;
            mine.ownerName = rule.ownerName;
            return;
        }
        RULES.put(rule.id, rule);
        UNSAVED.remove(rule.id);
        changed(rule.id);
    }

    static void remove(String id) {
        RULES.remove(id);
        UNSAVED.remove(id);
        changed(id);
    }

    private static void changed(String id) {
        keys = null;
        forgetMarks(id);
        if (ClientCompat.screen() instanceof RulesScreen screen) screen.onChanged(id);
    }

    private static void forgetMarks(String id) {
        MARKS.keySet().removeIf(key -> key.startsWith(id + "\n"));
        STOPPED.remove(id);
    }

    static void accept(Payloads.Live p) {
        long now = Util.getMillis();
        for (String key : p.ran()) MARKS.merge(key, new Mark(now, null), (old, fresh) -> new Mark(now, old.error));
        for (String error : p.errors()) {
            String[] parts = error.split("\n", 3);
            if (parts.length == 3) MARKS.put(parts[0] + "\n" + parts[1], new Mark(now, parts[2]));
        }
        STOPPED.clear();
        for (String stopped : p.stopped()) STOPPED.put(stopped.split("\n")[0], stopped.substring(stopped.indexOf('\n') + 1));
        for (String line : p.log()) {
            LOG.addLast(line);
            if (LOG.size() > MAX_LOG) LOG.removeFirst();
        }
    }

    static void reset() {
        RULES.clear();
        UNSAVED.clear();
        MARKS.clear();
        STOPPED.clear();
        LOG.clear();
        keys = null;
    }

    static Mark mark(String rule, String path) { return MARKS.get(rule + "\n" + path); }

    /** Why the server stopped this rule, or null. */
    static String stopped(String rule) { return STOPPED.get(rule); }

    static Collection<String> log() { return LOG; }

    // ------------------------------------------------------------------ changes of this player

    /** @param rule null for a new one */
    static boolean canEdit(Rule rule) {
        if (!ClientOptions.isActive()) return false;
        if (ClientOptions.isHost()) return true;
        return switch (ClientOptions.get(RuleOption.OTHERS_CAN_EDIT)) {
            case RuleOption.ALL -> true;
            case RuleOption.THEIR_OWN -> rule == null || rule.owner.isEmpty() || self() != null && rule.owner.equals(self().toString());
            default -> false;
        };
    }

    static Rule add(String name, Script script) {
        Rule rule = new Rule(Rule.newId(), name, script);
        if (self() != null) rule.owner = self().toString();
        RULES.put(rule.id, rule);
        edited(rule);
        return rule;
    }

    /** Saves it soon. */
    static void edited(Rule rule) {
        keys = null;
        forgetMarks(rule.id);
        UNSAVED.put(rule.id, Util.getMillis() + SAVE_DELAY);
    }

    static void delete(Rule rule) {
        remove(rule.id);
        ClientPlayNetworking.send(new Payloads.DeleteRule(rule.id));
    }

    static void tick(Minecraft client) {
        if (client.player == null || UNSAVED.isEmpty()) return;
        long now = Util.getMillis();
        for (String id : List.copyOf(UNSAVED.keySet())) if (UNSAVED.get(id) <= now) save(id);
    }

    static void saveAll() { for (String id : List.copyOf(UNSAVED.keySet())) save(id); }

    private static void save(String id) {
        UNSAVED.remove(id);
        Rule rule = RULES.get(id);
        if (rule == null || !ClientPlayNetworking.canSend(Payloads.SaveRule.ID)) return;
        String json = rule.toJson().toString();
        if (json.length() <= Rule.MAX_JSON) ClientPlayNetworking.send(new Payloads.SaveRule(json));
        else LOG.addLast(rule.name + " is too big, so it wasn't saved.");
    }

    /** What the starters of all rules that are on wait for. */
    static Set<String> keys() {
        if (keys != null) return keys;
        keys = new HashSet<>();
        if (!ClientOptions.isActive()) return keys;
        for (Rule rule : RULES.values()) {
            if (!rule.enabled) continue;
            for (Node node : rule.script.graph.nodes.values()) {
                if (!node.is(Node.EVENT) || !node.function.equals("key_pressed")) continue;
                String key = Expr.literalText(node.inputs.getOrDefault("arg0", ""));
                if (key != null && key.length() < 100) keys.add(GameEvents.keys(key));
            }
        }
        return keys;
    }
}
