// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.java.grammar.BotNames;
import com.botmaker.java.grammar.JavaNames;
import com.botmaker.java.grammar.SourceNames;
import com.botmaker.java.grammar.SourceNode;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.java.grammar.chains.ChainReader;
import com.botmaker.java.grammar.chains.StandIns;
import com.botmaker.java.grammar.expr.HostExpr.Constant;
import com.botmaker.java.grammar.expr.HostExpr.Kept;
import com.botmaker.java.grammar.expr.HostExpr.MethodRef;
import com.botmaker.java.grammar.expr.HostExpr.Parameter;
import com.botmaker.java.grammar.expr.HostExpr.Step;
import com.botmaker.plugin.api.value.Expr;
import com.botmaker.plugin.api.value.PluginType;
import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.ExpressionMethodReference;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.LambdaExpression;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.MethodReference;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.NullLiteral;
import org.eclipse.jdt.core.dom.ParenthesizedExpression;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.eclipse.jdt.core.dom.QualifiedType;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.SimpleType;
import org.eclipse.jdt.core.dom.TypeMethodReference;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The bot's expression read as an {@link Expr} (spec {@code 2026-12-13-plugin-expressions-design.md} § 5.3), with
 * nothing invoked: a chain (a static factory, a constructor or a reference, then calls, each found by its name, its
 * argument count and the arguments that fit), a constant of the bot, a parameter or fact reference, a method
 * reference, a plain value the grammar reads, or a part kept as written. Every node reads as one of them, so reading
 * never fails; a call that names no public method of the chain's type keeps the whole chain as written.
 */
public final class ExprReader {

    private final ValueGrammar grammar;
    private final BotNames names;
    private final List<Class<?>> owners;

    private ExprReader(ValueGrammar grammar, BotNames names) {
        this.grammar = grammar;
        this.names = names == null ? BotNames.NONE : names;
        List<Class<?>> declared = new ArrayList<>();
        for (PluginType<?> type : grammar.types()) {
            try {
                declared.add(type.type());
            } catch (RuntimeException | LinkageError unloadable) {
                // A declared type its plugin cannot load is no factory's owner.
            }
        }
        this.owners = List.copyOf(declared);
    }

    /** {@code node} read as a {@code type}; empty with no node. */
    public static <T> Optional<Expr<T>> read(SourceNode node, Class<T> type, ValueGrammar grammar) {
        return read(node, type, grammar, BotNames.NONE);
    }

    /**
     * {@link #read(SourceNode, Class, ValueGrammar)} of a part whose declared form is generic ({@code List<Goal>}): its
     * value is read as that form, so the elements keep their type.
     */
    public static <T> Optional<Expr<T>> read(SourceNode node, Class<T> type, Type declared, ValueGrammar grammar) {
        if (node == null || node.node() == null || type == null || declared == null) return Optional.empty();
        return Optional.of(new ExprReader(grammar, BotNames.NONE).part(type, declared, node));
    }

    /** {@link #read(SourceNode, Class, ValueGrammar)}, knowing the bot's own constants and parameters. */
    public static <T> Optional<Expr<T>> read(SourceNode node, Class<T> type, ValueGrammar grammar, BotNames names) {
        if (node == null || node.node() == null || type == null) return Optional.empty();
        return Optional.of(new ExprReader(grammar, names).part(type, type, node));
    }

