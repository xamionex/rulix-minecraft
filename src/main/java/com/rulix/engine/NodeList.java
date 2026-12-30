package com.rulix.engine;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** All nodes from nodes.json, and what every kind of node looks like. The game and the editor both use this. */
public final class NodeList {
    /** @param type decides what the editor offers, for example a list of all mobs */
    public record Port(String key, String label, String type, String byDefault) {}

    /** @param outputs names of values that a starter has, which are also variables in its rule */
    public record Info(String name, String title, String category, List<Port> params, List<String> outputs, boolean returns, String doc) {}

    /** What a node has on its sides. */
    public record Shape(String title, String category, String doc, boolean execIn, List<Port> inputs, List<Port> execOuts, List<Port> outputs) {
        public Port input(String key) {
            for (Port p : inputs) if (p.key.equals(key)) return p;
            return null;
        }

        public Port output(String key) {
            for (Port p : outputs) if (p.key.equals(key)) return p;
            return null;
        }

        public boolean hasExecOut(String key) { return execOuts.stream().anyMatch(p -> p.key.equals(key)); }
    }

    /** Kinds that don't come from nodes.json, in the order of the menu. */
    public static final List<String> STEPS = List.of("if", "wait", "repeat", "for_each", "while", "break", "continue", "let", "set", "change"), VALUES = List.of("value", "math", "not", "choose");
    public static final List<String> OPERATORS = List.of("+", "-", "*", "/", "%", "==", "!=", "<", "<=", ">", ">=", "and", "or");

    public static final NodeList ALL = load();

    public final Map<String, Info> events = new LinkedHashMap<>(), functions = new LinkedHashMap<>();

    public static Reader resource(String name) { return new InputStreamReader(Objects.requireNonNull(NodeList.class.getResourceAsStream("/rulix/" + name)), StandardCharsets.UTF_8); }

