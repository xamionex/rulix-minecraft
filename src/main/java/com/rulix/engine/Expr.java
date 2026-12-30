package com.rulix.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** What's written in a field of a node, like amount * 2 or "zombie". */
public sealed interface Expr {
    int MAX_LENGTH = 1000;

    record Literal(Val value) implements Expr {}
    record Name(String name) implements Expr {}
    record ListOf(List<Expr> items) implements Expr {}
    record Unary(String op, Expr of) implements Expr {}
    record Binary(String op, Expr left, Expr right) implements Expr {}
    record Choose(Expr condition, Expr yes, Expr no) implements Expr {}
    record Call(String name, List<Expr> args) implements Expr {}

    static Expr parse(String text) {
        if (text.length() > MAX_LENGTH) throw new RuleException("this is too long");
        return new Parser(text).all();
    }

    static String quote(String text) { return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""; }

    /** @return the text if this is nothing but a text in quotes, or null */
    static String literalText(String expression) {
        try {
            return parse(expression) instanceof Literal(Val.Str(String value)) ? value : null;
        } catch (RuleException e) {
            return null;
        }
    }

    /** Calls this for every part, also itself. */
    default void visit(Consumer<Expr> visitor) {
        visitor.accept(this);
        switch (this) {
            case ListOf l -> l.items.forEach(e -> e.visit(visitor));
            case Unary u -> u.of.visit(visitor);
            case Binary b -> { b.left.visit(visitor); b.right.visit(visitor); }
            case Choose c -> { c.condition.visit(visitor); c.yes.visit(visitor); c.no.visit(visitor); }
            case Call c -> c.args.forEach(e -> e.visit(visitor));
            case Literal l -> {}
            case Name n -> {}
        }
    }

    final class Parser {
        private static final int MAX_DEPTH = 60;
        /** From the weakest to the strongest. */
        private static final String[][] LEVELS = {{"or", "||"}, {"and", "&&"}, {"==", "!=", "<=", ">=", "<", ">"}, {"+", "-"}, {"*", "/", "%"}};

        private final String text;
        private int at, depth;

        private Parser(String text) { this.text = text; }

        private Expr all() {
            Expr e = choose();
            space();
            if (at < text.length()) throw new RuleException("did not expect '" + text.charAt(at) + "' here");
            return e;
        }

        private void space() {
            while (at < text.length() && Character.isWhitespace(text.charAt(at))) at++;
        }

        private static boolean isWord(char c) { return Character.isLetterOrDigit(c) || c == '_'; }

        private boolean take(String symbol) {
            space();
            if (!text.startsWith(symbol, at)) return false;
            int end = at + symbol.length();
            if (isWord(symbol.charAt(0)) && end < text.length() && isWord(text.charAt(end))) return false;
            at = end;
            return true;
        }

        private void need(String symbol) {
            if (!take(symbol)) throw new RuleException("a " + symbol + " is missing");
        }

        private Expr choose() {
            if (++depth > MAX_DEPTH) throw new RuleException("this has too many brackets");
            Expr condition = binary(0);
            if (take("?")) {
                Expr yes = choose();
                need(":");
                condition = new Choose(condition, yes, choose());
            }
            depth--;
            return condition;
        }

        private Expr binary(int level) {
            if (level == LEVELS.length) return unary();
            Expr left = binary(level + 1);
            while (true) {
                String found = null;
                for (String op : LEVELS[level]) {
                    if (take(op)) {
                        found = op;
                        break;
                    }
                }
                if (found == null) return left;
                left = new Binary(found.equals("||") ? "or" : found.equals("&&") ? "and" : found, left, binary(level + 1));
            }
        }

        private Expr unary() {
            boolean not = take("not");
            if (!not) {
                space();
                not = !text.startsWith("!=", at) && take("!");
            }
            if (!not && !take("-")) return value();
            if (++depth > MAX_DEPTH) throw new RuleException("this has too many signs");
            Expr of = unary();
            depth--;
            return not ? new Unary("not", of) : of instanceof Literal(Val.Num(double n)) ? new Literal(Val.of(-n)) : new Unary("-", of);
        }

        private Expr value() {
            space();
            if (at >= text.length()) throw new RuleException(text.isBlank() ? "this is empty" : "something is missing at the end");
            char c = text.charAt(at);
            if (take("(")) {
                Expr e = choose();
                need(")");
                return e;
            }
            if (take("[")) return new ListOf(items("]"));
            if (c == '"' || c == '\'') return new Literal(Val.of(quoted(c)));
            int start = at;
            if (Character.isDigit(c) || c == '.') {
                while (at < text.length() && (Character.isDigit(text.charAt(at)) || text.charAt(at) == '.')) at++;
                try {
                    return new Literal(Val.of(Double.parseDouble(text.substring(start, at))));
                } catch (NumberFormatException e) {
                    throw new RuleException(text.substring(start, at) + " is not a number");
                }
            }
            while (at < text.length() && isWord(text.charAt(at))) at++;
            String word = text.substring(start, at);
            if (word.isEmpty()) throw new RuleException("did not expect '" + c + "' here");
            if (word.equals("true") || word.equals("false")) return new Literal(Val.of(word.equals("true")));
            return take("(") ? new Call(word, items(")")) : new Name(word);
        }

        private List<Expr> items(String end) {
            List<Expr> items = new ArrayList<>();
            if (take(end)) return items;
            do items.add(choose()); while (take(","));
            need(end);
            return items;
        }

        private String quoted(char quote) {
            StringBuilder out = new StringBuilder();
            for (at++; at < text.length(); at++) {
                char c = text.charAt(at);
                if (c == quote) {
                    at++;
                    return out.toString();
                }
                if (c == '\\' && at + 1 < text.length()) {
                    c = text.charAt(++at);
                    if (c == 'n') c = '\n';
                }
                out.append(c);
            }
            throw new RuleException("a " + quote + " is missing at the end of the text");
        }
    }
}