    private <T> HostExpr<T> part(Class<T> type, Type declared, SourceNode node) {
        Expression written = unwrap(node.node());
        // A written part keeps its node as written, parentheses and all; its label is what they hold.
        Expression raw = node.node();
        String source = node.child(written).source();
        switch (written) {
            case MethodReference reference -> {
                Supplier<Optional<Object>> standIn = () -> StandIns.can(type)
                        ? Optional.of(StandIns.of(type, source)) : Optional.empty();
                return names.parameter(reference)
                        ? HostExpr.written(type, new Parameter(parameterLabel(reference, source), raw), standIn)
                        : HostExpr.written(type, new MethodRef(source, raw), standIn);
            }
            case LambdaExpression lambda -> {
                return kept(type, declared, node, new Kept(source, raw, answered(type, declared, lambda, node)));
            }
            case NullLiteral ignored -> {
                return kept(type, declared, node, source);
            }
            case MethodInvocation ignored when chained(type) -> {
                Optional<HostExpr<T>> chain = chain(type, declared, node);
                if (chain.isPresent()) return chain.get();
            }
            case ClassInstanceCreation ignored when chained(type) -> {
                Optional<HostExpr<T>> chain = chain(type, declared, node);
                if (chain.isPresent()) return chain.get();
            }
            case QualifiedName name when enumOf(type, name).isPresent() -> {
                // Order.WEST, or State.SELECTED where a ButtonState is taken: the constant itself, whether or not the
                // grammar declares its enum.
                return HostExpr.plain(type, type.cast(enumOf(type, name).get()));
            }
            case Name name when !enumConstant(type, name) -> {
                return HostExpr.written(type, new Constant(source, raw), () -> constant(name, declared, node));
            }
            default -> {
            }
        }
        Optional<Object> plain = read(declared, node);
        if (plain.isPresent()) return HostExpr.plain(type, plain.get());
        if (written instanceof MethodInvocation || written instanceof ClassInstanceCreation) {
            Optional<HostExpr<T>> chain = chain(type, declared, node);
            if (chain.isPresent()) return chain.get();
        }
        return kept(type, declared, node, source);
    }

    private <T> HostExpr<T> kept(Class<T> type, Type declared, SourceNode node, String source) {
        return kept(type, declared, node, new Kept(source, node.node()));
    }

    private <T> HostExpr<T> kept(Class<T> type, Type declared, SourceNode node, Kept part) {
        return HostExpr.written(type, part, () -> read(declared, node)
                .or(() -> StandIns.can(type) ? Optional.of(StandIns.of(type, part.label())) : Optional.empty()));
    }

    /**
     * What {@code () -> body} answers where a {@code Supplier<Do>} is taken, read as a {@code Do}; null for any other
     * lambda, or a supplier whose answer's class is not declared.
     */
    private HostExpr<?> answered(Class<?> type, Type declared, LambdaExpression lambda, SourceNode node) {
        if (type != Supplier.class || !(declared instanceof ParameterizedType supplier) || !lambda.parameters().isEmpty()
                || !(lambda.getBody() instanceof Expression body)) return null;
        Type answer = supplier.getActualTypeArguments()[0];
        Class<?> kind = switch (answer) {
            case Class<?> plain -> plain;
            case ParameterizedType generic when generic.getRawType() instanceof Class<?> raw -> raw;
            case WildcardType wildcard when wildcard.getUpperBounds()[0] instanceof Class<?> bound -> bound;
            default -> null;
        };
        return kind == null ? null : part(kind, answer, node.child(body));
    }

    private Optional<Object> constant(Name name, Type declared, SourceNode node) {
        if (name instanceof QualifiedName qualified) {
            Optional<Object> named = quietly(() -> names.named(qualified));
            if (named.isPresent()) return named;
        }
        return read(declared, node);
    }

    private Optional<Object> read(Type declared, SourceNode node) {
        return quietly(() -> grammar.read(declared, node, names));
    }

    private static Optional<Object> quietly(Supplier<Optional<Object>> read) {
        try {
            return read.get();
        } catch (RuntimeException | LinkageError unread) {
            return Optional.empty();
        }
    }

    /** {@code Farm › name}: the class and the member a reference names. */
    private static String parameterLabel(MethodReference reference, String source) {
        return switch (reference) {
            case ExpressionMethodReference named when named.getExpression() instanceof Name owner ->
                    simple(owner) + " › " + named.getName().getIdentifier();
            case TypeMethodReference typed -> typed.getType() + " › " + typed.getName().getIdentifier();
            default -> source;
        };
    }

    private static String simple(Name name) {
        return name instanceof QualifiedName qualified ? qualified.getName().getIdentifier()
                : ((SimpleName) name).getIdentifier();
    }

