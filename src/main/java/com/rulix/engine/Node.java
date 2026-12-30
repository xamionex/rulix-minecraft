package com.rulix.engine;

import java.util.LinkedHashMap;
import java.util.Map;

/** One box of a rule. */
public final class Node {
    /** The kinds that come from nodes.json. */
    public static final String EVENT = "event", CALL = "call", QUERY = "query";
    /** Functions that the player made for one rule: running them, using them as a value, and where they start. */
    public static final String CALL_OWN = "call_own", QUERY_OWN = "query_own", ENTRY = "entry";
    public static final int MAX_BRANCHES = 12;

    public String id;
    public final String kind;
    /** The name of the starter or function, or what a math node does. */
    public String function = "";
    /** For the kinds that make or change a variable. */
    public String variable = "";
    /** Only for if. */
    public int branches = 1;
    public final Map<String, String> inputs = new LinkedHashMap<>();
    public float x, y;

    public Node(String id, String kind, String function) {
        this.id = id;
        this.kind = kind;
        this.function = function;
    }

    public boolean is(String kind) { return this.kind.equals(kind); }

    public Node copy(String id) {
        Node copy = new Node(id, kind, function);
        copy.variable = variable;
        copy.branches = branches;
        copy.inputs.putAll(inputs);
        copy.x = x;
        copy.y = y;
        return copy;
    }
}
