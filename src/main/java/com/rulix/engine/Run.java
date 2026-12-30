package com.rulix.engine;

import com.rulix.engine.Program.Flow;
import com.rulix.engine.Program.Own;
import com.rulix.engine.Program.Step;

import java.util.*;

/**
 * One time that a rule runs, from its starter to the end of the last step.
 * Steps are on a stack of their own, so a Wait anywhere pauses the run while the game goes on.
 */
public final class Run {
    private static final int MAX_CALLS = 48, MAX_VALUES = 150;

    private enum Leave { NOTHING, BREAK, CONTINUE, RETURN }

    /** Something with several parts that run one after the other. */
    private interface Frame {
        /** @return the next part, or WAIT, or null when it's done */
        Frame next();
    }

    private static final Frame WAIT = () -> null;

    public final Event event;
    final Program program;
    final Engine engine;
    double wakeAt;
    /** Where an error belongs. */
    Step current;

    private final Deque<Frame> stack = new ArrayDeque<>();
    private final List<Map<String, Val>> scopes = new ArrayList<>();
    private Leave leave = Leave.NOTHING;
    private Val returned;
    private double seconds;
    private int calls, valueDepth;

    Run(Engine engine, Program program, Step start, Event event) {
        this.engine = engine;
        this.program = program;
        this.event = event;
        this.current = start;
        scopes.add(new HashMap<>(event.values));
    }

    void start() {
        engine.touch(program, current);
        stack.push(new Lines(program.main, current, Graph.EXEC_OUT));
    }

    /** @return false when it's over */
    boolean advance(double now) {
        if (!work(stack)) return false;
        wakeAt = now + Math.max(0, seconds);
        return true;
    }

    private static boolean work(Deque<Frame> stack) {
        while (!stack.isEmpty()) {
            Frame next = stack.peek().next();
            if (next == WAIT) return true;
            if (next == null) stack.pop();
            else stack.push(next);
        }
        return false;
    }

    /** What the player chose on a starter, which is read before it starts anything. */
    Val[] settings() {
        Val[] values = new Val[current.params];
        for (int i = 0; i < values.length; i++) values[i] = eval(current.inputs.get("arg" + i));
        return values;
    }

    // ------------------------------------------------------------------ variables

    private Map<String, Val> scope() { return scopes.getLast(); }

    private Val lookup(String name) {
        for (int i = scopes.size() - 1; i >= 0; i--) {
            Val value = scopes.get(i).get(name);
            if (value != null) return value;
        }
        throw new RuleException("the variable '" + name + "' doesn't exist here");
    }

    private void assign(String name, Val value) {
        for (int i = scopes.size() - 1; i >= 0; i--) {
            if (scopes.get(i).replace(name, value) != null) return;
        }
        throw new RuleException("the variable '" + name + "' doesn't exist here");
    }

    private Map<String, Val> scopeWith(String name, Val value) {
        Map<String, Val> scope = new HashMap<>();
        if (name != null) scope.put(name, value);
        return scope;
    }

    // ------------------------------------------------------------------ steps

    /** Everything that a port leads to, one after the other. */
    private final class Lines implements Frame {
        private final Flow flow;
        private final List<Step> targets;
        private int at;

        Lines(Flow flow, Step from, String port) {
            this.flow = flow;
            this.targets = flow.outgoing(from, port);
        }

        @Override
        public Frame next() { return at == targets.size() || leave != Leave.NOTHING ? null : new Doing(flow, targets.get(at++)); }
    }

    /** One step, and then everything after it. */
    private final class Doing implements Frame {
        private enum At { START, IN_CALL, IN_BRANCH, NEXT_PASS, IN_PASS, OUT, END }

        private final Flow flow;
        private final Step step;
        private At at = At.START;
        private Iterator<Val> passes;
        private String loopVariable;

        Doing(Flow flow, Step step) {
            this.flow = flow;
            this.step = step;
        }

        private Frame then(At next, Frame frame) {
            at = next;
            return frame;
        }

