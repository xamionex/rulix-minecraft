package com.rulix.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.rulix.client.style.Styles;
import com.rulix.engine.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.util.*;
import java.util.function.Consumer;

/** The nodes of one rule or of one of its functions, and everything that the mouse and the keys do with them. */
final class GraphCanvas {
    private enum Drag { NONE, PAN, MOVE, SELECT, LINK }

    private static final int GRID = 25;
    /** How long a node lights up after it ran, in milliseconds. */
    private static final long GLOW = 700;

    /** What was copied last. It also works between rules. */
    private static List<Node> copied = List.of();
    private static List<Graph.Link> copiedLinks = List.of();

    private final RulesScreen screen;
    private final Font font;
    private int x, y, width, height;

    private Rule rule;
    /** The id of a function of the rule, or null for the rule itself. */
    private String function;
    /** Where the middle of the nodes is on the screen, from the corner of the canvas. */
    private double panX, panY;
    private double zoom = 1;
    private final Set<String> selected = new LinkedHashSet<>();
    /** Has to be made again after every change. */
    private Map<String, NodeBox> boxes;
    private Map<String, String> mistakes = Map.of();

    private Drag drag = Drag.NONE;
    private double startX, startY, lastX, lastY;
    private boolean moved, frameSoon;
    private NodeBox.Port from;
    /** Was this line taken off its end? Then it's gone if it doesn't get a new one. */
    private boolean detached;

    GraphCanvas(RulesScreen screen, Font font) {
        this.screen = screen;
        this.font = font;
    }

    void place(int x, int y, int width, int height) {
        // what's in the middle stays there when the list of formulas opens
        if (this.width > 0) panX += (width - this.width) / 2.0;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        if (frameSoon) start();
    }

    /** Opens a rule or a function. */
    void open(Rule rule, String function) {
        this.rule = rule;
        this.function = function;
        selected.clear();
        drag = Drag.NONE;
        refresh();
        start();
    }

    /** Shows all nodes, or only the first ones if they would be too small to read. */
    private void start() {
        frame();
        double readable = Math.min(1, Math.ceil(0.6 / pixel()) * pixel());
        if (frameSoon || boxes().isEmpty() || zoom >= readable) return;
        NodeBox first = boxes().values().stream().min(Comparator.comparingDouble(b -> b.node().x + b.node().y)).orElseThrow();
        zoom = readable;
        panX = 15 - first.node().x * zoom;
        panY = Math.min(height / 3.0, 40) - first.node().y * zoom;
    }

    /** After something changed. */
    void refresh() {
        boxes = null;
        if (rule == null) return;
        if (function != null && !rule.script.functions.containsKey(function)) {
            open(rule, null);
            return;
        }
        mistakes = Validator.check(rule.script);
        selected.retainAll(graph().nodes.keySet());
    }

    /** The same rule after someone else changed it, without moving the view. */
    void replace(Rule fresh, String function) {
        rule = fresh;
        this.function = function;
        refresh();
    }

    /** When someone else changed it, whatever is being dragged may be gone. */
    void stopDragging() { drag = Drag.NONE; }

    String function() { return function; }

    Map<String, String> mistakes() { return mistakes; }

    ScreenRectangle area() { return new ScreenRectangle(x, y, width, height); }

    /** For the tutorial and tests. @return where this node is on the screen */
    ScreenRectangle areaOf(String node) {
        NodeBox box = boxes().get(node);
        if (box == null) return null;
        return new ScreenRectangle((int) screenX(box.node().x), (int) screenY(box.node().y), (int) (NodeBox.WIDTH * zoom), (int) (box.height() * zoom));
    }

    private Graph graph() { return function == null ? rule.script.graph : rule.script.functions.get(function).graph; }

    private Map<String, NodeBox> boxes() {
        if (boxes != null) return boxes;
        boxes = new LinkedHashMap<>();
        if (rule == null) return boxes;
        Graph graph = graph();
        for (Node n : graph.nodes.values()) boxes.put(n.id, NodeBox.of(n, rule.script, graph, font));
        return boxes;
    }

    private boolean canEdit() { return rule != null && ClientRules.canEdit(rule); }

    private void changed() {
        refresh();
        screen.edited();
    }

    // ------------------------------------------------------------------ positions

    boolean isInside(double mx, double my) { return mx >= x && mx < x + width && my >= y && my < y + height; }

    private double screenX(double wx) { return x + panX + wx * zoom; }

    private double screenY(double wy) { return y + panY + wy * zoom; }

    private double worldX(double mx) { return (mx - x - panX) / zoom; }

    private double worldY(double my) { return (my - y - panY) / zoom; }

    private static double pixel() { return 1.0 / Math.max(1, Minecraft.getInstance().getWindow().getGuiScale()); }

