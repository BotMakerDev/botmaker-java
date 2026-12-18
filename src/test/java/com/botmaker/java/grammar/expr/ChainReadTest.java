// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.java.grammar.BotNames;
import com.botmaker.java.grammar.SourceNode;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.java.grammar.expr.chain.fixture.Act;
import com.botmaker.java.grammar.expr.chain.fixture.Label;
import com.botmaker.java.grammar.expr.chain.fixture.Mark;
import com.botmaker.java.grammar.expr.chain.fixture.Shot;
import com.botmaker.java.grammar.expr.chain.fixture.Tag;
import com.botmaker.java.grammar.expr.chain.fixture.TwoStep;
import com.botmaker.plugin.api.value.PluginType;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * A plugin's chain read off the bot's Java with no declaration: the type's own methods are invoked, its links in
 * order, the bot's constants read through its {@link BotNames}.
 */
class ChainReadTest {

    private static final ValueGrammar EMPTY = ValueGrammar.empty();

    /** The bot's constants, as its compiled classes would answer them. */
    private static final Map<String, Object> CONSTANTS = Map.of(
            "Goals.GOOGLE_LINKED", Mark.of("google linked"),
            "Goals.X", Mark.of("x"),
            "Goals.Y", Mark.of("y"),
            "Bots.GOOGLE_CHOOSE_ACCOUNT", Label.of("choose account"),
            "Labels.HELLO", Label.of("hello"),
            "Labels.B", Label.of("b"),
            "Tags.HOME", Tag.of("home"));

    private static final BotNames NAMES = new BotNames() {
        @Override
        public Optional<Object> named(QualifiedName written) {
            return Optional.ofNullable(CONSTANTS.get(written.getFullyQualifiedName()));
        }
    };

    @Test
    void readsSpikeChain() {
        Act act = read("""
                Act.press(Tag.of("linkGoogle"))
                        .serves(Goals.GOOGLE_LINKED)   // the goal the bot cares about
                        .then(Bots.GOOGLE_CHOOSE_ACCOUNT)
                        .until(Progress::linked)""");

        assertEquals(Tag.of("linkGoogle"), act.input());
        assertEquals(List.of(Mark.of("google linked")), act.serves());
        assertEquals(Label.of("choose account"), act.then());
        assertEquals(Optional.of("Progress::linked"), StandIns.source(act.until()));
    }

    /** A lambda of no parameter stands in by its text, and answers its body read as the supplier's type. */
    @Test
    void lateLambdaAnswersItsBody() {
        Act act = read("Act.press(Tag.of(\"a\")).later(() -> Label.of(\"c\"))");
        assertEquals(Label.of("c"), act.then());
    }

    @Test
    void varargsAndTwoArgLinks() {
        Act act = read("""
                Act.pressFirst(Running::ways, TwoStep.TAP_YES, Tag.of("yes"))
                        .or(TwoStep.TAP_NO, Tag.of("no"))
                        .serves(Mark.of("a"), Mark.of("b"))""");

        assertEquals(2, act.ways().size());
        assertEquals(List.of(Mark.of("a"), Mark.of("b")), act.serves());
        assertEquals(Optional.of("Running::ways"), StandIns.source(act.rankedBy()));
    }

    /** A list argument reads each element as its own type, so an element's links read too, not only its factory. */
    @Test
    void listOfLinkedValuesReads() {
        Act act = read("Act.press(Tag.of(\"a\")).shows(List.of(new Shot(\"a.png\").frames(3)))");
        assertEquals(List.of(new Shot("a.png").frames(3)), act.needs());
    }

    @Test
    void botConstants() {
        assertEquals(Label.of("hello"), read("Act.press(Tag.of(\"a\")).then(Labels.HELLO)").then());
        assertEquals(Tag.of("home"), read("Act.press(Tags.HOME)").input());
        assertEquals(List.of(Mark.of("x")), read("Act.press(Tag.of(\"a\")).serves(Goals.X)").serves());
    }

    /** A value missing a call the bot wrote would be written back without it: such a chain reads as nothing. */
    @Test
    void throwingOrUnknownLinkLeavesTheChainUnread() {
        assertEquals(Optional.empty(), unread("Act.press(Tag.of(\"a\")).check(Facts::x).then(Labels.B)"));
        assertEquals(Optional.empty(), unread("Act.press(Tag.of(\"a\")).gone(1).then(Labels.B)"));
        assertEquals(Optional.empty(), unread("Act.none().check(Facts::x)"));
    }

