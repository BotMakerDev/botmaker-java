// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.chains;

import com.botmaker.bot.chains.Call;
import com.botmaker.bot.chains.Chains;
import com.botmaker.java.grammar.SourceNode;
import com.botmaker.java.grammar.ValueGrammar;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.MethodInvocation;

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
 * What the editor shows of a woven chain: one slot per call the bot wrote, named by its method, and the links a value
 * may take next, its "+ add" (spec {@code 2026-12-11-recorded-chains-design.md} § 6).
 */
public final class ChainSlots {

    private ChainSlots() {}

    /**
     * One call of a chain as the bot wrote it.
     *
     * @param name      the method's name
     * @param method    the method it ran; empty for an opaque call, a closed slot shown as {@code written}
     * @param arguments each argument as written, typed by the method's parameter (a varargs element by its
     *                  component); empty for a closed slot
     * @param text      the call as written without its receiver, {@code check(Facts::x)}: what a closed slot shows and
     *                  keeps
     */
    public record Slot(String name, Optional<Method> method, List<ValueGrammar.Part> arguments, String text) {

        public Slot {
            arguments = List.copyOf(arguments);
        }

        /** Whether the slot is closed: the call did not run, so only its text can be shown and kept. */
        public boolean closed() {
            return method.isEmpty();
        }

        /** What its method does, as {@link Chains.Says} words it; empty for a closed slot or a link that does not. */
        public Optional<String> says() {
            return method.flatMap(ChainSlots::says);
        }
    }

    /**
     * A link a value may take next.
     *
     * @param method the woven method
     * @param label  its name and parameter types, an overload told from its siblings: {@code needs(Mark…)}
     */
    public record Link(Method method, String label) {

        public String name() {
            return method.getName();
        }

        /** What it does, as {@link Chains.Says} words it; empty when the link does not, and the javadoc's turn comes. */
        public Optional<String> says() {
            return ChainSlots.says(method);
        }
    }

    private static Optional<String> says(Method method) {
        return Optional.ofNullable(method.getAnnotation(Chains.Says.class))
                .map(Chains.Says::value)
                .map(String::strip)
                .filter(words -> !words.isEmpty());
    }

    /**
     * The slots of {@code node}, a chain {@code value} was read from: its last calls paired, in order, with the
     * invocations written (a chain started on a bot's constant records that constant first, which the bot did not
     * write as a call). Empty when {@code node} is no call chain or its calls do not match the value's.
     */
    public static Optional<List<Slot>> of(Object value, SourceNode node) {
        List<Call> calls = Chains.of(value).orElse(null);
        if (calls == null || node == null || !(ChainReader.unwrap(node.node()) instanceof MethodInvocation outer)) {
            return Optional.empty();
        }
        List<MethodInvocation> written = new ArrayList<>();
        for (Expression at = outer; ChainReader.unwrap(at) instanceof MethodInvocation call; at = call.getExpression()) {
            written.addFirst(call);
        }
        if (calls.size() < written.size()) return Optional.empty();
        List<Call> recorded = calls.subList(calls.size() - written.size(), calls.size());
        List<Slot> slots = new ArrayList<>(written.size());
        for (int i = 0; i < written.size(); i++) {
            MethodInvocation call = written.get(i);
            String name = call.getName().getIdentifier();
            String text = ChainReader.opaqueSource(call, node);
            Slot slot = switch (recorded.get(i)) {
                case Call.Invoked invoked when invoked.method().getName().equals(name)
                        && ChainReader.fits(invoked.method(), call) ->
                        new Slot(name, Optional.of(invoked.method()), arguments(invoked.method(), call, node), text);
                case Call.Opaque opaque when opaque.name().equals(name) ->
                        new Slot(name, Optional.empty(), List.of(), opaque.source());
                default -> null;
            };
            if (slot == null) return Optional.empty();
            slots.add(slot);
        }
        return Optional.of(List.copyOf(slots));
    }

    private static List<ValueGrammar.Part> arguments(Method method, MethodInvocation call, SourceNode node) {
        Type[] types = method.getGenericParameterTypes();
        if (types.length != method.getParameterCount()) types = method.getParameterTypes();
        int fixed = method.isVarArgs() ? types.length - 1 : types.length;
        List<ValueGrammar.Part> parts = new ArrayList<>();
        List<?> written = call.arguments();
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
     * The links a value of {@code type} may take: its public woven methods on a value, one per overload, by name then
     * label; none for a type the plugin's build did not weave. A sealed type's links are its kinds': pass the value's
     * own class ({@code Button}, not {@code Input}).
     */
    public static List<Link> links(Class<?> type) {
        if (!ChainReader.chainType(type)) return List.of();
        List<Link> links = new ArrayList<>();
        for (Method method : ChainReader.publicMethods(type)) {
            if (Modifier.isStatic(method.getModifiers()) || !ChainReader.woven(method)) continue;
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
