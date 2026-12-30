package com.rulix.engine;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Everything a rule does: its nodes, and the functions that only this rule has. */
public final class Script {
    /** Nobody makes rules this big by hand, and they come over the network. */
    private static final int MAX_NODES = 600, MAX_LINKS = 3000, MAX_FUNCTIONS = 40, MAX_PARAMS = 12, MAX_NAME = 64;

    public static final class Function {
        public String name;
        public List<String> params = new ArrayList<>();
        public Graph graph = new Graph();

        public Function(String name) { this.name = name; }

        public Node entry() {
            for (Node n : graph.nodes.values()) if (n.is(Node.ENTRY)) return n;
            return null;
        }
    }

    public Graph graph = new Graph();
    public final Map<String, Function> functions = new LinkedHashMap<>();

    /** In expressions they are called by name, and in nodes by id. */
    public Function function(String key) {
        Function f = functions.get(key);
        if (f != null) return f;
        for (Function other : functions.values()) if (other.name.equals(key)) return other;
        return null;
    }

    /** Nodes in functions have the id of the function in front. */
    public static String path(String function, String node) { return function == null ? node : function + "/" + node; }

    // ------------------------------------------------------------------ json

    /** @param places false to leave out where the nodes are, so that two scripts are the same when they do the same */
    public JsonObject toJson(boolean places) {
        JsonObject out = new JsonObject();
        out.add("graph", write(graph, places));
        if (functions.isEmpty()) return out;
        JsonObject all = new JsonObject();
        functions.forEach((id, f) -> {
            JsonObject o = new JsonObject();
            o.addProperty("name", f.name);
            JsonArray params = new JsonArray();
            f.params.forEach(params::add);
            o.add("params", params);
            o.add("graph", write(f.graph, places));
            all.add(id, o);
        });
        out.add("functions", all);
        return out;
    }

    private static JsonObject write(Graph graph, boolean places) {
        JsonObject nodes = new JsonObject();
        for (Node n : graph.nodes.values()) {
            JsonObject o = new JsonObject();
            o.addProperty("kind", n.kind);
            if (!n.function.isEmpty()) o.addProperty("function", n.function);
            if (!n.variable.isEmpty()) o.addProperty("variable", n.variable);
            if (n.branches != 1) o.addProperty("branches", n.branches);
            if (!n.inputs.isEmpty()) {
                JsonObject inputs = new JsonObject();
                n.inputs.forEach(inputs::addProperty);
                o.add("inputs", inputs);
            }
            if (places) {
                JsonArray pos = new JsonArray();
                pos.add(Math.round(n.x));
                pos.add(Math.round(n.y));
                o.add("pos", pos);
            }
            nodes.add(n.id, o);
        }
        JsonArray links = new JsonArray();
        for (Graph.Link l : graph.links) {
            JsonArray o = new JsonArray();
            o.add(l.from());
            o.add(l.fromPort());
            o.add(l.to());
            o.add(l.toPort());
            links.add(o);
        }
        JsonObject out = new JsonObject();
        out.add("nodes", nodes);
        out.add("links", links);
        return out;
    }

    /** @throws RuntimeException if it's broken or too big */
    public static Script fromJson(JsonObject json) {
        Script script = new Script();
        script.graph = read(json.getAsJsonObject("graph"));
        if (json.has("functions")) {
            for (var e : json.getAsJsonObject("functions").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                Function f = new Function(name(o.get("name").getAsString()));
                for (JsonElement p : o.getAsJsonArray("params")) f.params.add(name(p.getAsString()));
                if (f.params.size() > MAX_PARAMS) throw new RuleException("a function has too many values");
                f.graph = read(o.getAsJsonObject("graph"));
                script.functions.put(name(e.getKey()), f);
            }
        }
        if (script.functions.size() > MAX_FUNCTIONS) throw new RuleException("the rule has too many functions");
        return script;
    }

    private static String name(String text) {
        if (text.length() > MAX_NAME || text.indexOf('\n') >= 0) throw new RuleException("a name is too long");
        return text;
    }

    private static String text(JsonObject o, String key) { return o.has(key) ? name(o.get(key).getAsString()) : ""; }

    private static Graph read(JsonObject json) {
        Graph graph = new Graph();
        for (var e : json.getAsJsonObject("nodes").entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            Node n = new Node(name(e.getKey()), text(o, "kind"), text(o, "function"));
            n.variable = text(o, "variable");
            if (o.has("branches")) n.branches = Math.clamp(o.get("branches").getAsInt(), 1, Node.MAX_BRANCHES);
            if (o.has("inputs")) {
                for (var input : o.getAsJsonObject("inputs").entrySet()) {
                    String value = input.getValue().getAsString();
                    if (value.length() > Expr.MAX_LENGTH || n.inputs.size() > 32) throw new RuleException("a node has too much in it");
                    n.inputs.put(name(input.getKey()), value);
                }
            }
            if (o.has("pos")) {
                n.x = Math.clamp(o.getAsJsonArray("pos").get(0).getAsFloat(), -1e6f, 1e6f);
                n.y = Math.clamp(o.getAsJsonArray("pos").get(1).getAsFloat(), -1e6f, 1e6f);
            }
            graph.add(n);
        }
        for (JsonElement e : json.getAsJsonArray("links")) {
            JsonArray l = e.getAsJsonArray();
            Graph.Link link = new Graph.Link(l.get(0).getAsString(), l.get(1).getAsString(), l.get(2).getAsString(), l.get(3).getAsString());
            if (graph.nodes.containsKey(link.from()) && graph.nodes.containsKey(link.to())) graph.links.add(link);
        }
        if (graph.nodes.size() > MAX_NODES || graph.links.size() > MAX_LINKS) throw new RuleException("the rule has too many nodes");
        return graph;
    }

    public Script copy() { return fromJson(toJson(true)); }
}
