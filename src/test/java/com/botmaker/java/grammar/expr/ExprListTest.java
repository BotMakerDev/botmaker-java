// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.java.grammar.ImportsTesting;
import com.botmaker.java.grammar.JavaValue;
import com.botmaker.java.grammar.expr.fixture.Do;
import com.botmaker.plugin.api.value.Expr;
import com.botmaker.plugin.api.value.Ref;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.botmaker.java.grammar.expr.ExprTesting.read;
import static com.botmaker.java.grammar.expr.ExprTesting.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A list argument, {@code after(List.of(…))}: read element by element, an element added keeps the others as written. */
class ExprListTest {

    private static final Ref.Of2<Do, List<Do>, Do> AFTER = Do::after;

    private static final String SOURCE = "Do.press(Pictures.OK).after(List.of(Do.press( Pictures.OK ).first()))";

    @Test
    void elementsRead() {
        List<Expr<?>> elements = read(SOURCE, Do.class).args(AFTER).getFirst().elements();

        assertEquals(1, elements.size());
        assertEquals(Do.class, elements.getFirst().type());
        assertTrue(((Expr<Do>) elements.getFirst()).has(Do::first));
    }

    @Test
    void anElementAddedKeepsTheOthersAsWritten() {
        Expr<Do> read = read(SOURCE, Do.class);
        Expr<Do.Picture> ok = read("Pictures.OK", Do.Picture.class);
        List<Expr<? extends Do>> elements = new ArrayList<>();
        for (Expr<?> element : read.args(AFTER).getFirst().elements()) elements.add((Expr<Do>) element);
        elements.add(Expr.call(Do::press, ok).add(Do::last));

        Expr<Do> edited = read.set(AFTER, List.of(Expr.list(elements)));

        assertEquals("Do.press(Pictures.OK).after(List.of(Do.press( Pictures.OK ).first(), Do.press(Pictures.OK).last()))",
                write(edited, SOURCE).source());
    }

    @Test
    void aNewListWrittenWithItsImport() {
        Expr<Do.Picture> ok = read("Pictures.OK", Do.Picture.class);
        Expr<Do> built = Expr.call(Do::press, ok).add(AFTER, List.of(Expr.list(List.of(Expr.call(Do::press, ok)))));

        JavaValue written = write(built, null);
        assertEquals("Do.press(Pictures.OK).after(List.of(Do.press(Pictures.OK)))", written.source());
        assertTrue(ImportsTesting.named(written).contains("java.util.List"), written.imports().toString());
        assertEquals(1, ((Expr<Do>) built).args(AFTER).getFirst().elements().size());
    }
}
