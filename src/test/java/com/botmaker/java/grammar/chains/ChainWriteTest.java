// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.chains;

import com.botmaker.bot.chains.Chains;
import com.botmaker.java.grammar.BotNames;
import com.botmaker.java.grammar.JavaValue;
import com.botmaker.java.grammar.SourceNode;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.java.grammar.chains.fixture.Act;
import com.botmaker.java.grammar.chains.fixture.Label;
import com.botmaker.java.grammar.chains.fixture.Mark;
import com.botmaker.java.grammar.chains.fixture.Shot;
import com.botmaker.java.grammar.chains.fixture.Tag;
import com.botmaker.java.grammar.chains.fixture.TwoStep;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.parse.JavaLevel;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A woven value written back as an edit of the chain it was read from (spec
 * {@code 2026-12-11-recorded-chains-design.md} § 4): the spike's eight cases, source in and source out.
 */
class ChainWriteTest {

    private static final ValueGrammar EMPTY = ValueGrammar.empty();

    private static final String LINK = """
            Act.press(Tag.of("link"))
                    .serves(Goals.LINKED)   // the goal the bot cares about
                    .then(Bots.CHOOSE)
                    .until(Progress::linked)""";

    @Test
    void appends() {
        assertEquals("""
                Act.press(Tag.of("link"))
                        .serves(Goals.LINKED)   // the goal the bot cares about
                        .then(Bots.CHOOSE)
                        .until(Progress::linked).needs(Mark.of("x"))""",
                edit(LINK, was -> was.needs(Mark.of("x"))));
    }

    @Test
    void replacesInPlace() {
        assertEquals("""
                Act.press(Tag.of("link"))
                        .serves(Goals.LINKED)   // the goal the bot cares about
                        .then(Label.of("other"))
                        .until(Progress::linked)""",
                edit(LINK, was -> was.then(Label.of("other"))));
    }

    @Test
    void replacesStandIn() {
        assertEquals("""
                Act.press(Tag.of("link"))
                        .serves(Goals.LINKED)   // the goal the bot cares about
                        .then(Bots.CHOOSE)
                        .until(Progress::bound)""",
                edit(LINK, was -> was.until(standIn(Act.Condition.class, "Progress::bound"))));
    }

    @Test
    void varargsAdds() {
        assertEquals("""
                Act.press(Tag.of("link"))
                        .serves(Goals.LINKED)   // the goal the bot cares about
                        .then(Bots.CHOOSE)
                        .until(Progress::linked).serves(Mark.of("extra"))""",
                edit(LINK, was -> was.serves(Mark.of("extra"))));
    }

    @Test
    void outerLinkKept() {
        // wait(Condition) calls needs(…) inside: only the outer call is the bot's.
        assertEquals("""
                Act.press(Tag.of("link"))
                        .serves(Goals.LINKED)   // the goal the bot cares about
                        .then(Bots.CHOOSE)
                        .until(Progress::linked).wait(Facts::ready)""",
                edit(LINK, was -> was.wait(standIn(Act.Condition.class, "Facts::ready"))));
    }

    @Test
    void twiceInOneEdit() {
        assertEquals("""
                Act.press(Tag.of("link"))
                        .serves(Goals.LINKED)   // the goal the bot cares about
                        .then(Label.of("two"))
                        .until(Progress::linked)""",
                edit(LINK, was -> was.then(Label.of("one")).then(Label.of("two"))));
    }

    @Test
    void replacesAndAppends() {
        assertEquals("""
                Act.press(Tag.of("link"))
                        .serves(Goals.LINKED)   // the goal the bot cares about
                        .then(Label.of("other"))
                        .until(Progress::linked).needs(Mark.of("x"))""",
                edit(LINK, was -> was.then(Label.of("other")).needs(Mark.of("x"))));
    }

    @Test
    void dropsTrailingCall() {
        String source = """
                Act.press(Tag.of("a"))
                        .serves(Goals.A)   // kept
                        .then(Bots.B)""";
        Act read = read(source);
        assertEquals("""
                Act.press(Tag.of("a"))
                        .serves(Goals.A)""",
                edit(source, was -> Chains.without(read, 2)));
    }