    /** Sizes where every pixel of a letter is the same number of pixels of the screen. */
    private static List<Double> zooms() {
        int scale = Math.max(1, (int) Minecraft.getInstance().getWindow().getGuiScale());
        List<Double> out = new ArrayList<>(List.of(0.12));
        if (scale > 4) out.add(0.5 / scale);
        for (int i = 1; i <= 3 * scale; i++) {
            out.add((double) i / scale);
            if (scale < 3) out.add((i + 0.5) / scale);
        }
        if (scale < 3) out.add(0.5 / scale);
        return out.stream().distinct().sorted().toList();
    }

    void zoom(double mx, double my, int steps) {
        List<Double> all = zooms();
        int at = 0;
        for (int i = 0; i < all.size(); i++) if (Math.abs(all.get(i) - zoom) < Math.abs(all.get(at) - zoom)) at = i;
        double wx = worldX(mx), wy = worldY(my);
        zoom = all.get(Math.clamp(at + steps, 0, all.size() - 1));
        panX = mx - x - wx * zoom;
        panY = my - y - wy * zoom;
    }

    /** Shows all nodes. */
    void frame() {
        frameSoon = width == 0;
        if (frameSoon || boxes().isEmpty()) return;
        double left = Double.MAX_VALUE, top = left, right = -left, bottom = -left;
        for (NodeBox b : boxes().values()) {
            left = Math.min(left, b.node().x);
            top = Math.min(top, b.node().y);
            right = Math.max(right, b.node().x + NodeBox.WIDTH);
            bottom = Math.max(bottom, b.node().y + b.height());
        }
        double most = Math.min(1, Math.min((width - 24) / (right - left), (height - 24) / (bottom - top)));
        zoom = zooms().getFirst();
        for (double z : zooms()) if (z <= most) zoom = z;
        panX = width / 2.0 - (left + right) / 2 * zoom;
        panY = height / 2.0 - (top + bottom) / 2 * zoom;
    }

    // ------------------------------------------------------------------ what's at a place

    private NodeBox nodeAt(double mx, double my) {
        double wx = worldX(mx), wy = worldY(my);
        NodeBox found = null;
        // the selected ones are on top, and otherwise the last one
        for (NodeBox b : boxes().values()) {
            if (wx < b.node().x || wx >= b.node().x + NodeBox.WIDTH || wy < b.node().y || wy >= b.node().y + b.height()) continue;
            if (found == null || selected.contains(b.node().id) || !selected.contains(found.node().id)) found = b;
        }
        return found;
    }

    private NodeBox.Port portAt(double mx, double my) {
        double best = Math.max(5, 7 * zoom);
        NodeBox.Port found = null;
        for (NodeBox b : boxes().values()) {
            for (NodeBox.Port p : b.ports()) {
                double distance = Math.hypot(screenX(b.node().x + p.x()) - mx, screenY(b.node().y + p.y()) - my);
                // while a line is being drawn, only the ones where it can go
                if (distance >= best || drag == Drag.LINK && !from.fits(p)) continue;
                best = distance;
                found = p;
            }
        }
        return found;
    }

    /** @return x and y of both ends on the screen, or null if a node doesn't have this port any more */
    private double[] ends(Graph.Link link) {
        NodeBox a = boxes().get(link.from()), b = boxes().get(link.to());
        NodeBox.Port p = a == null ? null : a.port(link.fromPort(), true), q = b == null ? null : b.port(link.toPort(), false);
        if (p == null || q == null) return null;
        return new double[]{screenX(a.node().x + p.x()), screenY(a.node().y + p.y()), screenX(b.node().x + q.x()), screenY(b.node().y + q.y())};
    }

    private float[] curve(double x0, double y0, double x1, double y1) {
        double reach = Math.max(Math.min(30 * zoom, Math.hypot(x1 - x0, y1 - y0) / 3), Math.abs(x1 - x0) / 2);
        if (x1 < x0) reach = Math.min(reach, 90 * zoom);
        int parts = Math.clamp((int) (Math.hypot(x1 - x0, y1 - y0) / 6), 8, 40);
        float[] out = new float[2 * parts + 2];
        for (int i = 0; i <= parts; i++) {
            double t = (double) i / parts, u = 1 - t, a = u * u * u, b = 3 * u * u * t, c = 3 * u * t * t, d = t * t * t;
            out[2 * i] = (float) (a * x0 + b * (x0 + reach) + c * (x1 - reach) + d * x1);
            out[2 * i + 1] = (float) (a * y0 + b * y0 + c * y1 + d * y1);
        }
        return out;
    }

