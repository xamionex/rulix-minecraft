package com.rulix.engine;

import java.util.*;

/** A rule that is ready to run, with all of its expressions read. */
public final class Program {
    /** One graph of it. */
    static final class Flow {
        /** What a line leads to or comes from. */
        record End(Step step, String port) {}

        final Map<String, Step> steps = new LinkedHashMap<>();
        private final Map<String, End> incoming = new HashMap<>();
        private final Map<String, List<Step>> outgoing = new HashMap<>();

        private static String key(String node, String port) { return node + "\n" + port; }

        End incoming(Step step, String port) { return incoming.get(key(step.node.id, port)); }

        List<Step> outgoing(Step step, String port) { return outgoing.getOrDefault(key(step.node.id, port), List.of()); }
    }

    /** A node with its expressions. */
    static final class Step {
        final Node node;
        final String path;
        final Map<String, Expr> inputs = new HashMap<>();
        final int params;

        Step(Node node, String path) {
            this.node = node;
            this.path = path;
            node.inputs.forEach((key, text) -> {
                try {
                    inputs.put(key, Expr.parse(text));
                } catch (RuleException e) {
                    // the validator has complained about it already, unless a line leads there
                }
            });
            int n = 0;
            while (node.inputs.containsKey("arg" + n)) n++;
            params = n;
        }
    }

    static final class Own {
        final Script.Function function;
        final Flow flow;
        final Step entry;

        Own(String id, Script.Function function) {
            this.function = function;
            this.flow = flow(id, function.graph);
            Node node = function.entry();
            this.entry = node == null ? null : flow.steps.get(node.id);
        }
    }

    final Rule rule;
    final String canonical;
    final Flow main;
    final Map<String, Own> functions = new HashMap<>();
    final Map<String, String> mistakes;
    /** Set when it did too much. Changing the rule or turning it on again clears this. */
    String stopped;

    Program(Rule rule) {
        this.rule = rule;
        this.canonical = rule.canonical();
        this.mistakes = Validator.check(rule.script);
        this.main = flow(null, rule.script.graph);
        rule.script.functions.forEach((id, f) -> functions.put(id, new Own(id, f)));
    }

    boolean runs() { return rule.enabled && mistakes.isEmpty() && stopped == null; }

    Own function(String key) {
        Own own = functions.get(key);
        if (own != null) return own;
        for (Own other : functions.values()) if (other.function.name.equals(key)) return other;
        return null;
    }

    private static Flow flow(String function, Graph graph) {
        Flow flow = new Flow();
        for (Node n : graph.nodes.values()) flow.steps.put(n.id, new Step(n, Script.path(function, n.id)));
        for (Graph.Link l : graph.links) {
            Step from = flow.steps.get(l.from()), to = flow.steps.get(l.to());
            if (l.toPort().equals(Graph.EXEC_IN)) flow.outgoing.computeIfAbsent(Flow.key(l.from(), l.fromPort()), k -> new ArrayList<>()).add(to);
            else flow.incoming.put(Flow.key(l.to(), l.toPort()), new Flow.End(from, l.fromPort()));
        }
        return flow;
    }
}