    /**
     * The constant {@code name} names of {@code type}, an enum, or of an enum among its sealed kinds ({@code State} for
     * {@code State.SELECTED} where a {@code ButtonState} is taken), or of an enum the grammar declares that is one of an
     * open interface's, its qualifier naming that enum; empty otherwise.
     */
    private Optional<Object> enumOf(Class<?> type, QualifiedName name) {
        List<Class<?>> enums = type.isEnum() ? List.of(type)
                : type.isSealed() ? List.of(type.getPermittedSubclasses())
                : Stream.concat(named(name.getQualifier(), type).stream(), owners.stream()
                        .filter(owner -> type.isInterface() && type.isAssignableFrom(owner))).toList();
        String constant = name.getName().getIdentifier();
        for (Class<?> kind : enums) {
            if (!kind.isEnum() || kind.getEnumConstants() == null) continue;
            if (!SourceNames.refersTo(name.getQualifier(), JavaNames.canonical(kind))) continue;
            for (Object each : kind.getEnumConstants()) {
                if (((Enum<?>) each).name().equals(constant)) return Optional.of(each);
            }
        }
        return Optional.empty();
    }

    /**
     * The enum {@code qualifier} names, by its binding or as written in full, loaded beside {@code type} and one of its
     * kinds ({@code State} where a {@code ButtonState}, an open interface, is taken); empty for any other name.
     */
    private static Optional<Class<?>> named(Name qualifier, Class<?> type) {
        String binary = qualifier.resolveTypeBinding() instanceof ITypeBinding bound && !bound.isRecovered()
                ? bound.getErasure().getBinaryName() : qualifier.getFullyQualifiedName();
        // Written in full with no binding, a nested enum's dots are tried as $ from the right (Shade.Tone → Shade$Tone).
        for (String each = binary; each != null && each.indexOf('.') > 0; each = nestedOnce(each)) {
            try {
                Class<?> loaded = Class.forName(each, false, type.getClassLoader());
                return loaded.isEnum() && type.isAssignableFrom(loaded) ? Optional.of(loaded) : Optional.empty();
            } catch (ClassNotFoundException | LinkageError e) {
                // Not a top-level class by that name: one more level nested.
            }
        }
        return Optional.empty();
    }

    /** {@code binary} with its last package dot read as a nesting, or null when none is left. */
    private static String nestedOnce(String binary) {
        int dot = binary.lastIndexOf('.');
        return dot < 0 ? null : binary.substring(0, dot) + '$' + binary.substring(dot + 1);
    }

    private static boolean enumConstant(Class<?> type, Name name) {
        if (!type.isEnum() || type.getEnumConstants() == null) return false;
        String last = simple(name);
        for (Object constant : type.getEnumConstants()) if (((Enum<?>) constant).name().equals(last)) return true;
        return false;
    }

    /** Whether {@code type} has a step: a public method of it answering it. */
    static boolean chained(Class<?> type) {
        if (type == null || type.isPrimitive() || type.isArray() || type == Object.class) return false;
        // A factory answering the type itself makes a chain too (Stop.of("x")): read as calls, it is written as them.
        if (ChainReader.chainType(type)) return true;
        for (Method method : publicMethods(type)) {
            if (!Modifier.isStatic(method.getModifiers()) && method.getDeclaringClass() != Object.class
                    && !method.isSynthetic() && !method.isBridge() && type.isAssignableFrom(method.getReturnType()))
                return true;
        }
        return false;
    }

    // ---- chains -------------------------------------------------------------------------------------------

    /** {@code node} read as calls one after another, ending in a {@code type}; empty when a call names no method. */
    private <T> Optional<HostExpr<T>> chain(Class<T> type, Type declared, SourceNode node) {
        Expression top = unwrap(node.node());
        List<MethodInvocation> calls = new ArrayList<>();
        Expression innermost = top;
        Expression receiver = top;
        while (innermost instanceof MethodInvocation call) {
            calls.addFirst(call);
            receiver = call.getExpression();
            innermost = unwrap(receiver);
        }
        List<Step> steps = new ArrayList<>();
        HostExpr<?> base = null;
        Class<?> at;
        if (innermost instanceof ClassInstanceCreation created) {
            Optional<Step> step = construct(type, created, node);
            if (step.isEmpty()) return Optional.empty();
            steps.add(step.get());
            at = step.get().method().getDeclaringClass();
        } else {
            if (calls.isEmpty()) return Optional.empty();
            MethodInvocation first = calls.getFirst();
            List<Class<?>> factoryOwners = factoryOwners(type, innermost);
            if (!factoryOwners.isEmpty()) {
                Optional<Step> step = call(factories(factoryOwners, first), first, node, elementOf(type, declared));
                if (step.isEmpty()) return Optional.empty();
                steps.add(step.get());
                calls.removeFirst();
                at = ((Method) step.get().method()).getReturnType();
            } else if (innermost != null) {
                // A reference of the bot's the chain starts on: Screens.HOME.tap.then(…).
                // Read with its parentheses, so (ready ? a : b).first() is written back with them.
                base = part(type, type, node.child(receiver));
                at = type;
            } else {
                return Optional.empty();
            }
        }
        for (MethodInvocation call : calls) {
            Optional<Step> step = call(links(at, call), call, node, null);
            if (step.isEmpty()) return Optional.empty();
            steps.add(step.get());
            at = ((Method) step.get().method()).getReturnType();
        }
        if (!box(type).isAssignableFrom(box(at))) return Optional.empty();
        return Optional.of(HostExpr.chain(type, base, steps));
    }

