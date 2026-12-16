// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr.fixture;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * A plain plugin type built by a chain, as the SDK's {@code Do} is: no annotation, no weaving. Each step answers a new
 * {@code Do}, so a value the host evaluates shares nothing with another.
 */
public final class Do {

    /** A picture the bot declares as a constant ({@code Pictures.OK}). */
    public record Picture(String path) {}

    /** A goal the bot declares as a constant ({@code Goals.SIGNED_IN}). */
    public record Goal(String name) {}

    /** A test the bot writes as a method reference ({@code Facts::x}). */
    @FunctionalInterface
    public interface Condition {
        boolean holds();
    }

    /** A text the bot reads from a parameter ({@code Farm::name}). */
    @FunctionalInterface
    public interface Text {
        String text();
    }

    private final Picture picture;
    private final List<Goal> goals;
    private final String order;
    private final Condition check;
    private final Text says;
    private final int from;
    private final int to;

    private Do(Picture picture, List<Goal> goals, String order, Condition check, Text says, int from, int to) {
        this.picture = picture;
        this.goals = List.copyOf(goals);
        this.order = order;
        this.check = check;
        this.says = says;
        this.from = from;
        this.to = to;
    }

    public static Do press(Picture picture) {
        return new Do(picture, List.of(), "", null, null, 0, 0);
    }

    public Do serves(Goal... goals) {
        List<Goal> more = new ArrayList<>(this.goals);
        more.addAll(List.of(goals));
        return new Do(picture, more, order, check, says, from, to);
    }

    public Do first() {
        return new Do(picture, goals, "first", check, says, from, to);
    }

    public Do last() {
        return new Do(picture, goals, "last", check, says, from, to);
    }

    public Do check(Condition condition) {
        return new Do(picture, goals, order, condition, says, from, to);
    }

    public Do says(Text text) {
        return new Do(picture, goals, order, check, text, from, to);
    }

    /** A step taking a list of chained values, as the SDK's {@code Button.looks(List<Look>)}. */
    public Do after(List<Do> before) {
        return new Do(picture, goals, "after " + before.size(), check, says, from, to);
    }

    /** A step taking constants declared after this one, as the SDK's {@code Do.over(Supplier<Do>...)}. */
    @SafeVarargs
    public final Do over(Supplier<Goal>... later) {
        return new Do(picture, goals, "over " + later.length, check, says, from, to);
    }

    public Do between(int from, int to) {
        return new Do(picture, goals, order, check, says, from, to);
    }

    /** Overloads Java picks between for a literal {@code 5}: the primitive one, with no boxing. */
    public Do times(int count) {
        return new Do(picture, goals, "int", check, says, from, to);
    }

    public Do times(Object count) {
        return new Do(picture, goals, "Object", check, says, from, to);
    }

    public Picture picture() {
        return picture;
    }

    public List<Goal> goals() {
        return goals;
    }

    public String order() {
        return order;
    }

    public int from() {
        return from;
    }

    public int to() {
        return to;
    }
}