    private Graph.Link linkAt(double mx, double my) {
        for (Graph.Link link : graph().links) {
            double[] e = ends(link);
            if (e == null) continue;
            float[] points = curve(e[0], e[1], e[2], e[3]);
            for (int i = 0; i + 3 < points.length; i += 2) {
                double dx = points[i + 2] - points[i], dy = points[i + 3] - points[i + 1], length = dx * dx + dy * dy;
                double t = length == 0 ? 0 : Math.clamp(((mx - points[i]) * dx + (my - points[i + 1]) * dy) / length, 0, 1);
                if (Math.hypot(points[i] + t * dx - mx, points[i + 1] + t * dy - my) < 4) return link;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ mouse

    void mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (rule == null) return;
        startX = lastX = event.x();
        startY = lastY = event.y();
        moved = false;
        if (!event.isLeftMouse()) {
            drag = Drag.PAN;
            return;
        }
        NodeBox.Port port = portAt(event.x(), event.y());
        if (port != null && canEdit()) {
            startLink(port);
            return;
        }
        NodeBox box = nodeAt(event.x(), event.y());
        if (box == null) {
            if (doubleClick && canEdit()) {
                addMenu(event.x(), event.y(), null);
                return;
            }
            if (!event.hasShiftDown()) selected.clear();
            drag = Drag.SELECT;
            return;
        }
        double inX = worldX(event.x()) - box.node().x, inY = worldY(event.y()) - box.node().y;
        String id = box.node().id;
        if (canEdit()) {
            for (NodeBox.Row row : box.rows()) {
                if (row.kind() == NodeBox.Kind.BRANCHES && inY >= row.y() && inY < row.y() + NodeBox.ROW) {
                    changeBranches(box.node(), inX < NodeBox.WIDTH / 2.0 ? 1 : -1);
                    return;
                }
                if (!row.isField(inX, inY)) continue;
                select(id);
                openField(box, row);
                return;
            }
        }
        if (event.hasShiftDown()) {
            if (!selected.remove(id)) selected.add(id);
        } else if (!selected.contains(id)) select(id);
        drag = Drag.MOVE;
    }

    private void select(String id) {
        selected.clear();
        selected.add(id);
    }

    private void startLink(NodeBox.Port port) {
        detached = false;
        from = port;
        drag = Drag.LINK;
        Graph.Link link = port.out() || port.exec() ? null : graph().incoming(port.node(), port.key());
        NodeBox.Port other = link == null || !boxes().containsKey(link.from()) ? null : boxes().get(link.from()).port(link.fromPort(), true);
        if (other == null) return;
        graph().links.remove(link);
        from = other;
        detached = true;
        refresh();
    }

    boolean isDragging() { return drag != Drag.NONE; }

    void mouseDragged(MouseButtonEvent event) {
        double dx = event.x() - lastX, dy = event.y() - lastY;
        lastX = event.x();
        lastY = event.y();
        // a hand is never completely still
        if (!moved && Math.hypot(lastX - startX, lastY - startY) < 2) return;
        if (!moved) {
            dx = lastX - startX;
            dy = lastY - startY;
        }
        moved = true;
        if (drag == Drag.PAN) {
            panX += dx;
            panY += dy;
        }
        if (drag == Drag.MOVE && canEdit()) {
            for (String id : selected) {
                Node node = graph().nodes.get(id);
                node.x += (float) (dx / zoom);
                node.y += (float) (dy / zoom);
            }
        }
    }

    void mouseReleased(MouseButtonEvent event) {
        Drag was = drag;
        drag = Drag.NONE;
        switch (was) {
            case PAN -> { if (!moved && event.isRightMouse()) rightClicked(event.x(), event.y()); }
            case MOVE -> {
                if (!moved || !canEdit()) break;
                for (String id : selected) {
                    Node node = graph().nodes.get(id);
                    node.x = Math.round(node.x / 5) * 5;
                    node.y = Math.round(node.y / 5) * 5;
                }
                changed();
            }
            case SELECT -> {
                if (!moved) break;
                double left = worldX(Math.min(startX, lastX)), right = worldX(Math.max(startX, lastX)), top = worldY(Math.min(startY, lastY)), bottom = worldY(Math.max(startY, lastY));
                for (NodeBox b : boxes().values())
                    if (b.node().x < right && b.node().x + NodeBox.WIDTH > left && b.node().y < bottom && b.node().y + b.height() > top) selected.add(b.node().id);
            }
            case LINK -> endLink(event.x(), event.y());
            case NONE -> {}
        }
    }

    private void endLink(double mx, double my) {
        drag = Drag.LINK;
        NodeBox.Port port = portAt(mx, my);
        drag = Drag.NONE;
        NodeBox box = nodeAt(mx, my);
        if (port == null && box != null) port = box.ports().stream().filter(from::fits).findFirst().orElse(null);
        if (port != null) {
            connect(from, port);
            changed();
        } else if (detached) changed();
        else if (moved && box == null) addMenu(mx, my, from);
    }

    private void connect(NodeBox.Port a, NodeBox.Port b) {
        NodeBox.Port out = a.out() ? a : b, in = a.out() ? b : a;
        graph().connect(new Graph.Link(out.node(), out.key(), in.node(), in.key()));
    }

    private void rightClicked(double mx, double my) {
        if (!canEdit()) return;
        NodeBox box = nodeAt(mx, my);
        if (box != null) {
            if (!selected.contains(box.node().id)) select(box.node().id);
            nodeMenu(box, mx, my);
            return;
        }
        Graph.Link link = linkAt(mx, my);
        if (link != null) {
            graph().links.remove(link);
            changed();
        } else addMenu(mx, my, null);
    }

    void mouseScrolled(double mx, double my, double by) { zoom(mx, my, by > 0 ? 1 : -1); }

    // ------------------------------------------------------------------ menus

    private static String tr(String id, Object... values) { return RulesScreen.tr(id, values); }

    private void nodeMenu(NodeBox box, double mx, double my) {
        List<Popup.Entry> entries = new ArrayList<>();
        if (box.node().is(Node.EVENT)) entries.add(new Popup.Entry(tr("test"), () -> screen.test(box.node().id)));
        entries.add(new Popup.Entry("", tr("duplicate"), "Ctrl+D", "", this::duplicate));
        entries.add(new Popup.Entry("", tr("copy"), "Ctrl+C", "", this::copy));
        entries.add(new Popup.Entry("", tr("delete"), "Del", "", this::delete));
        screen.open(entries, mx, my);
    }

    /** In the middle of what's visible. */
    void addMenu() { if (canEdit()) addMenu(x + width / 2.0 - 75 * zoom, y + height / 3.0, null); }

    /** The same for one that was chosen already. */
    void addNode(String kind, String name) {
        if (!canEdit() || function != null && kind.equals(Node.EVENT)) return;
        List<Popup.Entry> entries = new ArrayList<>();
        add(entries, worldX(x + width / 2.0) - NodeBox.WIDTH / 2.0, worldY(y + height / 3.0), null, kind, name, "");
        if (!entries.isEmpty()) entries.getFirst().action().run();
    }

    /** @param link where the new node gets connected, or null */
    private void addMenu(double mx, double my, NodeBox.Port link) {
        double wx = worldX(mx), wy = worldY(my);
        List<Popup.Entry> entries = new ArrayList<>();
        NodeList list = NodeList.ALL;
        if (function == null) list.events.values().forEach(i -> add(entries, wx, wy, link, Node.EVENT, i.name(), i.name()));
        for (String kind : NodeList.STEPS) add(entries, wx, wy, link, kind, "", kind);
        if (function != null) add(entries, wx, wy, link, "return", "", "return");
        for (String kind : NodeList.VALUES) add(entries, wx, wy, link, kind, "", kind);
        list.functions.values().forEach(i -> add(entries, wx, wy, link, i.returns() ? Node.QUERY : Node.CALL, i.name(), i.name()));
        rule.script.functions.forEach((id, f) -> {
            add(entries, wx, wy, link, Node.CALL_OWN, id, tr("as_step"));
            add(entries, wx, wy, link, Node.QUERY_OWN, id, tr("as_value"));
        });
        screen.open(entries, mx, my);
    }

    private void add(List<Popup.Entry> entries, double wx, double wy, NodeBox.Port link, String kind, String name, String hint) {
        Node node = NodeList.ALL.create(graph().freeId(), kind, name, rule.script);
        NodeList.Shape shape = NodeList.ALL.shape(node, rule.script);
        if (shape == null) return;
        NodeBox.Port port = link == null ? null : NodeBox.of(node, rule.script, graph(), font).ports().stream().filter(link::fits).findFirst().orElse(null);
        if (link != null && port == null) return;
        entries.add(new Popup.Entry(shape.category(), shape.title(), hint, shape.doc(), () -> {
            node.x = Math.round((wx - (port == null ? 0 : port.x())) / 5) * 5;
            node.y = Math.round((wy - (port == null ? 0 : port.y())) / 5) * 5;
            graph().add(node);
            if (port != null) connect(link, port);
            select(node.id);
            changed();
        }));
    }

    // ------------------------------------------------------------------ fields

    private void changeBranches(Node node, int by) {
        int count = Math.clamp(node.branches + by, 1, Node.MAX_BRANCHES);
        if (count == node.branches) return;
        node.branches = count;
        String input = "cond" + (count - 1), gone = "cond" + count, goneOut = "then" + count;
        if (by > 0) node.inputs.put(input, "false");
        else {
            node.inputs.remove(gone);
            graph().links.removeIf(l -> l.to().equals(node.id) && l.toPort().equals(gone) || l.from().equals(node.id) && l.fromPort().equals(goneOut));
        }
        changed();
    }

    private void openField(NodeBox box, NodeBox.Row row) {
        Node node = box.node();
        switch (row.kind()) {
            case VARIABLE -> {
                Consumer<String> set = name -> setVariable(node, name);
                if (node.is("let") || node.is("for_each")) write(box, row, FieldEditor.NAME, node.variable, set);
                else {
                    List<Popup.Entry> entries = new ArrayList<>();
                    for (String v : new TreeSet<>(Validator.variables(rule.script))) entries.add(new Popup.Entry(v, () -> set.accept(v)));
                    if (entries.isEmpty()) write(box, row, FieldEditor.NAME, node.variable, set);
                    else openBelow(box, row, entries);
                }
            }
            case OPERATOR -> {
                List<Popup.Entry> entries = new ArrayList<>();
                for (String op : NodeList.OPERATORS) {
                    entries.add(new Popup.Entry("", op, tr("operator." + NodeList.OPERATORS.indexOf(op)), "", () -> {
                        node.function = op;
                        changed();
                    }));
                }
                openBelow(box, row, entries);
            }
            case INPUT -> openInput(box, row);
            default -> {}
        }
    }

    /** The lines that start at the value of a loop have its name. */
    private void setVariable(Node node, String text) {
        String name = RulesScreen.identifier(text), old = node.variable;
        if (name.isEmpty()) return;
        node.variable = name;
        graph().links.replaceAll(l -> l.from().equals(node.id) && l.fromPort().equals(old) ? new Graph.Link(l.from(), name, l.to(), l.toPort()) : l);
        changed();
    }

    private void openInput(NodeBox box, NodeBox.Row row) {
        Node node = box.node();
        String key = row.port().key(), type = row.port().type(), now = node.inputs.getOrDefault(key, "");
        Consumer<String> set = value -> {
            node.inputs.put(key, value);
            changed();
        };
        if (type.equals("bool") && (now.equals("true") || now.equals("false"))) {
            set.accept(now.equals("true") ? "false" : "true");
            return;
        }
        if (!Choices.has(type)) {
            write(box, row, type, now, set);
            return;
        }
        List<Popup.Entry> entries = new ArrayList<>();
        entries.add(new Popup.Entry("", tr("write"), "", tr("write.description"), () -> write(box, row, type, now, set)));
        for (Choices.Choice c : Choices.of(type, rule.script)) {
            String text = Expr.literalText(c.expression()), hint = text == null || text.equals(c.label()) ? "" : text;
            entries.add(new Popup.Entry("", c.label(), hint, "", () -> set.accept(c.expression())));
        }
        openBelow(box, row, entries);
    }

    private void openBelow(NodeBox box, NodeBox.Row row, List<Popup.Entry> entries) {
        screen.open(entries, screenX(box.node().x + row.field()), screenY(box.node().y + row.y() + NodeBox.ROW));
    }

    private void write(NodeBox box, NodeBox.Row row, String type, String text, Consumer<String> done) {
        int left = (int) Math.round(screenX(box.node().x + row.field())), top = (int) Math.round(screenY(box.node().y + row.y()));
        screen.write(type, box.title() + ": " + row.label(), text, left, top, done);
    }

    // ------------------------------------------------------------------ keys and the clipboard

    boolean keyPressed(KeyEvent event) {
        if (rule == null) return false;
        if (event.isCopy()) {
            copy();
            return true;
        }
        if (event.isSelectAll()) {
            selected.addAll(graph().nodes.keySet());
            return true;
        }
        if (event.key() == InputConstants.KEY_HOME) {
            frame();
            return true;
        }
        if (!canEdit()) return false;
        if (event.isPaste()) paste(copied, copiedLinks, worldX(lastMouseX), worldY(lastMouseY));
        else if (event.isCut()) {
            copy();
            delete();
        } else if (event.key() == InputConstants.KEY_DELETE || event.key() == InputConstants.KEY_BACKSPACE) delete();
        else if (event.key() == InputConstants.KEY_D && event.hasControlDownWithQuirk()) duplicate();
        else if (event.key() == InputConstants.KEY_SPACE) addMenu(isInside(lastMouseX, lastMouseY) ? lastMouseX : x + width / 2.0, isInside(lastMouseX, lastMouseY) ? lastMouseY : y + height / 3.0, null);
        else return false;
        return true;
    }

    private double lastMouseX, lastMouseY;

    /** A function always starts somewhere, so that node has to stay and there can only be one. */
    private List<Node> chosen() { return selected.stream().map(graph().nodes::get).filter(n -> n != null && !n.is(Node.ENTRY)).toList(); }

    private List<Graph.Link> linksBetween(List<Node> nodes) {
        Set<String> ids = new HashSet<>();
        nodes.forEach(n -> ids.add(n.id));
        return graph().links.stream().filter(l -> ids.contains(l.from()) && ids.contains(l.to())).toList();
    }

    void delete() {
        List<Node> nodes = chosen();
        if (nodes.isEmpty()) return;
        nodes.forEach(n -> graph().remove(n.id));
        changed();
    }

    private void copy() {
        List<Node> nodes = chosen();
        if (nodes.isEmpty()) return;
        copied = nodes.stream().map(n -> n.copy(n.id)).toList();
        copiedLinks = linksBetween(nodes);
    }

    private void duplicate() {
        List<Node> nodes = chosen();
        if (!nodes.isEmpty()) paste(nodes, linksBetween(nodes), left(nodes) + 20, top(nodes) + 20);
    }

    private static double left(List<Node> nodes) { return nodes.stream().mapToDouble(n -> n.x).min().orElse(0); }

    private static double top(List<Node> nodes) { return nodes.stream().mapToDouble(n -> n.y).min().orElse(0); }

    private void paste(List<Node> nodes, List<Graph.Link> links, double toX, double toY) {
        if (nodes.isEmpty()) return;
        double dx = toX - left(nodes), dy = toY - top(nodes);
        Map<String, String> ids = new HashMap<>();
        selected.clear();
        for (Node n : nodes) {
            Node copy = n.copy(graph().freeId());
            copy.x = Math.round((n.x + dx) / 5) * 5;
            copy.y = Math.round((n.y + dy) / 5) * 5;
            graph().add(copy);
            ids.put(n.id, copy.id);
            selected.add(copy.id);
        }
        for (Graph.Link l : links) graph().connect(new Graph.Link(ids.get(l.from()), l.fromPort(), ids.get(l.to()), l.toPort()));
        changed();
    }

    /** The starters that are selected, or all if there are none. */
    List<Node> starters() {
        List<Node> all = rule.script.graph.nodes.values().stream().filter(n -> n.is(Node.EVENT)).toList();
        List<Node> some = function != null ? List.of() : all.stream().filter(n -> selected.contains(n.id)).toList();
        return some.isEmpty() ? all : some;
    }

    // ------------------------------------------------------------------ drawing

    private String path(Node node) { return Script.path(function, node.id); }

    /** What's wrong with this node, or null. */
    private String error(Node node) {
        String mistake = mistakes.get(path(node));
        ClientRules.Mark mark = ClientRules.mark(rule.id, path(node));
        return mistake != null ? mistake : mark == null ? null : mark.error();
    }

    void draw(GuiGraphicsExtractor ctx) {
        int mx = ctx.mouseX(), my = ctx.mouseY();
        if (isInside(mx, my)) {
            lastMouseX = mx;
            lastMouseY = my;
        }
        ctx.fill(x, y, x + width, y + height, Styles.panel(0xD0101014));
        ctx.enableScissor(x, y, x + width, y + height);
        if (rule != null) {
            drawGrid(ctx);
            // on whole pixels of the screen, or letters get blurry
            double pixel = pixel();
            panX = Math.round(panX / pixel) * pixel;
            panY = Math.round(panY / pixel) * pixel;
            NodeBox over = drag == Drag.NONE ? nodeAt(mx, my) : null;
            drawLinks(ctx, over == null && drag == Drag.NONE && isInside(mx, my) ? linkAt(mx, my) : null);
            // the selected ones are on top
            for (NodeBox b : boxes().values()) if (!selected.contains(b.node().id)) drawNode(ctx, b, mx, my);
            for (NodeBox b : boxes().values()) if (selected.contains(b.node().id)) drawNode(ctx, b, mx, my);
            if (drag == Drag.LINK) drawNewLink(ctx, mx, my);
            if (drag == Drag.SELECT && moved) {
                int left = (int) Math.min(startX, lastX), top = (int) Math.min(startY, lastY), right = (int) Math.max(startX, lastX), bottom = (int) Math.max(startY, lastY);
                ctx.fill(left, top, right, bottom, 0x305090FF);
                ctx.outline(left, top, right - left, bottom - top, Styles.mark(0xFF70A0FF));
            }
            if (over != null && isInside(mx, my)) tooltip(ctx, over, mx, my);
        }
        ctx.disableScissor();
        ctx.outline(x - 1, y - 1, width + 2, height + 2, Styles.line(0xFF55555F));
    }

    private void drawGrid(GuiGraphicsExtractor ctx) {
        double step = GRID * zoom;
        while (step < 10) step *= 4;
        int color = Look.isLight() ? 0x14000000 : 0x14FFFFFF;
        for (double gx = Math.floorMod((long) Math.floor(panX), (long) Math.max(1, Math.round(step))); gx < width; gx += step) ctx.fill(x + (int) gx, y, x + (int) gx + 1, y + height, color);
        for (double gy = Math.floorMod((long) Math.floor(panY), (long) Math.max(1, Math.round(step))); gy < height; gy += step) ctx.fill(x, y + (int) gy, x + width, y + (int) gy + 1, color);
    }

    private static int lineColor(boolean exec) { return Styles.mark(exec ? 0xFFDDDDE6 : 0xFF59C48A); }

    private void drawLinks(GuiGraphicsExtractor ctx, Graph.Link hovered) {
        Shapes shapes = Shapes.start(ctx, area());
        float thick = (float) Math.max(1, 1.6 * zoom);
        for (Graph.Link link : graph().links) {
            double[] e = ends(link);
            if (e == null || Math.max(e[0], e[2]) < x - 100 || Math.min(e[0], e[2]) > x + width + 100) continue;
            float[] points = curve(e[0], e[1], e[2], e[3]);
            boolean exec = link.toPort().equals(Graph.EXEC_IN);
            float glow = exec ? Math.min(glow(graph().nodes.get(link.from())), glow(graph().nodes.get(link.to()))) : 0;
            if (link == hovered) shapes.curve(points, thick + 3, 0x60FF8080);
            if (glow > 0) shapes.curve(points, thick + 3, (int) (glow * 150) << 24 | 0xFFC040);
            shapes.curve(points, thick, lineColor(exec));
        }
        if (hovered != null && canEdit()) ctx.setTooltipForNextFrame(font, Component.literal(tr("link.description")), ctx.mouseX(), ctx.mouseY());
    }

    private void drawNewLink(GuiGraphicsExtractor ctx, int mx, int my) {
        NodeBox box = boxes().get(from.node());
        if (box == null) return;
        double ax = screenX(box.node().x + from.x()), ay = screenY(box.node().y + from.y()), bx = mx, by = my;
        NodeBox.Port to = portAt(mx, my);
        if (to != null) {
            Node node = boxes().get(to.node()).node();
            bx = screenX(node.x + to.x());
            by = screenY(node.y + to.y());
        }
        Shapes shapes = Shapes.start(ctx, area());
        shapes.curve(from.out() ? curve(ax, ay, bx, by) : curve(bx, by, ax, ay), (float) Math.max(1, 1.6 * zoom), lineColor(from.exec()));
        if (to != null) shapes.circle((float) bx, (float) by, (float) (5 * zoom), lineColor(from.exec()));
    }

    /** @return from 1 right after it ran to 0 */
    private float glow(Node node) {
        ClientRules.Mark mark = ClientRules.mark(rule.id, path(node));
        return mark == null ? 0 : Math.clamp(1 - (Util.getMillis() - mark.at()) / (float) GLOW, 0, 1);
    }

    private void drawNode(GuiGraphicsExtractor ctx, NodeBox box, int mx, int my) {
        Node node = box.node();
        double left = screenX(node.x), top = screenY(node.y);
        if (left > x + width + 5 || left + NodeBox.WIDTH * zoom < x - 5 || top > y + height + 5 || top + box.height() * zoom < y - 5) return;
        ctx.pose().pushMatrix();
        ctx.pose().translate((float) left, (float) top);
        ctx.pose().scale((float) zoom, (float) zoom);
        int w = NodeBox.WIDTH, h = box.height();
        float glow = glow(node);
        if (glow > 0) ctx.fill(-3, -3, w + 3, h + 3, (int) (glow * 170) << 24 | 0xFFC040);
        int edge = error(node) != null ? 0xFFFF5050 : selected.contains(node.id) ? Styles.mark(0xFF80B0FF) : Styles.line(0xFF5A5A66);
        ctx.fill(-1, -1, w + 1, h + 1, 0xFF000000 | edge);
        ctx.fill(0, 0, w, h, Look.node());
        ctx.fill(0, 0, w, NodeBox.HEADER, Look.header(box.shape() == null ? "" : box.shape().category()));
        ctx.text(font, Look.cut(font, box.title(), w - 14), 7, 3, 0xFFFFFFFF, false);
        // from far away nobody can read it
        if (zoom * Minecraft.getInstance().getWindow().getGuiScale() >= 0.7) {
            double inX = drag == Drag.NONE && isInside(mx, my) ? worldX(mx) - node.x : -1, inY = worldY(my) - node.y;
            for (NodeBox.Row row : box.rows()) drawRow(ctx, box, row, inX, inY);
        }
        ctx.pose().popMatrix();
        Shapes shapes = Shapes.start(ctx, new ScreenRectangle((int) left - 8, (int) top - 8, (int) (w * zoom) + 17, (int) (h * zoom) + 17));
        for (NodeBox.Port p : box.ports()) {
            float px = (float) (left + p.x() * zoom), py = (float) (top + p.y() * zoom), size = (float) (3.2 * zoom);
            boolean over = drag == Drag.NONE && canEdit() && Math.hypot(px - mx, py - my) < Math.max(5, 7 * zoom), fits = drag == Drag.LINK && from.fits(p);
            shapes.circle(px, py, over || fits ? size * 1.4f : size, lineColor(p.exec()));
            if (!isLinked(p)) shapes.circle(px, py, (over || fits ? size * 1.4f : size) * 0.6f, Look.node());
        }
    }

    private boolean isLinked(NodeBox.Port p) {
        for (Graph.Link l : graph().links) if (p.out() ? l.from().equals(p.node()) && l.fromPort().equals(p.key()) : l.to().equals(p.node()) && l.toPort().equals(p.key())) return true;
        return false;
    }

    private void drawRow(GuiGraphicsExtractor ctx, NodeBox box, NodeBox.Row row, double inX, double inY) {
        int w = NodeBox.WIDTH, y = row.y(), grey = 0xFFAAAAB4;
        if (row.kind() == NodeBox.Kind.OUTPUT) {
            ctx.text(font, row.label(), w - 8 - font.width(row.label()), y + 2, grey, false);
            return;
        }
        if (row.kind() == NodeBox.Kind.BRANCHES) {
            if (!canEdit()) return;
            boolean over = inX >= 0 && inY >= y && inY < y + NodeBox.ROW;
            ctx.text(font, "+ or if", 8, y + 2, over && inX < w / 2.0 ? 0xFFFFFFFF : 0xFF77777F, false);
            if (box.node().branches > 1) ctx.text(font, "- or if", w - 10 - font.width("- or if"), y + 2, over && inX >= w / 2.0 ? 0xFFFFFFFF : 0xFF77777F, false);
            return;
        }
        ctx.text(font, Look.cut(font, row.label(), row.field() == 0 ? w - 16 : row.field() - 11), 8, y + 2, grey, false);
        if (row.field() == 0) return;
        int right = w - 7;
        ctx.fill(row.field(), y + 1, right, y + NodeBox.ROW - 1, Look.field());
        if (canEdit() && row.isField(inX, inY)) ctx.fill(row.field(), y + 1, right, y + NodeBox.ROW - 1, Look.choice());
        String[] shown = shown(box.node(), row);
        ctx.text(font, Look.cut(font, shown[0], right - row.field() - 4), row.field() + 2, y + 2, shown[1] == null ? 0xFFFFFFFF : 0xFF80D8FF, false);
    }

    /** @return the text of a field, and not null if it's an expression */
    private String[] shown(Node node, NodeBox.Row row) {
        if (row.kind() == NodeBox.Kind.VARIABLE) return new String[]{node.variable, null};
        if (row.kind() == NodeBox.Kind.OPERATOR) return new String[]{node.function + "  " + tr("operator." + NodeList.OPERATORS.indexOf(node.function)), null};
        String text = node.inputs.getOrDefault(row.port().key(), ""), label = Choices.label(row.port().type(), text);
        if (label != null) return new String[]{label, null};
        String literal = Expr.literalText(text);
        if (literal != null) return new String[]{"\"" + literal + "\"", null};
        text = text.replaceAll("\\s*\n\\s*", " ");
        return new String[]{text, text.matches("-?[0-9.]*|true|false") ? null : ""};
    }

    private void tooltip(GuiGraphicsExtractor ctx, NodeBox box, int mx, int my) {
        String error = error(box.node());
        double inX = worldX(mx) - box.node().x, inY = worldY(my) - box.node().y;
        List<net.minecraft.util.FormattedCharSequence> lines = new ArrayList<>();
        if (error != null) lines.addAll(font.split(Component.literal(error).withColor(0xFF7070), 200));
        if (inY < NodeBox.HEADER && box.shape() != null) lines.addAll(font.split(Component.literal(box.shape().doc()), 200));
        for (NodeBox.Row row : box.rows()) {
            if (!row.isField(inX, inY)) continue;
            String text = shown(box.node(), row)[0];
            if (font.width(text) > NodeBox.WIDTH - 11 - row.field()) lines.addAll(font.split(Component.literal(text), 200));
        }
        if (!lines.isEmpty()) ctx.setTooltipForNextFrame(font, lines, mx, my);
    }
}