    private Optional<Step> construct(Class<?> type, ClassInstanceCreation created, SourceNode node) {
        if (created.getAnonymousClassDeclaration() != null || created.getExpression() != null) return Optional.empty();
        Name name = switch (created.getType()) {
            case SimpleType simple -> simple.getName();
            case QualifiedType qualified -> qualified.getName();
            default -> null;
        };
        if (name == null) return Optional.empty();
        List<Executable> found = new ArrayList<>();
        for (Class<?> owner : candidates(type)) {
            if (!SourceNames.refersTo(name, JavaNames.canonical(owner))) continue;
            try {
                for (Constructor<?> constructor : owner.getConstructors()) {
                    if (fits(constructor, created.arguments().size())) found.add(constructor);
                }
            } catch (LinkageError | SecurityException unloadable) {
                // Constructors naming a type this loader lacks: none of them is the one written.
            }
        }
        return pick(found, created.arguments(), node, null);
    }

    private Optional<Step> call(List<Executable> methods, MethodInvocation call, SourceNode node, Class<?> element) {
        return pick(methods, call.arguments(), node, element);
    }

    /**
     * Of the overloads, the first whose every argument reads as its parameter and holds a value it takes; else the
     * first that takes as many arguments, those it cannot tell kept as written.
     */
    private Optional<Step> pick(List<Executable> methods, List<?> written, SourceNode node, Class<?> element) {
        Step fallback = null;
        for (Executable method : narrowestFirst(methods)) {
            List<HostExpr<?>> args = arguments(method, written, node, element);
            Step step = new Step(method, args);
            if (args.stream().allMatch(ExprReader::fits)) return Optional.of(step);
            if (fallback == null) fallback = step;
        }
        return Optional.ofNullable(fallback);
    }

    private List<HostExpr<?>> arguments(Executable method, List<?> written, SourceNode node, Class<?> element) {
        Class<?>[] types = method.getParameterTypes();
        Type[] generic = method.getGenericParameterTypes();
        int fixed = method.isVarArgs() ? types.length - 1 : types.length;
        List<HostExpr<?>> args = new ArrayList<>();
        for (int i = 0; i < written.size(); i++) {
            Class<?> type = i < fixed ? types[i] : types[fixed].getComponentType();
            // List.of(a, b) where a List<Look> is taken: each element read as a Look, not as the Object E erases to.
            if (element != null && type == Object.class && collection(method)) type = element;
            Type declared = generic.length != types.length ? type : i < fixed ? generic[i]
                    // over(Supplier<Do>...): each element keeps what it answers; an E... has only its class.
                    : generic[fixed] instanceof GenericArrayType array
                            && array.getGenericComponentType() instanceof ParameterizedType each ? each : type;
            args.add(part(type, declared, node.child((Expression) written.get(i))));
        }
        return args;
    }

    /** The element class of a collection {@code declared} names, {@code Look} of {@code List<Look>}; else null. */
    private static Class<?> elementOf(Class<?> type, Type declared) {
        if (!Collection.class.isAssignableFrom(type) || !(declared instanceof ParameterizedType parameterized))
            return null;
        Type[] arguments = parameterized.getActualTypeArguments();
        if (arguments.length != 1) return null;
        return switch (arguments[0]) {
            case Class<?> element -> element;
            case WildcardType wildcard when wildcard.getUpperBounds().length == 1
                    && wildcard.getUpperBounds()[0] instanceof Class<?> bound -> bound;
            case ParameterizedType generic when generic.getRawType() instanceof Class<?> raw -> raw;
            default -> null;
        };
    }

