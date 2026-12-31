package com.rulix.client;

import com.rulix.client.mixin.TextAreaAccessor;
import com.rulix.engine.*;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.MultilineTextField;
import net.minecraft.client.gui.components.Whence;
import net.minecraft.client.gui.navigation.ScreenRectangle;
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
    private static final int TITLE = 12, BUTTON = 16, MAX_WORDS = 6;

    private record Word(String text, String shown) {}

    /** Names have a small box, and everything else a large one. */
    private EditBox small;
    private MultiLineEditBox large;
    private Button ok, insert;
    private final Font font;
    private final String type, title, before;
    private final Script script;
    private final Consumer<String> done;
    private final List<Word> all = new ArrayList<>();
    private List<Word> words = List.of();
    private String problem;

    /**
     * @param title    what is being written
     * @param room     where the large box has to stay
     * @param finish   for the OK button
     * @param formulas for the button that inserts one
     */
    FieldEditor(Font font, String type, String title, String text, Script script, int x, int y, ScreenRectangle room, Consumer<String> done, Runnable finish, Runnable formulas) {
        this.font = font;
        this.type = type;
        this.title = title;
        this.before = text;
        this.script = script;
        this.done = done;
        if (type.equals(NAME)) {
            small = new EditBox(font, x, y, 110, BUTTON, Component.translatable("rulix.field"));
            small.setMaxLength(32);
            small.setValue(text);
            small.moveCursorToEnd(false);
            small.setHighlightPos(0);
            return;
        }
        Validator.variables(script).stream().sorted().forEach(v -> all.add(new Word(v, v)));
        for (Script.Function f : script.functions.values()) all.add(new Word(f.name + "(", f.name + "(" + String.join(", ", f.params) + ")"));
        for (NodeList.Info i : NodeList.ALL.functions.values())
            if (i.returns()) all.add(new Word(i.name() + "(" + (i.params().isEmpty() ? ")" : ""), i.name() + "(" + String.join(", ", i.params().stream().map(NodeList.Port::label).toList()) + ")"));
        int width = Math.min(280, room.width() - 12), height = 4 * 9 + 8;
        int left = Math.clamp(x - 4, room.left() + 6, Math.max(room.left() + 6, room.right() - width - 6));
        int top = Math.clamp(y, room.top() + TITLE + 6, Math.max(room.top() + TITLE + 6, room.bottom() - height - BUTTON - 30));
        large = MultiLineEditBox.builder().setX(left).setY(top).build(font, width, height, Component.translatable("rulix.field"));
        large.setCharacterLimit(Expr.MAX_LENGTH);
        large.setValue(text);
        select(0, text.length());
        large.setValueListener(t -> check());
        int wide = font.width(Component.translatable("rulix.insert_formula")) + 12;
        ok = Button.builder(Component.translatable("rulix.ok"), b -> finish.run()).bounds(left, top + height + 2, 40, BUTTON).build();
        insert = Button.builder(Component.translatable("rulix.insert_formula"), b -> formulas.run()).bounds(left + 42, top + height + 2, wide, BUTTON).build();
    }

    AbstractWidget box() { return large != null ? large : small; }

    List<AbstractWidget> widgets() { return large != null ? List.of(large, ok, insert) : List.of(small); }

    boolean isLarge() { return large != null; }

    /** Where the menu with the formulas opens. */
    ScreenRectangle insertButton() { return insert.getRectangle(); }

    private MultilineTextField field() { return ((TextAreaAccessor) large).rulix$text(); }

    private void select(int from, int to) {
        field().seekCursor(Whence.ABSOLUTE, from);
        field().setSelecting(true);
        field().seekCursor(Whence.ABSOLUTE, to);
        field().setSelecting(false);
    }

    private String text() { return large != null ? large.getValue() : small.getValue(); }

    /** @param replace a name in it that gets selected, so that the next thing written replaces it, or null */
    void insert(String text, String replace) {
        if (large == null) return;
        field().insertText(text);
        if (replace == null) return;
        // the names are after the bracket, and a function can have the same name as one
        int start = field().cursor() - text.length();
        var found = java.util.regex.Pattern.compile("(?<![\\p{L}\\p{N}_\"])" + java.util.regex.Pattern.quote(replace) + "(?![\\p{L}\\p{N}_(\"])").matcher(text);
        if (found.find(text.indexOf('(')) && start >= 0) select(start + found.start(), start + found.end());
    }

    /** The word that ends at the cursor. */
    private String word() {
        String text = text();
        int end = Math.min(text.length(), field().cursor()), start = end;
        while (start > 0 && (Character.isLetterOrDigit(text.charAt(start - 1)) || text.charAt(start - 1) == '_')) start--;
        // inside of a text there's nothing to suggest
        long quotes = text.substring(0, start).chars().filter(c -> c == '"').count();
        return quotes % 2 == 1 ? "" : text.substring(start, end);
    }

    private void check() {
        if (type.equals(NAME)) return;
        String word = word();
        words = word.isEmpty() || Character.isDigit(word.charAt(0)) ? List.of() : all.stream().filter(w -> w.text.startsWith(word) && !w.text.equals(word)).limit(MAX_WORDS).toList();
        problem = Validator.problem(tidy(type, text().strip(), script), script);
    }

    /** Tab writes the first word to its end. */
    void complete() { if (!words.isEmpty()) insert(words.getFirst().text.substring(word().length()), null); }

    /** Texts don't have to be in quotes if it's clear that they are one. */
    static String tidy(String type, String text, Script script) {
        if (type.equals(NAME) || NO_QUOTES.contains(type)) return text;
        return text.isEmpty() || text.indexOf('"') < 0 && Validator.problem(text, script) != null ? Expr.quote(text) : text;
    }

    void finish() {
        String text = tidy(type, text().strip(), script);
        if (!text.equals(before) && !text.isEmpty()) done.accept(text);
    }

    void draw(GuiGraphicsExtractor ctx) {
        ctx.nextStratum();
        if (large == null) {
            small.extractRenderState(ctx);
            return;
        }
        int left = large.getX() - 1, top = large.getY() - TITLE;
        TooltipRenderUtil.extractTooltipBackground(ctx, left, top, large.getWidth() + 2, large.getHeight() + TITLE + BUTTON + 3, null);
        ctx.text(font, Look.cut(font, title, large.getWidth() - 4), left + 2, top + 1, 0xFFFFFFFF, false);
        for (AbstractWidget w : widgets()) w.extractRenderState(ctx);
        if (words.isEmpty() && problem == null) return;
        left = large.getX() + 4;
        top = large.getY() + large.getHeight() + BUTTON + 11;
        int width = problem == null ? 0 : Math.min(220, font.width(problem));
        var lines = problem == null ? List.<net.minecraft.util.FormattedCharSequence>of() : font.split(Component.literal(problem), 220);
        for (Word w : words) width = Math.max(width, font.width(w.shown));
        left = Math.max(4, Math.min(left, ctx.guiWidth() - width - 6));
        TooltipRenderUtil.extractTooltipBackground(ctx, left, top, width, (words.size() + lines.size()) * 10, null);
        for (int i = 0; i < words.size(); i++) ctx.text(font, words.get(i).shown, left, top + 1 + i * 10, i == 0 ? 0xFFFFFFFF : 0xFFAAAAAA, false);
        for (int i = 0; i < lines.size(); i++) ctx.text(font, lines.get(i), left, top + 1 + (words.size() + i) * 10, 0xFFFF7070, false);
    }
}