        @Override
        public Frame next() {
            while (true) {
                switch (at) {
                    case START -> {
                        Frame frame = begin();
                        if (frame != null) return frame;
                    }
                    case IN_CALL -> {
                        finishCall();
                        at = At.OUT;
                    }
                    case IN_BRANCH -> at = leave == Leave.NOTHING ? At.OUT : At.END;
                    case NEXT_PASS -> {
                        engine.step(program, 1);
                        current = step;
                        boolean more = passes != null ? passes.hasNext() : input(flow, step, "cond").truthy();
                        if (!more) {
                            at = At.OUT;
                            continue;
                        }
                        scopes.add(scopeWith(loopVariable, passes == null ? null : passes.next()));
                        return then(At.IN_PASS, new Lines(flow, step, "body"));
                    }
                    case IN_PASS -> {
                        scopes.removeLast();
                        at = leave == Leave.RETURN ? At.END : leave == Leave.BREAK ? At.OUT : At.NEXT_PASS;
                        if (leave != Leave.RETURN) leave = Leave.NOTHING;
                    }
                    case OUT -> { return then(At.END, new Lines(flow, step, Graph.EXEC_OUT)); }
                    case END -> { return null; }
                }
            }
        }

        /** @return null to go on with what at says now */
        private Frame begin() {
            enter(step);
            Node node = step.node;
            at = At.OUT;
            switch (node.kind) {
                case Node.CALL -> {
                    Val[] args = args(flow, step);
                    current = step;
                    engine.invoke(Run.this, node.function, args, false);
                }
                case Node.CALL_OWN -> {
                    Own own = prepareCall(node.function, args(flow, step));
                    return then(At.IN_CALL, new Lines(own.flow, own.entry, Graph.EXEC_OUT));
                }
                case "let" -> scope().put(node.variable, input(flow, step, "value"));
                case "set" -> assign(node.variable, input(flow, step, "value"));
                case "change" -> {
                    double by = input(flow, step, "value").number();
                    assign(node.variable, Val.of(lookup(node.variable).number() + by));
                }
                case "if" -> {
                    String port = "else";
                    for (int i = 0; i < node.branches && port.equals("else"); i++) if (input(flow, step, "cond" + i).truthy()) port = "then" + i;
                    return then(At.IN_BRANCH, new Lines(flow, step, port));
                }
                case "repeat" -> {
                    double count = Math.floor(input(flow, step, "count").number());
                    passes = new Iterator<>() {
                        private double index;
                        @Override public boolean hasNext() { return index < count; }
                        @Override public Val next() { return Val.of(index++); }
                    };
                    loopVariable = "index";
                    at = At.NEXT_PASS;
                }
                case "for_each" -> {
                    passes = input(flow, step, "list").list().iterator();
                    loopVariable = node.variable;
                    at = At.NEXT_PASS;
                }
                case "while" -> at = At.NEXT_PASS;
                case "wait" -> {
                    seconds = input(flow, step, "seconds").finite();
                    return WAIT;
                }
                case "break", "continue" -> {
                    leave = node.is("break") ? Leave.BREAK : Leave.CONTINUE;
                    at = At.END;
                }
                case "return" -> {
                    returned = input(flow, step, "value");
                    leave = Leave.RETURN;
                    at = At.END;
                }
                default -> throw new RuleException("this can't be used as a step");
            }
            return null;
        }
    }

    private void enter(Step step) {
        engine.step(program, 1);
        current = step;
        engine.touch(program, step);
    }

    // ------------------------------------------------------------------ functions of the rule

    private Own prepareCall(String key, Val[] args) {
        Own own = program.function(key);
        if (own == null || own.entry == null) throw new RuleException("this function doesn't exist any more");
        List<String> params = own.function.params;
        if (args.length < params.size()) throw new RuleException("'" + own.function.name + "' needs " + params.size() + " values, not " + args.length);
        if (calls >= MAX_CALLS) throw new RuleException("'" + own.function.name + "' runs itself too often");
        Map<String, Val> scope = new HashMap<>();
        for (int i = 0; i < params.size(); i++) scope.put(params.get(i), args[i]);
        scopes.add(scope);
        calls++;
        returned = null;
        return own;
    }

    private Val finishCall() {
        scopes.removeLast();
        calls--;
        leave = Leave.NOTHING;
        Val value = returned;
        returned = null;
        return value;
    }

    /** The answer is needed right away, so it can't wait. */
    private Val callForValue(String key, Val[] args) {
        Own own = prepareCall(key, args);
        engine.touch(program, own.entry);
        Deque<Frame> inner = new ArrayDeque<>();
        inner.push(new Lines(own.flow, own.entry, Graph.EXEC_OUT));
        if (work(inner)) throw new RuleException("'" + own.function.name + "' is used as a value, so it can't have a Wait");
        Val value = finishCall();
        if (value == null) throw new RuleException("'" + own.function.name + "' did not return anything");
        return value;
    }

    // ------------------------------------------------------------------ values

