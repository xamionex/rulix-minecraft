package com.rulix.test;

import com.mojang.blaze3d.platform.InputConstants;
import com.rulix.RuleOption;
import com.rulix.Rulix;
import com.rulix.client.RulesScreen;
import com.rulix.client.style.Style;
import com.rulix.client.style.Styles;
import com.rulix.engine.*;
import com.rulix.net.Payloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Clicks through the editor with the real mouse, and checks in the world that rules do what they say. */
public class RulixClientTest implements FabricClientGameTest {
    private final List<String> failures = new ArrayList<>();
    private ClientGameTestContext ctx;
    private TestSingleplayerContext world;

    private void check(boolean ok, String what) {
        System.out.println("[rulix-test] " + (ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures.add(what);
    }

    private <T> T server(Function<MinecraftServer, T> f) { return world.getServer().computeOnServer(f::apply); }

    private static ServerPlayer player(MinecraftServer s) { return s.getPlayerList().getPlayers().getFirst(); }

    private static Object field(Object of, String name) {
        try {
            Field f = of.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(of);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object call(Object of, String name, String value) {
        try {
            var m = of.getClass().getDeclaredMethod(name, String.class);
            m.setAccessible(true);
            return m.invoke(of, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    // ------------------------------------------------------------------ mouse

    private void move(double x, double y) {
        double scale = ctx.computeOnClient(c -> (double) c.getWindow().getGuiScale());
        ctx.getInput().setCursorPos(x * scale, y * scale);
        ctx.waitTick();
    }

    private void click(double x, double y, int button) {
        move(x, y);
        ctx.getInput().holdMouse(button);
        ctx.waitTick();
        ctx.getInput().releaseMouse(button);
        ctx.waitTicks(2);
    }

    private void click(double x, double y) { click(x, y, InputConstants.MOUSE_BUTTON_LEFT); }

    private void drag(double x0, double y0, double x1, double y1) {
        move(x0, y0);
        ctx.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTick();
        for (int i = 1; i <= 5; i++) move(x0 + (x1 - x0) * i / 5, y0 + (y1 - y0) * i / 5);
        ctx.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(2);
    }

    private void button(String label) {
        double[] at = ctx.computeOnClient(c -> {
            for (var child : c.gui.screen().children())
                if (child instanceof AbstractWidget b && b.getMessage().getString().equals(label)) return new double[]{b.getX() + b.getWidth() / 2.0, b.getY() + b.getHeight() / 2.0, b.isActive() ? 1 : 0};
            return null;
        });
        if (at == null || at[2] == 0) throw new AssertionError("no button " + label);
        click(at[0], at[1]);
    }

    private void type(String text) {
        ctx.getInput().typeChars(text);
        ctx.waitTicks(2);
    }

    private void press(int key) {
        ctx.getInput().pressKey(key);
        ctx.waitTicks(2);
    }

    /** Where a node is, in x, y, width and height. */
    private ScreenRectangle node(String id) { return ctx.computeOnClient(c -> (ScreenRectangle) call(field(c.gui.screen(), "canvas"), "areaOf", id)); }

    private Rule open() { return ctx.computeOnClient(c -> (Rule) field(c.gui.screen(), "rule")); }

    private boolean has(String field) { return ctx.computeOnClient(c -> field(c.gui.screen(), field) != null); }

    // ------------------------------------------------------------------ rules without the editor

    private void clear() {
        world.getServer().runOnServer(s -> {
            for (Rule r : List.copyOf(Rulix.server().rules())) Rulix.server().onDelete(player(s), r.id);
        });
        ctx.waitTicks(2);
    }

    private void example(String name) {
        Example example = Example.ALL.stream().filter(e -> e.name().equals(name)).findFirst().orElseThrow();
        world.getServer().runOnServer(s -> Rulix.server().onSave(player(s), new Rule(Rule.newId(), name, example.script().copy()).toJson().toString()));
        ctx.waitTicks(3);
    }

    /** @param steps like in examples.json, but all in one line after the starter */
    private void line(Object... nodes) {
        Script script = new Script();
        String last = null;
        for (int i = 0; i < nodes.length; i++) {
            Object[] n = (Object[]) nodes[i];
            Node node = NodeList.ALL.create("s" + i, (String) n[0], (String) n[1], script);
            for (int j = 2; j < n.length; j++) node.inputs.put("arg" + (j - 2), (String) n[j]);
            script.graph.add(node);
            if (last != null) script.graph.connect(new Graph.Link(last, Graph.EXEC_OUT, node.id, Graph.EXEC_IN));
            last = node.id;
        }
        check(Validator.check(script).isEmpty(), "test rule has no mistakes: " + Validator.check(script));
        world.getServer().runOnServer(s -> Rulix.server().onSave(player(s), new Rule(Rule.newId(), "test", script).toJson().toString()));
        ctx.waitTicks(3);
    }

    private static Object[] on(String event, String... args) { return node("event", event, args); }

    private static Object[] run(String function, String... args) { return node("call", function, args); }

    private static Object[] node(String kind, String function, String... args) {
        List<Object> out = new ArrayList<>(List.of(kind, function));
        out.addAll(List.of(args));
        return out.toArray();
    }

    private void command(String command) {
        world.getServer().runCommand(command);
        ctx.waitTicks(3);
    }

    private double var(String name) { return server(s -> {
            Object value = ((java.util.Map<?, ?>) field(Rulix.server().engine(), "variables")).get(name);
            return value == null ? -999.0 : ((Val) value).number();
        }); }

    @Override
    public void runTest(ClientGameTestContext context) {
        ctx = context;
        for (Example e : Example.ALL) check(Validator.check(e.script()).isEmpty(), "example " + e.name() + " " + Validator.check(e.script()));
        List<Rule> shared = ShareCode.read(ShareCode.write(Example.ALL.stream().map(e -> new Rule("a", e.name(), e.script())).toList()));
        check(shared.size() == Example.ALL.size() && shared.get(3).canonical().equals(new Rule("a", "", Example.ALL.get(3).script()).canonical()), "share code");
        ctx.runOnClient(c -> {
            c.getWindow().setWindowed(1920, 1080);
            c.options.pauseOnLostFocus = false;
        });
        ctx.waitTicks(5);
        scale(3);
        world = ctx.worldBuilder().create();
        try (TestSingleplayerContext sp = world) {
            sp.getConnection().waitForChunksRender();
            check(server(s -> Rulix.server().engine().missing().isEmpty()), "every node does something");
            command("gamerule spawn_mobs false");
            command("gamerule natural_health_regeneration false");
            command("gamemode survival @a");
            command("kill @e[type=!player]");
            editor();
            pauseMenu();
            rules();
            pictures();
            styles();
            world.getServer().runOnServer(s -> player(s).setHealth(20));
            clear();
            example("Kill counter");
            example("Dash");
        }
        importing();
        otherPlayer();
        if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
    }

    // ------------------------------------------------------------------ saving, importing and other players

    private List<String> names() { return server(s -> Rulix.server().rules().stream().map(r -> r.name).sorted().toList()); }

    private void importing() {
        world = ctx.worldBuilder().create();
        try (TestSingleplayerContext sp = world) {
            sp.getConnection().waitForChunksRender();
            check(names().isEmpty(), "a new world has no rules: " + names());
            example("Dash");
            press(InputConstants.KEY_J);
            ctx.waitForScreen(RulesScreen.class);
            button("Import");
            ctx.waitTicks(20);
            ctx.takeScreenshot("rulix_30_import");
            button("Import");
            ctx.waitTicks(20);
            ctx.takeScreenshot("rulix_31_imported");
            check(names().equals(List.of("Dash", "Kill counter")), "imported only what's new, and the other world was saved: " + names());
            ctx.runOnClient(c -> c.gui.setScreen(null));
            ctx.waitTicks(5);
        }
    }

    private void send(String name, String owner, String... functions) {
        Script script = new Script();
        script.graph.add(NodeList.ALL.create("a", "event", "on_join", script));
        for (String f : functions) script.graph.add(NodeList.ALL.create("b" + f.length(), "call", f, script));
        Rule rule = new Rule(name, name, script);
        rule.owner = owner;
        ctx.runOnClient(c -> ClientPlayNetworking.send(new Payloads.SaveRule(rule.toJson().toString())));
        ctx.waitTicks(10);
    }

    /** The player of the test isn't an operator there. */
    private void otherPlayer() {
        try (var server = ctx.worldBuilder().createServer(); var connection = server.connect()) {
            connection.waitForChunksRender();
            java.util.function.Function<String, Boolean> has = name -> server.computeOnServer(s -> Rulix.server().rules().stream().anyMatch(r -> r.id.equals(name)));
            check(!server.computeOnServer(s -> Rulix.server().isHost(player(s))), "not a host on this server");
            server.runOnServer(s -> {
                Rule theirs = new Rule("hosts", "Made by the host", Example.ALL.getFirst().script().copy());
                T.put(Rulix.server(), theirs);
            });
            ctx.waitTicks(5);
            send("one", "");
            check(!has.apply("one"), "nobody else can add rules by default");
            press(InputConstants.KEY_J);
            ctx.waitForScreen(RulesScreen.class);
            ctx.waitTicks(3);
            ctx.takeScreenshot("rulix_40_read_only");
            check(ctx.computeOnClient(c -> c.gui.screen().children().stream().noneMatch(w -> w instanceof AbstractWidget b && List.of("New", "Import", "Paste", "Add", "Test").contains(b.getMessage().getString()) && b.isActive())), "the buttons for that are off");
            ctx.runOnClient(c -> {
                c.gui.setScreen(null);
                ClientPlayNetworking.send(new Payloads.SetOption(RuleOption.OTHERS_CAN_EDIT, 2));
                ClientPlayNetworking.send(new Payloads.RunImport("world"));
            });
            ctx.waitTicks(10);
            check(server.computeOnServer(s -> Rulix.server().get(RuleOption.OTHERS_CAN_EDIT)) == 0, "others can't change the options");

            server.runOnServer(s -> Rulix.server().setOption(RuleOption.OTHERS_CAN_EDIT, RuleOption.THEIR_OWN));
            ctx.waitTicks(5);
            send("one", "");
            check(has.apply("one"), "they can add their own when the host allows it");
            send("hosts", ctx.computeOnClient(c -> c.player.getUUID().toString()));
            check(server.computeOnServer(s -> Rulix.server().rules().stream().anyMatch(r -> r.id.equals("hosts") && r.name.equals("Made by the host"))), "but not change the ones of others, also not with a wrong owner");
            ctx.runOnClient(c -> ClientPlayNetworking.send(new Payloads.DeleteRule("hosts")));
            ctx.waitTicks(10);
            check(has.apply("hosts"), "or delete them");
            send("two", "", "run_command");
            check(!has.apply("two"), "commands are only for the host");

            server.runOnServer(s -> Rulix.server().setOption(RuleOption.OTHERS_CAN_EDIT, RuleOption.ALL));
            ctx.waitTicks(5);
            send("hosts", "");
            check(server.computeOnServer(s -> Rulix.server().rules().stream().anyMatch(r -> r.id.equals("hosts") && r.name.equals("hosts") && r.owner.isEmpty())), "with All Rules they can change every rule, and the owner stays");
            send("two", "", "run_command");
            check(!has.apply("two"), "commands are still only for the host");
            ctx.runOnClient(c -> ClientPlayNetworking.send(new Payloads.DeleteRule("hosts")));
            ctx.waitTicks(10);
            check(!has.apply("hosts"), "and delete them");
        }
    }

    /** Rules that no player made. */
    private static final class T {
        static void put(com.rulix.RuleServer server, Rule rule) {
            try {
                var m = server.getClass().getDeclaredMethod("put", Rule.class, java.util.UUID.class);
                m.setAccessible(true);
                m.invoke(server, rule, Payloads.SERVER);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
    }

    private void pauseMenu() {
        press(InputConstants.KEY_ESCAPE);
        ctx.takeScreenshot("rulix_23_pause");
        ctx.runOnClient(c -> c.gui.setScreen(null));
        ctx.waitTicks(2);
    }

    private void scale(int scale) {
        ctx.runOnClient(c -> {
            c.options.guiScale().set(scale);
            c.resizeGui();
            c.options.save();
        });
        ctx.waitTicks(3);
    }

    // ------------------------------------------------------------------ the editor

    private void editor() {
        press(InputConstants.KEY_J);
        ctx.waitForScreen(RulesScreen.class);
        ctx.waitTicks(5);
        if (has("tutorial")) {
            ctx.takeScreenshot("rulix_01_tutorial");
            button2("tutorial");
        }
        ctx.takeScreenshot("rulix_02_empty");
        button("New");
        type("My rule");
        press(InputConstants.KEY_RETURN);
        check(open().name.equals("My rule"), "naming a rule, it's " + open().name);
        ctx.takeScreenshot("rulix_03_new");

        // draw a line from the starter to an empty place, and choose Heal there
        ScreenRectangle kill = node("n1");
        double z = kill.width() / 150.0;
        drag(kill.right(), kill.top() + 7 * z, kill.right() + 60, kill.top() + 40);
        ctx.takeScreenshot("rulix_04_add_menu");
        check(has("popup"), "the menu for a new node opened");
        type("heal");
        ctx.takeScreenshot("rulix_05_search");
        press(InputConstants.KEY_RETURN);
        check(open().script.graph.nodes.size() == 2 && open().script.graph.links.size() == 1, "added a connected node");
        Node heal = open().script.graph.nodes.get("n2");
        check(heal != null && heal.function.equals("heal"), "it is Heal");

        // write in its second field
        ScreenRectangle box = node("n2");
        click(box.left() + 100 * z, box.top() + (16 + 13 + 6) * z);
        check(has("editor"), "a field opened");
        type("am");
        ctx.takeScreenshot("rulix_06_field_error");
        type("ount");
        ctx.takeScreenshot("rulix_06_field");
        press(InputConstants.KEY_RETURN);
        check(open().script.graph.nodes.get("n2").inputs.get("arg1").equals("amount"), "wrote in a field: " + open().script.graph.nodes.get("n2").inputs);
        ctx.takeScreenshot("rulix_07_mistake");
        click(box.left() + 100 * z, box.top() + (16 + 13 + 6) * z);
        type("7");
        press(InputConstants.KEY_RETURN);

        // pick from a list
        click(kill.left() + 90 * z, kill.top() + (16 + 6) * z);
        type("zomb");
        ctx.takeScreenshot("rulix_08_pick");
        press(InputConstants.KEY_RETURN);
        check(open().script.graph.nodes.get("n1").inputs.get("arg0").contains("zomb"), "picked a mob: " + open().script.graph.nodes.get("n1").inputs);

        button("Undo");
        check(open().script.graph.nodes.get("n1").inputs.get("arg0").equals("\"anyone\""), "undo");
        button("Redo");
        check(open().script.graph.nodes.get("n1").inputs.get("arg0").contains("zomb"), "redo");

        // move a node
        float before = open().script.graph.nodes.get("n2").y;
        drag(box.left() + 40 * z, box.top() + 7 * z, box.left() + 40 * z, box.top() + 60);
        check(open().script.graph.nodes.get("n2").y > before + 20, "moved a node");

        // take the line off, and undo that
        ScreenRectangle now = node("n2");
        double mx = (kill.right() + now.left()) / 2.0, my = (kill.top() + 7 * z + now.top() + 7 * z) / 2;
        click(mx, my, InputConstants.MOUSE_BUTTON_RIGHT);
        check(open().script.graph.links.isEmpty(), "removed a line");
        if (has("popup")) press(InputConstants.KEY_ESCAPE);
        button("Undo");
        check(open().script.graph.links.size() == 1, "undo brought it back");

        // the server has it
        ctx.waitTicks(15);
        check(server(s -> Rulix.server().rules().stream().anyMatch(r -> r.name.equals("My rule") && r.script.graph.links.size() == 1)), "the server saved it, also while paused");

        // the test button, with a hurt player
        world.getServer().runOnServer(s -> player(s).setHealth(5));
        button("Test");
        ctx.waitTicks(4);
        ctx.takeScreenshot("rulix_09_test");
        ctx.waitTicks(6);
        check(server(s -> player(s).getHealth()) == 12, "Test healed: " + server(s -> player(s).getHealth()));

        // a function
        button("More");
        ctx.takeScreenshot("rulix_10_more");
        press(InputConstants.KEY_ESCAPE);
        button("Examples");
        ctx.takeScreenshot("rulix_11_examples");
        type("second");
        press(InputConstants.KEY_RETURN);
        check(open().name.equals("Second chance"), "added an example: " + open().name);
        ctx.takeScreenshot("rulix_12_example");
        button("Examples");
        type("lucky blocks");
        press(InputConstants.KEY_RETURN);
        ctx.takeScreenshot("rulix_13_branches");
        button("Log");
        ctx.takeScreenshot("rulix_14_log");
        button("Log");
        button("Done");
        ctx.waitTicks(5);
    }

    private void button2(String field) {
        ScreenRectangle at = ctx.computeOnClient(c -> ((AbstractWidget) field(field(c.gui.screen(), field), "skip")).getRectangle());
        click(at.left() + at.width() / 2.0, at.top() + at.height() / 2.0);
    }

    // ------------------------------------------------------------------ what rules do

    private void rules() {
        clear();
        check(server(s -> Rulix.server().rules().isEmpty()), "deleted all rules");

        line(on("on_deal_damage", "\"anyone\""), run("change_var", "\"dealt\"", "amount"));
        line(on("before_damage", "\"mob\""), run("change_damage", "amount * 2"));
        line(on("on_spawn", "\"mob\""), run("change_var", "\"spawns\"", "1"));
        command("summon cow ~ ~ ~3 {NoAI:1b}");
        check(var("spawns") == 1, "On Spawn: " + var("spawns"));
        world.getServer().runOnServer(s -> {
            var cow = s.overworld().getEntities(EntityTypes.COW, c -> true).getFirst();
            cow.hurtServer(s.overworld(), s.overworld().damageSources().playerAttack(player(s)), 2);
        });
        ctx.waitTicks(2);
        check(var("dealt") == 4, "On Damage Dealt after Change Damage: " + var("dealt"));
        clear();

        line(on("on_kill", "\"cow\""), run("give_item", "player()", "\"diamond\"", "3"));
        world.getServer().runOnServer(s -> {
            for (var cow : s.overworld().getEntities(EntityTypes.COW, c -> true)) cow.hurtServer(s.overworld(), s.overworld().damageSources().playerAttack(player(s)), 500);
        });
        ctx.waitTicks(3);
        check(server(s -> player(s).getInventory().countItem(Items.DIAMOND)) == 3, "On Kill gave items");
        clear();

        example("Second chance");
        world.getServer().runOnServer(s -> player(s).hurtServer(s.overworld(), s.overworld().damageSources().generic(), 500));
        ctx.waitTicks(3);
        check(server(s -> player(s).isAlive() && player(s).getHealth() == 10), "Second chance: " + server(s -> player(s).getHealth()));
        clear();

        line(on("before_break", "\"dirt\""), run("cancel"));
        line(on("on_break", "\"stone\""), run("set_block", "\"gold_block\"", "x", "y", "z"));
        command("setblock 2 200 2 dirt");
        command("setblock 4 200 2 stone");
        world.getServer().runOnServer(s -> {
            player(s).gameMode.destroyBlock(new net.minecraft.core.BlockPos(2, 200, 2));
            player(s).gameMode.destroyBlock(new net.minecraft.core.BlockPos(4, 200, 2));
        });
        ctx.waitTicks(3);
        check(server(s -> s.overworld().getBlockState(new net.minecraft.core.BlockPos(2, 200, 2)).is(Blocks.DIRT)), "Cancel kept the block");
        check(server(s -> s.overworld().getBlockState(new net.minecraft.core.BlockPos(4, 200, 2)).is(Blocks.GOLD_BLOCK)), "Set Block after On Block Break");
        clear();

        line(on("key_pressed", "\"R\""), run("change_var", "\"key\"", "1"));
        press(InputConstants.KEY_R);
        ctx.waitTicks(3);
        check(var("key") == 1, "On Key Press: " + var("key"));
        press(InputConstants.KEY_G);
        ctx.waitTicks(3);
        check(var("key") == 1, "other keys don't count");
        clear();

        line(on("every", "0.5", "true"), run("change_var", "\"often\"", "1"));
        ctx.waitTicks(40);
        check(var("often") >= 3 && var("often") <= 5, "Every: " + var("often"));
        clear();

        for (String e : List.of("Glowing", "Regeneration", "Speed", "Saturation")) example(e + " on spawn");
        line(on("on_respawn"), run("set_effect", "player()", "\"jump_boost\"", "1000", "-1"), run("set_effect", "player()", "\"jump_boost\"", "700", "60"), run("set_effect", "player()", "\"absorption\"", "500000000", "-1"));
        command("gamerule immediate_respawn true");
        command("kill @a");
        ctx.waitTicks(20);
        check(server(s -> player(s).isAlive() && List.of(MobEffects.GLOWING, MobEffects.REGENERATION, MobEffects.SPEED, MobEffects.SATURATION).stream().allMatch(e -> player(s).hasEffect(e) && player(s).getEffect(e).isInfiniteDuration())), "effects on respawn: " + server(s -> player(s).getActiveEffects()));
        check(server(s -> player(s).getEffect(MobEffects.JUMP_BOOST).getAmplifier()) == 699, "a strength above 256, which replaces an even stronger one");
        check(ctx.computeOnClient(c -> c.player.getEffect(MobEffects.JUMP_BOOST).getAmplifier()) == 699, "the player's game knows it too");
        check(server(s -> net.minecraft.world.effect.MobEffectInstance.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, player(s).getEffect(MobEffects.JUMP_BOOST)).flatMap(t -> net.minecraft.world.effect.MobEffectInstance.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, t)).getOrThrow().getAmplifier()) == 699, "and it's saved");
        check(server(s -> player(s).getAbsorptionAmount()) > 0, "the strongest absorption works: " + server(s -> player(s).getAbsorptionAmount()));
        clear();
        command("effect clear @a");
        line(on("on_sneak"), run("set_effect", "player()", "\"regeneration\"", "1000", "-1"));
        world.getServer().runOnServer(s -> player(s).setHealth(2));
        ctx.getInput().holdKey(o -> o.keyShift);
        ctx.waitTicks(15);
        ctx.getInput().releaseKey(o -> o.keyShift);
        check(server(s -> player(s).getHealth()) >= 10, "regeneration 1000 is fast: " + server(s -> player(s).getHealth()));
        clear();
        command("effect clear @a");

        // endless without a Wait
        Script endless = new Script();
        endless.graph.add(NodeList.ALL.create("a", "event", "tick", endless));
        Node loop = endless.graph.add(NodeList.ALL.create("b", "while", "", endless));
        loop.inputs.put("cond", "true");
        endless.graph.add(NodeList.ALL.create("c", "call", "set_var", endless));
        endless.graph.connect(new Graph.Link("a", Graph.EXEC_OUT, "b", Graph.EXEC_IN));
        endless.graph.connect(new Graph.Link("b", "body", "c", Graph.EXEC_IN));
        world.getServer().runOnServer(s -> Rulix.server().onSave(player(s), new Rule("endless", "endless", endless).toJson().toString()));
        ctx.waitTicks(20);
        check(server(s -> Rulix.server().engine().stopped().containsKey("endless")), "an endless loop is stopped");
        clear();

        // every example at once, for a while
        for (Example e : Example.ALL) example(e.name());
        command("summon zombie ~ ~ ~4");
        press(InputConstants.KEY_R);
        ctx.waitTicks(100);
        check(server(s -> Rulix.server().engine().stopped().isEmpty()), "no example is stopped: " + server(s -> Rulix.server().engine().stopped()));
    }

    // ------------------------------------------------------------------ looks

    /** Pictures for the README. */
    private void pictures() {
        clear();
        world.getServer().runOnServer(s -> player(s).setHealth(20));
        for (String e : List.of("Lucky blocks", "Double jump", "Life steal", "Regeneration on spawn", "Second chance")) example(e);
        for (String shown : List.of("Regeneration on spawn", "Lucky blocks")) {
            ctx.runOnClient(c -> {
                c.gui.toastManager().clear();
                RulesScreen screen = new RulesScreen(null);
                c.gui.setScreen(screen);
                for (Rule r : com.rulix.client.RulixClient.rules()) if (r.name.equals(shown)) screen.show(r);
            });
            ctx.waitTicks(4);
            if (shown.startsWith("Lucky")) button("Fit");
            move(1, 1);
            ctx.waitTicks(3);
            ctx.takeScreenshot("rulix_50_" + shown.split(" ")[0].toLowerCase());
        }
        button("Add");
        type("spawn");
        ctx.takeScreenshot("rulix_51_add");
        ctx.runOnClient(c -> c.gui.setScreen(null));
        clear();
        for (Example e : Example.ALL) example(e.name());
        command("kill @e[type=!player]");
    }

    private void styles() {
        command("gamemode creative @a");
        command("kill @e[type=!player]");
        for (Style style : Style.values()) {
            for (boolean dark : style.hasThemes() ? new boolean[]{true, false} : new boolean[]{true}) {
                ctx.runOnClient(c -> {
                    Styles.set(style, dark);
                    c.gui.setScreen(new RulesScreen(null));
                });
                ctx.waitTicks(4);
                String name = "rulix_20_" + style.name().toLowerCase() + (dark ? "" : "_light");
                ctx.takeScreenshot(name);
                ctx.runOnClient(c -> c.gui.setScreen(null));
            }
        }
        ctx.runOnClient(c -> Styles.set(Style.MINECRAFT, true));
        scale(4);
        ctx.runOnClient(c -> c.gui.setScreen(new RulesScreen(null)));
        ctx.waitTicks(4);
        ctx.takeScreenshot("rulix_21_scale4");
        button("Options");
        ctx.takeScreenshot("rulix_22_options");
        ctx.runOnClient(c -> c.gui.setScreen(null));
    }
}
