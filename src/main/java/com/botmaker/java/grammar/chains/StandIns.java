// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.chains;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Optional;

/**
 * An argument the reader cannot build, held by its text: a lambda or method reference ({@code Progress::linked}) the
 * bot wrote, as a {@link Proxy} of the parameter's interface. It equals another stand-in of the same text, prints as
 * that text, and throws when called, so a link that uses it becomes an opaque call. It replaces the {@code Held}
 * parts of declared links.
 */
public final class StandIns {

    private StandIns() {}

    /** Whether {@code type} can be stood in for: an interface that is not sealed and not an annotation. */
    public static boolean can(Class<?> type) {
        return type.isInterface() && !type.isSealed() && !type.isAnnotation();
    }

    /** A stand-in of {@code type}, a non-sealed interface, for the argument written {@code source}. */
    public static Object of(Class<?> type, String source) {
        if (!can(type)) throw new IllegalArgumentException(type.getName() + " cannot be stood in for");
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, new Held(type, source));
    }

    /** The text {@code value} stands in for, when it is a stand-in. */
    public static Optional<String> source(Object value) {
        return held(value).map(Held::source);
    }

    private static Optional<Held> held(Object value) {
        return value != null && Proxy.isProxyClass(value.getClass())
                && Proxy.getInvocationHandler(value) instanceof Held held ? Optional.of(held) : Optional.empty();
    }

    /** What a stand-in answers: its text for {@code toString}, equality by text, and a refusal for the rest. */
    private record Held(Class<?> type, String source) implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName() + "/" + method.getParameterCount();
            return switch (name) {
                case "toString/0" -> source;
                case "hashCode/0" -> source.hashCode();
                case "equals/1" ->
                        held(args[0]).filter(other -> other.type == type && other.source.equals(source)).isPresent();
                default -> throw new UnsupportedOperationException(
                        "`" + source + "` is held as its text and cannot run here");
            };
        }
    }
}
