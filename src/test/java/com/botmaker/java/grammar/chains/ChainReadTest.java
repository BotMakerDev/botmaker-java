// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.chains;

import com.botmaker.bot.chains.Call;
import com.botmaker.bot.chains.Chains;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.java.grammar.chains.fixture.Act;
import com.botmaker.java.grammar.chains.fixture.Label;
import com.botmaker.java.grammar.chains.fixture.Mark;
import com.botmaker.java.grammar.chains.fixture.Shot;
import com.botmaker.java.grammar.chains.fixture.Tag;
import com.botmaker.java.grammar.chains.fixture.TwoStep;
import com.botmaker.plugin.api.value.PluginType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A plugin's chain read off the bot's Java with no declaration: the woven fixtures' own methods are invoked, and the
 * value holds the calls it was built by (spec {@code 2026-12-11-recorded-chains-design.md} § 3).
 */
class ChainReadTest {

    private static final ValueGrammar EMPTY = ValueGrammar.empty();

    @Test
    void fixturesAreWoven() {
        assertTrue(Chains.woven(Act.class), "botmaker-java's pom weaves the chains fixtures at process-test-classes");
    }

    @Test
    void readsSpikeChain() {
        Act act = read("""
                Act.press(Tag.of("linkGoogle"))
                        .serves(Goals.GOOGLE_LINKED)   // the goal the bot cares about
                        .then(Bots.GOOGLE_CHOOSE_ACCOUNT)
                        .until(Progress::linked)""");

        assertEquals(List.of("press", "serves", "then", "until"), names(act));
        assertEquals(Tag.of("linkGoogle"), act.input());
        assertEquals(List.of(Chains.named(Mark.class, "Goals.GOOGLE_LINKED")), act.serves());
        assertEquals(Chains.named(Label.class, "Bots.GOOGLE_CHOOSE_ACCOUNT"), act.then());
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

        assertEquals(List.of("pressFirst", "or", "serves"), names(act));
        assertEquals(2, act.ways().size());
        assertEquals(List.of(Mark.of("a"), Mark.of("b")), act.serves());
        assertEquals(Optional.of("Running::ways"), StandIns.source(act.rankedBy()));
        // One call per link, the varargs array as one argument.
        Call.Invoked serves = (Call.Invoked) Chains.of(act).orElseThrow().get(2);
        assertEquals(1, serves.args().size());
    }

    /** A list argument reads each element as its own type, so an element's links read too, not only its factory. */
    @Test
    void listOfLinkedValuesReads() {
        Act act = read("Act.press(Tag.of(\"a\")).shows(List.of(new Shot(\"a.png\").frames(3)))");
        assertEquals(List.of("press", "shows"), names(act));
        assertEquals(List.of(new Shot("a.png").frames(3)), act.needs());
    }

    @Test
    void finalClassConstant() {
        Act act = read("Act.press(Tag.of(\"a\")).then(Labels.HELLO)");

        assertEquals("Labels.HELLO", name(act.then()));
        assertEquals(Chains.named(Label.class, "Labels.HELLO"), act.then());
        assertNotEquals(Chains.named(Label.class, "Labels.BYE"), act.then());
    }

    @Test
    void recordConstant() {
        Act act = read("Act.press(Tags.HOME)");

        assertInstanceOf(Tag.class, act.input());
        assertEquals("Tags.HOME", name(act.input()));
    }

    @Test
    void sealedConstant() {
        Act act = read("Act.press(Tag.of(\"a\")).serves(Goals.X)");

        Mark mark = act.serves().getFirst();
        assertEquals("Goals.X", name(mark));
        assertEquals(Chains.named(Mark.class, "Goals.X"), mark);
    }

