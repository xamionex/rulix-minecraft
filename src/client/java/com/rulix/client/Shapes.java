package com.rulix.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;
import org.jspecify.annotations.Nullable;

/** Curves and circles, which the game can't draw itself. Many of them are drawn at once. */
final class Shapes implements GuiElementRenderState {
    /** Points of a circle, which are drawn in pairs. */
    private static final int CORNERS = 16;

    private final Matrix3x2f pose;
    private final @Nullable ScreenRectangle scissor, bounds;
    /** Four corners with two positions each, and one color. */
    private final FloatArrayList corners = new FloatArrayList();
    private final IntArrayList colors = new IntArrayList();

    private Shapes(Matrix3x2f pose, @Nullable ScreenRectangle scissor, ScreenRectangle area) {
        this.pose = pose;
        this.scissor = scissor;
        this.bounds = scissor == null ? area : scissor.intersection(area);
    }

    /** @param area where all of them are, in pixels of the GUI */
    static Shapes start(GuiGraphicsExtractor ctx, ScreenRectangle area) {
        Shapes shapes = new Shapes(new Matrix3x2f(ctx.pose()), ctx.scissorStack.peek(), area);
        if (shapes.bounds != null) ctx.guiRenderState.addGuiElement(shapes);
        return shapes;
    }

    /** The corners have to go around against the clock, or nothing is drawn. */
    private void quad(float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3, int color) {
        for (float f : new float[]{x0, y0, x1, y1, x2, y2, x3, y3}) corners.add(f);
        colors.add(color);
    }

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

    @Override
    public void buildVertices(VertexConsumer vc) {
        for (int i = 0; i < corners.size(); i += 2) vc.addVertexWith2DPose(pose, corners.getFloat(i), corners.getFloat(i + 1)).setColor(colors.getInt(i / 8));
    }

    @Override public GuiPipeline pipeline() { return GuiPipeline.DEFAULT; }
    @Override public TextureSetup textureSetup() { return TextureSetup.noTexture(); }
    @Override public @Nullable ScreenRectangle scissorArea() { return scissor; }
    @Override public @Nullable ScreenRectangle bounds() { return bounds; }
}
