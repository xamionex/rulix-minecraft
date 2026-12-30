package com.rulix.client;

import com.rulix.client.style.Styles;
import net.minecraft.client.gui.Font;

/** Colors of the editor that fit to every style. Text has the normal colors, which the style changes by itself. */
final class Look {
    private Look() {}

    static boolean isLight() { return Styles.isActive() && !Styles.isDark(); }

    /** @param part how much of b, from 0 to 1 */
    static int mix(int a, int b, float part) {
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) out |= Math.round((a >>> shift & 255) * (1 - part) + (b >>> shift & 255) * part) << shift;
        return out;
    }

    static int node() { return mix(Styles.solid(0xFF26262C), isLight() ? 0xFFFFFFFF : 0xFFAAB4CC, isLight() ? 0.6f : 0.1f); }

    static int field() { return isLight() ? mix(node(), 0xFF506080, 0.12f) : mix(node(), 0xFF000000, 0.5f); }

    /** What's under the mouse or chosen with the keys. */
    static int choice() { return isLight() ? 0x403070E0 : 0x50709CFF; }

    /** The top of a node, by what kind it is. */
    static int header(String category) {
        int color = switch (category) {
            case "Starters" -> 0xFF1E9AA6;
            case "Steps" -> 0xFF8A62D8;
            case "Values", "Math", "Random", "Lists and Text" -> 0xFF4CA050;
            case "Variables" -> 0xFFC28A2A;
            case "Own Functions" -> 0xFFC85A96;
            default -> 0xFF3F78D8;
        };
        return mix(node(), color, isLight() ? 0.4f : 0.55f);
    }

    static String cut(Font font, String text, int width) {
        if (font.width(text) <= width) return text;
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width("..."))) + "...";
    }
}