    private Val[] args(Flow flow, Step step) {
        Val[] args = new Val[step.params];
        for (int i = 0; i < args.length; i++) args[i] = input(flow, step, "arg" + i);
        return args;
    }

    private Val input(Flow flow, Step step, String port) {
        Flow.End from = flow.incoming(step, port);
        if (from == null) {
            Expr e = step.inputs.get(port);
            if (e == null) throw new RuleException("'" + port + "' is empty");
            return eval(e);
        }
        if (++valueDepth > MAX_VALUES) throw new RuleException("these values go around in a circle");
        Step caller = current;
        enter(from.step());
        Val value = output(flow, from.step(), from.port());
        current = caller;
        valueDepth--;
        return value;
    }

    private Val output(Flow flow, Step step, String port) {
        Node node = step.node;
        return switch (node.kind) {
            case Node.EVENT -> {
                // with what other rules changed in the meantime
                Val value = event.values.get(port);
                if (value == null) throw new RuleException("this starter has no '" + port + "'");
                yield value;
            }
            case Node.ENTRY, "for_each", "repeat" -> lookup(port);
            case Node.QUERY -> {
                Val[] args = args(flow, step);
                current = step;
                yield engine.invoke(this, node.function, args, true);
            }
            case Node.QUERY_OWN -> callForValue(node.function, args(flow, step));
            case "value" -> input(flow, step, "value");
            case "not" -> Val.of(!input(flow, step, "value").truthy());
            case "choose" -> input(flow, step, input(flow, step, "cond").truthy() ? "then" : "else");
            case "math" -> switch (node.function) {
                case "and" -> Val.of(input(flow, step, "left").truthy() && input(flow, step, "right").truthy());
                case "or" -> Val.of(input(flow, step, "left").truthy() || input(flow, step, "right").truthy());
                default -> binary(node.function, input(flow, step, "left"), input(flow, step, "right"));
            };
            default -> throw new RuleException("this has no value");
        };
    }

    private Val eval(Expr e) {
        engine.step(program, 1);
        return switch (e) {
            case Expr.Literal l -> l.value();
            case Expr.Name n -> lookup(n.name());
            case Expr.ListOf l -> Val.of(l.items().stream().map(this::eval).toList());
            case Expr.Unary u -> u.op().equals("not") ? Val.of(!eval(u.of()).truthy()) : Val.of(-eval(u.of()).number());
            case Expr.Binary b -> switch (b.op()) {
                case "and" -> Val.of(eval(b.left()).truthy() && eval(b.right()).truthy());
                case "or" -> Val.of(eval(b.left()).truthy() || eval(b.right()).truthy());
                default -> binary(b.op(), eval(b.left()), eval(b.right()));
            };
            case Expr.Choose c -> eval(eval(c.condition()).truthy() ? c.yes() : c.no());
            case Expr.Call c -> {
                Val[] args = c.args().stream().map(this::eval).toArray(Val[]::new);
                yield program.function(c.name()) != null ? callForValue(c.name(), args) : engine.invoke(this, c.name(), args, true);
            }
        };
    }

    private static Val binary(String op, Val left, Val right) {
        if (op.equals("==")) return Val.of(left.equals(right));
        if (op.equals("!=")) return Val.of(!left.equals(right));
        // for messages like "Kills: " + count
        if (op.equals("+") && (left instanceof Val.Str || right instanceof Val.Str)) {
            String text = left.string() + right.string();
            if (text.length() > CoreFunctions.MAX_TEXT) throw new RuleException("the text is too long");
            return Val.of(text);
        }
        double a = left.number(), b = right.number();
        if (b == 0 && (op.equals("/") || op.equals("%"))) throw new RuleException("can't divide by zero");
        return switch (op) {
            case "+" -> Val.of(a + b);
            case "-" -> Val.of(a - b);
            case "*" -> Val.of(a * b);
            case "/" -> Val.of(a / b);
            case "%" -> Val.of(a % b);
            case "<" -> Val.of(a < b);
            case "<=" -> Val.of(a <= b);
            case ">" -> Val.of(a > b);
            case ">=" -> Val.of(a >= b);
            default -> throw new RuleException("unknown operator '" + op + "'");
        };
    }

    // ------------------------------------------------------------------ for functions of the game

    /** Some things take the game longer than others. */
    public void cost(int steps) { engine.step(program, steps); }

    /** Reads the values again after one of them changed. */
    void takeEventValues() {
        scopes.getFirst().putAll(event.values);
        event.changed = false;
    }
}
