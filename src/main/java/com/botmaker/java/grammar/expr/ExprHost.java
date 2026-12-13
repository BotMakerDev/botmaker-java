// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.plugin.api.value.Expr;

import java.lang.reflect.Executable;
import java.util.List;
import java.util.function.Supplier;

/**
 * The door {@link Expr#of} and {@link Expr#call} build through, registered by {@code META-INF/services}: what a
 * plugin builds is a {@link HostExpr}, the same type the host reads off the bot.
 */
public final class ExprHost implements Expr.Host {

    @Override
    @SuppressWarnings("unchecked")
    public <T> Expr<T> of(T plain) {
        return HostExpr.plain((Class<T>) plain.getClass(), plain);
    }

    @Override
    public <T> Expr<T> call(Executable factory, List<Expr<?>> args) {
        return HostExpr.call(factory, args);
    }

    @Override
    public <E> Expr<List<E>> list(List<Expr<?>> elements) {
        return HostExpr.list(elements);
    }

    @Override
    public <T> Expr<Supplier<T>> supplier(Expr<? extends T> body) {
        return HostExpr.supplied(body);
    }
}