    private static NodeList load() {
        NodeList list = new NodeList();
        try (Reader in = resource("nodes.json")) {
            JsonObject root = JsonParser.parseReader(in).getAsJsonObject();
            for (JsonElement e : root.getAsJsonArray("events")) list.add(list.events, e.getAsJsonObject(), "Starters");
            for (var group : root.getAsJsonObject("functions").entrySet())
                for (JsonElement e : group.getValue().getAsJsonArray()) list.add(list.functions, e.getAsJsonObject(), group.getKey());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return list;
    }

    private void add(Map<String, Info> to, JsonObject o, String category) {
        List<Port> params = new ArrayList<>();
        if (o.has("params")) {
            for (JsonElement e : o.getAsJsonArray("params")) {
                JsonArray p = e.getAsJsonArray();
                params.add(new Port("arg" + params.size(), p.get(0).getAsString(), p.get(1).getAsString(), p.get(2).getAsString()));
            }
        }
        List<String> outputs = new ArrayList<>();
        if (o.has("outputs")) o.getAsJsonArray("outputs").forEach(e -> outputs.add(e.getAsString()));
        String name = o.get("name").getAsString();
        to.put(name, new Info(name, o.get("title").getAsString(), category, List.copyOf(params), List.copyOf(outputs), o.has("returns") && o.get("returns").getAsBoolean(), o.get("doc").getAsString()));
    }

    private static Port port(String key, String label, String type, String byDefault) { return new Port(key, label, type, byDefault); }

    private static final Port NEXT = port(Graph.EXEC_OUT, "", "exec", ""), VALUE = port("value", "value", "any", "0");

    /** @return null for nodes that this version doesn't know */
    public Shape shape(Node node, Script script) {
        List<Port> next = List.of(NEXT), none = List.of();
        switch (node.kind) {
            case Node.EVENT -> {
                Info i = events.get(node.function);
                return i == null ? null : new Shape(i.title, i.category, i.doc, false, i.params, next, i.outputs.stream().map(o -> port(o, o, "any", "")).toList());
            }
            case Node.CALL, Node.QUERY -> {
                Info i = functions.get(node.function);
                boolean query = node.is(Node.QUERY);
                return i == null || i.returns != query ? null : new Shape(i.title, i.category, i.doc, !query, i.params, query ? none : next, query ? List.of(port("value", "result", "any", "")) : none);
            }
            case Node.CALL_OWN, Node.QUERY_OWN -> {
                Script.Function f = script.functions.get(node.function);
                if (f == null) return null;
                List<Port> params = new ArrayList<>();
                for (String p : f.params) params.add(port("arg" + params.size(), p, "any", "0"));
                boolean query = node.is(Node.QUERY_OWN);
                return new Shape(f.name, "Own Functions", query ? "The value that this function returns." : "Runs this function.", !query, params, query ? none : next, query ? List.of(port("value", "result", "any", "")) : none);
            }
            case Node.ENTRY -> {
                for (Script.Function f : script.functions.values())
                    if (f.graph.nodes.get(node.id) == node) return new Shape("Function: " + f.name, "Own Functions", "The function starts here. Its values are also variables.", false, none, next, f.params.stream().map(p -> port(p, p, "any", "")).toList());
                return new Shape("Function", "Own Functions", "", false, none, next, none);
            }
            case "if" -> {
                List<Port> inputs = new ArrayList<>(), outs = new ArrayList<>();
                for (int i = 0; i < node.branches; i++) {
                    inputs.add(port("cond" + i, i == 0 ? "if" : "or if", "any", "true"));
                    outs.add(port("then" + i, "then", "exec", ""));
                }
                outs.add(port("else", "else", "exec", ""));
                outs.add(port(Graph.EXEC_OUT, "after", "exec", ""));
                return new Shape("If", "Steps", "Goes on with the first line that is true, or with else. After runs in any case once that is done.", true, inputs, outs, none);
            }
            case "wait" -> { return step("Wait", "Waits this many seconds before the next step.", List.of(port("seconds", "seconds", "number", "1")), next); }
            case "repeat" -> { return loop("Repeat", "Runs the steps at each this many times. The variable index counts from 0.", port("count", "times", "number", "3"), "index"); }
            case "while" -> { return loop("While", "Runs the steps at each as long as this is true. Endless loops need a Wait.", port("cond", "while", "any", "false"), null); }
            case "for_each" -> { return loop("For Each", "Runs the steps at each once for every entry of a list, which is in the variable.", port("list", "of", "list", "player_list()"), node.variable); }
            case "break" -> { return step("Stop Loop", "Leaves the loop that this is in.", none, none); }
            case "continue" -> { return step("Skip to Next", "Goes on with the next pass of the loop.", none, none); }
            case "return" -> { return step("Return", "Ends the function with this value.", List.of(VALUE), none); }
            case "let" -> { return step("New Variable", "Makes a variable that only exists in this run of the rule.", List.of(VALUE), next); }
            case "set" -> { return step("Set Variable", "Gives a variable of this run a new value.", List.of(VALUE), next); }
            case "change" -> { return step("Change Variable", "Adds to a variable of this run.", List.of(port("value", "by", "number", "1")), next); }
            case "value" -> { return value("Value", "Any value, to use it in several places.", List.of(VALUE)); }
            case "math" -> { return value("Math", "Calculates or compares two values.", List.of(port("left", "a", "any", "0"), port("right", "b", "any", "0"))); }
            case "not" -> { return value("Not", "True when the value is false.", List.of(port("value", "value", "any", "false"))); }
            case "choose" -> { return value("Choose", "One of two values.", List.of(port("cond", "if", "any", "true"), port("then", "then", "any", "1"), port("else", "else", "any", "0"))); }
            default -> { return null; }
        }
    }

    private static Shape step(String title, String doc, List<Port> inputs, List<Port> outs) { return new Shape(title, "Steps", doc, true, inputs, outs, List.of()); }

    private static Shape value(String title, String doc, List<Port> inputs) { return new Shape(title, "Values", doc, false, inputs, List.of(), List.of(port("value", "result", "any", ""))); }

    private static Shape loop(String title, String doc, Port input, String variable) {
        return new Shape(title, "Steps", doc, true, List.of(input), List.of(port("body", "each", "exec", ""), port(Graph.EXEC_OUT, "after", "exec", "")),
                variable == null || variable.isEmpty() ? List.of() : List.of(port(variable, variable, "any", "")));
    }

    /** Makes a node with all of its defaults. */
    public Node create(String id, String kind, String function, Script script) {
        Node node = new Node(id, kind, function);
        if (kind.equals("math") && function.isEmpty()) node.function = "+";
        if (kind.equals("for_each")) node.variable = "one";
        if (List.of("let", "set", "change").contains(kind)) node.variable = "count";
        Shape shape = shape(node, script);
        if (shape != null) shape.inputs.forEach(p -> node.inputs.put(p.key, p.byDefault));
        return node;
    }
}
