package com.rulix.engine;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A ready-made rule from examples.json. To keep that short, a step is [name, kind, what it is, inputs...] and a line is "from>to" or "from.port>to".
 * What it is can be a function, a variable or an operator. Steps without a kind are looked up in nodes.json.
 */
public record Example(String name, String group, String doc, Script script) {
    private static final float COLUMN = 185, ROW = 125;

    public static final List<Example> ALL = load();

    private static List<Example> load() {
        List<Example> out = new ArrayList<>();
        try (Reader in = NodeList.resource("examples.json")) {
            for (JsonElement e : JsonParser.parseReader(in).getAsJsonArray()) {
                JsonObject o = e.getAsJsonObject();
                out.add(new Example(o.get("name").getAsString(), o.get("group").getAsString(), o.get("doc").getAsString(), script(o)));
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return List.copyOf(out);
    }

    private static Script script(JsonObject o) {
        Script script = new Script();
        for (JsonElement e : o.getAsJsonArray("steps")) {
            JsonArray a = e.getAsJsonArray();
            String kind = a.get(1).getAsString(), what = a.get(2).getAsString();
            boolean variable = List.of("let", "set", "change", "for_each").contains(kind);
            Node node = NodeList.ALL.create(a.get(0).getAsString(), kind, variable || kind.equals("if") ? "" : what, script);
            if (variable) node.variable = what;
            if (kind.equals("if")) node.branches = a.size() - 3;
            List<NodeList.Port> inputs = NodeList.ALL.shape(node, script).inputs();
            for (int i = 3; i < a.size(); i++) node.inputs.put(inputs.get(i - 3).key(), a.get(i).getAsString());
            script.graph.add(node);
        }
        Map<String, Integer> column = new HashMap<>();
        Map<Integer, Integer> rows = new HashMap<>();
        for (JsonElement e : o.getAsJsonArray("lines")) {
            String[] ends = e.getAsString().split(">");
            String[] from = ends[0].split("\\.");
            script.graph.connect(new Graph.Link(from[0], from.length > 1 ? from[1] : Graph.EXEC_OUT, ends[1], Graph.EXEC_IN));
            column.merge(ends[1], column.getOrDefault(from[0], 0) + 1, Math::max);
        }
        for (Node node : script.graph.nodes.values()) {
            int c = column.getOrDefault(node.id, 0);
            node.x = c * COLUMN;
            node.y = (rows.merge(c, 1, Integer::sum) - 1) * ROW;
        }
        return script;
    }
}
