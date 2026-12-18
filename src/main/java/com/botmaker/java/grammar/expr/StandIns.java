// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.java.grammar.SourceNode;
import org.eclipse.jdt.core.dom.LambdaExpression;
import org.eclipse.jdt.core.dom.MethodReference;
import org.eclipse.jdt.core.dom.Name;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The bot's own code inside a value a plugin holds: a lambda, or a reference to a method of the bot
 * ({@code Progress::linked}), as a {@link Proxy} of the interface the plugin takes. The bot's classes are not loaded
 * where its Java is edited, so nothing there can run it: it equals another stand-in of the same text, prints as that
 * text, is written back as that text, and throws when called.
 *
 * <p>An editor reads and edits such a part as the bot wrote it, by the value's {@code Expr}. The stand-in is for a
 * plugin that is handed the whole value and asks which method a part names; kept for that by the user's call,
 * 2026-12-17.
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
     * A stand-in of {@code type} for {@code node}, when it is code of the bot's: a lambda, a method reference or a
     * name. Empty for any other expression, a call among them, and for a type nothing can stand in for.
     */
    public static Optional<Object> of(Class<?> type, SourceNode node) {
        if (!can(type)) return Optional.empty();
        return switch (Chains.unwrap(node.node())) {
            case LambdaExpression ignored -> Optional.of(of(type, node.source()));
            case MethodReference ignored -> Optional.of(of(type, node.source()));
            case Name ignored -> Optional.of(of(type, node.source()));
            case null, default -> Optional.empty();
        };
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
