package com.rulix;

import java.util.Locale;

/** What the host can choose for a world. These aren't game rules, because Fabric turns away players without the mod when there are any new ones. */
public enum RuleOption {
    // players and servers with other versions go by the order, so new ones have to be last
    RULES_ON(1, 1),
    /** Which rules everyone else can make and change. */
    OTHERS_CAN_EDIT(0, 2);

    /** The values of OTHERS_CAN_EDIT. */
    public static final int NONE = 0, THEIR_OWN = 1, ALL = 2;

    public final int byDefault, max;

    RuleOption(int byDefault, int max) {
        this.byDefault = byDefault;
        this.max = max;
    }

    public int clamp(int value) { return Math.clamp(value, 0, max); }

    /** Used in commands, translations and the settings file. */
    public String id() { return name().toLowerCase(Locale.ROOT); }

    public static int[] defaults() {
        int[] values = new int[values().length];
        for (RuleOption o : values()) values[o.ordinal()] = o.byDefault;
        return values;
    }
}