    @Test
    void appendsInAFile() {
        String file = "class Screens {\n    Act link = " + LINK.replace("\n", "\n    ") + ";\n}\n";
        CompilationUnit unit = SourceParser.parse(JavaLevel.LATEST, file);
        TypeDeclaration type = (TypeDeclaration) unit.types().getFirst();
        Expression initializer = ((VariableDeclarationFragment) type.getFields()[0].fragments().getFirst())
                .getInitializer();
        SourceNode old = new SourceNode(initializer, file);
        Act now = read(LINK).needs(Mark.of("x"));
        assertEquals("""
                Act.press(Tag.of("link"))
                            .serves(Goals.LINKED)   // the goal the bot cares about
                            .then(Bots.CHOOSE)
                            .until(Progress::linked).needs(Mark.of("x"))""",
                EMPTY.rewrite(Act.class, now, old, BotNames.NONE).orElseThrow().source());
    }

    @Test
    void wholeNewChain() {
        assertEquals("Act.pressFirst(Running::ways,TwoStep.TAP_YES,Tag.of(\"yes\")).or(TwoStep.TAP_NO,Tag.of(\"no\"))",
                edit("Act.press(Tags.HOME)", was -> Act.pressFirst(standIn(Act.Order.class, "Running::ways"),
                        TwoStep.TAP_YES, Tag.of("yes")).or(TwoStep.TAP_NO, Tag.of("no"))).replace(" ", ""));
    }

    @Test
    void unrecordedHasNoChain() throws Exception {
        Act built = unrecorded();
        assertEquals(Optional.empty(), EMPTY.rewrite(Act.class, built, old(LINK), BotNames.NONE));
        assertEquals(Optional.empty(), EMPTY.spell(Act.class, built));
    }

    @Test
    void newOfAClassIsWrittenAsItsConstructor() {
        // A woven site records a class's public constructor: written as built, nothing guessed.
        Shot built = new Shot("a.png").frames(3);
        assertEquals("new Shot(\"a.png\").frames(3)", EMPTY.spell(Shot.class, built).orElseThrow().source());
    }

    @Test
    void recordCanonicalConstructorKeepsNoChain() {
        // A record's canonical constructor records nothing: a copy says its calls by editing the original's.
        Act copy = new Act(Tag.of("a"), List.of(), null, null, null, List.of(), false, List.of());
        assertEquals(Optional.empty(), EMPTY.spell(Act.class, copy));
    }

    /** An Act built by reflection, at no woven site: it keeps no calls. */
    private static Act unrecorded() throws Exception {
        return (Act) Act.class.getConstructors()[0].newInstance(Tag.of("a"), List.of(), null, null, null, List.of(),
                false, List.of());
    }

    @Test
    void keepsCommentBetweenCalls() {
        String source = """
                Act.press(Tag.of("a"))
                        // first the goal
                        .serves(Goals.A)
                        .then(Bots.B)""";
        assertEquals("""
                Act.press(Tag.of("a"))
                        // first the goal
                        .serves(Goals.A)
                        .then(Bots.C)""",
                edit(source, was -> was.then(Chains.named(Label.class, "Bots.C"))));
    }

    @Test
    void unchangedIsAsWritten() {
        assertEquals(LINK, edit(LINK, was -> was));
    }

    @Test
    void roundTripsNames() {
        String source = "Act.press(Tags.HOME).then(Labels.HELLO).serves(Goals.X)";
        assertEquals(source, whole(read(source)));
    }

    @Test
    void opaqueVerbatim() {
        String source = "Act.press(Tag.of(\"a\")).check(Facts::x).then(Labels.B)";
        assertEquals("Act.press(Tag.of(\"a\")).check(Facts::x).then(Labels.C)",
                edit(source, was -> was.then(Chains.named(Label.class, "Labels.C"))));
        assertEquals(source, whole(read(source)));
    }

    @Test
    void newChainWrittenWhole() {
        assertEquals("Act.press(Tag.of(\"a\")).serves(Mark.of(\"g\"))",
                whole(Act.press(Tag.of("a")).serves(Mark.of("g"))));
    }

    @Test
    void refusesChainless() throws Exception {
        Act built = unrecorded();
        assertEquals(Optional.of("Act has no calls: build it by Act.press(…) and its links."),
                ChainWriter.chainless(built));
        assertEquals(Optional.empty(), ChainWriter.chainless(Act.press(Tag.of("a"))));
    }

    @Test
    void lambdaFromToolRefused() {
        Act act = read(LINK).until(() -> true);
        assertEquals(Optional.empty(), EMPTY.rewrite(Act.class, act, old(LINK), BotNames.NONE));
        assertEquals(Optional.empty(), EMPTY.spell(Act.class, act));
    }

    @Test
    void namedHeadEdited() {
        assertEquals("Acts.HOME.then(Labels.C)",
                edit("Acts.HOME.then(Labels.B)", was -> was.then(Chains.named(Label.class, "Labels.C"))));
    }

