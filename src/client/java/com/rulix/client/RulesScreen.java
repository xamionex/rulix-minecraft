package com.rulix.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.rulix.RuleOption;
import com.rulix.client.style.Styles;
import com.rulix.client.style.Tutorial;
import com.rulix.engine.*;
import com.rulix.net.Payloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.util.*;
import java.util.function.Consumer;

/** The rules of this world: a list on the left, and the nodes of one of them on the right. */
public class RulesScreen extends Screen {
    private static final int GAP = 4, BUTTON = 16, ROW = 14, TABS = 13, MAX_UNDO = 100;

    /** The one that was open last, to come back to it. */
    private static String lastRule;

    private final Screen parent;
    private GraphCanvas canvas;
    private Rule rule;
    private Popup popup;
    private FieldEditor editor;
    private Reference reference;
    private FormulaForm form;
    private Tutorial tutorial;
    private final List<Button> needRule = new ArrayList<>();
    private EditBox name;
    private Button undoButton, redoButton, testButton, logButton, formulasButton;

    /** Scripts as text, from the oldest. */
    private final Deque<String> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private String current;

    private int listWidth, listTop, listBottom, scroll;
    private boolean showLog;
    /** The game keeps going after a test, to see what happens. */
    private boolean testing;
    /** Was a new rule just made, so that its name has to be written? */
    private boolean naming;
    private String message;
    private long messageUntil;
    private final Map<String, Boolean> wrong = new HashMap<>();

    private record Tab(String function, String label, int x, int width) {}

    public RulesScreen(Screen parent) {
        super(Component.translatable("rulix.title"));
        this.parent = parent;
    }

    static String tr(String id, Object... values) { return Component.translatable("rulix." + id, values).getString(); }

