package com.rulix.client;

import com.rulix.client.compat.Graphics;
import com.rulix.client.style.Styles;
import com.rulix.engine.Node;
import com.rulix.engine.NodeList;
import com.rulix.engine.Rule;
import com.rulix.engine.Script;
import com.rulix.engine.Validator;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Everything that can be written in a field or added as a node, with an explanation, on the right side of the screen. */
final class Reference {
    private static final int LINE = 10, SEARCH = 16;

    /**
     * @param formula what goes in a field, or null if it can't be in one. For functions it's only the name
     * @param params  what a function needs, or null if it's none
     * @param kind    and name of the node it can be, or null if it's none
     */
    record Item(String group, String title, String doc, String formula, List<NodeList.Port> params, String kind, String name) {}

    private record Line(FormattedCharSequence text, int indent, int color, Item item) {}

    private final Font font;
    final EditBox search;
    private final List<Item> items = new ArrayList<>();
    private final List<Line> lines = new ArrayList<>();
    private int x, y, width, height, scroll;
    private boolean dragging;

    Reference(Font font) {
        this.font = font;
        search = new EditBox(font, 0, 0, 100, SEARCH, Component.translatable("rulix.search"));
        search.setHint(Component.translatable("rulix.search").withStyle(ChatFormatting.DARK_GRAY));
        search.setResponder(text -> {
            scroll = 0;
            layout();
        });
    }

    void place(int x, int y, int width, int height) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        search.setPosition(x, y);
        search.setWidth(width);
        layout();
    }

    ScreenRectangle area() { return new ScreenRectangle(x, y, width, height); }

    /** Reads it again after the rule changed, because its variables and functions are also here. */
    void read(Rule rule) {
        items.clear();
        for (int i = 0; i < 5; i++) items.add(new Item(RulesScreen.tr("reference.help"), "", RulesScreen.tr("reference.help." + i), null, null, null, null));
        items.addAll(formulas(rule == null ? new Script() : rule.script));
        for (NodeList.Info i : NodeList.ALL.functions.values()) if (!i.returns()) items.add(new Item(RulesScreen.tr("reference.actions", i.category()), i.title(), i.doc(), null, null, Node.CALL, i.name()));
        for (NodeList.Info i : NodeList.ALL.events.values()) items.add(new Item(i.category(), i.title(), i.doc(), null, null, Node.EVENT, i.name()));
        layout();
    }

    /** Everything that can be in a field. */
    static List<Item> formulas(Script script) {
        List<Item> out = new ArrayList<>();
        Validator.variables(script).stream().sorted().forEach(v -> out.add(new Item(RulesScreen.tr("reference.variables"), v, "", v, null, null, null)));
        script.functions.forEach((id, f) -> out.add(new Item("Own Functions", f.name + "(" + String.join(", ", f.params) + ")", "", f.name, f.params.stream().map(p -> new NodeList.Port(p, p, "any", "0")).toList(), Node.QUERY_OWN, id)));
        for (int i = 0; i < 5; i++) {
            String example = RulesScreen.tr("reference.sign." + i + ".example");
            out.add(new Item(RulesScreen.tr("reference.signs"), example, RulesScreen.tr("reference.sign." + i), example, null, null, null));
        }
        for (NodeList.Info i : NodeList.ALL.functions.values())
            if (i.returns()) out.add(new Item(i.category(), i.name() + "(" + String.join(", ", i.params().stream().map(NodeList.Port::label).toList()) + ")", i.doc(), i.name(), i.params(), Node.QUERY, i.name()));
        return out;
    }

    private void layout() {
        lines.clear();
        String wanted = search.getValue().strip().toLowerCase(Locale.ROOT), group = "";
        int wide = Math.max(40, width - 16);
        for (Item item : items) {
            if (!(item.title + " " + item.doc + " " + item.name + " " + item.group).toLowerCase(Locale.ROOT).contains(wanted)) continue;
            if (!item.group.equals(group)) {
                if (!lines.isEmpty()) lines.add(new Line(FormattedCharSequence.EMPTY, 0, 0, null));
                lines.add(new Line(Component.literal(item.group).getVisualOrderText(), 0, 0xFFE0A030, null));
                group = item.group;
            }
            if (!item.title.isEmpty()) for (var line : font.split(Component.literal(item.title), wide)) lines.add(new Line(line, 2, item.formula == null ? 0xFFFFFFFF : 0xFF80D8FF, item));
            if (!item.doc.isEmpty()) for (var line : font.split(Component.literal(item.doc), wide - 4)) lines.add(new Line(line, 6, 0xFFAAAAAA, item));
        }
        if (lines.isEmpty()) lines.add(new Line(Component.translatable("rulix.nothing_found").getVisualOrderText(), 0, 0xFFAAAAAA, null));
        scrollTo(scroll);
    }

    private int listTop() { return y + SEARCH + 3; }

    private int visible() { return Math.max(1, (y + height - listTop() - 4) / LINE); }

    private void scrollTo(int to) { scroll = Math.clamp(to, 0, Math.max(0, lines.size() - visible())); }

    boolean isInside(double mx, double my) { return mx >= x && mx < x + width && my >= y && my < y + height; }

    /** @return what was clicked, or null */
    Item clicked(double mx, double my) {
        if (mx >= x + width - 7 && my >= listTop()) {
            dragging = true;
            dragged(my);
            return null;
        }
        return itemAt(mx, my);
    }

    private Item itemAt(double mx, double my) {
        int row = (int) Math.floor((my - listTop() - 2) / LINE);
        Item item = isInside(mx, my) && mx < x + width - 7 && row >= 0 && row < visible() && row + scroll < lines.size() ? lines.get(row + scroll).item : null;
        return item == null || item.formula == null && item.kind == null ? null : item;
    }

    /** For Enter in the search. */
    Item first() {
        if (search.getValue().isBlank()) return null;
        return lines.stream().map(Line::item).filter(i -> i != null && (i.formula != null || i.kind != null)).findFirst().orElse(null);
    }

    boolean isDragging() { return dragging; }

    void dragged(double my) { scrollTo((int) Math.round((my - listTop()) / (visible() * LINE) * lines.size() - visible() / 2.0)); }

    void released() { dragging = false; }

    void scrolled(double by) { scrollTo(scroll - (int) Math.signum(by) * 4); }

    void draw(Graphics ctx, boolean writing) {
        int top = listTop(), bottom = y + height, visible = visible();
        ctx.fill(x, top, x + width, bottom, Styles.panel(0xD0101014));
        ctx.outline(x, top, width, bottom - top, Styles.line(0xFF55555F));
        Item over = itemAt(ctx.mouseX(), ctx.mouseY());
        for (int i = 0; i < visible && i + scroll < lines.size(); i++) {
            Line line = lines.get(i + scroll);
            int at = top + 2 + i * LINE;
            if (over != null && line.item == over) ctx.fill(x + 1, at, x + width - 7, at + LINE, Look.choice());
            ctx.text(font, line.text, x + 4 + line.indent, at + 1, line.color, false);
        }
        if (lines.size() > visible) {
            int all = bottom - top - 2, size = Math.max(8, all * visible / lines.size()), at = top + 1 + (all - size) * scroll / (lines.size() - visible);
            ctx.fill(x + width - 4, at, x + width - 1, at + size, Styles.mark(0xFFAAAAAA));
        }
        if (over != null) ctx.setTooltipForNextFrame(font, Component.translatable(writing && over.formula != null ? "rulix.reference.write" : over.kind != null ? "rulix.reference.add" : "rulix.reference.open_field"), ctx.mouseX(), ctx.mouseY());
    }
}
