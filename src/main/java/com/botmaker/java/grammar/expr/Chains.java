// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.java.grammar.JavaNames;
import com.botmaker.java.grammar.SourceNames;
import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.ParenthesizedExpression;
import org.eclipse.jdt.core.dom.QualifiedType;
import org.eclipse.jdt.core.dom.SimpleType;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What a chain of calls ({@code Do.press(x).serves(Goals.A)}) may be made of, told from a plugin's classes alone: which
 * types have one, and which methods and constructors a call the bot wrote may name, in the order Java would pick them.
 * {@link ExprReader} reads a chain with it and {@link ChainValue} runs one.
 */
public final class Chains {

    private static final ClassValue<Boolean> CHAIN_TYPES = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (jdk(type) || type.isEnum()) return false;
            try {
                // A link on a value, or a factory answering the type itself (Tag.of("a")).
                // A static one is never asked whether its answer is a chain type: two types whose factories answer
                // each other would ask this ClassValue again for the type it is computing, without end.
                for (Method method : type.getMethods()) {
                    if (!step(method)) continue;
                    if (Modifier.isStatic(method.getModifiers())) {
                        if (type.isAssignableFrom(method.getReturnType())) return true;
                    } else if (related(method)) {
                        return true;
                    }
                }
                // A sealed type whose kinds have links (Input: Button, Scrolling, …) reads as one of them.
                if (type.isSealed()) {
                    for (Class<?> kind : type.getPermittedSubclasses()) {
                        if (kind != type && get(kind)) return true;
                    }
                }
            } catch (LinkageError e) {
                // A class whose methods name a type this loader lacks is no chain the reader can run.
            }
            return false;
        }
    };

    private Chains() {}

    /**
     * Whether {@code type} is a chain: a class of no JDK module and no enum with a public method on a value answering
     * it (a link) or a public static factory answering the class itself ({@code Stop.of("x")}), or a sealed type one
     * of whose kinds is.
     */
    public static boolean chainType(Class<?> type) {
        return type != null && !type.isPrimitive() && !type.isArray() && CHAIN_TYPES.get(type);
    }

    /**
     * Whether {@code method} may be a step of a chain: a public method of a class of no JDK module, not
     * {@code Object}'s, answering its own class or a type that class extends (a link, {@code Button.at} answering an
     * {@code Input}), or, static, answering a chain type or its own class (a factory, {@code Goals.linked()},
     * {@code Tag.of("a")}).
     */
    static boolean link(Method method) {
        if (!step(method)) return false;
        if (Modifier.isStatic(method.getModifiers())) return related(method) || chainType(method.getReturnType());
        return related(method);
    }

    /** Whether {@code method} has a step's shape: public, its own, of no JDK class, answering an object. */
    private static boolean step(Method method) {
        if (method.isBridge() || method.isSynthetic() || method.getName().contains("$")) return false;
        Class<?> owner = method.getDeclaringClass();
        Class<?> answer = method.getReturnType();
        return owner != Object.class && !jdk(owner) && !answer.isPrimitive() && answer != Object.class;
    }

    /** Whether {@code method} answers its own class, or a type that class extends or is extended by. */
    private static boolean related(Method method) {
        Class<?> owner = method.getDeclaringClass();
        Class<?> answer = method.getReturnType();
        return answer.isAssignableFrom(owner) || owner.isAssignableFrom(answer);
    }

    /** Whether {@code type} is the JDK's: the bot's text never runs a JDK method through a chain. */
    private static boolean jdk(Class<?> type) {
        String name = type.getName();
        return type.isPrimitive() || type.isArray() || name.startsWith("java.") || name.startsWith("javax.")
                || name.startsWith("jdk.") || name.startsWith("sun.");
    }

    // ---- the methods a call may be ------------------------------------------------------------------------

    /**
     * The classes a call written on {@code qualifier} is a static factory of: those the qualifier names, or for a bare
     * call (a static import) the type read and its enclosing classes; empty when the call is on a value.
     * {@code owners} are the classes a factory may be written on besides {@link #near the type's}.
     */
    static List<Class<?>> factoryOwners(Class<?> type, Expression qualifier, List<Class<?>> owners) {
        if (qualifier == null) return List.copyOf(near(type));
        if (!(qualifier instanceof Name name)) return List.of();
        return candidates(type, owners).stream()
                .filter(owner -> SourceNames.refersTo(name, JavaNames.canonical(owner))).toList();
    }

    /** The type read, its enclosing classes and, for a sealed type, its kinds: {@code Button.of(…)} read as an Input. */
    private static Set<Class<?>> near(Class<?> type) {
        Set<Class<?>> near = new LinkedHashSet<>();
        for (Class<?> at = type; at != null; at = at.getEnclosingClass()) near.add(at);
        if (type.isSealed()) near.addAll(List.of(type.getPermittedSubclasses()));
        return near;
    }

    /** Every class a written name may refer to: {@link #near}, the owners, and the classes nested in them. */
    private static List<Class<?>> candidates(Class<?> type, List<Class<?>> owners) {
        Set<Class<?>> candidates = near(type);
        candidates.addAll(owners);
        for (Class<?> owner : List.copyOf(candidates)) {
            try {
                candidates.addAll(List.of(owner.getClasses()));
            } catch (LinkageError | SecurityException unloadable) {
                // Nested classes this loader cannot see are no owners.
            }
        }
        return List.copyOf(candidates);
    }

    /** The public constructors {@code created} may be, narrowest first; none for an anonymous or an inner class's. */
    static List<Executable> constructors(Class<?> type, ClassInstanceCreation created, List<Class<?>> owners) {
        if (created.getAnonymousClassDeclaration() != null || created.getExpression() != null) return List.of();
        Name name = switch (created.getType()) {
            case SimpleType simple -> simple.getName();
            case QualifiedType qualified -> qualified.getName();
            default -> null;
        };
        if (name == null) return List.of();
        List<Executable> found = new ArrayList<>();
        for (Class<?> owner : candidates(type, owners)) {
            if (!SourceNames.refersTo(name, JavaNames.canonical(owner))) continue;
            try {
                for (Constructor<?> constructor : owner.getConstructors()) {
                    if (fits(constructor, created.arguments().size())) found.add(constructor);
                }
            } catch (LinkageError | SecurityException unloadable) {
                // Constructors naming a type this loader lacks: none of them is the one written.
            }
        }
        return narrowestFirst(found);
    }

    /** The static methods of {@code owners} that {@code call} may be, narrowest first. */
    static List<Executable> factories(List<Class<?>> owners, MethodInvocation call) {
        List<Executable> found = new ArrayList<>();
        for (Class<?> owner : owners) {
            for (Method method : publicMethods(owner)) {
                if (Modifier.isStatic(method.getModifiers()) && named(method, call)) found.add(method);
            }
        }
        return narrowestFirst(found);
    }

    /** The methods on a {@code type} that {@code call} may be, narrowest first; never {@code Object}'s. */
    static List<Executable> links(Class<?> type, MethodInvocation call) {
        List<Executable> found = new ArrayList<>();
        for (Method method : publicMethods(type)) {
            if (!Modifier.isStatic(method.getModifiers()) && method.getDeclaringClass() != Object.class
                    && named(method, call)) found.add(method);
        }
        return narrowestFirst(found);
    }

    private static boolean named(Method method, MethodInvocation call) {
        return !method.isSynthetic() && !method.isBridge() && method.getReturnType() != void.class
                && method.getName().equals(call.getName().getIdentifier()) && fits(method, call.arguments().size());
    }

    static List<Method> publicMethods(Class<?> type) {
        try {
            return List.of(type.getMethods());
        } catch (LinkageError | SecurityException unloadable) {
            return List.of();
        }
    }

    /** Whether {@code written} arguments fit {@code method}'s parameters. */
    static boolean fits(Executable method, int written) {
        int declared = method.getParameterCount();
        return method.isVarArgs() ? written >= declared - 1 : written == declared;
    }

    /**
     * Overloads in a fixed order, as Java would pick them where it can: fixed arity before varargs, then the narrowest
     * parameters, then {@code int} before the wider primitives a literal also reads as; so {@code needs(Condition…)}
     * and {@code needs(Goal…)} read a text the same way every time.
     */
    private static List<Executable> narrowestFirst(List<Executable> methods) {
        return methods.stream()
                .sorted(Comparator.comparing(Executable::isVarArgs)
                        // Java's first phase takes no boxing: f(int) before f(Integer) or f(Object) for a literal 5.
                        .thenComparingInt((Executable method) -> -primitives(method))
                        .thenComparingInt((Executable method) -> -depth(method))
                        .thenComparingInt(Chains::primitiveRank)
                        .thenComparing(Executable::toGenericString))
                .toList();
    }

    /** The order Java prefers a literal's primitive in: an int literal fits int before long, float or double. */
    private static final List<Class<?>> PRIMITIVE_ORDER = List.of(boolean.class, int.class, long.class, float.class,
            double.class, char.class, short.class, byte.class);

    private static int primitives(Executable method) {
        int count = 0;
        for (Class<?> type : method.getParameterTypes()) if (type.isPrimitive()) count++;
        return count;
    }

    private static int primitiveRank(Executable method) {
        int rank = 0;
        for (Class<?> type : method.getParameterTypes()) rank += PRIMITIVE_ORDER.indexOf(type) + 1;
        return rank;
    }

    private static int depth(Executable method) {
        int depth = 0;
        for (Class<?> type : method.getParameterTypes()) depth += supertypes(type);
        return depth;
    }

    private static int supertypes(Class<?> type) {
        if (type == null) return 0;
        int count = 1 + supertypes(type.getSuperclass());
        for (Class<?> each : type.getInterfaces()) count += supertypes(each);
        return count;
    }

    // ---- as written ---------------------------------------------------------------------------------------

    static Expression unwrap(Expression expression) {
        Expression out = expression;
        while (out instanceof ParenthesizedExpression parenthesized) out = parenthesized.getExpression();
        return out;
    }
}