    @Test
    void throwingLinkIsOpaque() {
        Act act = read("Act.press(Tag.of(\"a\")).check(Facts::x).then(Labels.B)");

        assertEquals(Chains.named(Label.class, "Labels.B"), act.then());
        assertFalse(act.checked(), "the opaque call's effect is not in the value");
        List<Call> calls = Chains.of(act).orElseThrow();
        assertEquals(3, calls.size());
        assertEquals(new Call.Opaque("check", "check(Facts::x)"), calls.get(1));
        assertEquals(List.of("press", "check", "then"), names(act));
    }

    @Test
    void unknownLinkIsOpaque() {
        Act act = read("Act.press(Tag.of(\"a\")).gone(1).then(Labels.B)");

        assertEquals(new Call.Opaque("gone", "gone(1)"), Chains.of(act).orElseThrow().get(1));
        assertEquals(Chains.named(Label.class, "Labels.B"), act.then());
    }

    @Test
    void overloadWithBareName() {
        // Two varargs overloads take a bare name: either reads it, as a reference written back as the same name.
        Act marked = read("Act.press(Tag.of(\"a\")).needs(Goals.X, Goals.Y)");
        assertEquals(2, marked.needs().size());
        assertEquals("Goals.X", name(marked.needs().getFirst()));

        // A method reference fits only the overload of a type a stand-in can be: Mark is sealed.
        Act conditioned = read("Act.press(Tag.of(\"a\")).needs(Facts::ok)");
        assertInstanceOf(Act.Condition.class, conditioned.needs().getFirst());
        assertEquals(Optional.of("Facts::ok"), StandIns.source(conditioned.needs().getFirst()));
    }

    @Test
    void onlyWovenMethodsRun() {
        // Reading a bot runs no method the build did not weave: getClass() and hashCode() stay text.
        Act act = read("Act.press(Tag.of(\"a\")).getClass().hashCode()");
        assertEquals(List.of("press", "getClass", "hashCode"), names(act));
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
    void opaqueCallLeavesSharedValueAlone() {
        List<Call> before = Chains.of(Act.none()).orElseThrow();
        assertEquals(Optional.empty(), EMPTY.valueOf(Act.class, "Act.none().check(Facts::x)"));
        assertEquals(before, Chains.of(Act.none()).orElseThrow());
    }

    @Test
    void botEnumConstant() {
        String source = "Act.press(Tag.of(\"a\")).or(TwoStep.TAP_YES, Tag.of(\"y\"))";

        Act unknown = read(EMPTY, source);
        assertFalse(unknown.ways().getFirst() instanceof TwoStep);
        assertEquals("TwoStep.TAP_YES", name(unknown.ways().getFirst()));

        Act known = read(ValueGrammar.of(List.of(new TwoStepType()), List.of()), source);
        assertSame(TwoStep.TAP_YES, known.ways().getFirst());
    }

    @Test
    void wholeValueConstant() {
        assertEquals(Optional.of(Chains.named(Label.class, "Labels.HELLO")), EMPTY.valueOf(Label.class, "Labels.HELLO"));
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
        return (Act) grammar.valueOf(Act.class, source).orElseThrow(() -> new AssertionError("unread: " + source));
    }

    private static List<String> names(Object value) {
        return Chains.of(value).orElseThrow().stream().map(call -> switch (call) {
            case Call.Invoked invoked -> invoked.method().getName();
            case Call.Opaque opaque -> opaque.name();
        }).toList();
    }

    /** The constant's name a {@code $named} reference holds. */
    private static String name(Object reference) {
        List<Call> calls = Chains.of(reference).orElseThrow();
        assertEquals(1, calls.size());
        Call.Invoked named = (Call.Invoked) calls.getFirst();
        assertEquals("$named", named.method().getName());
        return (String) named.args().getFirst();
    }

    /** The bot's own enum, handed to the reader as a type it knows. */
    private static final class TwoStepType implements PluginType<TwoStep> {
        @Override public Class<TwoStep> type() { return TwoStep.class; }
        @Override public TwoStep fresh() { return TwoStep.TAP_YES; }
    }
}
