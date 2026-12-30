package com.rulix.engine;

import java.util.*;

/**
 * Runs the rules of a world. It doesn't know anything about the game, which is behind Host and the functions.
 * Mistakes in rules end up in the reports and never get into the game.
 */
public final class Engine {
    public static final int MAX_STEPS_PER_TICK = 20_000, MAX_RUNS_PER_RULE = 256, MAX_STARTS_PER_SECOND = 3000, MAX_NESTING = 16;
    private static final double TICK = 0.05;

    public record Player(int number, String level) {}

    public interface Host {
        /** Does what happened fit the settings of a starter, for example only bosses? */
        boolean matches(Event event, Val[] settings);
        List<Player> players();
        void log(String rule, String message);
    }

    public interface Function { Val call(Val[] args, Run run); }

    /** @param ran paths of nodes with the id of their rule in front, and the same for errors with their message at the end */
    public record Report(List<String> ran, List<String> errors) {}

    private record Listener(Program program, Program.Step step) {}

    public final Random random = new Random();
    final Map<String, Val> variables = new HashMap<>();
    /** In seconds. Stands still while the game is paused. */
    double now;

    private final Host host;
    private final Map<String, Function> functions = new HashMap<>();
    private final Map<String, Program> programs = new LinkedHashMap<>();
    private final Map<String, List<Listener>> listeners = new HashMap<>();
    private List<Run> runs = new ArrayList<>();
    private final Map<String, Double> timers = new HashMap<>();
    private final Map<Program, Integer> steps = new HashMap<>(), starts = new HashMap<>();
    private final Set<Program> unstarted = new LinkedHashSet<>();
    private final Set<String> touched = new LinkedHashSet<>();
    private final Map<String, String> errors = new LinkedHashMap<>();
    /** The last message of every node, so that an error on every tick is only one line in the log. */
    private final Map<String, String> logged = new HashMap<>();
    private boolean enabled = true;
    private double startsReset;
    private int nesting;

    public Engine(Host host) {
        this.host = host;
        CoreFunctions.register(this);
    }

    public void handle(String name, Function function) {
        if (!NodeList.ALL.functions.containsKey(name) || functions.put(name, function) != null) throw new IllegalStateException(name + " is not in nodes.json or there twice");
    }

    /** Functions from nodes.json that don't do anything yet, which would be a mistake in the mod. */
    public List<String> missing() { return NodeList.ALL.functions.keySet().stream().filter(name -> !functions.containsKey(name)).toList(); }

    // ------------------------------------------------------------------ rules

    /** Adds or replaces a rule. If it still does the same, it just goes on. */
    public void put(Rule rule) {
        Program old = programs.get(rule.id);
        if (old != null && old.runs() && rule.enabled && old.canonical.equals(rule.canonical())) return;
        forget(rule.id);
        Program program = new Program(rule);
        programs.put(rule.id, program);
        if (program.runs()) unstarted.add(program);
        listen();
    }

    public void remove(String id) {
        forget(id);
        programs.remove(id);
        listen();
    }

    private void forget(String id) {
        Program old = programs.get(id);
        if (old == null) return;
        runs.removeIf(run -> run.program == old);
        unstarted.remove(old);
        timers.keySet().removeIf(key -> key.startsWith(id + "\n"));
        logged.keySet().removeIf(key -> key.startsWith(id + "\n"));
        errors.keySet().removeIf(key -> key.startsWith(id + "\n"));
    }

    private void listen() {
        listeners.clear();
        for (Program program : programs.values()) {
            if (!program.runs()) continue;
            for (Program.Step step : program.main.steps.values())
                if (step.node.is(Node.EVENT)) listeners.computeIfAbsent(step.node.function, k -> new ArrayList<>()).add(new Listener(program, step));
        }
    }

    public void setEnabled(boolean on) {
        if (enabled == on) return;
        enabled = on;
        runs.clear();
        timers.clear();
        if (!on) return;
        programs.values().stream().filter(Program::runs).forEach(unstarted::add);
    }