    /** Only what a name in an expression can have. */
    static String identifier(String text) {
        String name = text.strip().replaceAll("[^\\p{L}\\p{N}_]+", "_");
        return name.isEmpty() || !Character.isDigit(name.charAt(0)) ? name : "_" + name;
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void init() {
        popup = null;
        finishWriting();
        needRule.clear();
        if (canvas == null) {
            canvas = new GraphCanvas(this, font);
            reference = new Reference(font);
            Rule last = ClientRules.get(lastRule);
            show(last != null ? last : ClientRules.all().stream().findFirst().orElse(null));
            ClientPlayNetworking.send(new Payloads.Watch(true));
        }
        listWidth = Math.clamp(width / 4, 106, 150);
        int half = (listWidth - 2) / 2, bottom = height - GAP - BUTTON;
        boolean canAdd = ClientRules.canEdit(null);
        button("options", GAP, bottom, half, () -> minecraft.gui.setScreen(new OptionsScreen(this)));
        button("done", GAP + half + 2, bottom, half, this::onClose);
        button("import", GAP, bottom - BUTTON - 2, half, () -> minecraft.gui.setScreen(new ImportScreen(this))).active = ClientOptions.isHost();
        button("paste", GAP + half + 2, bottom - BUTTON - 2, half, this::pasteCode).active = canAdd;
        button("new", GAP, bottom - 2 * BUTTON - 4, half, this::newRule).active = canAdd;
        button("examples", GAP + half + 2, bottom - 2 * BUTTON - 4, half, this::examples).active = canAdd;
        listTop = GAP + 14;
        listBottom = bottom - 2 * BUTTON - 8;

        int x = GAP + listWidth + GAP + 1, right = width - GAP - 1, at = right;
        for (String id : List.of("formulas", "more", "test", "show_all", "redo", "undo", "add")) {
            int w = font.width(Component.translatable("rulix." + id)) + 10;
            at -= w;
            Button b = button(id, at, GAP, w, () -> pressed(id));
            if (id.equals("formulas")) {
                formulasButton = b;
                at -= 2;
                continue;
            }
            needRule.add(b);
            if (id.equals("undo")) undoButton = b;
            if (id.equals("redo")) redoButton = b;
            if (id.equals("test")) testButton = b;
            at -= 2;
        }
        name = new EditBox(font, x, GAP, at - x, BUTTON, Component.translatable("rulix.name"));
        name.setMaxLength(Rule.MAX_NAME);
        name.setValue(rule == null ? "" : rule.name);
        name.moveCursorToStart(false);
        name.setResponder(text -> {
            if (rule == null || text.equals(rule.name) || !ClientRules.canEdit(rule)) return;
            rule.name = text;
            ClientRules.edited(rule);
        });
        addRenderableWidget(name);

        int pauseWidth = minecraft.hasSingleplayerServer() ? 60 : 0;
        if (pauseWidth > 0) {
            Button pause = button("pause", right - pauseWidth, bottom, pauseWidth, () -> {
                // after a test it's running, so this has to pause it again
                PersonalOptions.pause = !isPauseScreen();
                testing = false;
                PersonalOptions.save();
                rebuildWidgets();
            });
            pause.setMessage(Component.translatable(isPauseScreen() ? "rulix.paused" : "rulix.running"));
            pauseWidth += 2;
        }
        logButton = button("log", right - pauseWidth - 44, bottom, 44, () -> showLog = !showLog);
        int top = GAP + BUTTON + 2 + TABS + 1;
        int side = PersonalOptions.formulas ? Math.clamp(width / 4, 110, 190) : 0;
        canvas.place(x + 1, top, right - x - 1 - (side == 0 ? 0 : side + GAP), bottom - 3 - top);
        if (side > 0) {
            reference.place(right - side + 1, GAP + BUTTON + 3, side, bottom - 2 - GAP - BUTTON - 3);
            reference.read(rule);
            addRenderableWidget(reference.search);
        }
        updateButtons();
        if (tutorial == null && !SetupScreen.SKIP && !PersonalOptions.tutorialDone && ClientOptions.isHost()) tutorial = createTutorial();
    }

    private Button button(String id, int x, int y, int w, Runnable action) {
        Component tooltip = Component.translatable("rulix." + id + ".description");
        Button.Builder<?> builder = Button.builder(Component.translatable("rulix." + id), b -> action.run()).bounds(x, y, w, BUTTON);
        if (!tooltip.getString().endsWith(".description")) builder.tooltip(Tooltip.create(tooltip));
        return addRenderableWidget(builder.build());
    }

    private Tutorial createTutorial() {
        return new Tutorial(this, font, () -> {
            PersonalOptions.tutorialDone = true;
            PersonalOptions.save();
        }).add("rules", () -> new ScreenRectangle(GAP, GAP, listWidth, height - 2 * GAP))
                .add("canvas", canvas::area).add("lines", canvas::area).add("fields", canvas::area)
                .add("test", () -> testButton.getRectangle()).add("formulas", () -> formulasButton.getRectangle()).add("log", () -> logButton.getRectangle()).add("others", () -> new ScreenRectangle(GAP, height - GAP - BUTTON, (listWidth - 2) / 2, BUTTON));
    }

    private void updateButtons() {
        if (undoButton == null) return;
        boolean edit = rule != null && ClientRules.canEdit(rule);
        needRule.forEach(b -> b.active = edit);
        needRule.getFirst().active = needRule.get(2).active = rule != null;
        undoButton.active = edit && !undo.isEmpty();
        redoButton.active = edit && !redo.isEmpty();
        name.setEditable(edit);
        name.setVisible(rule != null);
    }

    // ------------------------------------------------------------------ rules

    /** Opens this one. */
    public void show(Rule shown) {
        rule = shown;
        lastRule = shown == null ? null : shown.id;
        forgetHistory();
        canvas.open(shown, null);
        if (name == null) return;
        if (PersonalOptions.formulas) reference.read(shown);
        name.setValue(shown == null ? "" : shown.name);
        name.moveCursorToStart(false);
        updateButtons();
    }

    private void forgetHistory() {
        undo.clear();
        redo.clear();
        current = rule == null ? null : rule.script.toJson(true).toString();
    }

    /** @param id the rule that the server changed or removed, or null if it's about the options */
    void onChanged(String id) {
        if (canvas == null) return;
        if (id == null) {
            rebuildWidgets();
            return;
        }
        wrong.remove(id);
        if (rule == null) {
            if (ClientRules.get(id) != null) show(ClientRules.get(id));
            return;
        }
        if (!id.equals(rule.id) || ClientRules.get(id) == rule) return;
        closePopup();
        stopWriting();
        canvas.stopDragging();
        Rule fresh = ClientRules.get(id);
        if (fresh == null) {
            show(ClientRules.all().stream().findFirst().orElse(null));
            return;
        }
        String function = canvas.function();
        rule = fresh;
        forgetHistory();
        canvas.replace(fresh, function);
        if (PersonalOptions.formulas) reference.read(fresh);
        if (!name.isFocused()) name.setValue(fresh.name);
        updateButtons();
    }

    /** After the canvas or a menu changed the script. */
    void edited() {
        String now = rule.script.toJson(true).toString();
        if (now.equals(current)) return;
        undo.addLast(current);
        if (undo.size() > MAX_UNDO) undo.removeFirst();
        redo.clear();
        current = now;
        saveSoon();
    }

    private void saveSoon() {
        wrong.remove(rule.id);
        ClientRules.edited(rule);
        canvas.refresh();
        if (PersonalOptions.formulas) reference.read(rule);
        updateButtons();
    }

    private void step(Deque<String> back, Deque<String> forth) {
        if (back.isEmpty() || !ClientRules.canEdit(rule)) return;
        forth.addLast(current);
        current = back.removeLast();
        rule.script = Script.fromJson(com.google.gson.JsonParser.parseString(current).getAsJsonObject());
        saveSoon();
    }

    private void newRule() {
        Script script = new Script();
        script.graph.add(NodeList.ALL.create("n1", Node.EVENT, "on_kill", script));
        show(ClientRules.add(freeName(tr("new_rule")), script));
        naming = true;
        nameNow();
    }

    private void nameNow() {
        setFocused(name);
        name.moveCursorToEnd(false);
        name.setHighlightPos(0);
    }

    private static String freeName(String wanted) {
        Set<String> taken = new HashSet<>();
        ClientRules.all().forEach(r -> taken.add(r.name));
        String name = wanted;
        for (int i = 2; taken.contains(name); i++) name = wanted + " " + i;
        return name;
    }

    private void examples() {
        List<Popup.Entry> entries = new ArrayList<>();
        for (Example e : Example.ALL) entries.add(new Popup.Entry(e.group(), e.name(), "", e.doc(), () -> show(ClientRules.add(freeName(e.name()), e.script().copy()))));
        open(entries, GAP + listWidth + 4, 20);
    }

    private void pasteCode() {
        try {
            List<Rule> rules = ShareCode.read(minecraft.keyboardHandler.getClipboard());
            for (Rule r : rules) show(ClientRules.add(freeName(r.name), r.script));
            say(tr("pasted", rules.size()));
        } catch (RuleException e) {
            say(e.getMessage());
        }
    }

    private void copyCode(Collection<Rule> rules) {
        minecraft.keyboardHandler.setClipboard(ShareCode.write(rules));
        say(tr("copied"));
    }

    private void pressed(String id) {
        switch (id) {
            case "add" -> canvas.addMenu();
            case "undo" -> step(undo, redo);
            case "redo" -> step(redo, undo);
            case "show_all" -> canvas.frame();
            case "test" -> {
                List<Node> starters = canvas.starters();
                if (starters.isEmpty()) say(tr("test.none"));
                else if (starters.size() == 1) test(starters.getFirst().id);
                else open(starters.stream().map(n -> new Popup.Entry("", NodeList.ALL.shape(n, rule.script) == null ? n.function : NodeList.ALL.shape(n, rule.script).title(), n.id, "", () -> test(n.id))).toList(), testButton.getX(), GAP + BUTTON + 2);
            }
            case "more" -> more();
            case "formulas" -> {
                PersonalOptions.formulas = !PersonalOptions.formulas;
                PersonalOptions.save();
                rebuildWidgets();
            }
            default -> {}
        }
    }

    private void more() {
        List<Popup.Entry> entries = new ArrayList<>();
        entries.add(new Popup.Entry(tr("copy_code"), () -> copyCode(List.of(rule))));
        entries.add(new Popup.Entry(tr("copy_all_codes"), () -> copyCode(ClientRules.all())));
        if (ClientRules.canEdit(null)) entries.add(new Popup.Entry(tr("duplicate_rule"), () -> show(ClientRules.add(freeName(rule.name), rule.script.copy()))));
        if (ClientRules.canEdit(rule)) {
            entries.add(new Popup.Entry(tr("new_function"), this::newFunction));
            // the second one is not where the mouse is, so nobody deletes a rule by clicking twice
            entries.add(new Popup.Entry(tr("delete_rule"), () -> open(List.of(new Popup.Entry(tr("cancel"), () -> {}), new Popup.Entry(tr("delete_rule.sure", rule.name), () -> ClientRules.delete(rule))), width, GAP + BUTTON + 2)));
        }
        open(entries, width, GAP + BUTTON + 2);
    }

    void test(String node) {
        if (!ClientOptions.is(RuleOption.RULES_ON)) {
            say(tr("rules_off"));
            return;
        }
        if (!rule.enabled) {
            say(tr("rule_off"));
            return;
        }
        if (!canvas.mistakes().isEmpty()) {
            say(tr("has_mistakes"));
            return;
        }
        ClientRules.saveAll();
        ClientPlayNetworking.send(new Payloads.TestRule(rule.id, node));
        if (!testing) {
            testing = true;
            rebuildWidgets();
        }
    }

    private void say(String text) {
        message = text;
        messageUntil = Util.getMillis() + 5000;
    }

    // ------------------------------------------------------------------ functions of a rule

    private void newFunction() {
        Script script = rule.script;
        int n = 1;
        while (script.functions.containsKey("f" + n)) n++;
        Script.Function f = new Script.Function(n == 1 ? "my_function" : "my_function_" + n);
        f.graph.add(new Node("n1", Node.ENTRY, ""));
        script.functions.put("f" + n, f);
        canvas.open(rule, "f" + n);
        edited();
    }

    private void functionMenu(Tab tab) {
        Script.Function f = rule.script.functions.get(tab.function);
        int y = GAP + BUTTON + 2 + TABS;
        List<Popup.Entry> entries = new ArrayList<>();
        entries.add(new Popup.Entry(tr("function.rename"), () -> write(FieldEditor.NAME, "", f.name, tab.x, y, text -> {
            String name = identifier(text);
            if (name.isEmpty() || NodeList.ALL.functions.containsKey(name) || rule.script.functions.values().stream().anyMatch(o -> o != f && o.name.equals(name))) say(tr("function.taken"));
            else f.name = name;
            canvas.refresh();
            edited();
        })));
        entries.add(new Popup.Entry("", tr("function.add_value"), "", tr("function.add_value.description"), () -> write(FieldEditor.NAME, "", "", tab.x, y, text -> {
            String name = identifier(text);
            if (name.isEmpty() || f.params.contains(name) || f.params.size() >= 12) return;
            f.params.add(name);
            for (Node n : callers(tab.function)) n.inputs.put("arg" + (f.params.size() - 1), "0");
            canvas.refresh();
            edited();
        })));
        for (int i = 0; i < f.params.size(); i++) {
            int at = i;
            entries.add(new Popup.Entry(tr("function.remove_value", f.params.get(i)), () -> removeValue(tab.function, f, at)));
        }
        entries.add(new Popup.Entry(tr("function.delete"), () -> {
            for (Graph g : graphs()) g.nodes.values().stream().filter(n -> calls(n, tab.function)).map(n -> n.id).toList().forEach(g::remove);
            rule.script.functions.remove(tab.function);
            canvas.open(rule, null);
            edited();
        }));
        open(entries, tab.x, y);
    }

    private List<Graph> graphs() {
        List<Graph> all = new ArrayList<>(List.of(rule.script.graph));
        rule.script.functions.values().forEach(f -> all.add(f.graph));
        return all;
    }

    private static boolean calls(Node node, String function) { return (node.is(Node.CALL_OWN) || node.is(Node.QUERY_OWN)) && node.function.equals(function); }

    private List<Node> callers(String function) { return graphs().stream().flatMap(g -> g.nodes.values().stream()).filter(n -> calls(n, function)).toList(); }

    /** The values after it move up, together with the lines that lead to them. */
    private void removeValue(String id, Script.Function f, int at) {
        String name = f.params.remove(at);
        f.graph.links.removeIf(l -> l.fromPort().equals(name) && f.graph.nodes.get(l.from()).is(Node.ENTRY));
        for (Graph g : graphs()) {
            for (Node n : g.nodes.values()) {
                if (!calls(n, id)) continue;
                g.links.removeIf(l -> l.to().equals(n.id) && l.toPort().equals("arg" + at));
                for (int i = at; i < f.params.size(); i++) {
                    String to = "arg" + i, from = "arg" + (i + 1);
                    n.inputs.put(to, n.inputs.getOrDefault(from, "0"));
                    g.links.replaceAll(l -> l.to().equals(n.id) && l.toPort().equals(from) ? new Graph.Link(l.from(), l.fromPort(), l.to(), to) : l);
                }
                n.inputs.remove("arg" + f.params.size());
            }
        }
        canvas.refresh();
        edited();
    }

    private List<Tab> tabs() {
        List<Tab> out = new ArrayList<>();
        if (rule == null) return out;
        int x = GAP + listWidth + GAP + 1;
        Map<String, String> all = new LinkedHashMap<>();
        all.put("", tr("tab.rule"));
        rule.script.functions.forEach((id, f) -> all.put(id, f.name));
        if (ClientRules.canEdit(rule)) all.put("+", "+");
        for (var e : all.entrySet()) {
            int w = font.width(e.getValue()) + 10;
            out.add(new Tab(e.getKey().isEmpty() ? null : e.getKey(), e.getValue(), x, w));
            x += w + 1;
        }
        return out;
    }

    // ------------------------------------------------------------------ popups and fields

    void open(List<Popup.Entry> entries, double x, double y) {
        closePopup();
        popup = new Popup(font, entries, x, y, width, height);
        if (popup.search == null) return;
        addWidget(popup.search);
        setFocused(popup.search);
    }

    private void closePopup() {
        if (popup != null && popup.search != null) removeWidget(popup.search);
        popup = null;
    }

    private void choose(Runnable action) {
        if (action == null) return;
        closePopup();
        action.run();
    }

    void write(String type, String title, String text, int x, int y, Consumer<String> done) {
        finishWriting();
        editor = new FieldEditor(font, type, title, text, rule.script, x, y, canvas.area(), done, this::finishWriting, () -> {
            ScreenRectangle button = editor.insertButton();
            formulaMenu(button.left(), button.bottom() + 2);
        });
        editor.widgets().forEach(this::addWidget);
        setFocused(editor.box());
    }

    private void stopWriting() {
        closeForm();
        if (editor != null) editor.widgets().forEach(this::removeWidget);
        editor = null;
    }

    /** All formulas, to put one where the cursor is. */
    private void formulaMenu(double x, double y) {
        List<Popup.Entry> entries = new ArrayList<>();
        for (Reference.Item item : Reference.formulas(rule.script)) entries.add(new Popup.Entry(item.group(), item.title(), "", item.doc(), () -> insert(item)));
        open(entries, x, y);
    }

    /** Asks for the values first, if it needs some. */
    private void insert(Reference.Item item) {
        closeForm();
        if (item.params() == null || item.params().isEmpty()) {
            editor.insert(item.formula() + (item.params() == null ? "" : "()"), null);
            setFocused(editor.box());
            return;
        }
        form = new FormulaForm(font, item, rule.script, width, height, (formula, replace) -> {
            closeForm();
            editor.insert(formula, replace);
        }, this::closeForm);
        form.widgets().forEach(this::addWidget);
        setFocused(form.boxes.getFirst());
    }

    private void closeForm() {
        if (form == null) return;
        form.widgets().forEach(this::removeWidget);
        form = null;
        if (editor != null) setFocused(editor.box());
    }

    /** Something in the list of formulas was chosen. */
    private void use(Reference.Item item) {
        if (item == null || rule == null || !ClientRules.canEdit(rule)) return;
        if (editor != null && editor.isLarge() && item.formula() != null) insert(item);
        else if (item.kind() != null) {
            finishWriting();
            canvas.addNode(item.kind(), item.name());
        }
    }

    private void finishWriting() {
        FieldEditor finished = editor;
        stopWriting();
        if (finished != null) finished.finish();
    }

    // ------------------------------------------------------------------ input

    private boolean tutorialCovers() { return tutorial != null && !tutorial.isFinished(); }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (tutorialCovers() && tutorial.mouseClicked(event, doubleClick)) return true;
        double mx = event.x(), my = event.y();
        if (popup != null) {
            if (popup.search != null && popup.search.mouseClicked(event, doubleClick)) return true;
            if (popup.isInside(mx, my)) choose(popup.clicked(event));
            else closePopup();
            if (popup == null && form == null && editor != null) setFocused(editor.box());
            return true;
        }
        if (form != null) {
            for (AbstractWidget w : form.widgets()) {
                if (!w.mouseClicked(event, doubleClick)) continue;
                if (w instanceof EditBox) setFocused(w);
                break;
            }
            return true;
        }
        // what's being written stays open, so that something can be added to it
        if (PersonalOptions.formulas && reference.isInside(mx, my)) {
            if (reference.search.mouseClicked(event, doubleClick)) setFocused(reference.search);
            else use(reference.clicked(mx, my));
            return true;
        }
        if (editor != null) {
            if (editor.isLarge() && event.isRightMouse() && editor.box().isMouseOver(mx, my)) {
                formulaMenu(mx, my);
                return true;
            }
            for (AbstractWidget w : editor.widgets()) {
                if (!w.mouseClicked(event, doubleClick)) continue;
                if (editor != null && w == editor.box()) {
                    setFocused(w);
                    setDragging(true);
                }
                return true;
            }
            finishWriting();
        }
        naming = false;
        if (super.mouseClicked(event, doubleClick)) {
            // a clicked button takes the focus after it did something, and then Enter would click it again
            if (popup != null && popup.search != null) setFocused(popup.search);
            else if (naming) nameNow();
            else if (getFocused() instanceof Button) setFocused(null);
            return true;
        }
        setFocused(null);
        if (canvas.isInside(mx, my)) {
            if (!showLog) canvas.mouseClicked(event, doubleClick);
            return true;
        }
        for (Tab tab : tabs()) {
            if (mx < tab.x || mx >= tab.x + tab.width || my < GAP + BUTTON + 2 || my >= GAP + BUTTON + 2 + TABS) continue;
            if ("+".equals(tab.function)) newFunction();
            else if (tab.function != null && ClientRules.canEdit(rule) && (event.isRightMouse() || tab.function.equals(canvas.function()))) functionMenu(tab);
            else canvas.open(rule, tab.function);
            return true;
        }
        Rule clicked = ruleAt(mx, my);
        if (clicked == null) return false;
        if (mx < GAP + 14) {
            if (!ClientRules.canEdit(clicked)) return true;
            clicked.enabled = !clicked.enabled;
            ClientRules.edited(clicked);
        } else if (clicked != rule) show(clicked);
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (popup != null) {
            popup.dragged(event.y());
            return true;
        }
        if (reference.isDragging()) {
            reference.dragged(event.y());
            return true;
        }
        if (canvas.isDragging()) {
            canvas.mouseDragged(event);
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (popup != null) popup.released();
        reference.released();
        if (canvas.isDragging()) {
            canvas.mouseReleased(event);
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double byX, double byY) {
        if (tutorialCovers() && tutorial.mouseScrolled(mx, my)) return true;
        if (popup != null) popup.scrolled(byY);
        else if (form != null) return true;
        else if (PersonalOptions.formulas && reference.isInside(mx, my)) reference.scrolled(byY);
        else if (editor != null && editor.isLarge() && editor.box().isMouseOver(mx, my)) editor.box().mouseScrolled(mx, my, byX, byY);
        else if (canvas.isInside(mx, my) && !showLog) {
            finishWriting();
            canvas.mouseScrolled(mx, my, byY);
        } else if (mx < GAP + listWidth) scroll -= (int) Math.signum(byY);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (tutorialCovers() && editor == null && popup == null && !name.isFocused() && tutorial.keyPressed(event)) return true;
        if (popup != null) {
            if (event.isEscape()) {
                closePopup();
                if (editor != null) setFocused(editor.box());
            } else if (event.isUp() || event.isDown() || event.isConfirmation()) choose(popup.keyPressed(event));
            else if (popup.search != null) popup.search.keyPressed(event);
            return true;
        }
        if (form != null) {
            if (event.isEscape()) closeForm();
            else if (event.isConfirmation()) form.finish();
            else if (event.key() == InputConstants.KEY_TAB) setFocused(form.next(getFocused(), event.hasShiftDown()));
            else if (getFocused() instanceof EditBox box) box.keyPressed(event);
            return true;
        }
        if (PersonalOptions.formulas && getFocused() == reference.search) {
            if (event.isEscape()) setFocused(editor == null ? null : editor.box());
            else if (event.isConfirmation()) use(reference.first());
            else reference.search.keyPressed(event);
            return true;
        }
        if (editor != null) {
            if (event.isEscape()) stopWriting();
            else if (event.isConfirmation() && !(editor.isLarge() && event.hasShiftDown())) finishWriting();
            else if (event.key() == InputConstants.KEY_TAB) editor.complete();
            else editor.box().keyPressed(event);
            return true;
        }
        if (name.isFocused()) {
            if (!event.isConfirmation() && !event.isEscape()) return super.keyPressed(event);
            setFocused(null);
            return true;
        }
        if (event.isEscape() && showLog) {
            showLog = false;
            return true;
        }
        boolean ctrl = event.hasControlDownWithQuirk();
        if (rule != null && ctrl && event.shortcutKey() == InputConstants.KEY_Z) step(event.hasShiftDown() ? redo : undo, event.hasShiftDown() ? undo : redo);
        else if (rule != null && ctrl && event.shortcutKey() == InputConstants.KEY_Y) step(redo, undo);
        else if (getFocused() == null && !showLog && canvas.keyPressed(event)) return true;
        else return super.keyPressed(event);
        return true;
    }

    // ------------------------------------------------------------------ drawing

    private List<Rule> sorted() { return ClientRules.all().stream().sorted(Comparator.comparing((Rule r) -> r.name, String.CASE_INSENSITIVE_ORDER).thenComparing(r -> r.id)).toList(); }

    private int visibleRows() { return Math.max(1, (listBottom - listTop - 2) / ROW); }

    private Rule ruleAt(double mx, double my) {
        int row = (int) Math.floor((my - listTop - 1) / ROW);
        if (mx < GAP || mx >= GAP + listWidth || row < 0 || row >= visibleRows() || row + scroll >= ClientRules.all().size()) return null;
        return sorted().get(row + scroll);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx) {
        // what's below a menu shouldn't react to the mouse
        if (popup != null || form != null) ctx.extractWithoutMouse(() -> {
            drawAll(ctx);
            if (editor != null) editor.draw(ctx);
        });
        else {
            drawAll(ctx);
            if (editor != null) editor.draw(ctx);
        }
        if (form != null) form.draw(ctx);
        if (popup != null) popup.draw(ctx);
        if (tutorial != null) tutorial.draw(ctx);
    }

    private void drawAll(GuiGraphicsExtractor ctx) {
        logButton.setMessage(Component.literal(tr("log") + (ClientRules.log().isEmpty() ? "" : " " + ClientRules.log().size())));
        super.extractRenderState(ctx);
        drawList(ctx);
        drawTabs(ctx);
        canvas.draw(ctx);
        if (PersonalOptions.formulas) reference.draw(ctx, editor != null && editor.isLarge());
        ScreenRectangle area = canvas.area();
        if (rule == null) ctx.centeredText(font, Component.translatable(ClientRules.canEdit(null) ? "rulix.empty" : "rulix.empty.others"), area.left() + area.width() / 2, area.top() + area.height() / 2 - 4, 0xFFAAAAAA);
        if (showLog) drawLog(ctx, area);
        drawStatus(ctx, area);
    }

    private boolean isWrong(Rule r) { return wrong.computeIfAbsent(r.id, id -> !Validator.check(r.script).isEmpty()) || ClientRules.stopped(r.id) != null; }

    private void drawList(GuiGraphicsExtractor ctx) {
        List<Rule> rules = sorted();
        int visible = visibleRows(), right = GAP + listWidth, mx = ctx.mouseX(), my = ctx.mouseY();
        scroll = Math.clamp(scroll, 0, Math.max(0, rules.size() - visible));
        ctx.text(font, title, GAP + 2, GAP + 3, 0xFFFFFFFF);
        ctx.fill(GAP, listTop, right, listBottom, Styles.panel(0xA0101014));
        ctx.outline(GAP, listTop, listWidth, listBottom - listTop, Styles.line(0xFF55555F));
        Rule over = ruleAt(mx, my);
        for (int i = 0; i < visible && i + scroll < rules.size(); i++) {
            Rule r = rules.get(i + scroll);
            int y = listTop + 1 + i * ROW;
            if (r == rule) ctx.fill(GAP + 1, y, right - 1, y + ROW, Look.choice());
            else if (r == over) ctx.fill(GAP + 1, y, right - 1, y + ROW, Look.isLight() ? 0x18000000 : 0x18FFFFFF);
            ctx.fill(GAP + 3, y + 3, GAP + 12, y + 12, Look.field());
            ctx.outline(GAP + 3, y + 3, 9, 9, Styles.line(0xFF77777F));
            if (r.enabled) ctx.fill(GAP + 5, y + 5, GAP + 10, y + 10, Styles.mark(0xFF60C060));
            boolean bad = isWrong(r);
            ctx.text(font, Look.cut(font, r.name.isBlank() ? "..." : r.name, listWidth - (bad ? 28 : 18)), GAP + 15, y + 4, r.enabled ? 0xFFFFFFFF : 0xFF999999, false);
            if (bad) ctx.text(font, "!", right - 8, y + 4, 0xFFFF5050, false);
        }
        if (rules.size() > visible) {
            int all = listBottom - listTop - 2, size = Math.max(8, all * visible / rules.size()), y = listTop + 1 + (all - size) * scroll / (rules.size() - visible);
            ctx.fill(right - 3, y, right - 1, y + size, Styles.mark(0xFFAAAAAA));
        }
        if (over == null) return;
        List<Component> lines = new ArrayList<>(List.of(Component.literal(over.name)));
        if (!over.ownerName.isEmpty()) lines.add(Component.translatable("rulix.made_by", over.ownerName).withColor(0xAAAAAA));
        if (isWrong(over)) lines.add(Component.translatable("rulix.has_mistakes").withColor(0xFF7070));
        ctx.setComponentTooltipForNextFrame(font, lines, mx, my);
    }

    private void drawTabs(GuiGraphicsExtractor ctx) {
        int y = GAP + BUTTON + 2;
        for (Tab tab : tabs()) {
            boolean open = Objects.equals(tab.function, canvas.function()), over = ctx.mouseX() >= tab.x && ctx.mouseX() < tab.x + tab.width && ctx.mouseY() >= y && ctx.mouseY() < y + TABS;
            ctx.fill(tab.x, y, tab.x + tab.width, y + TABS, open || over ? Look.choice() : Styles.panel(0xA0101014));
            ctx.text(font, tab.label, tab.x + 5, y + 3, open ? 0xFFFFFFFF : 0xFFAAAAAA, false);
            if (over) ctx.setTooltipForNextFrame(font, font.split(Component.translatable(tab.function == null ? "rulix.tab.rule.description" : tab.function.equals("+") ? "rulix.new_function.description" : "rulix.tab.function.description"), 170), ctx.mouseX(), ctx.mouseY());
        }
    }

    private void drawLog(GuiGraphicsExtractor ctx, ScreenRectangle area) {
        ctx.nextStratum();
        ctx.fill(area.left(), area.top(), area.right(), area.bottom(), Styles.solid(0xF0101014));
        List<net.minecraft.util.FormattedCharSequence> lines = new ArrayList<>();
        for (String line : ClientRules.log()) lines.addAll(font.split(Component.literal(line), area.width() - 10));
        if (lines.isEmpty()) lines.addAll(font.split(Component.translatable("rulix.log.empty"), area.width() - 10));
        int most = (area.height() - 6) / 10, first = Math.max(0, lines.size() - most);
        for (int i = first; i < lines.size(); i++) ctx.text(font, lines.get(i), area.left() + 5, area.top() + 4 + (i - first) * 10, 0xFFCCCCCC, false);
    }

    /** One line below the canvas, with the most important thing to know. */
    private void drawStatus(GuiGraphicsExtractor ctx, ScreenRectangle area) {
        String text = "";
        int color = 0xFF999999;
        if (message != null && Util.getMillis() < messageUntil) {
            text = message;
            color = 0xFFFFE080;
        } else if (!ClientOptions.is(RuleOption.RULES_ON)) {
            text = tr("rules_off");
            color = 0xFFFFB050;
        } else if (rule != null && ClientRules.stopped(rule.id) != null) {
            text = tr("stopped", ClientRules.stopped(rule.id));
            color = 0xFFFF7070;
        } else if (rule != null && !canvas.mistakes().isEmpty()) {
            text = canvas.mistakes().values().iterator().next();
            color = 0xFFFF7070;
        } else if (rule != null && !ClientRules.canEdit(rule)) text = tr("read_only");
        else if (rule != null) text = tr("help");
        int room = logButton.getX() - area.left() - 4, y = logButton.getY() + 4;
        ctx.text(font, Look.cut(font, text, room), area.left(), y, color, false);
        if (font.width(text) > room && ctx.mouseY() >= y - 4 && ctx.mouseX() >= area.left() && ctx.mouseX() < area.left() + room)
            ctx.setTooltipForNextFrame(font, font.split(Component.literal(text), 220), ctx.mouseX(), ctx.mouseY());
    }

    // ------------------------------------------------------------------ closing

    @Override
    public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public void removed() {
        finishWriting();
        ClientRules.saveAll();
        if (ClientPlayNetworking.canSend(Payloads.Watch.ID)) ClientPlayNetworking.send(new Payloads.Watch(false));
    }

    /** Also when coming back from the options. */
    @Override
    public void added() {
        super.added();
        if (canvas != null) ClientPlayNetworking.send(new Payloads.Watch(true));
    }

    @Override
    public boolean isPauseScreen() { return PersonalOptions.pause && !testing; }
}