    @Test
    void headChangedAndExtended() {
        assertEquals("Acts.AWAY.then(Labels.B).until(Progress::linked)",
                edit("Acts.HOME.then(Labels.B)", was -> Chains.named(Act.class, "Acts.AWAY")
                        .then(Chains.named(Label.class, "Labels.B"))
                        .until(standIn(Act.Condition.class, "Progress::linked"))));
    }

    @Test
    void headOnlyChangedAndExtended() {
        assertEquals("Acts.AWAY.then(Labels.B)",
                edit("Acts.HOME", was -> Chains.named(Act.class, "Acts.AWAY")
                        .then(Chains.named(Label.class, "Labels.B"))));
    }

    @Test
    void factoryOfAnotherClassReplaced() {
        // Read from the bot, Other.press would not be an Act; the writer must still not keep its owner.
        assertEquals("Act.press(Tag.of(\"a\"))", EMPTY.rewrite(Act.class, Act.press(Tag.of("a")),
                old("Other.press(Tag.of(\"a\"))"), BotNames.NONE).orElseThrow().source());
    }

    @Test
    void repeatedCallKeptWhenUnchanged() {
        String twice = "Act.press(Tag.of(\"a\")).then(Labels.B).then(Labels.B)";
        assertEquals(twice, edit(twice, was -> was));
    }

    /** An argument that is a chain of its own, named in full and with a comment, is kept as the bot wrote it. */
    @Test
    void chainedArgumentKeptAsWritten() {
        String full = "Act.press(com.botmaker.java.grammar.chains.fixture.Tag.of(\"a\") /* the tag */)"
                + ".then(Labels.B)";
        assertEquals(full.replace("Labels.B", "Label.of(\"c\")"), edit(full, was -> was.then(Label.of("c"))));
        assertEquals(full, edit(full, was -> was));
    }

    @Test
    void importsOfNewParts() {
        JavaValue written = EMPTY.rewrite(Act.class, read(LINK).needs(Mark.of("x")), old(LINK), BotNames.NONE)
                .orElseThrow();
        assertTrue(written.imports().contains(Mark.class.getCanonicalName()), written.imports().toString());
    }

    @Test
    void constructorHeadEditedAtItsLink() {
        String source = """
                new Shot("a.png")
                        // cut from the shop
                        .frames(3)""";
        Shot read = (Shot) EMPTY.read(Shot.class, old(source)).orElseThrow();
        assertEquals(new Shot("a.png").frames(3), read);
        assertEquals("""
                new Shot("a.png")
                        // cut from the shop
                        .frames(4)""",
                EMPTY.rewrite(Shot.class, read.frames(4), old(source), BotNames.NONE).orElseThrow().source());
        assertEquals(source, EMPTY.rewrite(Shot.class, read, old(source), BotNames.NONE).orElseThrow().source());
    }

    @Test
    void constructedValueWrittenWhole() {
        // Built here, outside Shot: the woven construction site recorded it.
        assertEquals("new Shot(\"b.png\").frames(2)",
                EMPTY.spell(Shot.class, new Shot("b.png").frames(2)).orElseThrow().source());
        assertEquals("new Shot(\"c.png\")", EMPTY.spell(Shot.class, new Shot("c.png")).orElseThrow().source());
    }

    @Test
    void constructorArgumentEditedInPlace() {
        String source = "new Shot(\"a.png\") /* kept */ .frames(3)";
        assertEquals("new Shot(\"z.png\") /* kept */ .frames(3)",
                EMPTY.rewrite(Shot.class, new Shot("z.png").frames(3), old(source), BotNames.NONE).orElseThrow()
                        .source());
    }

    // ---- helpers ---------------------------------------------------------------------------------------

    private static <T> T standIn(Class<T> type, String source) {
        return type.cast(StandIns.of(type, source));
    }

    private static String edit(String source, UnaryOperator<Act> tool) {
        Act now = tool.apply(read(source));
        return EMPTY.rewrite(Act.class, now, old(source), BotNames.NONE)
                .orElseThrow(() -> new AssertionError("unwritten: " + Chains.of(now))).source();
    }

    private static String whole(Act value) {
        return EMPTY.spell(Act.class, value).orElseThrow(() -> new AssertionError("unwritten: " + Chains.of(value)))
                .source();
    }

    private static Act read(String source) {
        return (Act) EMPTY.read(Act.class, old(source)).orElseThrow(() -> new AssertionError("unread: " + source));
    }

    private static SourceNode old(String source) {
        return SourceNode.parse(source).orElseThrow();
    }
}
