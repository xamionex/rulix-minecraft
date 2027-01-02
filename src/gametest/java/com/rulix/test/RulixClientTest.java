package com.rulix.test;

import com.mojang.blaze3d.platform.InputConstants;
import com.rulix.RuleOption;
import com.rulix.Rulix;
import com.rulix.client.RulesScreen;
import com.rulix.client.compat.ClientCompat;
import com.rulix.client.style.Style;
import com.rulix.client.style.Styles;
import com.rulix.compat.Compat;
import com.rulix.engine.*;
import com.rulix.game.Characters;
import com.rulix.game.Together;
import com.rulix.net.Payloads;
import com.rulix.test.compat.TestCompat;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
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

    private static Object call(Object of, String name) {
        try {
            var m = of.getClass().getDeclaredMethod(name);
            m.setAccessible(true);
            return m.invoke(of);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private boolean large() { return ctx.computeOnClient(c -> (Boolean) call(field(ClientCompat.screen(), "editor"), "isLarge")); }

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
            for (var child : ClientCompat.screen().children())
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
    private ScreenRectangle node(String id) { return ctx.computeOnClient(c -> (ScreenRectangle) call(field(ClientCompat.screen(), "canvas"), "areaOf", id)); }

    private Rule open() { return ctx.computeOnClient(c -> (Rule) field(ClientCompat.screen(), "rule")); }

    private boolean has(String field) { return ctx.computeOnClient(c -> field(ClientCompat.screen(), field) != null); }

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
        world.getServer().runCommand(TestCompat.command(command));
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
        world = TestCompat.world(ctx).create();
        try (TestSingleplayerContext sp = world) {
            TestCompat.waitForChunks(ctx, sp);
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
        world = TestCompat.world(ctx).create();
        try (TestSingleplayerContext sp = world) {
            TestCompat.waitForChunks(ctx, sp);
            check(names().isEmpty(), "a new world has no rules: " + names());
            example("Dash");
            press(InputConstants.KEY_J);
            ctx.waitForScreen(RulesScreen.class);
            button("Import");
            ctx.waitTicks(20);
            TestCompat.takeScreenshot(ctx, "rulix_30_import");
            button("Import");
            ctx.waitTicks(20);
            TestCompat.takeScreenshot(ctx, "rulix_31_imported");
            check(names().equals(List.of("Dash", "Kill counter")), "imported only what's new, and the other world was saved: " + names());
            ctx.runOnClient(c -> ClientCompat.open(null));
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
        try (var server = TestCompat.server(ctx); var connection = server.connect()) {
            TestCompat.waitForChunks(ctx, connection);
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
            TestCompat.takeScreenshot(ctx, "rulix_40_read_only");
            check(ctx.computeOnClient(c -> ClientCompat.screen().children().stream().noneMatch(w -> w instanceof AbstractWidget b && List.of("New", "Import", "Paste", "Add", "Test").contains(b.getMessage().getString()) && b.isActive())), "the buttons for that are off");
            ctx.runOnClient(c -> {
                ClientCompat.open(null);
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

            Script large = new Script();
            for (int i = 0; i < 300; i++) {
                Node node = NodeList.ALL.create("n" + i, "call", "message", large);
                node.inputs.put("arg1", Expr.quote("a".repeat(400)));
                large.graph.add(node);
            }
            String json = new Rule("large", "large", large).toJson().toString();
            ctx.runOnClient(c -> ClientPlayNetworking.send(new Payloads.SaveRule(json)));
            ctx.waitTicks(20);
            check(json.length() > 130_000 && has.apply("large"), "a rule with " + json.length() + " letters gets to the server");
            check(ctx.computeOnClient(c -> com.rulix.client.RulixClient.rules().stream().anyMatch(r -> r.id.equals("large") && r.script.graph.nodes.size() == 300)), "and back to the players");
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
        TestCompat.takeScreenshot(ctx, "rulix_23_pause");
        ctx.runOnClient(c -> ClientCompat.open(null));
        ctx.waitTicks(2);
    }

    private void scale(int scale) {
        ctx.runOnClient(c -> {
            c.options.guiScale().set(scale);
            TestCompat.resize(c);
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
            TestCompat.takeScreenshot(ctx, "rulix_01_tutorial");
            button2("tutorial");
        }
        TestCompat.takeScreenshot(ctx, "rulix_02_empty");
        button("New");
        type("My rule");
        press(InputConstants.KEY_RETURN);
        ctx.waitFor(c -> field(ClientCompat.screen(), "rule") != null, 400); // it comes from the server, which can be slow
        check(open().name.equals("My rule"), "naming a rule, it's " + open().name);
        TestCompat.takeScreenshot(ctx, "rulix_03_new");

        // draw a line from the starter to an empty place, and choose Heal there
        ScreenRectangle kill = node("n1");
        double z = kill.width() / 150.0;
        drag(kill.right(), kill.top() + 7 * z, kill.right() + 60, kill.top() + 40);
        TestCompat.takeScreenshot(ctx, "rulix_04_add_menu");
        check(has("popup"), "the menu for a new node opened");
        type("heal");
        TestCompat.takeScreenshot(ctx, "rulix_05_search");
        press(InputConstants.KEY_RETURN);
        check(open().script.graph.nodes.size() == 2 && open().script.graph.links.size() == 1, "added a connected node");
        Node heal = open().script.graph.nodes.get("n2");
        check(heal != null && heal.function.equals("heal"), "it is Heal");

        // write in its second field
        ScreenRectangle box = node("n2");
        click(box.left() + 100 * z, box.top() + (16 + 13 + 6) * z);
        check(has("editor"), "a field opened");
        type("am");
        TestCompat.takeScreenshot(ctx, "rulix_06_field_error");
        type("ount");
        TestCompat.takeScreenshot(ctx, "rulix_06_field");
        press(InputConstants.KEY_RETURN);
        check(open().script.graph.nodes.get("n2").inputs.get("arg1").equals("amount"), "wrote in a field: " + open().script.graph.nodes.get("n2").inputs);
        TestCompat.takeScreenshot(ctx, "rulix_07_mistake");
        click(box.left() + 100 * z, box.top() + (16 + 13 + 6) * z);
        type("7");
        press(InputConstants.KEY_RETURN);

        // Insert Formula with one value, the other one goes in as a name
        button("Formulas");
        button("Fit");
        box = node("n2");
        z = box.width() / 150.0;
        click(box.left() + 80 * z, box.top() + (16 + 13 + 6) * z);
        check(large(), "short values also get the large box");
        press(InputConstants.KEY_END);
        type(" + 0 * ");
        button("Insert Formula");
        check(has("popup"), "the list of formulas opened");
        type("distance");
        TestCompat.takeScreenshot(ctx, "rulix_07b_formulas");
        press(InputConstants.KEY_RETURN);
        check(has("form"), "it asks for the values");
        type("player()");
        TestCompat.takeScreenshot(ctx, "rulix_07c_form");
        button("Insert");
        TestCompat.takeScreenshot(ctx, "rulix_07d_placeholder");
        check(!has("form") && has("editor"), "back in the field");
        // the name is selected
        type("player()");
        press(InputConstants.KEY_END);
        // the same with a right-click and without any values
        type(" + ");
        double[] at = ctx.computeOnClient(c -> {
            var w = (AbstractWidget) call(field(ClientCompat.screen(), "editor"), "box");
            return new double[]{w.getX() + 100, w.getY() + 20};
        });
        click(at[0], at[1], InputConstants.MOUSE_BUTTON_RIGHT);
        type("max_hp");
        press(InputConstants.KEY_RETURN);
        press(InputConstants.KEY_RETURN);
        ScreenRectangle side = ctx.computeOnClient(c -> (ScreenRectangle) call(field(ClientCompat.screen(), "reference"), "area"));
        click(side.left() + 20, side.top() + 8);
        type("time()");
        TestCompat.takeScreenshot(ctx, "rulix_07e_side");
        press(InputConstants.KEY_ESCAPE);
        button("OK");
        check(open().script.graph.nodes.get("n2").inputs.get("arg1").equals("7 + 0 * distance(player(), player()) + max_hp(target)"), "all of it went in: " + open().script.graph.nodes.get("n2").inputs);
        TestCompat.takeScreenshot(ctx, "rulix_07f_done");
        button("Undo");
        button("Formulas");
        button("Fit");
        box = node("n2");
        z = box.width() / 150.0;
        kill = node("n1");

        // pick from a list
        click(kill.left() + 90 * z, kill.top() + (16 + 6) * z);
        type("zomb");
        TestCompat.takeScreenshot(ctx, "rulix_08_pick");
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
        TestCompat.takeScreenshot(ctx, "rulix_09_test");
        ctx.waitTicks(6);
        check(server(s -> player(s).getHealth()) == 12, "Test healed: " + server(s -> player(s).getHealth()));

        // a function
        button("More");
        TestCompat.takeScreenshot(ctx, "rulix_10_more");
        press(InputConstants.KEY_ESCAPE);
        button("Examples");
        TestCompat.takeScreenshot(ctx, "rulix_11_examples");
        type("second");
        press(InputConstants.KEY_RETURN);
        check(open().name.equals("Second chance"), "added an example: " + open().name);
        TestCompat.takeScreenshot(ctx, "rulix_12_example");
        button("Examples");
        type("lucky blocks");
        press(InputConstants.KEY_RETURN);
        TestCompat.takeScreenshot(ctx, "rulix_13_branches");
        button("Log");
        TestCompat.takeScreenshot(ctx, "rulix_14_log");
        button("Log");
        button("Done");
        ctx.waitTicks(5);
    }

    private void button2(String field) {
        ScreenRectangle at = ctx.computeOnClient(c -> ((AbstractWidget) field(field(ClientCompat.screen(), field), "skip")).getRectangle());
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
            Compat.hurt(cow, s.overworld().damageSources().playerAttack(player(s)), 2);
        });
        ctx.waitTicks(2);
        check(var("dealt") == 4, "On Damage Dealt after Change Damage: " + var("dealt"));
        clear();

        // the game blocks hits for 10 ticks, and its cooldown takes 20
        line(on("before_damage", "\"mob\""), run("change_var", "\"planned\"", "1"));
        line(on("on_hurt", "\"mob\""), run("change_var", "\"hurt\"", "1"));
        ctx.waitTicks(25);
        for (int wait : new int[]{4, 9, 1}) {
            world.getServer().runOnServer(s -> {
                for (var cow : s.overworld().getEntities(EntityTypes.COW, c -> true)) Compat.hurt(cow, s.overworld().damageSources().generic(), 1);
            });
            ctx.waitTicks(wait);
        }
        check(var("hurt") == 2, "hits soon after another one do nothing, later ones hurt again: " + var("hurt"));
        check(var("planned") == var("hurt"), "Before Damage starts for each hit that hurts: " + var("planned"));
        clear();

        line(on("on_kill", "\"cow\""), run("give_item", "player()", "\"diamond\"", "3"));
        world.getServer().runOnServer(s -> {
            for (var cow : s.overworld().getEntities(EntityTypes.COW, c -> true)) Compat.hurt(cow, s.overworld().damageSources().playerAttack(player(s)), 500);
        });
        ctx.waitTicks(3);
        check(server(s -> player(s).getInventory().countItem(Items.DIAMOND)) == 3, "On Kill gave items");
        clear();

        example("Second chance");
        world.getServer().runOnServer(s -> Compat.hurt(player(s), s.overworld().damageSources().generic(), 500));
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
        line(on("on_respawn"), run("set_effect", "player()", "\"jump_boost\"", "1000", "-1"), run("set_effect", "player()", "\"jump_boost\"", "700", "60"), run("set_effect", "player()", "\"absorption\"", "499999999", "-1"));
        command("gamerule immediate_respawn true");
        command("kill @a");
        ctx.waitTicks(20);
        check(server(s -> player(s).isAlive() && List.of(MobEffects.GLOWING, MobEffects.REGENERATION, MobEffects.SPEED, MobEffects.SATURATION).stream().allMatch(e -> player(s).hasEffect(e) && player(s).getEffect(e).isInfiniteDuration())), "effects on respawn: " + server(s -> player(s).getActiveEffects()));
        check(server(s -> player(s).getEffect(MobEffects.JUMP_BOOST).getAmplifier()) == 700, "a strength above 256, which replaces an even stronger one");
        check(ctx.computeOnClient(c -> c.player.getEffect(MobEffects.JUMP_BOOST).getAmplifier()) == 700, "the player's game knows it too");
        check(server(s -> net.minecraft.world.effect.MobEffectInstance.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, player(s).getEffect(MobEffects.JUMP_BOOST)).flatMap(t -> net.minecraft.world.effect.MobEffectInstance.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, t)).getOrThrow().getAmplifier()) == 700, "and it's saved");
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

        doubleJump();
        otherVersions();
        together();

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

    private void doubleJump() {
        example("Double jump");
        command("fill -6 199 -6 6 199 6 stone");
        command("fill -6 200 -6 6 210 6 air");
        for (int lower : new int[]{0, 2}) {
            command("fill -6 198 -6 6 199 6 air");
            command("fill -6 " + (199 - lower) + " -6 6 " + (199 - lower) + " 6 stone");
            command("setblock 0 199 0 stone");
            command("tp @a 0.5 200 0.5 0 0");
            world.getServer().runOnServer(s -> player(s).setHealth(20));
            ctx.waitTicks(10);
            ctx.getInput().holdKey(o -> o.keyUp);
            ctx.getInput().holdKeyFor(o -> o.keyJump, 2);
            ctx.waitTicks(3);
            ctx.getInput().holdKeyFor(o -> o.keyJump, 2);
            double top = 0;
            for (int i = 0; i < 15; i++) {
                ctx.waitTick();
                top = Math.max(top, server(s -> player(s).getY()));
            }
            check(top > 202.5, "jumped twice, up to " + top);
            double far = server(s -> player(s).getZ());
            check(far > 1.5, "and kept moving, to " + far);
            ctx.getInput().releaseKey(o -> o.keyUp);
            ctx.waitTicks(40);
            check(server(s -> player(s).onGround() && Math.abs(player(s).getY() - 200 + lower) < 0.1), "landed " + lower + " lower at " + server(s -> player(s).position()));
            check(server(s -> player(s).getHealth()) == 20, "without getting hurt: " + server(s -> player(s).getHealth()));
            check(server(s -> player(s).getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.SAFE_FALL_DISTANCE)) == 3, "falling is normal again");
        }
        clear();
        command("fill -30 199 -6 30 199 6 stone");
        command("fill -30 200 -6 30 210 6 air");
        command("tp @a 0.5 200 0.5 0 0");
        ctx.waitTicks(5);
    }

    /** What changed in the game, or how it's saved. */
    private void otherVersions() {
        line(on("on_use_entity", "\"anyone\""), run("change_var", "\"clicks\"", "1"));
        command("summon cow 0.5 200 2.5 {NoAI:1b}");
        command("tp @a 0.5 200 0.5 0 20");
        ctx.waitTicks(5);
        ctx.getInput().pressKey(o -> o.keyUse);
        ctx.waitTicks(5);
        check(var("clicks") == 1, "On Mob Click, once: " + var("clicks"));
        clear();
        command("kill @e[type=cow]");

        line(on("on_sneak"), run("set_block", "\"chain[axis=x]\"", "0", "202", "4"), run("set_block", "\"iron_chain\"", "0", "202", "5"), run("give_item", "player()", "\"chain\"", "2"), run("give_item", "player()", "\"iron_chain\"", "3"));
        ctx.getInput().holdKeyFor(o -> o.keyShift, 5);
        ctx.waitTicks(5);
        check(server(s -> {
            var chains = List.of(s.overworld().getBlockState(new BlockPos(0, 202, 4)), s.overworld().getBlockState(new BlockPos(0, 202, 5)));
            return chains.stream().allMatch(b -> Characters.name(BuiltInRegistries.BLOCK, b.getBlock()).equals("iron_chain")) && !chains.get(0).equals(chains.get(1));
        }), "chains can have both names");
        check(server(s -> player(s).getInventory().countItem(s.overworld().getBlockState(new BlockPos(0, 202, 4)).getBlock().asItem())) == 5, "as items too");
        clear();
        command("fill 0 202 4 0 202 5 air");
        command("clear @a");

        // the way Minecraft 1.21.1 saved it
        check(server(s -> {
            var file = s.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("rulix/old_inventory.dat");
            try {
                var items = new CompoundTag();
                var sword = new CompoundTag();
                var with = new CompoundTag();
                var levels = new CompoundTag();
                var enchantments = new CompoundTag();
                levels.putInt("minecraft:sharpness", 4);
                enchantments.put("levels", levels);
                with.put("minecraft:enchantments", enchantments);
                with.putString("minecraft:custom_name", "\"Sting\"");
                sword.putString("id", "minecraft:diamond_sword");
                sword.putInt("count", 1);
                sword.put("components", with);
                items.put("0", sword);
                var chain = new CompoundTag();
                chain.putString("id", "minecraft:chain");
                chain.putInt("count", 3);
                items.put("1", chain);
                var root = new CompoundTag();
                root.putInt("DataVersion", 3955);
                root.put("items", items);
                root.put("equipment", new CompoundTag());
                root.put("players", new CompoundTag());
                NbtIo.writeCompressed(root, file);
                var read = (com.rulix.compat.PlayerItems) field(new Together(s, file), "shared");
                boolean good = read != null && read.items.get(0).getHoverName().getString().equals("Sting") && read.items.get(0).getEnchantments().size() == 1 && read.items.get(1).getCount() == 3
                        && Characters.name(BuiltInRegistries.ITEM, read.items.get(1).getItem()).equals("iron_chain");
                java.nio.file.Files.deleteIfExists(file);
                return good;
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
        }), "a shared inventory from an older version");
    }

    /** Someone without a game of their own, who also doesn't have the mod. */
    private static ServerPlayer second(MinecraftServer s, java.util.UUID id) {
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(new com.mojang.authlib.GameProfile(id, "Second"), false);
        ServerPlayer p = new ServerPlayer(s, s.overworld(), cookie.gameProfile(), cookie.clientInformation());
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        s.getPlayerList().placeNewPlayer(connection, p, cookie);
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        p.teleportTo(3.5, 200, 0.5);
        return p;
    }

    private static ServerPlayer second(MinecraftServer s) { return s.getPlayerList().getPlayers().stream().filter(p -> p.getName().getString().equals("Second")).findFirst().orElseThrow(); }

    private void together() {
        var apple = net.minecraft.world.item.Items.APPLE;
        var stick = net.minecraft.world.item.Items.STICK;
        var helmet = net.minecraft.world.item.Items.IRON_HELMET;
        var id = java.util.UUID.randomUUID();
        command("clear @a");
        world.getServer().runOnServer(s -> {
            second(s, id);
            player(s).getInventory().setItem(0, new net.minecraft.world.item.ItemStack(apple, 5));
            second(s).getInventory().setItem(0, new net.minecraft.world.item.ItemStack(stick, 3));
            second(s).setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(helmet));
        });
        ctx.waitTicks(3);

        example("Shared inventory");
        ctx.waitTicks(25);
        check(server(s -> player(s).getInventory().countItem(apple) == 5 && player(s).getInventory().countItem(stick) == 3 && second(s).getInventory().countItem(apple) == 5 && second(s).getInventory().countItem(stick) == 3), "both have the items of both");
        check(ctx.computeOnClient(c -> c.player.getInventory().countItem(stick)) == 3, "the player's game shows them");
        check(ctx.computeOnClient(c -> c.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).is(helmet)), "and the helmet");
        world.getServer().runOnServer(s -> second(s).getInventory().removeItem(0, 2));
        check(server(s -> player(s).getInventory().countItem(apple)) == 3, "what one uses is gone for both");
        // leaving and coming back must not bring back an old copy
        world.getServer().runOnServer(s -> s.getPlayerList().remove(second(s)));
        world.getServer().runOnServer(s -> player(s).getInventory().removeItem(0, 1));
        world.getServer().runOnServer(s -> second(s, id));
        ctx.waitTicks(3);
        check(server(s -> player(s).getInventory().countItem(apple) == 2 && second(s).getInventory().countItem(apple) == 2), "coming back doesn't copy items");
        world.getServer().runOnServer(s -> s.saveEverything(true, true, true));
        check(server(s -> java.nio.file.Files.exists(s.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("rulix/shared_inventory.dat"))), "it's saved");
        check(server(s -> {
            var again = new Together(s, s.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("rulix/shared_inventory.dat"));
            var items = ((com.rulix.compat.PlayerItems) field(again, "shared")).items;
            return items.get(0).getCount() == 2 && ((java.util.Set<?>) field(again, "members")).size() == 2;
        }), "and can be read again");
        // nothing hurts players until their game has loaded
        ctx.waitTicks(65);
        world.getServer().runOnServer(s -> Compat.kill(second(s)));
        ctx.waitTicks(2);
        check(server(s -> player(s).getInventory().isEmpty()), "if one dies, everything drops");
        world.getServer().runOnServer(s -> {
            s.getPlayerList().remove(second(s));
            second(s, java.util.UUID.randomUUID());
        });
        clear();
        ctx.waitTicks(65);
        world.getServer().runOnServer(s -> second(s).getInventory().setItem(5, new net.minecraft.world.item.ItemStack(stick)));
        check(server(s -> player(s).getInventory().getItem(5).isEmpty()), "it ends with the rule");
        command("kill @e[type=item]");

        example("Shared food");
        world.getServer().runOnServer(s -> {
            player(s).getFoodData().setFoodLevel(10);
            second(s).getFoodData().setFoodLevel(10);
        });
        ctx.waitTicks(25);
        world.getServer().runOnServer(s -> {
            player(s).getFoodData().eat(6, 0.5f);
            second(s).getFoodData().setFoodLevel(9);
        });
        ctx.waitTicks(3);
        check(server(s -> player(s).getFoodData().getFoodLevel() == 15 && second(s).getFoodData().getFoodLevel() == 15), "10 + 6 - 1 food for both: " + server(s -> player(s).getFoodData().getFoodLevel() + " and " + second(s).getFoodData().getFoodLevel()));
        clear();

        example("Shared pain");
        world.getServer().runOnServer(s -> {
            player(s).setHealth(20);
            second(s).setHealth(20);
        });
        ctx.waitTicks(65);
        world.getServer().runOnServer(s -> Compat.hurt(player(s), s.overworld().damageSources().generic(), 5));
        ctx.waitTicks(3);
        check(server(s -> player(s).getHealth() == 15 && second(s).getHealth() == 15), "the same pain: " + server(s -> player(s).getHealth() + " and " + second(s).getHealth()));
        clear();

        example("Must stay close to each other");
        world.getServer().runOnServer(s -> second(s).teleportTo(14.5, 200, 0.5));
        ctx.waitTicks(40);
        double apart = server(s -> (double) player(s).distanceTo(second(s)));
        // the other one doesn't really play and stays where they are, and how far this one slides depends on the delay
        check(apart < 9 && apart > 3, "the chain pulled them together, now " + apart);
        command("tp Second 7 200 0.5 90 0");
        command("tp @a[name=!Second] 0.5 200 0.5 -90 10");
        ctx.waitTicks(12);
        TestCompat.takeScreenshot(ctx, "rulix_52_chain");
        // walking away from the other one
        command("execute as @a[name=!Second] at @s run tp @s ~ ~ ~ 90 0");
        ctx.getInput().holdKeyFor(o -> o.keyUp, 60);
        double most = server(s -> (double) player(s).distanceTo(second(s)));
        check(most < 11, "it holds, now " + most);
        world.getServer().runOnServer(s -> second(s).teleportTo(300, 200, 0.5));
        ctx.waitTicks(5);
        check(server(s -> (double) player(s).distanceTo(second(s))) < 10, "much too far away teleports back");
        clear();
        world.getServer().runOnServer(s -> s.getPlayerList().remove(second(s)));
        world.getServer().runOnServer(s -> player(s).setHealth(20));
        command("tp @a 0.5 200 0.5 0 0");
        command("clear @a");
        ctx.waitTicks(5);
    }

    /** Pictures for the README. */
    private void pictures() {
        clear();
        world.getServer().runOnServer(s -> player(s).setHealth(20));
        for (String e : List.of("Lucky blocks", "Double jump", "Life steal", "Regeneration on spawn", "Second chance")) example(e);
        for (String shown : List.of("Regeneration on spawn", "Lucky blocks")) {
            ctx.runOnClient(c -> {
                TestCompat.clearToasts(c);
                RulesScreen screen = new RulesScreen(null);
                ClientCompat.open(screen);
                for (Rule r : com.rulix.client.RulixClient.rules()) if (r.name.equals(shown)) screen.show(r);
            });
            ctx.waitTicks(4);
            if (shown.startsWith("Lucky")) button("Fit");
            move(1, 1);
            ctx.waitTicks(3);
            TestCompat.takeScreenshot(ctx, "rulix_50_" + shown.split(" ")[0].toLowerCase());
        }
        button("Add");
        type("spawn");
        TestCompat.takeScreenshot(ctx, "rulix_51_add");
        ctx.runOnClient(c -> ClientCompat.open(null));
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
                    ClientCompat.open(new RulesScreen(null));
                });
                ctx.waitTicks(4);
                String name = "rulix_20_" + style.name().toLowerCase() + (dark ? "" : "_light");
                TestCompat.takeScreenshot(ctx, name);
                ctx.runOnClient(c -> ClientCompat.open(null));
            }
        }
        ctx.runOnClient(c -> Styles.set(Style.MINECRAFT, true));
        scale(4);
        ctx.runOnClient(c -> ClientCompat.open(new RulesScreen(null)));
        ctx.waitTicks(4);
        TestCompat.takeScreenshot(ctx, "rulix_21_scale4");
        button("Options");
        TestCompat.takeScreenshot(ctx, "rulix_22_options");
        ctx.runOnClient(c -> ClientCompat.open(null));
    }
}
