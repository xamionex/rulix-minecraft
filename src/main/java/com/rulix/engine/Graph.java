package com.rulix.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Nodes and the lines between them. */
public final class Graph {
    public static final String EXEC_IN = "exec_in", EXEC_OUT = "exec_out";

    public record Link(String from, String fromPort, String to, String toPort) {}

    public final Map<String, Node> nodes = new LinkedHashMap<>();
    public final List<Link> links = new ArrayList<>();

    public String freeId() {
        int n = nodes.size() + 1;
        while (nodes.containsKey("n" + n)) n++;
        return "n" + n;
    }

    public Node add(Node node) {
        nodes.put(node.id, node);
        return node;
    }

    public void remove(String id) {
        nodes.remove(id);
        links.removeIf(l -> l.from.equals(id) || l.to.equals(id));
    }

    /** An input can only have one value, but a step can be reached from several places. */
    public void connect(Link link) {
        if (!link.toPort.equals(EXEC_IN)) links.removeIf(l -> l.to.equals(link.to) && l.toPort.equals(link.toPort));
        if (!links.contains(link)) links.add(link);
    }

    public Link incoming(String node, String port) {
        for (Link l : links) if (l.to.equals(node) && l.toPort.equals(port)) return l;
        return null;
    }
}
