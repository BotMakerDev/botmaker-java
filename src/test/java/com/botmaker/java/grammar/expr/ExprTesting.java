// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.java.grammar.BotNames;
import com.botmaker.java.grammar.JavaValue;
import com.botmaker.java.grammar.SourceNode;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.java.grammar.expr.fixture.Do;
import com.botmaker.plugin.api.value.Expr;
import com.botmaker.plugin.api.value.Ref;
import org.eclipse.jdt.core.dom.MethodReference;
import org.eclipse.jdt.core.dom.QualifiedName;

import java.util.Map;
import java.util.Optional;

/** A bot's names and the grammar the expression tests read and write with. */
final class ExprTesting {

    static final Do.Picture OK = new Do.Picture("images/ok.png");
    static final Do.Goal SIGNED_IN = new Do.Goal("signed in");

    /** A varargs step, named by a typed constant: javac cannot pick it from a bare reference with no argument. */
    static final Ref.Of2<Do, Do.Goal[], Do> SERVES = Do::serves;
    static final Ref.Of3<Do, Integer, Integer, Do> BETWEEN = Do::between;

    static final ValueGrammar GRAMMAR = ValueGrammar.empty();

    /** The bot's constants {@code Pictures.OK} and {@code Goals.SIGNED_IN}, and its parameter group {@code Farm}. */
    static final BotNames BOT = new BotNames() {
        private final Map<String, Object> constants = Map.of("Pictures.OK", OK, "Goals.SIGNED_IN", SIGNED_IN);

        @Override
        public Optional<Object> named(QualifiedName written) {
            return Optional.ofNullable(constants.get(written.getFullyQualifiedName()));
        }

        @Override
        public boolean parameter(MethodReference written) {
            return written.toString().startsWith("Farm::");
        }
    };

    private ExprTesting() {}

    static SourceNode node(String source) {
        return SourceNode.parse(source).orElseThrow();
    }

    static <T> Expr<T> read(String source, Class<T> type) {
        return GRAMMAR.expression(type, node(source), BOT).orElseThrow();
    }

    /** {@code expr} written over {@code old}'s text, the source it was read from. */
    static JavaValue write(Expr<?> expr, String old) {
        return GRAMMAR.write(expr, old == null ? null : node(old), BOT).orElseThrow();
    }
}
