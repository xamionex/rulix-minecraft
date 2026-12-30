package com.rulix.client;

import com.rulix.RuleOption;
import com.rulix.net.Payloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.server.permissions.Permissions;

/** The options that the host of this world chose. */
public final class ClientOptions {
    private static int[] values = RuleOption.defaults();
    private static int known;
    private static boolean editable, active;

    private ClientOptions() {}

    /** Does the server have the mod too? */
    public static boolean isActive() { return active; }

    public static int get(RuleOption option) { return values[option.ordinal()]; }

    public static boolean is(RuleOption option) { return get(option) != 0; }

    /** Servers with an older version don't know the newest options. */
    static boolean isKnown(RuleOption option) { return option.ordinal() < known; }

    /** Players can become operators after they joined, which the game itself keeps track of. */
    static boolean isHost() {
        var player = Minecraft.getInstance().player;
        return active && (editable || player != null && player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER));
    }

    static void accept(Payloads.Options options) {
        values = RuleOption.defaults();
        known = options.values().length;
        for (RuleOption o : RuleOption.values()) if (isKnown(o)) values[o.ordinal()] = o.clamp(options.values()[o.ordinal()]);
        editable = options.editable();
        active = true;
    }

    /** Shows it straight away, because the host may only hear about it once the game isn't paused any more. */
    static void change(RuleOption option, int value) {
        if (get(option) == value) return;
        values[option.ordinal()] = value;
        ClientPlayNetworking.send(new Payloads.SetOption(option, value));
    }

    static void reset() {
        values = RuleOption.defaults();
        known = 0;
        editable = false;
        active = false;
    }
}
