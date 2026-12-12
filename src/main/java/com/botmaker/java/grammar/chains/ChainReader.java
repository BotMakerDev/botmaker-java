// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.chains;

import com.botmaker.bot.chains.Call;
import com.botmaker.bot.chains.Chains;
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
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Reads a plugin's chain off the bot's Java with no declaration (spec {@code 2026-12-11-recorded-chains-design.md}
 * § 3): {@code Do.press(x).serves(Goals.A).then(Bots.B)} is run, from its factory out, by invoking the plugin's own
 * public methods, which its build wove to record each call. The value it answers holds its calls.
 *
 * <p>Each argument is read by the grammar first ({@link Arguments}: literals, managed constants, enums, a nested
 * chain, a bot's constant as a {@code $named} reference), then, for a non-sealed interface, as a {@link StandIns
 * stand-in} of its text. Of a name's overloads, the narrowest whose every argument reads and that runs is taken. A link
 * that cannot be read or throws (it used a stand-in) is kept as an {@link Call.Opaque opaque call}, and the next link
 * runs on the value as it was: one call never fails the read. Only the first call, a factory or a link on a bot's constant, has to run.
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
            try {
                for (Method method : type.getDeclaredMethods()) {
                    String name = method.getName();
                    if (name.endsWith("$link") || name.equals("$named") || name.equals("$calls")) return true;
                }
                // A sealed type whose kinds are woven (Input: Button, Scrolling, …) reads as one of them.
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

    /** Each class's woven methods, by name and parameters: those whose body the weaver moved to {@code name$link}. */
    private static final ClassValue<Set<String>> WOVEN = new ClassValue<>() {
        @Override
        protected Set<String> computeValue(Class<?> type) {
            Set<String> woven = new HashSet<>();
            try {
                for (Method method : type.getDeclaredMethods()) {
                    String name = method.getName();
                    if (name.endsWith("$link")) {
                        woven.add(key(name.substring(0, name.length() - "$link".length()), method.getParameterTypes()));
                    }
                }
            } catch (LinkageError e) {
                // Methods naming a type this loader lacks: none of them runs.
            }
            return Set.copyOf(woven);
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
     * Whether the plugin's build wove {@code type}: a link, a factory or a {@code $named} reference of it, or a sealed
     * type one of whose kinds it wove.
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
            if (next.isPresent()) {
                at = next.get();
                continue;
            }
            Optional<Object> own = ownCopy(at);
            if (own.isEmpty()) return Optional.empty();
            at = own.get();
            int place = Chains.of(at).orElseThrow().size();
            Chains.splice(at, place, new Call.Opaque(link.getName().getIdentifier(), opaqueSource(link, node)));
        }
        return Optional.of(at);
    }

    /**
     * {@code value} built again by its calls, opaque ones kept, so an opaque call spliced into it changes no value a
     * factory hands out to others (a shared {@code NONE}); empty when it has no calls or the replay answers the same
     * object.
     */
    private static Optional<Object> ownCopy(Object value) {
        List<Call> calls = Chains.of(value).orElse(null);
        if (calls == null) return Optional.empty();
        Object copy = Chains.replay(calls).orElse(null);
        if (copy == null || copy == value) return Optional.empty();
        for (int i = 0; i < calls.size(); i++) {
            if (calls.get(i) instanceof Call.Opaque opaque) Chains.splice(copy, i, opaque);
        }
        return Optional.of(copy);
    }

    /**
     * {@code new Owner(…)} read as an {@code expected}: the first public constructor of a woven class the name refers
     * to whose arguments read and that runs, recorded as the chain's start; empty for none, or an anonymous class.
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
                Object value = constructor.newInstance(args.get());
                // Run here, not at a woven site: recorded by hand, with arguments of its own.
                Chains.built(value, constructor, args.get().clone());
                return Optional.of(value);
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

    /** Whether the plugin's build wove {@code method}: its body moved to {@code name$link}. */
    static boolean woven(Method method) {
        return !method.isBridge() && !method.isSynthetic() && !method.getName().contains("$")
                && WOVEN.get(method.getDeclaringClass()).contains(key(method.getName(), method.getParameterTypes()));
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
     * factory or link the plugin's build wove. Reading a bot runs nothing else, so its text cannot reach
     * {@code getClass()} or any JDK method through a chain.
     */
    private static boolean callable(Method method, MethodInvocation call) {
        return method.getName().equals(call.getName().getIdentifier()) && woven(method)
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

    private static String key(String name, Class<?>[] parameters) {
        return name + Arrays.toString(parameters);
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

    /** The first of {@code methods} whose arguments read and that runs on {@code receiver}; empty for none. */
    private Optional<Object> run(Object receiver, List<Executable> methods, MethodInvocation call, SourceNode node) {
        // An overload that read an argument only as a constant's name is taken last: Button.of(Pictures.OK) is
        // of(ImageTemplate), the picture the bot declares, not of(Caption) holding the name alone (2026-12-12).
        Optional<Object> byName = Optional.empty();
        for (Executable each : methods) {
            Method method = (Method) each;
            try {
                Optional<Object[]> args = arguments(method, call.arguments(), node);
                if (args.isEmpty()) continue;
                boolean named = Arrays.stream(args.get()).anyMatch(ChainReader::namedOnly);
                if (named && byName.isPresent()) continue;
                Object result = method.invoke(receiver, args.get());
                if (result != null && named) {
                    byName = Optional.of(result);
                    continue;
                }
                if (result != null) return Optional.of(result);
            } catch (InvocationTargetException | IllegalAccessException | RuntimeException | LinkageError e) {
                // The plugin's code refused these arguments, used a stand-in, or one could not be made (a $named
                // factory that threw, an element the array cannot hold): the next overload is tried.
            }
        }
        return byName;
    }

    /** Whether {@code arg} is a constant's name alone, a {@code $named} reference, and no value the bot declares. */
    private static boolean namedOnly(Object arg) {
        // A varargs argument is one array: any element of it read as a name alone counts.
        if (arg instanceof Object[] spread) return Arrays.stream(spread).anyMatch(ChainReader::namedOnly);
        return arg != null && Chains.of(arg)
                .filter(calls -> !calls.isEmpty() && calls.getFirst() instanceof Call.Invoked invoked
                        && invoked.method().getName().equals("$named"))
                .isPresent();
    }

    private Optional<Object[]> arguments(Executable method, List<?> written, SourceNode node) {
        Class<?>[] types = method.getParameterTypes();
        Type[] generic = method.getGenericParameterTypes();
        Object[] args = new Object[types.length];
        int fixed = method.isVarArgs() ? types.length - 1 : types.length;
        for (int i = 0; i < fixed; i++) {
            Type declared = generic.length == types.length ? generic[i] : types[i];
            Optional<Object> arg = argument(types[i], declared, node.child((Expression) written.get(i)));
            if (arg.isEmpty()) return Optional.empty();
            args[i] = arg.get();
        }
        if (method.isVarArgs()) {
            Class<?> element = types[fixed].getComponentType();
            Type each = generic.length == types.length && generic[fixed] instanceof GenericArrayType array
                    ? array.getGenericComponentType() : element;
            Object spread = Array.newInstance(element, written.size() - fixed);
            for (int i = fixed; i < written.size(); i++) {
                Optional<Object> arg = argument(element, each, node.child((Expression) written.get(i)));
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
    private Optional<Object> argument(Class<?> type, Type declared, SourceNode node) {
        Optional<Object> read = arguments.read(type, declared, node);
        if (read.isPresent() || !StandIns.can(type)) return read;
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
