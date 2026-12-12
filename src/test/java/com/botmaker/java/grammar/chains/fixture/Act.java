// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.chains.fixture;

import com.botmaker.bot.chains.Chains;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/**
 * The spike's {@code Do}, woven at {@code process-test-classes}: factories and links, no mark, no declaration.
 *
 * @param input   what is pressed
 * @param serves  the marks it serves, added to by each {@code serves}
 * @param then    what runs after it
 * @param until   when it stops
 * @param rankedBy how the ways are ranked
 * @param ways    the ways the screen shows
 * @param checked what {@link #check} found
 * @param needs   what it needs, marks or conditions
 */
public record Act(Tag input, List<Mark> serves, Label then, Condition until, Order rankedBy, List<Way> ways,
                  boolean checked, List<Object> needs) {

    /** A test the reader holds as its text. */
    public interface Condition {
        boolean holds();
    }

    /** An order the reader holds as its text. */
    public interface Order {
        List<String> order();
    }

    /** One way the screen shows; a bot's own enum implements it. */
    public interface Way {}

    private static final Act NONE = new Act(null, List.of(), null, null, null, List.of(), false, List.of());

    /** A shared value: every call answers the same object. */
    public static Act none() {
        return NONE;
    }

    public Act wait(Condition condition) {
        return needs(condition);
    }

    public Act wait(int seconds) {
        List<Object> all = new ArrayList<>(needs);
        all.add(seconds);
        return new Act(input, serves, then, until, rankedBy, ways, checked, all);
    }

    public Act wait(double seconds) {
        List<Object> all = new ArrayList<>(needs);
        all.add(seconds);
        return new Act(input, serves, then, until, rankedBy, ways, checked, all);
    }

    public Act needs(Mark mark) {
        List<Object> all = new ArrayList<>(needs);
        all.add("one " + mark);
        return new Act(input, serves, then, until, rankedBy, ways, checked, all);
    }

    public static Act press(Tag input) {
        return new Act(input, List.of(), null, null, null, List.of(), false, List.of());
    }

    public static Act pressFirst(Order order, Way way, Tag input) {
        return new Act(input, List.of(), null, null, order, List.of(way), false, List.of());
    }

    public Act or(Way way, Tag tag) {
        List<Way> all = new ArrayList<>(ways);
        all.add(way);
        return new Act(input, serves, then, until, rankedBy, all, checked, needs);
    }

    /** A link taking a list of values that have links of their own: {@code .shows(List.of(new Shot("a").frames(3)))}. */
    public Act shows(List<Shot> shots) {
        List<Object> all = new ArrayList<>(needs);
        all.addAll(shots);
        return new Act(input, serves, then, until, rankedBy, ways, checked, all);
    }

    public Act serves(Mark... marks) {
        List<Mark> all = new ArrayList<>(serves);
        all.addAll(Arrays.asList(marks));
        return new Act(input, all, then, until, rankedBy, ways, checked, needs);
    }

    @Chains.Says("Runs the label after it.")
    public Act then(Label label) {
        return new Act(input, serves, label, until, rankedBy, ways, checked, needs);
    }

    /** A link given its label late, as {@code Goal.done(() -> …)} is: it asks the supplier at once. */
    public Act later(Supplier<Label> label) {
        return then(label.get());
    }

    public Act until(Condition condition) {
        return new Act(input, serves, then, condition, rankedBy, ways, checked, needs);
    }

    /** A link that uses its argument: on a stand-in it throws. */
    public Act check(Checked test) {
        return new Act(input, serves, then, until, rankedBy, ways, test.check(), needs);
    }

    public Act needs(Mark... marks) {
        List<Object> all = new ArrayList<>(needs);
        all.addAll(Arrays.asList(marks));
        return new Act(input, serves, then, until, rankedBy, ways, checked, all);
    }

    public Act needs(Condition... conditions) {
        List<Object> all = new ArrayList<>(needs);
        all.addAll(Arrays.asList(conditions));
        return new Act(input, serves, then, until, rankedBy, ways, checked, all);
    }
}
