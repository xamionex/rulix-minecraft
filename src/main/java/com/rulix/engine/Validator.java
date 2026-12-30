package com.rulix.engine;

import java.util.*;

/** Finds mistakes before a rule runs. Rules with any of them stay off. */
public final class Validator {
    private static final Set<String> COMMAND = Set.of("run_command");

    private final NodeList list = NodeList.ALL;
    private final Script script;
    private final Set<String> variables = new HashSet<>();
    private final Map<String, String> errors = new LinkedHashMap<>();

    private Validator(Script script) { this.script = script; }

    /** @return what's wrong, by the path of the node */
    public static Map<String, String> check(Script script) {
        Validator v = new Validator(script);
        v.names(script.graph);
        script.functions.values().forEach(f -> {
            v.variables.addAll(f.params);
            v.names(f.graph);
        });
        v.graph(null, script.graph);
        script.functions.forEach((id, f) -> v.graph(id, f.graph));
        return v.errors;
    }

    /** Commands can do far more than other nodes, so only the host and operators can put them in rules. */
    public static boolean usesCommands(Script script) {
        List<Graph> graphs = new ArrayList<>(List.of(script.graph));
        script.functions.values().forEach(f -> graphs.add(f.graph));
        boolean[] found = {false};
        for (Graph graph : graphs) {
            for (Node node : graph.nodes.values()) {
                if (COMMAND.contains(node.function)) return true;
                for (String input : node.inputs.values()) {
                    try {
                        Expr.parse(input).visit(e -> found[0] |= e instanceof Expr.Call c && COMMAND.contains(c.name()));
                    } catch (RuleException ignored) {
                        // can't run either
                    }
                }
            }
        }
        return found[0];
    }

    /** All names that exist anywhere in the rule. Whether they exist at the right time only shows when it runs. */
    public static Set<String> variables(Script script) {
        Validator v = new Validator(script);
        v.names(script.graph);
        script.functions.values().forEach(f -> {
            v.variables.addAll(f.params);
            v.names(f.graph);
        });
        return v.variables;
    }

    /** @return what's wrong with one expression of this rule, or null */
    public static String problem(String expression, Script script) {
        Validator v = new Validator(script);
        v.variables.addAll(variables(script));
        try {
            Expr.parse(expression).visit(v::expression);
            return null;
        } catch (RuleException e) {
            return e.getMessage();
        }
    }

    private void names(Graph graph) {
        for (Node node : graph.nodes.values()) {
            if (node.is(Node.EVENT) && list.events.containsKey(node.function)) variables.addAll(list.events.get(node.function).outputs());
            if (node.is("let") || node.is("for_each")) variables.add(node.variable);
            if (node.is("repeat")) variables.add("index");
        }
    }

    private void graph(String function, Graph graph) {
        for (Node node : graph.nodes.values()) {
            String path = Script.path(function, node.id);
            NodeList.Shape shape = list.shape(node, script);
            if (shape == null) {
                errors.put(path, "this version of the mod does not have '" + node.function + "'");
                continue;
            }
            if (node.is(Node.EVENT) && function != null) errors.put(path, "functions can't have starters");
            if (node.is("return") && function == null) errors.put(path, "this only works in a function");
            if (node.is("math") && !NodeList.OPERATORS.contains(node.function)) errors.put(path, "unknown operator");
            if (List.of("let", "set", "change", "for_each").contains(node.kind) && !node.variable.matches("[\\p{L}_][\\p{L}\\p{N}_]*")) errors.put(path, "the variable needs a name with only letters, numbers and _");
            else if ((node.is("set") || node.is("change")) && !variables.contains(node.variable)) errors.put(path, "unknown variable '" + node.variable + "'");
            for (NodeList.Port port : shape.inputs()) {
                if (graph.incoming(node.id, port.key()) != null) continue;
                try {
                    Expr.parse(node.inputs.getOrDefault(port.key(), "")).visit(this::expression);
                } catch (RuleException e) {
                    errors.putIfAbsent(path, port.label() + ": " + e.getMessage());
                }
            }
        }
    }

    private void expression(Expr e) {
        if (e instanceof Expr.Name(String name) && !variables.contains(name)) throw new RuleException("unknown variable '" + name + "'. Texts need quotes");
        if (!(e instanceof Expr.Call(String name, List<Expr> args))) return;
        Script.Function own = script.function(name);
        NodeList.Info info = list.functions.get(name);
        if (own == null && info == null) throw new RuleException("unknown function '" + name + "'");
        if (own == null && !info.returns()) throw new RuleException("'" + name + "' has no value");
        int params = own != null ? own.params.size() : info.params().size();
        if (args.size() != params) throw new RuleException("'" + name + "' needs " + params + " values, not " + args.size());
    }
}
