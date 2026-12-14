// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.java.grammar.SourceNode;
import com.botmaker.java.grammar.chains.ChainWriter;
import com.botmaker.java.grammar.chains.ChainWriter.Head;
import com.botmaker.java.grammar.chains.ChainWriter.Link;
import com.botmaker.java.grammar.chains.ChainWriter.Piece;
import com.botmaker.java.grammar.chains.ChainWriter.Spelling;
import com.botmaker.java.grammar.expr.HostExpr.Chain;
import com.botmaker.java.grammar.expr.HostExpr.Constant;
import com.botmaker.java.grammar.expr.HostExpr.Kept;
import com.botmaker.java.grammar.expr.HostExpr.MethodRef;
import com.botmaker.java.grammar.expr.HostExpr.Parameter;
import com.botmaker.java.grammar.expr.HostExpr.Plain;
import com.botmaker.java.grammar.expr.HostExpr.Step;
import com.botmaker.java.grammar.expr.HostExpr.Supplied;
import com.botmaker.java.parse.JavaLevel;
import com.botmaker.plugin.api.value.Expr;
import org.eclipse.jdt.core.dom.ASTMatcher;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.LambdaExpression;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * An {@link Expr} written as Java (spec {@code 2026-12-13-plugin-expressions-design.md} § 5.3): whole, in the
 * spelling's tree, or as an edit of the old tree it was read from, through {@link ChainWriter}'s {@code ASTRewrite}
 * path, so only the calls the plugin changed are written and the rest, comments included, stays as the bot wrote it.
 * A part the bot wrote is copied as its node; a plain value is written by the grammar.
 */
public final class ExprWriter {

    private ExprWriter() {}

    /** {@code expr} written whole in {@code spelling}'s tree; empty when a part cannot be written. */
    public static Optional<Expression> whole(Expr<?> expr, Spelling spelling) {
        return expression(HostExpr.adopt(expr), expr.type(), spelling);
    }

    /**
     * {@code now} written as an edit of {@code old}, answering the edited expression's text; empty when it cannot be
     * an edit (no old tree, or {@code now} is no chain and differs from it), and the caller writes it whole.
     */
    public static Optional<String> rewrite(Expr<?> now, SourceNode old, Spelling spelling) {
        return rewrite(now, old, spelling, (type, node) -> Optional.empty());
    }

    /**
     * {@link #rewrite(Expr, SourceNode, Spelling)}, an old part {@code reader} reads as the new one's equal kept as
     * the bot wrote it ({@code Duration.ofHours(4)} never respelled {@code ofHours(4L)}).
     */
    public static Optional<String> rewrite(Expr<?> now, SourceNode old, Spelling spelling, Reader reader) {
        if (old == null || old.node() == null || old.text() == null) return Optional.empty();
        HostExpr<?> host = HostExpr.adopt(now);
        if (!(host.part() instanceof Chain)) {
            if (same(host, old, reader)) return Optional.of(old.source());
            return expression(host, host.type(), spelling)
                    .filter(written -> old.node().subtreeMatch(new ASTMatcher(), written))
                    .map(same -> old.source());
        }
        Optional<List<Piece>> pieces = pieces(host, spelling);
        if (pieces.isEmpty()) return Optional.empty();
        return ChainWriter.rewrite(pieces.get(), pieces.get(), old, spelling, new ChainWriter.Nested() {
            @Override
            public Optional<String> rewrite(Object argument, SourceNode was) {
                return argument instanceof HostExpr<?> nested && nested.part() instanceof Chain
                        ? ExprWriter.rewrite(nested, was, spelling, reader) : Optional.empty();
            }

            @Override
            public boolean same(Object argument, SourceNode was) {
                return argument instanceof HostExpr<?> nested && ExprWriter.same(nested, was, reader);
            }

            @Override
            public Optional<List<Piece>> pieces(Object argument) {
                return argument instanceof HostExpr<?> nested && nested.part() instanceof Chain
                        ? ExprWriter.pieces(nested, spelling) : Optional.empty();
            }
        });
    }

