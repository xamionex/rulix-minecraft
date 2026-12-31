package com.rulix.client;

import com.rulix.engine.Expr;
import com.rulix.engine.NodeList;
import com.rulix.engine.Script;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/** Asks for the values of a function before it's put in a field. What's left empty goes in as a name to replace later. */
final class FormulaForm {
    private static final int ROW = 18, BOX = 16, MAX_WIDTH = 240;

    private final Font font;
    private final Reference.Item item;
    private final Script script;
    /** Gets the formula and the first name in it to replace, or null. */
    private final BiConsumer<String, String> done;
    final List<EditBox> boxes = new ArrayList<>();
    private final Button insert, cancel;
    private final List<FormattedCharSequence> doc;
    private final int x, y, width, height, top;

    FormulaForm(Font font, Reference.Item item, Script script, int screenWidth, int screenHeight, BiConsumer<String, String> done, Runnable close) {
        this.font = font;
        this.item = item;
        this.script = script;
        this.done = done;
        width = Math.min(MAX_WIDTH, screenWidth - 20);
        // many values and a small window don't leave room for the explanation
        List<FormattedCharSequence> lines = item.doc().isEmpty() ? List.of() : font.split(Component.literal(item.doc()), width);
        int rest = 14 + item.params().size() * ROW + 4 + BOX;
        doc = rest + lines.size() * 10 > screenHeight - 20 ? List.of() : lines;
        height = rest + doc.size() * 10;
        x = (screenWidth - width) / 2;
        y = Math.max(6, (screenHeight - height) / 2);
        top = y + 14 + doc.size() * 10;
        int labels = 0;
        for (NodeList.Port p : item.params()) labels = Math.max(labels, font.width(p.label()));
        labels = Math.min(labels, width / 2) + 6;
        for (int i = 0; i < item.params().size(); i++) {
            EditBox box = new EditBox(font, x + labels, top + i * ROW, width - labels, BOX, Component.literal(item.params().get(i).label()));
            box.setMaxLength(Expr.MAX_LENGTH);
            box.setHint(Component.literal(placeholder(item.params().get(i))));
            boxes.add(box);
        }
        int bottom = y + height - BOX, half = (width - 2) / 2;
        insert = Button.builder(Component.translatable("rulix.insert"), b -> finish()).bounds(x, bottom, half, BOX).build();
        cancel = Button.builder(Component.translatable("rulix.cancel"), b -> close.run()).bounds(x + half + 2, bottom, width - half - 2, BOX).build();
    }

    List<AbstractWidget> widgets() {
        List<AbstractWidget> all = new ArrayList<>(boxes);
        all.add(insert);
        all.add(cancel);
        return all;
    }

    private static String placeholder(NodeList.Port param) { return RulesScreen.identifier(param.label()); }

    void finish() {
        List<String> values = new ArrayList<>();
        String first = null;
        for (int i = 0; i < boxes.size(); i++) {
            NodeList.Port param = item.params().get(i);
            String text = boxes.get(i).getValue().strip();
            if (text.isEmpty()) {
                text = placeholder(param);
                if (first == null) first = text;
            } else text = FieldEditor.tidy(param.type(), text, script);
            values.add(text);
        }
        done.accept(item.formula() + "(" + String.join(", ", values) + ")", first);
    }

    /** @return the box after or before this one */
    EditBox next(Object focused, boolean back) { return boxes.get(Math.floorMod(boxes.indexOf(focused) + (back ? -1 : 1), boxes.size())); }

    void draw(GuiGraphicsExtractor ctx) {
        ctx.nextStratum();
        ctx.fill(0, 0, ctx.guiWidth(), ctx.guiHeight(), 0x60000000);
        TooltipRenderUtil.extractTooltipBackground(ctx, x, y, width, height, null);
        ctx.text(font, Look.cut(font, item.title(), width), x, y + 1, 0xFFFFFFFF, false);
        for (int i = 0; i < doc.size(); i++) ctx.text(font, doc.get(i), x, y + 12 + i * 10, 0xFFAAAAAA, false);
        for (int i = 0; i < boxes.size(); i++) ctx.text(font, Look.cut(font, item.params().get(i).label(), boxes.get(i).getX() - x - 4), x, top + i * ROW + 4, 0xFFFFFFFF, false);
        for (AbstractWidget w : widgets()) w.extractRenderState(ctx);
    }
}