    /** A static factory of a collection interface, {@code List.of}, {@code Set.of}. */
    private static boolean collection(Executable method) {
        return method instanceof Method && Modifier.isStatic(method.getModifiers())
                && Collection.class.isAssignableFrom(method.getDeclaringClass());
    }

    /** Whether an argument read as its parameter's type could be one: no kept part, and a value of that type. */
    private static boolean fits(HostExpr<?> arg) {
        if (arg.kept()) return false;
        if (arg.part() instanceof MethodRef || arg.part() instanceof Parameter) return StandIns.can(arg.type());
        // A chain read as the parameter's type ends in it (chain checks), and reading invokes nothing.
        if (arg.part() instanceof HostExpr.Chain) return true;
        Object value;
        try {
            value = arg.value();
        } catch (RuntimeException unreadable) {
            return true;
        }
        return value == null || box(arg.type()).isInstance(value);
    }

    // ---- the methods a call may be ------------------------------------------------------------------------

    private List<Class<?>> factoryOwners(Class<?> type, Expression qualifier) {
        if (qualifier == null) return List.copyOf(near(type));
        if (!(qualifier instanceof Name name)) return List.of();
        return candidates(type).stream().filter(owner -> SourceNames.refersTo(name, JavaNames.canonical(owner)))
                .toList();
    }

    private static Set<Class<?>> near(Class<?> type) {
        Set<Class<?>> near = new LinkedHashSet<>();
        for (Class<?> at = type; at != null; at = at.getEnclosingClass()) near.add(at);
        if (type.isSealed()) near.addAll(List.of(type.getPermittedSubclasses()));
        return near;
    }

    private List<Class<?>> candidates(Class<?> type) {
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

    private static List<Executable> factories(List<Class<?>> owners, MethodInvocation call) {
        List<Executable> found = new ArrayList<>();
        for (Class<?> owner : owners) {
            for (Method method : publicMethods(owner)) {
                if (Modifier.isStatic(method.getModifiers()) && named(method, call)) found.add(method);
            }
        }
        return found;
    }

    private static List<Executable> links(Class<?> type, MethodInvocation call) {
        List<Executable> found = new ArrayList<>();
        for (Method method : publicMethods(type)) {
            if (!Modifier.isStatic(method.getModifiers()) && method.getDeclaringClass() != Object.class
                    && named(method, call)) found.add(method);
        }
        return found;
    }

    private static boolean named(Method method, MethodInvocation call) {
        return !method.isSynthetic() && !method.isBridge() && method.getReturnType() != void.class
                && method.getName().equals(call.getName().getIdentifier()) && fits(method, call.arguments().size());
    }

    private static boolean fits(Executable method, int written) {
        int declared = method.getParameterCount();
        return method.isVarArgs() ? written >= declared - 1 : written == declared;
    }

    private static List<Method> publicMethods(Class<?> type) {
        try {
            return List.of(type.getMethods());
        } catch (LinkageError | SecurityException unloadable) {
            return List.of();
        }
    }

    /**
     * Overloads in a fixed order, as Java would pick them where it can: fixed arity before varargs, then the narrowest
     * parameters, then {@code int} before the wider primitives a literal also reads as.
     */
    private static List<Executable> narrowestFirst(List<Executable> methods) {
        return methods.stream()
                .sorted(Comparator.comparing(Executable::isVarArgs)
                        // Java's first phase takes no boxing: f(int) before f(Integer) or f(Object) for a literal 5.
                        .thenComparingInt((Executable method) -> -primitives(method))
                        .thenComparingInt((Executable method) -> -depth(method))
                        .thenComparingInt(ExprReader::primitiveRank)
                        .thenComparing(Executable::toGenericString))
                .toList();
    }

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

    private static Class<?> box(Class<?> type) {
        if (!type.isPrimitive()) return type;
        return switch (type.getName()) {
            case "int" -> Integer.class;
            case "long" -> Long.class;
            case "double" -> Double.class;
            case "float" -> Float.class;
            case "boolean" -> Boolean.class;
            case "char" -> Character.class;
            case "short" -> Short.class;
            case "byte" -> Byte.class;
            default -> Void.class;
        };
    }

    private static Expression unwrap(Expression expression) {
        Expression out = expression;
        while (out instanceof ParenthesizedExpression parenthesized) out = parenthesized.getExpression();
        return out;
    }
}
