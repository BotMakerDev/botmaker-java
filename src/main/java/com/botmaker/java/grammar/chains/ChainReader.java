// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.chains;

import com.botmaker.java.grammar.JavaNames;
import com.botmaker.java.grammar.SourceNames;
import com.botmaker.java.grammar.SourceNode;
import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.LambdaExpression;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.MethodReference;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.ParenthesizedExpression;
import org.eclipse.jdt.core.dom.QualifiedType;
import org.eclipse.jdt.core.dom.SimpleType;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Reads a plugin's chain off the bot's Java with no declaration: {@code Do.press(x).serves(Goals.A).then(Bots.B)} is
 * run, from its factory out, by invoking the plugin's own public methods that answer its type. The value it answers is
 * what the bot's code would build; what the bot wrote is the {@code Expr}'s (spec
 * {@code 2026-12-13-plugin-expressions-design.md} § 5.3), so nothing here is kept for a write.
 *
 * <p>Each argument is read by the grammar first ({@link Arguments}: literals, managed constants, enums, a nested
 * chain, a bot's constant), then, for a non-sealed interface, as a {@link StandIns stand-in} of its text. Of a name's
 * overloads, the narrowest whose every argument reads without a stand-in and that runs is taken, else the narrowest
 * that runs with one. A call that cannot be read or throws (it used a stand-in) leaves the whole chain unread: a value
 * missing a call the bot wrote would be written back without it.
 */
public final class ChainReader {

    /**
     * The grammar's reading of one argument as {@code type}, empty when it cannot; {@code declared} is the parameter's
     * generic type, so a {@code List<Inside>} reads each element as an {@code Inside}, links and all.
     */
    @FunctionalInterface
    public interface Arguments {
        Optional<Object> read(Class<?> type, Type declared, SourceNode node);
    }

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

    private final Arguments arguments;
    private final List<Class<?>> owners;

    /**
     * @param arguments how one argument is read
     * @param owners    classes a factory may be written on besides the type read and its enclosing classes: a
     *                  helper class of the plugin's ({@code Goals.linked()})
     */
    public ChainReader(Arguments arguments, List<Class<?>> owners) {
        this.arguments = arguments;
        this.owners = List.copyOf(owners);
    }

    /**
     * Whether {@code type} is a chain: a class of no JDK module and no enum with a public method on a value answering
     * it (a link) or a public static factory answering the class itself ({@code Stop.of("x")}), or a sealed type one
     * of whose kinds is.
     */
    public static boolean chainType(Class<?> type) {
        return type != null && !type.isPrimitive() && !type.isArray() && CHAIN_TYPES.get(type);
    }

    /** {@code node}, a call chain, read as an {@code expected}; empty when its factory cannot be run. */
    public Optional<Object> read(Class<?> expected, SourceNode node) {
        Expression top = unwrap(node.node());
        if (top instanceof ClassInstanceCreation created) return construct(expected, created, node);
        if (!(top instanceof MethodInvocation outer)) return Optional.empty();
        List<MethodInvocation> links = new ArrayList<>();
        MethodInvocation innermost = outer;
        while (true) {
            links.addFirst(innermost);
            if (!(unwrap(innermost.getExpression()) instanceof MethodInvocation inner)) break;
            innermost = inner;
        }
        Optional<Object> value;
        List<Class<?>> factoryOwners = factoryOwners(expected, innermost);
        if (unwrap(innermost.getExpression()) instanceof ClassInstanceCreation created) {
            // new ImageTemplate("images/ore.png").at(…): the constructor starts the chain, every call is a link.
            value = construct(expected, created, node);
        } else if (!factoryOwners.isEmpty()) {
            value = run(null, staticMethods(factoryOwners, innermost), innermost, node);
            links.removeFirst();
        } else {
            // A bot's constant or field the chain starts from: Screens.HOME.tap.then(…). Its first link has to run,
            // as a factory has, or any unknown Owner.m(…) would read as a reference to Owner.
            value = arguments.read(expected, expected, node.child(innermost.getExpression()));
            if (value.isEmpty()) return Optional.empty();
            value = run(value.get(), links(value.get().getClass(), innermost), innermost, node);
            links.removeFirst();
        }
        if (value.isEmpty()) return Optional.empty();
        Object at = value.get();
        for (MethodInvocation link : links) {
            Optional<Object> next = run(at, links(at.getClass(), link), link, node);
            if (next.isEmpty()) return Optional.empty();
            at = next.get();
        }
        return Optional.of(at);
    }

    /**
     * {@code new Owner(…)} read as an {@code expected}: the first public constructor of a chain class the name refers
     * to whose arguments read and that runs; empty for none, or an anonymous class.
     */
    private Optional<Object> construct(Class<?> expected, ClassInstanceCreation created, SourceNode node) {
        if (created.getAnonymousClassDeclaration() != null || created.getExpression() != null) return Optional.empty();
        Name name = switch (created.getType()) {
            case SimpleType simple -> simple.getName();
            case QualifiedType qualified -> qualified.getName();
            default -> null;
        };
        if (name == null) return Optional.empty();
        List<Constructor<?>> found = new ArrayList<>();
        for (Class<?> owner : candidates(expected)) {
            if (!chainType(owner) || !SourceNames.refersTo(name, JavaNames.canonical(owner))) continue;
            try {
                for (Constructor<?> constructor : owner.getConstructors()) {
                    if (fits(constructor, created.arguments().size())) found.add(constructor);
                }
            } catch (LinkageError | SecurityException e) {
                // Constructors naming a type this loader lacks: none of them runs.
            }
        }
        for (Executable each : narrowestFirst(found)) {
            Constructor<?> constructor = (Constructor<?>) each;
            try {
                Optional<Object[]> args = arguments(constructor, created.arguments(), node);
                if (args.isEmpty()) continue;
                return Optional.of(constructor.newInstance(args.get()));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                // The plugin's code refused these arguments: the next constructor is tried.
            }
        }
        return Optional.empty();
    }

    // ---- the methods a call may be -------------------------------------------------------------------------

    /**
     * The classes {@code call} is a static factory of: those its qualifier names, or for a bare call (a static
     * import) the type read and its enclosing classes; empty when the call is on a value.
     */
    private List<Class<?>> factoryOwners(Class<?> expected, MethodInvocation call) {
        Expression qualifier = unwrap(call.getExpression());
        if (qualifier == null) return List.copyOf(near(expected));
        if (!(qualifier instanceof Name name)) return List.of();
        return candidates(expected).stream()
                .filter(owner -> SourceNames.refersTo(name, JavaNames.canonical(owner))).toList();
    }

    /** The type read, its enclosing classes and, for a sealed type, its kinds: {@code Button.of(…)} read as an Input. */
    private static Set<Class<?>> near(Class<?> expected) {
        Set<Class<?>> near = new LinkedHashSet<>();
        for (Class<?> at = expected; at != null; at = at.getEnclosingClass()) near.add(at);
        if (expected != null && expected.isSealed()) near.addAll(List.of(expected.getPermittedSubclasses()));
        return near;
    }

    /** Every class a written name may refer to: {@link #near}, the helper owners, and the classes nested in them. */
    private List<Class<?>> candidates(Class<?> expected) {
        Set<Class<?>> candidates = near(expected);
        candidates.addAll(owners);
        for (Class<?> owner : List.copyOf(candidates)) {
            try {
                candidates.addAll(List.of(owner.getClasses()));
            } catch (LinkageError | SecurityException e) {
                // Nested classes this loader cannot see are no owners.
            }
        }
        return List.copyOf(candidates);
    }

    private static List<Executable> staticMethods(List<Class<?>> owners, MethodInvocation call) {
        List<Method> found = new ArrayList<>();
        for (Class<?> owner : owners) {
            for (Method method : publicMethods(owner)) {
                if (Modifier.isStatic(method.getModifiers()) && callable(method, call)) found.add(method);
            }
        }
        return narrowestFirst(found);
    }

    private static List<Executable> links(Class<?> type, MethodInvocation call) {
        List<Method> found = new ArrayList<>();
        for (Method method : publicMethods(type)) {
            if (!Modifier.isStatic(method.getModifiers()) && callable(method, call)) found.add(method);
        }
        return narrowestFirst(found);
    }

    /**
     * Whether {@code method} may be a step of a chain: a public method of a class of no JDK module, not
     * {@code Object}'s, answering its own class or a type that class extends (a link, {@code Button.at} answering an
     * {@code Input}), or, static, answering a chain type or its own class (a factory, {@code Goals.linked()},
     * {@code Tag.of("a")}).
     */
    public static boolean link(Method method) {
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

    static List<Method> publicMethods(Class<?> type) {
        try {
            return List.of(type.getMethods());
        } catch (LinkageError | SecurityException e) {
            return List.of();
        }
    }

    /**
     * Whether {@code method} is one the bot can have written as {@code call}: its name, a fitting count, and a
     * {@link #link}. Reading a bot runs nothing else, so its text cannot reach {@code getClass()} or any JDK method
     * through a chain.
     */
    private static boolean callable(Method method, MethodInvocation call) {
        return method.getName().equals(call.getName().getIdentifier()) && link(method)
                && fits(method, call.arguments().size());
    }

    /** Whether {@code written} arguments fit {@code method}'s parameters. */
    static boolean fits(Executable method, int written) {
        int declared = method.getParameterCount();
        return method.isVarArgs() ? written >= declared - 1 : written == declared;
    }

    /**
     * Overloads in a fixed order, as Java would pick them where it can: fixed arity before varargs, then the narrowest
     * parameters, then {@code int} before the wider primitives a literal also reads as; so {@code needs(Condition…)}
     * and {@code needs(Goal…)} read a text the same way every time (spec § Left to the builder).
     */
    private static List<Executable> narrowestFirst(List<? extends Executable> methods) {
        return methods.stream()
                .sorted(Comparator.comparing(Executable::isVarArgs)
                        .thenComparingInt((Executable method) -> -depth(method))
                        .thenComparingInt(ChainReader::primitiveRank)
                        .thenComparing(Executable::toGenericString))
                .map(Executable.class::cast)
                .toList();
    }

    private static int primitiveRank(Executable method) {
        int rank = 0;
        for (Class<?> type : method.getParameterTypes()) rank += PRIMITIVE_ORDER.indexOf(type) + 1;
        return rank;
    }

    /** The order Java prefers a literal's primitive in: an int literal fits int before long, float or double. */
    private static final List<Class<?>> PRIMITIVE_ORDER = List.of(boolean.class, int.class, long.class, float.class,
            double.class, char.class, short.class, byte.class);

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

    // ---- running one call ------------------------------------------------------------------------------------

    /**
     * The first of {@code methods} whose arguments read with no stand-in and that runs on {@code receiver}, else the
     * first that runs with stand-ins: {@code needs(Goals.X)} is a bot's goal before it is a stand-in condition.
     * Empty for none.
     */
    private Optional<Object> run(Object receiver, List<Executable> methods, MethodInvocation call, SourceNode node) {
        for (boolean standIns : new boolean[] {false, true}) {
            for (Executable each : methods) {
                Method method = (Method) each;
                try {
                    Optional<Object[]> args = arguments(method, call.arguments(), node, standIns);
                    if (args.isEmpty()) continue;
                    Object result = method.invoke(receiver, args.get());
                    if (result != null) return Optional.of(result);
                } catch (InvocationTargetException | IllegalAccessException | RuntimeException | LinkageError e) {
                    // The plugin's code refused these arguments, used a stand-in, or one could not be made (an
                    // element the array cannot hold): the next overload is tried.
                }
            }
        }
        return Optional.empty();
    }

    private Optional<Object[]> arguments(Executable method, List<?> written, SourceNode node) {
        return arguments(method, written, node, true);
    }

    private Optional<Object[]> arguments(Executable method, List<?> written, SourceNode node, boolean standIns) {
        Class<?>[] types = method.getParameterTypes();
        Type[] generic = method.getGenericParameterTypes();
        Object[] args = new Object[types.length];
        int fixed = method.isVarArgs() ? types.length - 1 : types.length;
        for (int i = 0; i < fixed; i++) {
            Type declared = generic.length == types.length ? generic[i] : types[i];
            Optional<Object> arg = argument(types[i], declared, node.child((Expression) written.get(i)), standIns);
            if (arg.isEmpty()) return Optional.empty();
            args[i] = arg.get();
        }
        if (method.isVarArgs()) {
            Class<?> element = types[fixed].getComponentType();
            Type each = generic.length == types.length && generic[fixed] instanceof GenericArrayType array
                    ? array.getGenericComponentType() : element;
            Object spread = Array.newInstance(element, written.size() - fixed);
            for (int i = fixed; i < written.size(); i++) {
                Optional<Object> arg = argument(element, each, node.child((Expression) written.get(i)), standIns);
                if (arg.isEmpty()) return Optional.empty();
                Array.set(spread, i - fixed, arg.get());
            }
            args[fixed] = spread;
        }
        return Optional.of(args);
    }

    /**
     * One argument: by the grammar, else a stand-in of its text when the parameter is a non-sealed interface;
     * {@code declared} is the parameter's generic type.
     */
    private Optional<Object> argument(Class<?> type, Type declared, SourceNode node, boolean standIns) {
        Optional<Object> read = arguments.read(type, declared, node);
        if (read.isPresent() || !standIns || !StandIns.can(type)) return read;
        // Only code the bot wrote for the interface: a literal 5 standing in for a Condition would win wait(Condition)
        // over wait(int).
        return switch (unwrap(node.node())) {
            case LambdaExpression lambda -> Optional.of(StandIns.answering(type, node.source(),
                    answer(type, declared, lambda, node)));
            case MethodReference ignored -> Optional.of(StandIns.of(type, node.source()));
            case Name ignored -> Optional.of(StandIns.of(type, node.source()));
            case null, default -> Optional.empty();
        };
    }

    /**
     * What a lambda of no parameter with an expression for its body ({@code () -> Screens.ARENA.fight}) answers: its
     * body read as the type {@code type}'s abstract method returns, resolved through {@code declared}
     * ({@code Supplier<Do>} answers a {@code Do}); read when first asked, since the bot wrote it to be late, and
     * refused when it does not read. {@code null} for any other lambda, or a return type that cannot be told.
     */
    private Supplier<Object> answer(Class<?> type, Type declared, LambdaExpression lambda, SourceNode node) {
        if (!lambda.parameters().isEmpty() || !(lambda.getBody() instanceof Expression body)) return null;
        Class<?> returned = returned(type, declared);
        if (returned == null || returned == void.class) return null;
        SourceNode written = node.child(body);
        Supplier<Optional<Object>> once = new Supplier<>() {
            private Optional<Object> read;

            @Override
            public synchronized Optional<Object> get() {
                if (read == null) read = arguments.read(returned, returned, written);
                return read;
            }
        };
        return () -> once.get().orElseThrow(() -> new UnsupportedOperationException(
                "`" + written.source() + "` does not read as a " + returned.getSimpleName()));
    }

    /** The class {@code type}'s one abstract method of no parameter returns, its type variables resolved through
     * {@code declared}; {@code null} when there is no such method or its type cannot be told. */
    private static Class<?> returned(Class<?> type, Type declared) {
        Method sam = null;
        for (Method method : type.getMethods()) {
            if (!Modifier.isAbstract(method.getModifiers()) || method.getDeclaringClass() == Object.class) continue;
            if (sam != null || method.getParameterCount() != 0) return null;
            sam = method;
        }
        if (sam == null) return null;
        Type answer = sam.getGenericReturnType();
        if (answer instanceof TypeVariable<?> variable && declared instanceof ParameterizedType parameterized
                && parameterized.getRawType() == type) {
            TypeVariable<?>[] variables = type.getTypeParameters();
            for (int i = 0; i < variables.length; i++) {
                if (variables[i].getName().equals(variable.getName())) answer = parameterized.getActualTypeArguments()[i];
            }
        }
        if (answer instanceof WildcardType wildcard && wildcard.getUpperBounds().length == 1) {
            answer = wildcard.getUpperBounds()[0];
        }
        return switch (answer) {
            case Class<?> plain -> plain;
            case ParameterizedType parameterized when parameterized.getRawType() instanceof Class<?> raw -> raw;
            default -> null;
        };
    }

    /** {@code check(Facts::x)}: the call as the bot wrote it, without the receiver it is made on. */
    /** {@code call} as written without its receiver: {@code check(Facts::x)}. */
    static String opaqueSource(MethodInvocation call, SourceNode node) {
        if (node.text() != null) {
            int start = call.getName().getStartPosition();
            return node.text().substring(start, call.getStartPosition() + call.getLength());
        }
        String whole = call.toString();
        String receiver = call.getExpression() == null ? "" : call.getExpression() + ".";
        return whole.startsWith(receiver) ? whole.substring(receiver.length()) : whole;
    }

    static Expression unwrap(Expression expression) {
        Expression out = expression;
        while (out instanceof ParenthesizedExpression parenthesized) out = parenthesized.getExpression();
        return out;
    }
}
