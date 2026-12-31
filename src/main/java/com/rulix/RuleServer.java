package com.rulix;

import com.rulix.engine.Engine;
import com.rulix.engine.Event;
import com.rulix.engine.Rule;
import com.rulix.engine.Script;
import com.rulix.engine.Val;
import com.rulix.engine.Validator;
import com.rulix.game.Characters;
import com.rulix.game.GameEvents;
import com.rulix.game.GameFunctions;
import com.rulix.game.Together;
import com.rulix.net.Payloads;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.util.Util;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/** Server side: the rules of this world, who can change them, and telling everyone about them. */
public final class RuleServer implements Engine.Host {
    private static final int MAX_RULES = 300, MAX_LOG = 60;
    /** How often players with open rules hear what these are doing, in ticks. */
    private static final int LIVE_EVERY = 3;

    private final MinecraftServer server;
    private final Storage storage;
    private final Engine engine = new Engine(this);
    private final Together together;
    private final Map<String, Rule> rules = new LinkedHashMap<>();
    private final int[] options;
    /** Players who have the rules open. */
    private final Set<UUID> watching = new HashSet<>();
    private final List<String> log = new ArrayList<>();
    private List<String> stopped = List.of();
    private boolean importing;

    public RuleServer(MinecraftServer server) {
        this.server = server;
        this.storage = new Storage(worldFolder().resolve(Storage.FOLDER));
        this.options = storage.loadOptions();
        GameEvents.reset();
        this.together = new Together(server, worldFolder().resolve(Storage.FOLDER).resolve("shared_inventory.dat"));
        GameFunctions.register(engine, server, together, this::log);
        if (!engine.missing().isEmpty()) Rulix.LOGGER.error("These nodes don't do anything: {}", engine.missing());
        engine.setEnabled(is(RuleOption.RULES_ON));
        for (Rule rule : storage.load()) {
            rules.put(rule.id, rule);
            engine.put(rule);
        }
        Rulix.LOGGER.info("Rulix: loaded {} rules", rules.size());
    }

    private Path worldFolder() { return server.getWorldPath(LevelResource.ROOT); }

    public MinecraftServer server() { return server; }

    public Engine engine() { return engine; }

    public Together together() { return together; }

    public Collection<Rule> rules() { return rules.values(); }

    // ---------------------------------------------------------------- for the engine

    @Override
    public boolean matches(Event event, Val[] settings) { return GameEvents.matches(server, event, settings); }

    /** Not the ones who look at the death screen, because they are nowhere. */
    @Override
    public List<Engine.Player> players() { return server.getPlayerList().getPlayers().stream().filter(p -> p.isAlive()).map(p -> new Engine.Player(p.getId(), Characters.name(p.level()))).toList(); }

    @Override
    public void log(String rule, String message) {
        Rulix.LOGGER.info("Rule '{}': {}", rule, message);
        log(rule + ": " + message);
    }

    private void log(String line) {
        if (!watching.isEmpty() && log.size() < MAX_LOG) log.add(line.substring(0, Math.min(500, line.length())));
    }

    // ---------------------------------------------------------------- options

    public int get(RuleOption option) { return options[option.ordinal()]; }

    public boolean is(RuleOption option) { return get(option) != 0; }