    @Test
    void overloadWithBareName() {
        Act marked = read("Act.press(Tag.of(\"a\")).needs(Goals.X, Goals.Y)");
        assertEquals(List.of(Mark.of("x"), Mark.of("y")), marked.needs());

        // A method reference fits only the overload of a type a stand-in can be: Mark is sealed.
        Act conditioned = read("Act.press(Tag.of(\"a\")).needs(Facts::ok)");
        assertInstanceOf(Act.Condition.class, conditioned.needs().getFirst());
        assertEquals(Optional.of("Facts::ok"), StandIns.source(conditioned.needs().getFirst()));
    }

    @Test
    void onlyLinksRun() {
        // Reading a bot runs no method that is no link of the type: getClass() and hashCode() never run.
        assertEquals(Optional.empty(), unread("Act.press(Tag.of(\"a\")).getClass().hashCode()"));
        assertEquals(Optional.empty(), EMPTY.valueOf(Act.class, "Act.valueOf(\"x\")"));
    }

    @Test
    void literalIsNoStandIn() {
        Act act = read("Act.press(Tag.of(\"a\")).wait(5)");
        assertEquals(List.of(5), act.needs(), "wait(int), as Java picks: not a stand-in Condition, not a double");
    }

    @Test
    void fixedArityBeforeVarargs() {
        Act act = read("Act.press(Tag.of(\"a\")).needs(Mark.of(\"m\"))");
        assertEquals(List.of("one " + Mark.of("m")), act.needs());
    }

    @Test
    void botEnumConstant() {
        String source = "Act.press(Tag.of(\"a\")).or(TwoStep.TAP_YES, Tag.of(\"y\"))";

        Act unknown = read(EMPTY, source);
        assertFalse(unknown.ways().getFirst() instanceof TwoStep);
        assertEquals(Optional.of("TwoStep.TAP_YES"), StandIns.source(unknown.ways().getFirst()));

        Act known = read(ValueGrammar.of(List.of(new TwoStepType()), List.of()), source);
        assertSame(TwoStep.TAP_YES, known.ways().getFirst());
    }

    @Test
    void wholeValueConstant() {
        assertEquals(Optional.of(Label.of("hello")), EMPTY.read(Label.class, parse("Labels.HELLO"), NAMES));
    }

    @Test
    void botConstantUnknownWithNoBot() {
        assertEquals(Optional.empty(), EMPTY.read(Act.class, parse("Act.press(Tag.of(\"a\")).then(Labels.HELLO)"),
                BotNames.NONE), "no bot behind it: a constant of a final class reads as nothing");
    }

    @Test
    void unreadableFactoryReadsNothing() {
        assertEquals(Optional.empty(), EMPTY.valueOf(Act.class, "Act.press(1, 2)"));
        assertEquals(Optional.empty(), EMPTY.valueOf(Act.class, "Other.press(Tag.of(\"a\"))"));
    }

    // ---- helpers ---------------------------------------------------------------------------------------------

    private static Act read(String source) {
        return read(EMPTY, source);
    }

    private static Act read(ValueGrammar grammar, String source) {
        return (Act) unread(grammar, source).orElseThrow(() -> new AssertionError("unread: " + source));
    }

    private static Optional<Object> unread(String source) {
        return unread(EMPTY, source);
    }

    private static Optional<Object> unread(ValueGrammar grammar, String source) {
        return grammar.read(Act.class, parse(source), NAMES);
    }

    private static SourceNode parse(String source) {
        return SourceNode.parse(source).orElseThrow();
    }

    /** The bot's own enum, handed to the reader as a type it knows. */
    /** Two types whose only factories answer each other: neither is a chain, and asking ends. */
    @Test
    void factoriesAnsweringEachOtherAreNoChain() {
        assertFalse(Chains.chainType(Ping.class));
        assertFalse(Chains.chainType(Pong.class));
    }

    public static final class Ping {
        public static Pong pong() { return new Pong(); }
    }

    public static final class Pong {
        public static Ping ping() { return new Ping(); }
    }

    private static final class TwoStepType implements PluginType<TwoStep> {
        @Override public Class<TwoStep> type() { return TwoStep.class; }
        @Override public TwoStep fresh() { return TwoStep.TAP_YES; }
    }
}
