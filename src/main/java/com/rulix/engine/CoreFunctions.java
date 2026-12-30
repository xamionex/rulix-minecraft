package com.rulix.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Functions that have nothing to do with the game. */
final class CoreFunctions {
    static final int MAX_LIST = 10_000, MAX_TEXT = 4000;
    private static final double MAX_DAMAGE = 1e6;

    private CoreFunctions() {}

    static void register(Engine engine) {
        engine.handle("change_damage", (a, run) -> {
            run.event.needOpen("before_damage", "Before Damage");
            run.event.values.put("amount", Val.of(Math.clamp(a[0].finite(), 0, MAX_DAMAGE)));
            run.event.changed = true;
            return null;
        });
        engine.handle("cancel", (a, run) -> {
            run.event.needOpen("before_", "a Before node");
            run.event.cancelled = true;
            return null;
        });

        engine.handle("chance", (a, run) -> Val.of(engine.random.nextDouble() * 100 < a[0].number()));
        engine.handle("rand", (a, run) -> Val.of(a[0].number() + engine.random.nextDouble() * (a[1].number() - a[0].number())));
        engine.handle("rand_int", (a, run) -> {
            double low = Math.ceil(Math.min(a[0].finite(), a[1].finite())), high = Math.floor(Math.max(a[0].finite(), a[1].finite()));
            return Val.of(low + Math.floor(engine.random.nextDouble() * Math.max(1, high - low + 1)));
        });
        engine.handle("random_item", (a, run) -> {
            List<Val> list = a[0].list();
            if (list.isEmpty()) throw new RuleException("the list is empty");
            return list.get(engine.random.nextInt(list.size()));
        });
        engine.handle("shuffle", (a, run) -> {
            List<Val> list = new ArrayList<>(a[0].list());
            run.cost(list.size());
            Collections.shuffle(list, engine.random);
            return Val.of(list);
        });

        engine.handle("get_var", (a, run) -> engine.variables.getOrDefault(a[0].string(), a[1]));
        engine.handle("set_var", (a, run) -> store(engine, a[0].string(), a[1]));
        engine.handle("change_var", (a, run) -> store(engine, a[0].string(), Val.of(engine.variables.getOrDefault(a[0].string(), Val.of(0)).number() + a[1].number())));
        engine.handle("send_signal", (a, run) -> {
            Event event = new Event("signal").with("name", a[0]).with("value", a[1]);
            event.player = run.event.player;
            event.level = run.event.level;
            engine.fire(event);
            return null;
        });
        engine.handle("time", (a, run) -> Val.of(engine.now));

        engine.handle("abs", (a, run) -> Val.of(Math.abs(a[0].number())));
        engine.handle("round", (a, run) -> Val.of(Math.floor(a[0].number() + 0.5)));
        engine.handle("floor", (a, run) -> Val.of(Math.floor(a[0].number())));
        engine.handle("ceil", (a, run) -> Val.of(Math.ceil(a[0].number())));
        engine.handle("pow", (a, run) -> Val.of(Math.pow(a[0].number(), a[1].number())));
        engine.handle("sqrt", (a, run) -> Val.of(Math.sqrt(Math.max(0, a[0].number()))));
        engine.handle("clamp", (a, run) -> Val.of(Math.max(a[1].number(), Math.min(a[2].number(), a[0].number()))));
        engine.handle("min", (a, run) -> Val.of(Math.min(a[0].number(), a[1].number())));
        engine.handle("max", (a, run) -> Val.of(Math.max(a[0].number(), a[1].number())));
        engine.handle("sin", (a, run) -> Val.of(Math.sin(Math.toRadians(a[0].number()))));
        engine.handle("cos", (a, run) -> Val.of(Math.cos(Math.toRadians(a[0].number()))));
        engine.handle("dist", (a, run) -> {
            double x = a[3].number() - a[0].number(), y = a[4].number() - a[1].number(), z = a[5].number() - a[2].number();
            return Val.of(Math.sqrt(x * x + y * y + z * z));
        });

        engine.handle("list_len", (a, run) -> Val.of(a[0].list().size()));
        engine.handle("list_get", (a, run) -> {
            List<Val> list = a[0].list();
            double index = Math.floor(a[1].number());
            if (!(index >= 0 && index < list.size())) throw new RuleException("the list has no entry " + a[1].display());
            return list.get((int) index);
        });
        engine.handle("list_add", (a, run) -> {
            List<Val> list = new ArrayList<>(a[0].list());
            if (list.size() >= MAX_LIST) throw new RuleException("the list is full");
            run.cost(1 + list.size() / 10);
            list.add(a[1]);
            return Val.of(list);
        });
        engine.handle("list_remove", (a, run) -> {
            run.cost(1 + a[0].list().size() / 10);
            return Val.of(a[0].list().stream().filter(v -> !v.equals(a[1])).toList());
        });
        engine.handle("list_has", (a, run) -> Val.of(a[0].list().contains(a[1])));
        engine.handle("text", (a, run) -> Val.of(a[0].string()));
        engine.handle("text_has", (a, run) -> Val.of(a[0].string().toLowerCase(Locale.ROOT).contains(a[1].string().toLowerCase(Locale.ROOT))));
    }

    private static Val store(Engine engine, String name, Val value) {
        if (name.isBlank()) throw new RuleException("the variable needs a name");
        if (name.length() > 200 || value instanceof Val.Str s && s.value().length() > MAX_TEXT) throw new RuleException("the text is too long");
        if (engine.variables.size() >= MAX_LIST && !engine.variables.containsKey(name)) throw new RuleException("there are too many variables");
        engine.variables.put(name, value);
        return null;
    }
}
