// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.java.grammar.SourceNode;
import com.botmaker.java.grammar.ValueGrammar;
import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.MethodInvocation;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.StringJoiner;

/**
 * What the editor shows of a chain: one slot per call the bot wrote, named by its method, and the links a value may
 * take next, its "+ add". The calls are the steps the host's expression read ({@code HostExpr}), paired with the
 * invocations as written.
 */
public final class ChainSlots {

    private ChainSlots() {}

    /**
     * One call of a chain as the bot wrote it.
     *
     * @param name      the method's name; a constructor's slot is named {@code new Owner} and is the chain's first
     * @param method    the method or constructor the step calls
     * @param arguments each argument as written, typed by the method's parameter (a varargs element by its component)
     * @param text      the call as written without its receiver, {@code check(Facts::x)}
     */
    public record Slot(String name, Executable method, List<ValueGrammar.Part> arguments, String text) {

        public Slot {
            arguments = List.copyOf(arguments);
        }
    }

    /**
     * A link a value may take next.
     *
     * @param method the link
     * @param label  its name and parameter types, an overload told from its siblings: {@code needs(Mark…)}
     */
    public record Link(Method method, String label) {

        public String name() {
            return method.getName();
        }
    }

    /**
     * The slots of {@code node}, a chain read as {@code steps}: its last calls paired, in order, with the invocations
     * written (a chain started on a bot's constant has that constant as its base, which the bot did not write as a
     * call). Empty when {@code node} is no call chain or its calls do not match the steps.
     */
    public static Optional<List<Slot>> of(List<Executable> steps, SourceNode node) {
        if (node == null || steps.isEmpty()) return Optional.empty();
        List<Expression> written = new ArrayList<>();
        Expression at = Chains.unwrap(node.node());
        for (; at instanceof MethodInvocation call; at = Chains.unwrap(call.getExpression())) written.addFirst(call);
        // A chain started by new Owner(…): the constructor is its first slot.
        if (at instanceof ClassInstanceCreation created) written.addFirst(created);
        if (written.size() != steps.size()) return Optional.empty();
        List<Slot> slots = new ArrayList<>(written.size());
        for (int i = 0; i < written.size(); i++) {
            Executable step = steps.get(i);
            Slot slot = switch (written.get(i)) {
                case ClassInstanceCreation created when step instanceof Constructor<?> constructor
                        && Chains.fits(constructor, created.arguments().size()) ->
                        new Slot("new " + constructor.getDeclaringClass().getSimpleName(), constructor,
                                arguments(constructor, created.arguments(), node), text(created, node));
                case MethodInvocation call when step instanceof Method method
                        && method.getName().equals(call.getName().getIdentifier())
                        && Chains.fits(method, call.arguments().size()) ->
                        new Slot(method.getName(), method, arguments(method, call.arguments(), node),
                                text(call, node));
                default -> null;
            };
            if (slot == null) return Optional.empty();
            slots.add(slot);
        }
        return Optional.of(List.copyOf(slots));
    }

    /** {@code created} as the bot wrote it. */
    private static String text(ClassInstanceCreation created, SourceNode node) {
        return node.text() == null ? created.toString()
                : node.text().substring(created.getStartPosition(), created.getStartPosition() + created.getLength());
    }

    /** {@code call} as written without its receiver: {@code check(Facts::x)}. */
    private static String text(MethodInvocation call, SourceNode node) {
        if (node.text() != null) {
            return node.text().substring(call.getName().getStartPosition(), call.getStartPosition() + call.getLength());
        }
        String whole = call.toString();
        String receiver = call.getExpression() == null ? "" : call.getExpression() + ".";
        return whole.startsWith(receiver) ? whole.substring(receiver.length()) : whole;
    }

    private static List<ValueGrammar.Part> arguments(Executable method, List<?> written, SourceNode node) {
        Type[] types = method.getGenericParameterTypes();
        if (types.length != method.getParameterCount()) types = method.getParameterTypes();
        int fixed = method.isVarArgs() ? types.length - 1 : types.length;
        List<ValueGrammar.Part> parts = new ArrayList<>();
        for (int i = 0; i < written.size(); i++) {
            Type form = i < fixed ? types[i] : component(types[fixed]);
            parts.add(new ValueGrammar.Part(form, node.child((Expression) written.get(i))));
        }
        return parts;
    }

    private static Type component(Type array) {
        return switch (array) {
            case GenericArrayType generic -> generic.getGenericComponentType();
            case Class<?> plain when plain.isArray() -> plain.getComponentType();
            default -> array;
        };
    }

    /**
     * The links a value of {@code type} may take: its public {@linkplain Chains#link links} on a value, one per
     * overload, by name then label; none for a type that is no chain. A sealed type's links are its kinds': pass the
     * value's own class ({@code Button}, not {@code Input}).
     */
    public static List<Link> links(Class<?> type) {
        if (!Chains.chainType(type)) return List.of();
        List<Link> links = new ArrayList<>();
        for (Method method : Chains.publicMethods(type)) {
            if (Modifier.isStatic(method.getModifiers()) || !Chains.link(method)) continue;
            links.add(new Link(method, label(method)));
        }
        links.sort(Comparator.comparing(Link::name).thenComparing(Link::label));
        return List.copyOf(links);
    }

    private static String label(Method method) {
        StringJoiner parameters = new StringJoiner(", ", method.getName() + "(", ")");
        Class<?>[] types = method.getParameterTypes();
        for (int i = 0; i < types.length; i++) {
            boolean spread = method.isVarArgs() && i == types.length - 1;
            parameters.add(spread ? types[i].getComponentType().getSimpleName() + "…" : types[i].getSimpleName());
        }
        return parameters.toString();
    }
}
