package com.rulix.client;

import com.rulix.engine.Graph;
import com.rulix.engine.Node;
import com.rulix.engine.NodeList;
import com.rulix.engine.Script;
import net.minecraft.client.gui.Font;

import java.util.ArrayList;
import java.util.List;

/**
 * Where everything in a node is, relative to its top left corner.
 * @param shape null for nodes that this version doesn't know
 */
record NodeBox(Node node, NodeList.Shape shape, int height, List<Row> rows, List<Port> ports) {
    static final int WIDTH = 150, HEADER = 14, ROW = 13;

    enum Kind { INPUT, OUTPUT, VARIABLE, OPERATOR, BRANCHES }

    /**
     * @param port  only for inputs
     * @param field where its value starts, or 0 if it has none
     */
    record Row(Kind kind, int y, String label, NodeList.Port port, int field) {
        boolean isField(double x, double atY) { return field > 0 && x >= field && x < WIDTH - 7 && atY >= y && atY < y + ROW; }
    }

    /** Where a line can start or end. */
    record Port(String node, String key, boolean out, boolean exec, int x, int y) {
        /** Can there be a line between them? */
        boolean fits(Port other) { return out != other.out && exec == other.exec && !node.equals(other.node); }
    }

    static NodeBox of(Node node, Script script, Graph graph, Font font) {
        NodeList.Shape shape = NodeList.ALL.shape(node, script);
        List<Row> rows = new ArrayList<>();
        List<Port> ports = new ArrayList<>();
        if (shape == null) return new NodeBox(node, null, HEADER, rows, ports);
        int y = HEADER + 2;
        if (shape.execIn()) ports.add(new Port(node.id, Graph.EXEC_IN, false, true, 0, HEADER / 2));
        if (List.of("let", "set", "change", "for_each").contains(node.kind)) {
            rows.add(new Row(Kind.VARIABLE, y, "name", null, 34));
            y += ROW;
        }
        if (node.is("math")) {
            rows.add(new Row(Kind.OPERATOR, y, "does", null, 34));
            y += ROW;
        }
        boolean branches = node.is("if");
        for (int i = 0; i < shape.inputs().size(); i++) {
            NodeList.Port port = shape.inputs().get(i);
            boolean linked = graph.incoming(node.id, port.key()) != null;
            rows.add(new Row(Kind.INPUT, y, port.label(), port, linked ? 0 : 12 + Math.min(76, font.width(port.label()))));
            ports.add(new Port(node.id, port.key(), false, false, 0, y + ROW / 2));
            if (branches) ports.add(new Port(node.id, "then" + i, true, true, WIDTH, y + ROW / 2));
            y += ROW;
        }
        if (branches) {
            rows.add(new Row(Kind.BRANCHES, y, "", null, 0));
            y += ROW;
        }
        for (NodeList.Port port : shape.execOuts()) {
            if (port.label().isEmpty()) {
                ports.add(new Port(node.id, port.key(), true, true, WIDTH, HEADER / 2));
                continue;
            }
            if (branches && port.key().startsWith("then")) continue;
            rows.add(new Row(Kind.OUTPUT, y, port.label(), null, 0));
            ports.add(new Port(node.id, port.key(), true, true, WIDTH, y + ROW / 2));
            y += ROW;
        }
        for (NodeList.Port port : shape.outputs()) {
            rows.add(new Row(Kind.OUTPUT, y, port.label(), null, 0));
            ports.add(new Port(node.id, port.key(), true, false, WIDTH, y + ROW / 2));
            y += ROW;
        }
        return new NodeBox(node, shape, rows.isEmpty() ? HEADER : y + 2, rows, ports);
    }

    Port port(String key, boolean out) {
        for (Port p : ports) if (p.out == out && p.key.equals(key)) return p;
        return null;
    }

    String title() { return shape == null ? "Unknown: " + node.function : shape.title(); }
}
