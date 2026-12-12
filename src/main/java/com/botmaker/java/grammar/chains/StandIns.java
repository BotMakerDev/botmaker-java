// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.chains;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Optional;
import java.util.function.Supplier;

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
        return answering(type, source, null);
    }

    /**
     * A stand-in of {@code type} for {@code source}, a lambda of no parameter ({@code () -> Screens.ARENA.fight}),
     * whose abstract method answers {@code answer}'s value: its body as the reader read it, asked when first called.
     * It still equals any stand-in of the same text. {@code null} answers nothing, as {@link #of}.
     */
    public static Object answering(Class<?> type, String source, Supplier<Object> answer) {
        if (!can(type)) throw new IllegalArgumentException(type.getName() + " cannot be stood in for");
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, new Held(type, source, answer));
    }

    /** The text {@code value} stands in for, when it is a stand-in. */
    public static Optional<String> source(Object value) {
        Optional<String> own = held(value).map(Held::source);
        if (own.isPresent() || value == null || !Proxy.isProxyClass(value.getClass())) return own;
        // A stand-in another copy of this class made (2026-12-12): a plugin's loader holds its own botmaker-java, so the
        // SDK's Running::twoStepWays was no stand-in to the host's copy, and edit_plan's firstOf was written without
        // its chain. Its handler answers toString with its text.
        if (!Proxy.getInvocationHandler(value).getClass().getName().equals(Held.class.getName())) return Optional.empty();
        try {
            return Optional.ofNullable(value.toString());
        } catch (RuntimeException foreign) {
            return Optional.empty();
        }
    }

    private static Optional<Held> held(Object value) {
        return value != null && Proxy.isProxyClass(value.getClass())
                && Proxy.getInvocationHandler(value) instanceof Held held ? Optional.of(held) : Optional.empty();
    }

    /**
     * What a stand-in answers: its text for {@code toString}, equality by text whatever interface it stands in for
     * (one method reference read for a {@code BooleanSupplier} and built for a {@code Condition} is the same code),
     * its answer for its abstract method of no parameter when it has one, and a refusal for the rest.
     */
    private record Held(Class<?> type, String source, Supplier<Object> answer) implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName() + "/" + method.getParameterCount();
            return switch (name) {
                case "toString/0" -> source;
                case "hashCode/0" -> source.hashCode();
                case "equals/1" -> StandIns.source(args[0]).filter(source::equals).isPresent();
                default -> {
                    if (answer != null && method.getParameterCount() == 0 && Modifier.isAbstract(method.getModifiers())) {
                        yield answer.get();
                    }
                    throw new UnsupportedOperationException("`" + source + "` is held as its text and cannot run here");
                }
            };
        }
    }
}
