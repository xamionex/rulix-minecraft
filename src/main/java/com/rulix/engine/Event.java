package com.rulix.engine;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** What started a run. */
public final class Event {
    public final String name;
    /** The outputs of the starter, which are variables too. */
    public final Map<String, Val> values = new LinkedHashMap<>();
    /** Only for checking the settings of a starter, not for rules. */
    public final Map<String, Double> hidden = new HashMap<>();
    /** The number of the player this is about, or -1. */
    public int player = -1;
    /** The dimension it happened in. */
    public String level = "";
    /** True while the game still waits for the rules, so that they can change what happens. */
    boolean open = true;
    public boolean cancelled;
    /** A rule just changed one of the values, so its variables have to follow. */
    boolean changed;

    public Event(String name) { this.name = name; }

    public Event with(String key, Val value) {
        values.put(key, value);
        return this;
    }

    public Event with(String key, double value) { return with(key, Val.of(value)); }

    public Event with(String key, String value) { return with(key, Val.of(value)); }

    void needOpen(String starter, String title) {
        if (!name.startsWith(starter)) throw new RuleException("this only works in a rule that starts with " + title);
        if (!open) throw new RuleException("it is too late for this. Use it before the first Wait");
    }

    Event forPlayer(int player, String level) {
        Event copy = new Event(name);
        copy.values.putAll(values);
        copy.hidden.putAll(hidden);
        copy.player = player;
        copy.level = level;
        return copy;
    }
}
