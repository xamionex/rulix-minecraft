package com.rulix.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.rulix.client.compat.ClientCompat;
import com.rulix.client.compat.Input;
import com.rulix.net.Payloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Tells the server about keys, but only about those that a rule of this world waits for. */
public final class KeyWatcher {
    private static final Set<String> DOWN = new HashSet<>();

    private KeyWatcher() {}

    /** The name of a key that is the same in every language, for example left shift. */
    static String name(InputConstants.Key key) { return key.getName().replace("key.keyboard.", "").replace('.', ' '); }

    public static void onKey(int action, KeyEvent event) {
        String key = name(Input.key(event));
        if (action == InputConstants.RELEASE) {
            DOWN.remove(key);
            return;
        }
        // held keys come in again and again
        if (!DOWN.add(key)) return;
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || ClientCompat.screen() != null || !ClientOptions.isActive()) return;
        for (String wanted : ClientRules.keys()) {
            List<String> parts = List.of(wanted.split("\\+"));
            if (parts.contains(key) && DOWN.containsAll(parts)) ClientPlayNetworking.send(new Payloads.KeyPressed(wanted));
        }
    }

    /** A key that is released while another window has the focus never says so. */
    static void tick(Minecraft client) {
        if (!client.isWindowActive()) DOWN.clear();
    }
}
