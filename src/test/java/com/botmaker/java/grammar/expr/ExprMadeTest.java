// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.java.grammar.expr.fixture.Do;
import com.botmaker.plugin.api.value.Expr;
import org.junit.jupiter.api.Test;

import static com.botmaker.java.grammar.expr.ExprTesting.read;
import static com.botmaker.java.grammar.expr.ExprTesting.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
}
