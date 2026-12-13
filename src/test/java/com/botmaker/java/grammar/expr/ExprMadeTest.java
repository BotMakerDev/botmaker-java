// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.java.grammar.expr.fixture.Act;
import com.botmaker.java.grammar.expr.fixture.Do;
import com.botmaker.plugin.api.value.Expr;
import com.botmaker.plugin.api.value.Ref;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.botmaker.java.grammar.expr.ExprTesting.read;
import static com.botmaker.java.grammar.expr.ExprTesting.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code made}: the factory a chain starts with called with other arguments, every step after it kept as written. */
class ExprMadeTest {

    private static final String SOURCE = "Do.press(Pictures.OK)\n        .first() // the first one\n        .times(2)";

    @Test
    void theFactorysArgumentChangesAndEveryStepStays() {
        Expr<Do> read = read(SOURCE, Do.class);
        Expr<Do.Picture> back = read("Pictures.BACK", Do.Picture.class);

        Expr<Do> edited = read.made(Do::press, back);

        assertEquals("Do.press(Pictures.BACK)\n        .first() // the first one\n        .times(2)",
                write(edited, SOURCE).source());
    }

    @Test
    void aFactoryAloneIsReplacedWhole() {
        String source = "Do.press(Pictures.OK)";
        Expr<Do.Picture> back = read("Pictures.BACK", Do.Picture.class);

        assertEquals("Do.press(Pictures.BACK)", write(read(source, Do.class).made(Do::press, back), source).source());
    }

    @Test
    void aConstantStartsWithNoFactory() {
        Expr<Do.Picture> ok = read("Pictures.OK", Do.Picture.class);

        assertThrows(IllegalArgumentException.class, () -> ok.made(Do.Picture::new, Expr.of("ok")));
    }

    @Test
    void aStepIsNoFactory() {
        Expr<Do> read = read(SOURCE, Do.class);

        assertThrows(IllegalArgumentException.class, () -> read.made(Do::first, read));
    }

    // A factory is read by a constant of its own type: an inline reference would be taken for a step.
    private static final Ref.Of1<Do.Picture, Do> PRESS = Do::press;
    private static final Ref.Of1<Do.Picture, Act.Tap> TAP = Act.Tap::of;

    @Test
    void theFactoryIsReadLikeAStep() {
        Expr<Do> read = read(SOURCE, Do.class);

        assertTrue(read.has(PRESS));
        assertEquals("Pictures.OK", read.args(PRESS).getFirst().label().orElseThrow());
        assertFalse(read.has(TAP), "another class's factory is another call");
        assertEquals(List.of(), read.args(TAP));
    }

    @Test
    @SuppressWarnings("unchecked")
    void anotherKindKeepsTheStepsItHasToo() {
        String source = "Act.Tap.of(Pictures.OK).tried()";
        Expr<Act> tap = read(source, Act.class);
        Expr<Do.Picture> picture = (Expr<Do.Picture>) tap.args(TAP).getFirst();

        Expr<Act> typed = tap.made(Act.Typed::of, picture);

        assertEquals(Act.Typed.class, typed.type());
        assertEquals(new Act.Typed(ExprTesting.OK, true), typed.value());
        assertEquals("Act.Typed.of(Pictures.OK).tried()", write(typed, source).source());
    }

    @Test
    void asTheKindItIsTakesTheKindsSteps() {
        String source = "Act.Tap.of(Pictures.OK).tried()";
        Expr<Act> act = read(source, Act.class);

        Expr<Act.Tap> tap = act.as(Act.Tap.class);

        assertEquals(Act.Tap.class, tap.type());
        assertEquals("Act.Tap.of(Pictures.OK).tried().held()", write(tap.add(Act.Tap::held), source).source());
        assertEquals(Act.class, tap.as(Act.class).type());
        assertThrows(IllegalArgumentException.class, () -> act.as(Act.Typed.class));
    }

    @Test
    void aStepTheOtherKindLacksIsRefused() {
        Expr<Act> tap = read("Act.Tap.of(Pictures.OK).held()", Act.class);
        Expr<Do.Picture> ok = read("Pictures.OK", Do.Picture.class);

        assertThrows(IllegalArgumentException.class, () -> tap.made(Act.Typed::of, ok));
    }
}
