// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.java.grammar.expr.fixture.Act;
import com.botmaker.java.grammar.expr.fixture.Do;
import com.botmaker.java.grammar.expr.fixture.Shade;
import com.botmaker.plugin.api.value.Expr;
import com.botmaker.plugin.api.value.PluginType;
import com.botmaker.plugin.api.value.Ref;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static com.botmaker.java.grammar.expr.ExprTesting.BETWEEN;
import static com.botmaker.java.grammar.expr.ExprTesting.OK;
import static com.botmaker.java.grammar.expr.ExprTesting.SERVES;
import static com.botmaker.java.grammar.expr.ExprTesting.SIGNED_IN;
import static com.botmaker.java.grammar.expr.ExprTesting.read;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bot's expression read as an {@code Expr}, nothing in the plugin recording. */
class ExprReadTest {

    @Test
    void chainOfThree() {
        Expr<Do> expr = read("Do.press(Pictures.OK).serves(Goals.SIGNED_IN).first()", Do.class);

        assertEquals(3, ((HostExpr<Do>) expr).steps().size());
        assertTrue(expr.has(Do::first));
        assertFalse(expr.has(Do::last));
        List<Expr<?>> goals = expr.args(SERVES);
        assertEquals(1, goals.size());
        assertEquals(Optional.of("Goals.SIGNED_IN"), goals.getFirst().label());
        assertEquals(Do.Goal.class, goals.getFirst().type());

        Do value = expr.value();
        assertEquals(OK, value.picture());
        assertEquals(List.of(SIGNED_IN), value.goals());
        assertEquals("first", value.order());
    }

    @Test
    void everyCallsArgumentsAreReadInTheOrderWritten() {
        Expr<Do> twice = read("Do.press(Pictures.OK).between(1, 2).first().between(3, 4)", Do.class);

        assertEquals(List.of(1, 2), twice.args(BETWEEN).stream().map(Expr::value).toList(), "the first call alone");
        assertEquals(List.of(1, 2, 3, 4), twice.allArgs(BETWEEN).stream().map(Expr::value).toList());
        assertEquals(List.of(), twice.allArgs(SERVES));
    }

    @Test
    void theCallWrittenLastIsFound() {
        Ref.Of1<Do, Do> first = Do::first;
        Ref.Of1<Do, Do> last = Do::last;

        assertEquals(Optional.of(first), read("Do.press(Pictures.OK).last().between(1, 2).first()", Do.class)
                .last(List.of(first, last)));
        assertEquals(Optional.of(last), read("Do.press(Pictures.OK).first().last()", Do.class)
                .last(List.of(first, last)));
        assertEquals(Optional.empty(), read("Do.press(Pictures.OK)", Do.class).last(List.of(first, last)));
    }

    @Test
    void aChainsCallsRunOnceHoweverOftenItsValueIsAsked() {
        Expr<Do> expr = read("Do.press(Pictures.OK).first()", Do.class);

        assertSame(expr.value(), expr.value());
        assertNotSame(expr.value(), expr.add(Do::last).value(), "an edit is another expression");
        Expr<Do> unreadable = read("Do.press(Pictures.OK).between(base * 2, 5)", Do.class);
        assertSame(assertThrows(Expr.Unreadable.class, unreadable::value),
                assertThrows(Expr.Unreadable.class, unreadable::value), "nor is one that cannot run tried again");
    }

    @Test
    void parameterReference() {
        Expr<Do> expr = read("Do.press(Pictures.OK).says(Farm::name)", Do.class);

        Expr<Do.Text> says = expr.arg(Do::says).orElseThrow();
        assertEquals(Optional.of("Farm › name"), says.label());
        assertInstanceOf(HostExpr.Parameter.class, ((HostExpr<?>) says).part());
        assertFalse(says.kept());
    }

    @Test
    void methodReference() {
        Expr<Do> expr = read("Do.press(Pictures.OK).check(Facts::x)", Do.class);

        Expr<Do.Condition> check = expr.arg(Do::check).orElseThrow();
        assertEquals(Optional.of("Facts::x"), check.label());
        assertInstanceOf(HostExpr.MethodRef.class, ((HostExpr<?>) check).part());
    }

    @Test
    void computedArgumentKept() {
        Expr<Do> expr = read("Do.press(Pictures.OK).between(base * 2, 5)", Do.class);

        List<Expr<?>> args = expr.args(BETWEEN);
        assertTrue(args.get(0).kept());
        assertEquals(Optional.of("base * 2"), args.get(0).label());
        assertEquals(5, args.get(1).value());
        assertThrows(Expr.Unreadable.class, expr::value, "base has no value here, so neither has the chain");
    }