    /** Rules that did too much, and why. */
    public Map<String, String> stopped() {
        Map<String, String> out = new TreeMap<>();
        programs.forEach((id, p) -> { if (p.stopped != null) out.put(id, p.stopped); });
        return out;
    }

    // ------------------------------------------------------------------ starting

    public boolean listens(String event) { return enabled && listeners.containsKey(event); }

    /** Runs every rule that waits for this, up to its first Wait. Afterwards the event has what they changed. */
    public Event fire(Event event) {
        if (listens(event.name)) {
            nesting++;
            try {
                for (Listener l : List.copyOf(listeners.get(event.name))) startIfFits(l, event);
            } finally {
                nesting--;
            }
        }
        event.open = false;
        return event;
    }

    private void startIfFits(Listener l, Event event) {
        Val[] settings = settings(l, event);
        if (settings == null) return;
        boolean fits;
        try {
            fits = host.matches(event, settings);
        } catch (RuleException e) {
            report(l.program, l.step, e.getMessage());
            return;
        }
        if (fits) start(l, event);
    }

    /** @return null if they have a mistake */
    private Val[] settings(Listener l, Event event) {
        if (l.program.stopped != null) return null;
        try {
            return new Run(this, l.program, l.step, event).settings();
        } catch (RuleException e) {
            report(l.program, l.step, e.getMessage());
            return null;
        }
    }

    private void start(Listener l, Event event) {
        Program program = l.program;
        if (program.stopped != null) return;
        if (nesting > MAX_NESTING) {
            report(program, l.step, "rules started each other too often, so this start was skipped");
            return;
        }
        if (starts.merge(program, 1, Integer::sum) > MAX_STARTS_PER_SECOND) {
            stop(program, l.step, "it started more than " + MAX_STARTS_PER_SECOND + " times in a second");
            return;
        }
        if (runs.stream().filter(r -> r.program == program).count() >= MAX_RUNS_PER_RULE) {
            report(program, l.step, "it is running " + MAX_RUNS_PER_RULE + " times already, so this start was skipped");
            return;
        }
        Run run = new Run(this, program, l.step, event);
        run.start();
        advance(run);
    }

    private void advance(Run run) {
        nesting++;
        try {
            if (run.advance(now) && run.program.stopped == null && programs.get(run.program.rule.id) == run.program) runs.add(run);
        } catch (RuleException.Runaway e) {
            stop(run.program, run.current, e.getMessage());
        } catch (RuleException e) {
            report(run.program, run.current, e.getMessage());
        } catch (RuntimeException | StackOverflowError e) {
            report(run.program, run.current, "the game could not do this: " + e);
        } finally {
            nesting--;
        }
    }

    /** With the setting For each player, a starter without a player of its own starts once for everyone. */
    private void startForEach(Listener l, Event event, boolean forEach) {
        if (!forEach) start(l, event);
        else for (Player p : host.players()) start(l, event.forPlayer(p.number, p.level));
    }

    private static boolean last(Val[] settings) { return settings.length > 0 && settings[settings.length - 1].truthy(); }

    /** The Test button. All values of the starter are about this player. */
    public void test(String rule, String node, Event event) {
        Program program = programs.get(rule);
        if (program == null || !enabled || !program.runs()) return;
        Program.Step step = program.main.steps.get(node);
        if (step != null && step.node.is(Node.EVENT)) start(new Listener(program, step), event);
        event.open = false;
    }

    /** The name of the starter that a node is, or null. */
    public String starter(String rule, String node) {
        Program program = programs.get(rule);
        Program.Step step = program == null ? null : program.main.steps.get(node);
        return step != null && step.node.is(Node.EVENT) ? step.node.function : null;
    }

    /** On Start also counts for everyone who joins later. */
    public void joined(Player player) {
        if (!enabled) return;
        for (Listener l : List.copyOf(listeners.getOrDefault("rules_started", List.of()))) {
            Event event = new Event("rules_started");
            // then it starts for them anyway
            if (unstarted.contains(l.program)) continue;
            Val[] settings = settings(l, event);
            if (settings != null && last(settings)) start(l, event.forPlayer(player.number, player.level));
        }
    }