    /** How a part of the old tree is read back as an expression of a type; empty when it does not read. */
    @FunctionalInterface
    public interface Reader {
        Optional<? extends Expr<?>> read(Class<?> type, SourceNode node);
    }

    /** Whether {@code old}, read as {@code now}'s type, is {@code now}'s equal: nothing to write over it. */
    private static boolean same(HostExpr<?> now, SourceNode old, Reader reader) {
        return reader.read(now.type(), old).map(HostExpr::adopt).filter(now::equals).isPresent();
    }

    private static Optional<Expression> expression(HostExpr<?> expr, Type declared, Spelling spelling) {
        return switch (expr.part()) {
            case Plain plain -> plain.value() == null ? Optional.of(spelling.ast().newNullLiteral())
                    : spelling.argument(declared, plain.value());
            case Constant constant -> {
                spelling.imported(constant.imports());
                yield Optional.of(JavaLevel.copy(spelling.ast(), constant.node()));
            }
            case Parameter parameter -> {
                spelling.imported(parameter.imports());
                yield Optional.of(JavaLevel.copy(spelling.ast(), parameter.node()));
            }
            case MethodRef reference -> {
                spelling.imported(reference.imports());
                yield Optional.of(JavaLevel.copy(spelling.ast(), reference.node()));
            }
            case Kept kept -> Optional.of(JavaLevel.copy(spelling.ast(), kept.node()));
            case Supplied supplied -> expression(supplied.body(), supplied.body().type(), spelling).map(body -> {
                LambdaExpression lambda = spelling.ast().newLambdaExpression();
                lambda.setParentheses(true);
                lambda.setBody(body);
                return (Expression) lambda;
            });
            case Chain ignored -> pieces(expr, spelling).map(pieces -> ChainWriter.whole(pieces, spelling));
        };
    }

    /** A chain's steps as {@link ChainWriter} writes them: its base a reference, then each call. */
    private static Optional<List<Piece>> pieces(HostExpr<?> expr, Spelling spelling) {
        Chain chain = (Chain) expr.part();
        List<Piece> pieces = new ArrayList<>();
        if (chain.base() != null) {
            Optional<Expression> base = expression(chain.base(), chain.base().type(), spelling);
            if (base.isEmpty()) return Optional.empty();
            pieces.add(new Head(base.get()));
        }
        for (Step step : chain.steps()) {
            Optional<List<Expression>> arguments = arguments(step, spelling);
            if (arguments.isEmpty()) return Optional.empty();
            Executable method = step.method();
            List<Object> values = List.copyOf(step.args());
            pieces.add(method instanceof Constructor<?> constructor
                    ? new Link(constructor.getDeclaringClass().getSimpleName(), arguments.get(), values,
                            constructor.getDeclaringClass(), true)
                    : new Link(method.getName(), arguments.get(), values,
                            Modifier.isStatic(method.getModifiers()) ? method.getDeclaringClass() : null, false));
        }
        return Optional.of(pieces);
    }

    /** A step's arguments, each by its parameter's type; a varargs method's elements by the element type. */
    private static Optional<List<Expression>> arguments(Step step, Spelling spelling) {
        Executable method = step.method();
        Type[] generic = method.getGenericParameterTypes();
        Class<?>[] raw = method.getParameterTypes();
        int fixed = method.isVarArgs() ? raw.length - 1 : raw.length;
        boolean wholeArray = method.isVarArgs() && step.args().size() == raw.length
                && raw[fixed].isAssignableFrom(step.args().get(fixed).type());
        List<Expression> out = new ArrayList<>();
        for (int i = 0; i < step.args().size(); i++) {
            Type declared;
            if (i < fixed || wholeArray) {
                declared = generic.length == raw.length ? generic[i] : raw[i];
            } else {
                declared = generic.length == raw.length && generic[fixed] instanceof GenericArrayType array
                        ? array.getGenericComponentType() : raw[fixed].getComponentType();
            }
            Optional<Expression> written = expression(step.args().get(i), declared, spelling);
            if (written.isEmpty()) return Optional.empty();
            out.add(written.get());
        }
        return Optional.of(out);
    }
}