    /** {@code () -> body} stays as written, and {@code all} finds what it answers; no other lambda is looked into. */
    @Test
    void aWrittenSuppliersBodyIsLookedThrough() {
        String source = "Do.press(Pictures.OK).over(() -> Goals.SIGNED_IN, () -> { return Goals.SIGNED_IN; })";
        Expr<Do> expr = read(source, Do.class);

        assertEquals(1, expr.all(Do.Goal.class).size(), "through the call too");
        Ref.Of2<Do, Supplier<Do.Goal>[], Do> over = Do::over;
        List<Expr<?>> args = expr.args(over);
        assertTrue(args.getFirst().kept());
        assertEquals(Optional.of("() -> Goals.SIGNED_IN"), args.getFirst().label());
        assertEquals(List.of(Optional.of("Goals.SIGNED_IN")),
                args.getFirst().all(Do.Goal.class).stream().map(Expr::label).toList());
        assertEquals(List.of(), args.get(1).all(Do.Goal.class));
        assertEquals(source + ".first()", ExprTesting.write(expr.add(Do::first), source).source());
    }

    @Test
    void primitiveOverloadBeforeBoxing() {
        assertEquals("int", read("Do.press(Pictures.OK).times(5)", Do.class).value().order());
    }

    @Test
    void twoReadsOfOneTextEqual() {
        String source = "Do.press(Pictures.OK).between(base * 2, 5)";
        assertEquals(read(source, Do.class), read(source, Do.class));
    }

    @Test
    void constantAlone() {
        Expr<Do.Picture> expr = read("Pictures.OK", Do.Picture.class);

        assertEquals(Optional.of("Pictures.OK"), expr.label());
        assertEquals(OK, expr.value());
        assertInstanceOf(HostExpr.Constant.class, ((HostExpr<?>) expr).part());
    }

    @Test
    void anEnumConstantNoGrammarDeclaresReadsAsItself() {
        String tone = "com.botmaker.java.grammar.expr.fixture.Shade.Tone.DARK";

        assertEquals(Shade.Tone.DARK, read(tone, Shade.Tone.class).value());
        assertEquals(Shade.Tone.DARK, read(tone, Shade.class).value());
    }

    /** With no binding to say which enum a simple name is, the ones the grammar declares are asked. */
    @Test
    void aDeclaredEnumIsFoundByItsSimpleNameWhereItsInterfaceIsTaken() {
        PluginType<Shade.Tone> tone = new PluginType<>() {
            @Override public Class<Shade.Tone> type() { return Shade.Tone.class; }
            @Override public Shade.Tone fresh() { return Shade.Tone.LIGHT; }
        };
        ValueGrammar declared = ValueGrammar.of(List.of(tone), List.of());

        assertEquals(Shade.Tone.DARK, declared.expression(Shade.class, ExprTesting.node("Tone.DARK"), ExprTesting.BOT)
                .orElseThrow().value());
        assertThrows(Expr.Unreadable.class, () -> read("Tone.DARK", Shade.class).value());
    }

    @Test
    void everyPartOfAKindFoundPastAMethodReference() {
        Expr<Do> expr = read("Do.press(Pictures.OK).check(Facts::x).after(List.of(Do.press(Pictures.OK)))", Do.class);

        List<Expr<Do.Picture>> pictures = expr.all(Do.Picture.class);

        assertEquals(2, pictures.size());
        assertEquals(Optional.of("Pictures.OK"), pictures.getFirst().label());
        assertEquals(List.of(expr), expr.all(Do.class), "a part that is one is not looked into");
        assertEquals(1, expr.all(Do.Condition.class).size());
    }

    @Test
    void aKindIsToldByItsCallsWhateverItsPlaceTakes() {
        Expr<Act> tap = read("Act.Tap.of(Pictures.OK).tried()", Act.class);

        assertEquals(Act.class, tap.type(), "the place's type stays the expression's");
        assertTrue(tap.is(Act.Tap.class));
        assertFalse(tap.is(Act.Typed.class));
        assertEquals(Act.Tap.class, tap.all(Act.Tap.class).getFirst().type());
    }

    @Test
    void callNamingNoMethodKeptWhole() {
        Expr<Do> expr = read("Do.press(Pictures.OK).nothing()", Do.class);

        assertTrue(expr.kept());
        assertEquals(Optional.of("Do.press(Pictures.OK).nothing()"), expr.label());
    }
}