    // ------------------------------------------------------------------ time

    public void tick() {
        now += TICK;
        steps.clear();
        if (now >= startsReset) {
            starts.clear();
            startsReset = now + 1;
        }
        if (!enabled) return;
        List<Run> before = runs;
        runs = new ArrayList<>();
        List<Run> ready = new ArrayList<>();
        for (Run run : before) (run.wakeAt <= now + 1e-6 ? ready : runs).add(run);
        for (Run run : ready) if (run.program.stopped == null && programs.get(run.program.rule.id) == run.program) advance(run);

        List<Program> fresh = List.copyOf(unstarted);
        unstarted.clear();
        for (Listener l : List.copyOf(listeners.getOrDefault("rules_started", List.of()))) if (fresh.contains(l.program)) timed(l, "rules_started");
        for (Listener l : List.copyOf(listeners.getOrDefault("tick", List.of()))) timed(l, "tick");
        for (Listener l : List.copyOf(listeners.getOrDefault("every", List.of()))) every(l);
    }

    /** The time of the world went from one to the other, in ticks. */
    public void clock(long from, long to) {
        if (to <= from || !enabled) return;
        for (Listener l : List.copyOf(listeners.getOrDefault("on_time", List.of()))) {
            Event event = new Event("on_time");
            Val[] settings = settings(l, event);
            if (settings == null) continue;
            try {
                double at = settings[0].finite();
                if (Math.floor((to - at) / 24000) > Math.floor((from - at) / 24000)) startForEach(l, event, last(settings));
            } catch (RuleException e) {
                report(l.program, l.step, e.getMessage());
            }
        }
    }

    private void timed(Listener l, String name) {
        Event event = new Event(name);
        Val[] settings = settings(l, event);
        if (settings != null) startForEach(l, event, last(settings));
    }

    private void every(Listener l) {
        Event event = new Event("every");
        Val[] settings = settings(l, event);
        if (settings == null) return;
        double period;
        try {
            period = Math.max(TICK, settings[0].finite());
        } catch (RuleException e) {
            report(l.program, l.step, e.getMessage());
            return;
        }
        String key = l.program.rule.id + "\n" + l.step.path;
        double due = timers.computeIfAbsent(key, k -> now) + period;
        if (now + 1e-6 < due) return;
        // the next one is measured from when this one should have been, unless it's far behind
        timers.put(key, now - due > period ? now : due);
        startForEach(l, event, last(settings));
    }

    // ------------------------------------------------------------------ for runs

    Val invoke(Run run, String name, Val[] args, boolean needsValue) {
        NodeList.Info info = NodeList.ALL.functions.get(name);
        Function function = functions.get(name);
        if (info == null || function == null) throw new RuleException("this version of the mod does not have '" + name + "'");
        if (args.length != info.params().size()) throw new RuleException("'" + name + "' needs " + info.params().size() + " values, not " + args.length);
        Val value = function.call(args, run);
        if (run.event.changed) run.takeEventValues();
        if (value == null && needsValue) throw new RuleException("'" + name + "' has no value");
        return value;
    }

    void step(Program program, int count) {
        if (steps.merge(program, count, Integer::sum) > MAX_STEPS_PER_TICK) throw new RuleException.Runaway("it did too much at once. Endless loops need a Wait");
    }

    void touch(Program program, Program.Step step) { touched.add(program.rule.id + "\n" + step.path); }

    private void stop(Program program, Program.Step step, String reason) {
        program.stopped = reason;
        runs.removeIf(run -> run.program == program);
        report(program, step, "The rule was stopped: " + reason);
    }

    private void report(Program program, Program.Step step, String message) {
        String key = program.rule.id + "\n" + step.path;
        errors.put(key, message);
        if (!message.equals(logged.put(key, message))) host.log(program.rule.name, message);
    }

    /** What happened since the last time. */
    public Report takeReport() {
        Report report = new Report(List.copyOf(touched), errors.entrySet().stream().map(e -> e.getKey() + "\n" + e.getValue()).toList());
        touched.clear();
        errors.clear();
        return report;
    }
}
