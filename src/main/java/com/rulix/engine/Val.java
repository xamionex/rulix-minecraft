package com.rulix.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.stream.Collectors;

/** A value in a rule. Characters are numbers too, the ones that the game gives to its entities. */
public sealed interface Val {
    Bool TRUE = new Bool(true), FALSE = new Bool(false);
    /** Nobody, or nothing found. */
    Num NOBODY = new Num(-1);

    record Num(double value) implements Val {}
    record Bool(boolean value) implements Val {}
    record Str(String value) implements Val {}
    record Many(List<Val> items) implements Val {}

    /** Adding 0 turns -0 into 0, which would be a different value otherwise. */
    static Val of(double value) { return new Num(value + 0.0); }
    static Val of(boolean value) { return value ? TRUE : FALSE; }
    static Val of(String value) { return new Str(value); }
    static Val of(List<Val> items) { return new Many(List.copyOf(items)); }

    default double number() {
        return switch (this) {
            case Num n -> n.value;
            case Bool b -> b.value ? 1 : 0;
            default -> throw new RuleException("expected a number, got " + display());
        };
    }

    /** For everything the game would choke on otherwise. */
    default double finite() {
        double n = number();
        if (!Double.isFinite(n)) throw new RuleException("this is not a normal number");
        return n;
    }

    default String string() { return this instanceof Str s ? s.value : display(); }

    default List<Val> list() {
        if (this instanceof Many m) return m.items;
        throw new RuleException("expected a list, got " + display());
    }

    default boolean truthy() {
        return switch (this) {
            case Bool b -> b.value;
            case Num n -> n.value != 0;
            case Str s -> !s.value.isEmpty();
            case Many m -> !m.items.isEmpty();
        };
    }

    default String display() {
        return switch (this) {
            case Num n -> format(n.value);
            case Bool b -> String.valueOf(b.value);
            case Str s -> "\"" + s.value + "\"";
            case Many m -> m.items.stream().limit(50).map(Val::display).collect(Collectors.joining(", ", "[", m.items.size() > 50 ? ", ...]" : "]"));
        };
    }

    /** Players read this, so the long tail of a fraction is left out. */
    private static String format(double value) {
        if (!Double.isFinite(value)) return String.valueOf(value);
        BigDecimal short_ = BigDecimal.valueOf(value).setScale(Math.abs(value) < 1 ? 4 : 2, RoundingMode.HALF_UP).stripTrailingZeros();
        return short_.signum() == 0 ? "0" : short_.toPlainString();
    }
}
