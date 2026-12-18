// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.java.grammar.SourceNode;
import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.LambdaExpression;
import org.eclipse.jdt.core.dom.MethodInvocation;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The value a plugin's chain builds, {@code Do.press(x).serves(Goals.A).then(Bots.B)} run from its factory out by
 * invoking the plugin's own public methods ({@link Chains#link}): what the bot's code would build. What the bot wrote
 * is the {@code Expr}'s ({@link ExprReader}), which runs nothing; this is the grammar's reading of a value.
 *
 * <p>Each argument is read by the grammar first ({@link Arguments}: literals, managed constants, enums, a nested
 * chain, a bot's constant), then as a {@link StandIns stand-in} of its text. Of a name's overloads, the narrowest whose
 * every argument reads without a stand-in and that runs is taken, else the narrowest that runs with one. A call that
 * cannot be read or throws (it used a stand-in) leaves the whole chain unread: a value missing a call the bot wrote
 * would be written back without it.
 */
public final class ChainValue {

    /**
     * The grammar's reading of one argument as {@code type}, empty when it cannot; {@code declared} is the parameter's
     * generic type, so a {@code List<Inside>} reads each element as an {@code Inside}, links and all.
     */
    @FunctionalInterface
    public interface Arguments {
        Optional<Object> read(Class<?> type, Type declared, SourceNode node);
    }

    private final Arguments arguments;
    private final List<Class<?>> owners;

    /**
     * @param arguments how one argument is read
     * @param owners    classes a factory may be written on besides the type read and its enclosing classes: a
     *                  helper class of the plugin's ({@code Goals.linked()})
     */
    public ChainValue(Arguments arguments, List<Class<?>> owners) {
        this.arguments = arguments;
        this.owners = List.copyOf(owners);
    }

    /** {@code node}, a call chain, read as an {@code expected}; empty when one of its calls cannot be run. */
    public Optional<Object> read(Class<?> expected, SourceNode node) {
        List<MethodInvocation> links = new ArrayList<>();
        Expression head = Chains.unwrap(node.node());
        while (head instanceof MethodInvocation call) {
            links.addFirst(call);
            head = Chains.unwrap(call.getExpression());
        }
        Optional<Object> value;
        if (head instanceof ClassInstanceCreation created) {
            // new ImageTemplate("images/ore.png").at(…): the constructor starts the chain, every call is a link.
            List<Executable> constructors = Chains.constructors(expected, created, owners).stream()
                    .filter(constructor -> Chains.chainType(constructor.getDeclaringClass())).toList();
            value = run(null, constructors, created.arguments(), node);
        } else {
            if (links.isEmpty()) return Optional.empty();
            MethodInvocation first = links.removeFirst();
            List<Class<?>> factoryOwners = Chains.factoryOwners(expected, head, owners);
            // Else a bot's constant or field the chain starts from: Screens.HOME.tap.then(…). Its first link has to
            // run, as a factory has, or any unknown Owner.m(…) would read as a reference to Owner.
            value = factoryOwners.isEmpty()
                    ? arguments.read(expected, expected, node.child(first.getExpression()))
                            .flatMap(base -> link(base, first, node))
                    : run(null, callable(Chains.factories(factoryOwners, first)), first.arguments(), node);
        }
        for (MethodInvocation link : links) value = value.flatMap(at -> link(at, link, node));
        return value;
    }

    private Optional<Object> link(Object receiver, MethodInvocation call, SourceNode node) {
        return run(receiver, callable(Chains.links(receiver.getClass(), call)), call.arguments(), node);
    }

    /**
     * Those of {@code methods} that are a {@linkplain Chains#link chain's step}: reading a bot runs nothing else, so its
     * text cannot reach {@code getClass()} or any JDK method through a chain.
     */
    private static List<Executable> callable(List<Executable> methods) {
        return methods.stream().filter(each -> Chains.link((Method) each)).toList();
    }

    // ---- running one call ---------------------------------------------------------------------------------

    /**
     * The first of {@code methods} whose arguments read with no stand-in and that runs on {@code receiver}, else the
     * first that runs with stand-ins: {@code needs(Goals.X)} is a bot's goal before it is a stand-in condition.
     * Empty for none.
     */
    private Optional<Object> run(Object receiver, List<Executable> methods, List<?> written, SourceNode node) {
        for (boolean standIns : new boolean[] {false, true}) {
            for (Executable method : methods) {
                try {
                    Optional<Object[]> args = arguments(method, written, node, standIns);
                    if (args.isEmpty()) continue;
                    Object result = method instanceof Constructor<?> constructor ? constructor.newInstance(args.get())
                            : ((Method) method).invoke(receiver, args.get());
                    if (result != null) return Optional.of(result);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    // The plugin's code refused these arguments, used a stand-in, or one could not be made (an
                    // element the array cannot hold): the next overload is tried.
                }
            }
        }
        return Optional.empty();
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

    /** One argument: by the grammar, else a stand-in of its text; {@code declared} is the parameter's generic type. */
    private Optional<Object> argument(Class<?> type, Type declared, SourceNode node, boolean standIns) {
        Optional<Object> read = arguments.read(type, declared, node);
        if (read.isPresent() || !standIns) return read;
        return Chains.unwrap(node.node()) instanceof LambdaExpression lambda && StandIns.can(type)
                ? Optional.of(StandIns.answering(type, node.source(), answer(type, declared, lambda, node)))
                : StandIns.of(type, node);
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
}