    public void setOption(RuleOption option, int value) {
        int clamped = option.clamp(value);
        if (get(option) == clamped) return;
        options[option.ordinal()] = clamped;
        storage.saveOptions(options);
        if (option == RuleOption.RULES_ON) engine.setEnabled(clamped != 0);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) sendOptions(p);
    }

    /** Only the host of a world and operators can change the options, and always all rules. */
    public boolean isHost(ServerPlayer player) {
        return server.isSingleplayerOwner(player.nameAndId()) || player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    private void sendOptions(ServerPlayer player) { send(player, new Payloads.Options(options.clone(), isHost(player))); }

    // ---------------------------------------------------------------- players

    private static void send(ServerPlayer player, CustomPacketPayload payload) {
        if (ServerPlayNetworking.canSend(player, Payloads.SyncRule.ID)) ServerPlayNetworking.send(player, payload);
    }

    private void sendAll(CustomPacketPayload payload) { for (ServerPlayer p : server.getPlayerList().getPlayers()) send(p, payload); }

    public void onJoin(ServerPlayer player) {
        sendOptions(player);
        for (Rule rule : rules.values()) send(player, sync(rule, Payloads.SERVER));
        together.join(player);
        GameEvents.joined(player);
    }

    public void onLeave(ServerPlayer player) {
        watching.remove(player.getUUID());
        GameEvents.left(player);
    }

    public void onWatch(ServerPlayer player, boolean open) {
        if (!open) watching.remove(player.getUUID());
        else if (watching.add(player.getUUID())) send(player, new Payloads.Live(List.of(), List.of(), List.of(), stopped));
    }

    public void tick() {
        GameEvents.tick(this);
        engine.tick();
        together.tick();
        if (server.getTickCount() % LIVE_EVERY != 0) return;
        Engine.Report report = engine.takeReport();
        List<String> now = engine.stopped().entrySet().stream().map(e -> e.getKey() + "\n" + e.getValue()).toList();
        if (!watching.isEmpty() && !(report.ran().isEmpty() && report.errors().isEmpty() && log.isEmpty() && now.equals(stopped))) {
            Payloads.Live live = new Payloads.Live(report.ran(), report.errors(), List.copyOf(log), now);
            for (UUID id : watching) if (server.getPlayerList().getPlayer(id) instanceof ServerPlayer p) send(p, live);
        }
        stopped = now;
        log.clear();
    }

    // ---------------------------------------------------------------- changing rules

    /** @param rule null for a new one */
    private boolean canChange(ServerPlayer player, Rule rule) {
        if (isHost(player)) return true;
        return switch (get(RuleOption.OTHERS_CAN_EDIT)) {
            case RuleOption.ALL -> true;
            case RuleOption.THEIR_OWN -> rule == null || rule.owner.equals(player.getUUID().toString());
            default -> false;
        };
    }

    private static Payloads.SyncRule sync(Rule rule, UUID by) { return new Payloads.SyncRule(rule.toJson().toString(), by); }

    /** Their game shows the change already, so it has to go back to what the rule really is. */
    private void refuse(ServerPlayer player, String id, String why) {
        player.sendOverlayMessage(Component.literal(why).withStyle(ChatFormatting.RED));
        Rule rule = rules.get(id);
        send(player, rule == null ? new Payloads.RemoveRule(id) : sync(rule, Payloads.SERVER));
    }

    public void onSave(ServerPlayer player, String json) {
        Rule changed;
        try {
            changed = Rule.parse(json);
        } catch (RuntimeException e) {
            Rulix.LOGGER.warn("{} sent a rule that can't be read: {}", player.getName().getString(), e.toString());
            return;
        }
        Rule old = rules.get(changed.id);
        if (!canChange(player, old)) {
            refuse(player, changed.id, "You can't change this rule.");
            return;
        }
        if (old == null && rules.size() >= MAX_RULES) {
            refuse(player, changed.id, "This world has too many rules.");
            return;
        }
        // also when it had one before, because they could change what the command does
        if (!isHost(player) && Validator.usesCommands(changed.script) && (old == null || !old.canonical().equals(changed.canonical()))) {
            refuse(player, changed.id, "Only the host and operators can make rules with commands.");
            return;
        }
        changed.owner = old == null ? player.getUUID().toString() : old.owner;
        changed.ownerName = old == null ? player.getName().getString() : old.ownerName;
        put(changed, player.getUUID());
        storage.save(rules.values());
    }

    private void put(Rule rule, UUID by) {
        rules.put(rule.id, rule);
        engine.put(rule);
        sendAll(sync(rule, by));
    }

    public void onDelete(ServerPlayer player, String id) {
        Rule rule = rules.get(id);
        if (rule == null) return;
        if (!canChange(player, rule)) {
            refuse(player, id, "You can't delete this rule.");
            return;
        }
        rules.remove(id);
        engine.remove(id);
        storage.save(rules.values());
        sendAll(new Payloads.RemoveRule(id));
    }

    public void onTest(ServerPlayer player, String id, String node) {
        Rule rule = rules.get(id);
        String starter = engine.starter(id, node);
        if (rule != null && starter != null && canChange(player, rule)) engine.test(id, node, GameEvents.test(starter, player));
    }

    // ---------------------------------------------------------------- import

    private Importer importer() { return new Importer(worldFolder(), !server.isDedicatedServer()); }

    private Set<String> taken() {
        Set<String> taken = new HashSet<>();
        for (Rule rule : rules.values()) taken.add(rule.canonical());
        return taken;
    }

    /** The files are read on another thread, because there can be many worlds. */
    public void onFindImports(ServerPlayer player) {
        if (!isHost(player)) return;
        Set<String> taken = taken();
        Util.ioPool().execute(() -> {
            List<Payloads.Source> sources = importer().sources(taken);
            server.execute(() -> send(player, new Payloads.Imports(sources)));
        });
    }

    public void onImport(ServerPlayer player, String world) {
        if (!isHost(player) || importing) return;
        importing = true;
        Set<String> taken = taken();
        Util.ioPool().execute(() -> {
            List<Rule> found = null;
            try {
                found = importer().read(world, taken);
            } catch (IOException | RuntimeException e) {
                Rulix.LOGGER.error("Could not import the rules of {}", world, e);
            }
            List<Rule> done = found;
            server.execute(() -> finishImport(player, done));
        });
    }

    private void finishImport(ServerPlayer player, List<Rule> found) {
        importing = false;
        int count = 0;
        // someone may have made the same one in the meantime
        Set<String> taken = taken();
        for (Rule rule : found == null ? List.<Rule>of() : found) {
            if (!taken.add(rule.canonical()) || rules.size() >= MAX_RULES) continue;
            // a copy of a world has rules with the same ids
            Rule made = rules.containsKey(rule.id) ? new Rule(Rule.newId(), rule.name, Script.fromJson(rule.script.toJson(true))) : rule;
            made.enabled = rule.enabled;
            made.owner = rule.owner;
            made.ownerName = rule.ownerName;
            put(made, Payloads.SERVER);
            count++;
        }
        if (count > 0) storage.save(rules.values());
        send(player, new Payloads.ImportDone(found == null ? -1 : count));
    }
}
