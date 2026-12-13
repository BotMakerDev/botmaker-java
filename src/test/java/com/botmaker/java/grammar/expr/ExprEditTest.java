// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.java.grammar.expr.fixture.Do;
import com.botmaker.plugin.api.value.Expr;
import com.botmaker.plugin.api.value.Ref;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.botmaker.java.grammar.expr.ExprTesting.BETWEEN;
import static com.botmaker.java.grammar.expr.ExprTesting.SERVES;
import static com.botmaker.java.grammar.expr.ExprTesting.read;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Each edit answers a new expression and leaves the one it was made on as it was. */
class ExprEditTest {

    private final Expr<Do> read = read("Do.press(Pictures.OK).serves(Goals.SIGNED_IN).first()", Do.class);

    @Test
    void add() {
        Expr<Do> added = read.add(Do::last);

        assertTrue(added.has(Do::last));
        assertFalse(read.has(Do::last));
        assertEquals("last", added.value().order());
    }

    @Test
    void remove() {
        Expr<Do> removed = read.remove(Do::first);

        assertFalse(removed.has(Do::first));
        assertTrue(read.has(Do::first));
        assertEquals("", removed.value().order());
    }

    @Test
    void set() {
        Expr<Do> set = read.set(BETWEEN, Expr.of(1), Expr.of(2));
        Expr<Do> again = set.set(BETWEEN, Expr.of(3), Expr.of(4));

        assertEquals(List.of(3, 4), again.args(BETWEEN).stream().map(Expr::value).toList());
        assertEquals(List.of(1, 2), set.args(BETWEEN).stream().map(Expr::value).toList());
        assertEquals(4, ((HostExpr<Do>) again).steps().size(), "set replaces the call it has, adds none");
        assertFalse(read.has(BETWEEN));
    }

    /** set changes the first such call, the one args reads; a second the bot wrote stays. */
    @Test
    void setChangesTheFirstCallOnly() {
        Expr<Do> twice = read("Do.press(Pictures.OK).between(1, 2).between(3, 4)", Do.class);
        Expr<Do> set = twice.set(BETWEEN, Expr.of(5), Expr.of(6));

        List<HostExpr.Step> steps = ((HostExpr<Do>) set).steps();
        assertEquals(List.of(5, 6), steps.get(1).args().stream().map(Expr::value).toList());
        assertEquals(List.of(3, 4), steps.get(2).args().stream().map(Expr::value).toList());
    }

    /** Review focus 2: a call the chain does not have is removed by answering the same expression. */
    @Test
    void removeAbsent() {
        assertSame(read, read.remove(Do::last));
    }

    @Test
    void varargsTakesItsElementsAsOneList() {
        Expr<Do.Goal> goal = read("Goals.SIGNED_IN", Do.Goal.class);
        Expr<Do> twice = read.remove(SERVES).add(Do::serves, List.of(goal, goal));

        assertEquals(2, twice.args(SERVES).size());
        assertEquals(2, twice.value().goals().size());
    }

    /** javac refuses it in the typed form; the base form, with a Ref held in a variable, checks at run time. */
    @Test
    void wrongArgumentRefusedNamingIt() {
        Ref between = BETWEEN;
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> read.set(between, List.of(Expr.of(1), Expr.of("x"))));
        assertTrue(refused.getMessage().contains("argument 2 is a String"), refused.getMessage());
    }
}
