// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.java.grammar.JavaValue;
import com.botmaker.java.grammar.SourceNode;
import com.botmaker.java.grammar.expr.fixture.Do;
import com.botmaker.plugin.api.value.Expr;
import com.botmaker.plugin.api.value.Ref;
import org.eclipse.jdt.core.dom.Name;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static com.botmaker.java.grammar.expr.ExprTesting.BETWEEN;
import static com.botmaker.java.grammar.expr.ExprTesting.read;
import static com.botmaker.java.grammar.expr.ExprTesting.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An expression written back over the tree it was read from: only what changed is written. */
class ExprWriteTest {

    @Test
    void unchangedWrittenAsItWas() {
        String source = "Do.press( Pictures.OK ).first()";
        assertEquals(source, write(read(source, Do.class), source).source());
    }

    @Test
    void onlyTheChangedCallRewritten() {
        String source = "Do.press(Pictures.OK).serves(Goals.SIGNED_IN).first()";
        Expr<Do> edited = read(source, Do.class).remove(Do::first).add(Do::last);

        assertEquals("Do.press(Pictures.OK).serves(Goals.SIGNED_IN).last()", write(edited, source).source());
    }

    /** Review focus 1: a comment between calls stays when the chain is edited at its tail. */
    @Test
    void commentKept() {
        String source = """
                Do.press(Pictures.OK)
                        // the goal the bot cares about
                        .serves(Goals.SIGNED_IN)
                        .first()""";
        Expr<Do> edited = read(source, Do.class).remove(Do::first).add(Do::last);

        assertEquals(source.replace(".first()", ".last()"), write(edited, source).source());
    }

    /** Review focus 3: a kept part as an argument stays as written when another argument changes. */
    @Test
    void keptArgument() {
        String source = "Do.press(Pictures.OK).between(base  *  2, 5)";
        Expr<Do> read = read(source, Do.class);
        Ref between = BETWEEN;
        Expr<Do> edited = read.set(between, List.of(read.args(BETWEEN).get(0), Expr.of(7)));

        assertEquals("Do.press(Pictures.OK).between(base  *  2, 7)", write(edited, source).source());
    }

    /**
     * An argument the bot wrote its own way and nobody changed stays so, though the host would spell its value
     * otherwise: {@code 0x2} is not respelled {@code 2} (as {@code Duration.ofHours(4)} was {@code ofHours(4L)}).
     */
    @Test
    void anUnchangedArgumentKeepsTheBotsSpelling() {
        String source = "Do.press(Pictures.OK).between(0x2, 5).first()";
        assertEquals(source, write(read(source, Do.class), source).source());

        Expr<Do> edited = read(source, Do.class).remove(Do::first).add(Do::last);
        assertEquals("Do.press(Pictures.OK).between(0x2, 5).last()", write(edited, source).source());
    }

    /** A base in parentheses keeps them: without, the call would bind to b alone. */
    @Test
    void parenthesizedBaseKept() {
        String source = "(ready ? Screens.A : Screens.B).first()";
        Expr<Do> edited = read(source, Do.class).remove(Do::first).add(Do::last);

        assertEquals("(ready ? Screens.A : Screens.B).last()", write(edited, source).source());
    }

    /** {@code Expr.supplier}: {@code () -> body}, the body named as the bot names it, and run when asked. */
    @Test
    void aSupplierIsWrittenAsALambdaOfItsBody() {
        Expr<Do.Picture> ok = read("Pictures.OK", Do.Picture.class);

        Expr<Supplier<Do.Picture>> supplied = Expr.supplier(ok);

        assertEquals("() -> Pictures.OK", write(supplied, null).source());
        assertEquals(ExprTesting.OK, supplied.value().get());
        assertEquals(Optional.of("() -> Pictures.OK"), supplied.label());
    }

    /** {@code then}: a call answering another type, written after the chain and read back as that type's. */
    @Test
    void aCallAnsweringAnotherTypeIsWrittenAfterTheChain() {
        String source = "Do.press(Pictures.OK).first()";
        Expr<Do.Picture> picture = read(source, Do.class).then(Do::picture);

        assertEquals(Do.Picture.class, picture.type());
        assertEquals("Do.press(Pictures.OK).first().picture()", write(picture, source).source());
        assertEquals(ExprTesting.OK, picture.value());
        String written = "Do.press(Pictures.OK).picture()";
        assertEquals(written, write(read(written, Do.Picture.class), written).source());
    }

    /**
     * A step on the type the chain passed through before its {@code then} is read, as {@code Need.when(f).has(a, b)} is
     * read for {@code has}'s arguments on the {@code Condition} it answers; an edit still takes only a step of its own.
     */
    @Test
    void aStepBeforeACallAnsweringAnotherTypeIsRead() {
        Expr<Do.Picture> picture = read("Do.press(Pictures.OK).between(1, 3).picture()", Do.Picture.class);
        Ref between = BETWEEN;

        assertTrue(picture.has(between));
        assertEquals(List.of(1, 3), picture.args(between).stream().map(Expr::value).toList());
        assertFalse(picture.has((Ref) (Ref.Of1<Do, Do>) Do::first), "a step of the type passed, not called");
        assertThrows(IllegalArgumentException.class, () -> picture.remove(between));
        Expr<Do.Picture> own = read("Pictures.OK", Do.Picture.class);
        assertThrows(IllegalArgumentException.class, () -> own.has(between), "no chain passes through a Do");
    }

    /** A parameter read back says so, which lets it fit a {@code Params.Of} argument. */
    @Test
    void aParameterSaysItIsOne() {
        assertTrue(read("Farm::name", Object.class).parameter());
        assertFalse(read("Pictures.OK", Do.Picture.class).parameter());
    }

    @Test
    void newExpressionWrittenWholeWithItsImports() {
        Expr<Do.Picture> ok = read("Pictures.OK", Do.Picture.class);
        Expr<Do> built = Expr.call(Do::press, ok).add(Do::first);

        JavaValue written = write(built, null);
        assertEquals("Do.press(Pictures.OK).first()", written.source());
        assertTrue(named(written).contains(Do.class.getCanonicalName()), written.imports().toString());
    }

    @Test
    void constantFromTheHostCarriesItsImport() {
        SourceNode name = SourceNode.parse("Pictures.OK").orElseThrow();
        Expr<Do.Picture> ok = HostExpr.written(Do.Picture.class,
                new HostExpr.Constant("Pictures.OK", name.node(), List.of(name.node().getAST().newName("com.bot.Pictures"))),
                Optional::empty);

        JavaValue written = write(Expr.call(Do::press, ok), null);
        assertEquals("Do.press(Pictures.OK)", written.source());
        assertTrue(named(written).contains("com.bot.Pictures"), written.imports().toString());
    }

    private static List<String> named(JavaValue value) {
        return value.imports().stream().map(Name::getFullyQualifiedName).toList();
    }
}
