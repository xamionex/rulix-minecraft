package com.rulix.client;

import com.rulix.client.style.Styles;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A list to choose from, on top of the screen. Long ones can be searched. */
final class Popup {
    private static final int ROW = 12, MARGIN = 4, SEARCH = 16, MIN_FOR_SEARCH = 9;

    /**
     * @param group only shows where a new one starts
     * @param hint  also found by the search, and shown next to the label if it's short
     * @param doc   shown for the one under the mouse, or empty
     */
    record Entry(String group, String label, String hint, String doc, Runnable action) {
        Entry(String label, Runnable action) { this("", label, "", "", action); }
    }

    /** Either a group or an entry. */
    private record Row(String group, Entry entry) {}

    private final Font font;
    private final List<Entry> entries;
    private final List<Row> rows = new ArrayList<>();
    final EditBox search;
    private final int x, y, width, height, visible;
    private int scroll, chosen = -1;
    private double lastX = -1, lastY = -1;
    private boolean dragging;

    Popup(Font font, List<Entry> entries, double atX, double atY, int screenWidth, int screenHeight) {
        this.font = font;
        this.entries = entries;
        boolean withSearch = entries.size() >= MIN_FOR_SEARCH;
        int wide = withSearch ? 130 : 60;
        for (Entry e : entries) wide = Math.max(wide, font.width(e.label) + (e.hint.isEmpty() ? 0 : 8 + font.width(e.hint)));
        filter("");
        width = Math.min(Math.min(wide, 210) + 2 * MARGIN + 6, screenWidth - 8);
        int top = withSearch ? SEARCH + 2 : 0;
        visible = Math.max(1, Math.min(rows.size(), (Math.min(screenHeight - 16, 200) - 2 * MARGIN - top) / ROW));
        height = visible * ROW + 2 * MARGIN + top;
        x = (int) Math.clamp(atX, 4, Math.max(4, screenWidth - width - 4));
        y = (int) Math.clamp(atY, 4, Math.max(4, screenHeight - height - 4));
        search = withSearch ? new EditBox(font, x + MARGIN, y + MARGIN, width - 2 * MARGIN, SEARCH, Component.translatable("rulix.search")) : null;
        if (search == null) return;
        search.setHint(Component.translatable("rulix.search"));
        search.setResponder(this::filter);
    }

    private void filter(String text) {
        String wanted = text.strip().toLowerCase(Locale.ROOT);
        rows.clear();
        scroll = 0;
        if (wanted.isEmpty()) {
            String group = "";
            for (Entry e : entries) {
                if (!e.group.equals(group) && !e.group.isEmpty()) rows.add(new Row(e.group, null));
                group = e.group;
                rows.add(new Row(null, e));
            }
            chosen = -1;
            return;
        }
        // the best ones first
        List<List<Row>> found = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        for (Entry e : entries) {
            String label = e.label.toLowerCase(Locale.ROOT);
            int at = label.startsWith(wanted) ? 0 : label.contains(wanted) || e.hint.toLowerCase(Locale.ROOT).contains(wanted) ? 1 : (e.doc + " " + e.group).toLowerCase(Locale.ROOT).contains(wanted) ? 2 : -1;
            if (at >= 0) found.get(at).add(new Row(null, e));
        }
        found.forEach(rows::addAll);
        chosen = rows.isEmpty() ? -1 : 0;
    }

    private int listTop() { return y + MARGIN + (search == null ? 0 : SEARCH + 2); }

    private void scrollTo(int to) { scroll = Math.clamp(to, 0, Math.max(0, rows.size() - visible)); }

    boolean isInside(double mx, double my) { return mx >= x && mx < x + width && my >= y && my < y + height; }

    private int rowAt(double mx, double my) {
        int row = (int) Math.floor((my - listTop()) / ROW);
        return isInside(mx, my) && my >= listTop() && row < visible && row + scroll < rows.size() ? row + scroll : -1;
    }

    /** @return what to do after closing it, or null if nothing was chosen */
    Runnable clicked(MouseButtonEvent event) {
        if (rows.size() > visible && event.x() >= x + width - 7) {
            dragging = true;
            dragged(event.y());
            return null;
        }
        int row = rowAt(event.x(), event.y());
        return row >= 0 && rows.get(row).entry != null ? rows.get(row).entry.action : null;
    }

    void dragged(double my) { if (dragging) scrollTo((int) Math.round((my - listTop()) / (visible * ROW) * rows.size() - visible / 2.0)); }

    void released() { dragging = false; }

    void scrolled(double by) { scrollTo(scroll - (int) Math.signum(by) * 3); }

    /** @return the same as clicked */
    Runnable keyPressed(KeyEvent event) {
        if (event.isUp() || event.isDown()) {
            int step = event.isUp() ? -1 : 1, next = chosen + step;
            while (next >= 0 && next < rows.size() && rows.get(next).entry == null) next += step;
            if (next >= 0 && next < rows.size()) chosen = next;
            if (chosen < scroll) scrollTo(chosen);
            if (chosen >= scroll + visible) scrollTo(chosen - visible + 1);
        }
        return event.isConfirmation() && chosen >= 0 && chosen < rows.size() ? rows.get(chosen).entry.action : null;
    }

    void draw(GuiGraphicsExtractor ctx) {
        ctx.nextStratum();
        int mx = ctx.mouseX(), my = ctx.mouseY();
        TooltipRenderUtil.extractTooltipBackground(ctx, x + 3, y + 3, width - 6, height - 6, null);
        if (search != null) search.extractRenderState(ctx);
        // only when the mouse moves, so that it doesn't get in the way of the keys
        if (mx != lastX || my != lastY) {
            int row = rowAt(mx, my);
            if (row >= 0 && lastX >= 0) chosen = row;
            lastX = mx;
            lastY = my;
        }
        for (int i = 0; i < visible && i + scroll < rows.size(); i++) {
            Row row = rows.get(i + scroll);
            int top = listTop() + i * ROW, right = x + width - MARGIN - (rows.size() > visible ? 5 : 0);
            if (row.entry == null) {
                ctx.text(font, row.group, x + MARGIN + 1, top + 3, 0xFFE0A030, false);
                continue;
            }
            if (i + scroll == chosen) ctx.fill(x + MARGIN - 1, top, right, top + ROW, Look.choice());
            String hint = row.entry.hint;
            int left = x + MARGIN + (row.entry.group.isEmpty() || search != null && !search.getValue().isBlank() ? 1 : 6), room = right - left - 2;
            String label = Look.cut(font, row.entry.label, room);
            ctx.text(font, label, left, top + 2, 0xFFFFFFFF, false);
            if (!hint.isEmpty() && font.width(label) + 8 + font.width(hint) <= room) ctx.text(font, hint, right - 2 - font.width(hint), top + 2, 0xFF888888, false);
        }
        if (rows.isEmpty()) ctx.text(font, Component.translatable("rulix.nothing_found"), x + MARGIN + 1, listTop() + 2, 0xFFAAAAAA, false);
        if (rows.size() > visible) {
            int all = visible * ROW, size = Math.max(8, all * visible / rows.size()), top = listTop() + (all - size) * scroll / (rows.size() - visible);
            ctx.fill(x + width - 6, top, x + width - 3, top + size, Styles.mark(0xFFAAAAAA));
        }
        if (chosen >= 0 && chosen < rows.size() && chosen == rowAt(mx, my) && rows.get(chosen).entry != null && !rows.get(chosen).entry.doc.isEmpty())
            ctx.setTooltipForNextFrame(font, font.split(Component.literal(rows.get(chosen).entry.doc), 170), mx, my);
    }
}
