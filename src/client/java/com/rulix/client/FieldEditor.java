package com.rulix.client;

import com.rulix.engine.*;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** A field that is being written in right now. For expressions it shows what's wrong and how the word could go on. */
final class FieldEditor {
    /** Not an expression, but the name of a variable, a function or a value. */
    static final String NAME = "name";
    /** Everything else would need quotes to be a text, which the message about it explains. */
    private static final Set<String> NO_QUOTES = Set.of("number", "bool", "character", "list", "time", "any");
    private static final int HEIGHT = 16, MAX_WORDS = 6;

    private record Word(String text, String shown) {}

    final EditBox box;
    private final Font font;
    private final String type, before;
    private final Script script;
    private final Consumer<String> done;
    private final List<Word> all = new ArrayList<>();
    private List<Word> words = List.of();
    private String problem;

    FieldEditor(Font font, String type, String text, Script script, int x, int y, int width, Consumer<String> done) {
        this.font = font;
        this.type = type;
        this.before = text;
        this.script = script;
        this.done = done;
        box = new EditBox(font, x, y, width, HEIGHT, Component.translatable("rulix.field"));
        box.setMaxLength(type.equals(NAME) ? 32 : Expr.MAX_LENGTH);
        box.setValue(text);
        box.moveCursorToEnd(false);
        box.setHighlightPos(0);
        box.setResponder(t -> check());
        if (type.equals(NAME)) return;
        Validator.variables(script).stream().sorted().forEach(v -> all.add(new Word(v, v)));
        for (Script.Function f : script.functions.values()) all.add(new Word(f.name + "(", f.name + "(" + String.join(", ", f.params) + ")"));
        for (NodeList.Info i : NodeList.ALL.functions.values())
            if (i.returns()) all.add(new Word(i.name() + "(" + (i.params().isEmpty() ? ")" : ""), i.name() + "(" + String.join(", ", i.params().stream().map(NodeList.Port::label).toList()) + ")"));
    }

    /** The word that ends at the cursor. */
    private String word() {
        String text = box.getValue();
        int end = box.getCursorPosition(), start = end;
        while (start > 0 && (Character.isLetterOrDigit(text.charAt(start - 1)) || text.charAt(start - 1) == '_')) start--;
        // inside of a text there's nothing to suggest
        long quotes = text.substring(0, start).chars().filter(c -> c == '"').count();
        return quotes % 2 == 1 ? "" : text.substring(start, end);
    }

    private void check() {
        if (type.equals(NAME)) return;
        String word = word();
        words = word.isEmpty() || Character.isDigit(word.charAt(0)) ? List.of() : all.stream().filter(w -> w.text.startsWith(word) && !w.text.equals(word)).limit(MAX_WORDS).toList();
        problem = Validator.problem(tidy(), script);
    }

    /** Tab writes the first word to its end. */
    void complete() {
        if (words.isEmpty()) return;
        box.insertText(words.getFirst().text.substring(word().length()));
    }

    /** Texts don't have to be in quotes if it's clear that they are one. */
    private String tidy() {
        String text = box.getValue().strip();
        if (type.equals(NAME) || NO_QUOTES.contains(type)) return text;
        return text.isEmpty() || text.indexOf('"') < 0 && Validator.problem(text, script) != null ? Expr.quote(text) : text;
    }

    void finish() {
        String text = tidy();
        if (!text.equals(before) && !text.isEmpty()) done.accept(text);
    }

    void draw(GuiGraphicsExtractor ctx) {
        ctx.nextStratum();
        box.extractRenderState(ctx);
        if (words.isEmpty() && problem == null) return;
        int width = problem == null ? 0 : Math.min(220, font.width(problem)), x = box.getX() + 4, y = box.getY() + HEIGHT + 6;
        var lines = problem == null ? List.<net.minecraft.util.FormattedCharSequence>of() : font.split(Component.literal(problem), 220);
        for (Word w : words) width = Math.max(width, font.width(w.shown));
        x = Math.max(4, Math.min(x, ctx.guiWidth() - width - 6));
        TooltipRenderUtil.extractTooltipBackground(ctx, x, y, width, (words.size() + lines.size()) * 10, null);
        for (int i = 0; i < words.size(); i++) ctx.text(font, words.get(i).shown, x, y + 1 + i * 10, i == 0 ? 0xFFFFFFFF : 0xFFAAAAAA, false);
        for (int i = 0; i < lines.size(); i++) ctx.text(font, lines.get(i), x, y + 1 + (words.size() + i) * 10, 0xFFFF7070, false);
    }
}
