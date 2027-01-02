package com.rulix.client;

import com.rulix.client.compat.Graphics;
import com.rulix.client.compat.Quads;
import net.minecraft.client.gui.navigation.ScreenRectangle;

/** Curves and circles, which the game can't draw itself. Many of them are drawn at once. */
final class Shapes {
    /** Points of a circle, which are drawn in pairs. */
    private static final int CORNERS = 16;

    private final Quads quads = new Quads();

    /** @param area where all of them are, in pixels of the GUI */
    void draw(Graphics ctx, ScreenRectangle area) { quads.draw(ctx.vanilla(), area); }

    private void quad(float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3, int color) { quads.add(x0, y0, color, x1, y1, color, x2, y2, color, x3, y3, color); }

    /** @param points x and y of each */
    void curve(float[] points, float thickness, int color) {
        for (int i = 0; i + 3 < points.length; i += 2) {
            float x0 = points[i], y0 = points[i + 1], x1 = points[i + 2], y1 = points[i + 3];
            float length = (float) Math.hypot(x1 - x0, y1 - y0);
            if (length < 0.001f) continue;
            float nx = -(y1 - y0) / length * thickness / 2, ny = (x1 - x0) / length * thickness / 2;
            quad(x0 - nx, y0 - ny, x0 + nx, y0 + ny, x1 + nx, y1 + ny, x1 - nx, y1 - ny, color);
        }
    }

    void circle(float x, float y, float radius, int color) {
        for (int i = 0; i < CORNERS; i += 2) {
            float[] at = new float[6];
            for (int j = 0; j < 3; j++) {
                double angle = 2 * Math.PI * (i + j) / CORNERS;
                at[2 * j] = x + radius * (float) Math.cos(angle);
                at[2 * j + 1] = y - radius * (float) Math.sin(angle);
            }
            quad(x, y, at[0], at[1], at[2], at[3], at[4], at[5], color);
        }
    }
}
