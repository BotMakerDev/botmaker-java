// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar;

import com.botmaker.bot.chains.Chains;
import com.botmaker.java.grammar.chains.ChainReader;
import com.botmaker.plugin.api.value.ComponentType;
import com.botmaker.plugin.api.value.PluginType;
import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.FieldAccess;
import org.eclipse.jdt.core.dom.LambdaExpression;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.ParenthesizedExpression;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.TypeLiteral;

import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The read half of {@link ValueGrammar}, over a parsed expression rather than its text.
 *
 * <p>It switches on the node:
 *
 * <ul>
 *   <li>a literal, through {@link JdkLiterals};</li>
 *   <li>{@code new Owner(…)}, through a declared constructor;</li>
 *   <li>{@code Owner.m(…)}, through a declared static factory or a host container;</li>
 *   <li>{@code x.m(…)}, through a declared instance factory, where {@code x} is read as part 0. Chains compose
 *       because reading recurses;</li>
 *   <li>a woven type's chain, {@code factory(…).link(…)} or {@code new Owner(…).link(…)}, by its own methods
 *       ({@link ChainReader});</li>
 *   <li>{@code Owner.NAME}, as an enum constant or a {@code public static final} field of a class a plugin
 *       declares.</li>
 * </ul>
 *
 * <p>Anything else is unread. The grammar's rules hold: empty declines; one unread part empties the whole
 * reading; plugin code that throws declines that value.
 */
final class ExpressionReader {

    /** One way a declared value is written: the component, and the factory it is written with. */
    record Call(ComponentType<?> component, Factory factory) {}

    private final ValueGrammar grammar;
    private final List<Call> calls;
    private final List<Class<?>> enums;
    private final List<Class<?>> declared;
    private final BotNames bot;
    private final ChainReader chains;

    ExpressionReader(ValueGrammar grammar, List<Call> calls, List<Class<?>> enums, List<Class<?>> declared) {
        this(grammar, calls, enums, declared, BotNames.NONE);
    }

    private ExpressionReader(ValueGrammar grammar, List<Call> calls, List<Class<?>> enums, List<Class<?>> declared,
                             BotNames bot) {
        this.grammar = grammar;
        this.calls = List.copyOf(calls);
        this.enums = List.copyOf(enums);
        this.declared = List.copyOf(declared);
        this.bot = bot == null ? BotNames.NONE : bot;
        this.chains = new ChainReader(this::chainArgument, this.declared);
    }

    /** This reader, also reading the bot's own constants and managed class literals wherever they appear. */
    ExpressionReader with(BotNames names) {
        return names == null || names == bot ? this : new ExpressionReader(grammar, calls, enums, declared, names);
    }

    // ---- by form -------------------------------------------------------------------------------------------

    Optional<Object> read(Type type, SourceNode node) {
        if (type == null || node == null || node.node() == null) return Optional.empty();
        if (type instanceof Class<?> cls) return readDeclared(cls, node);
        Optional<ValueContainer<?>> container = ValueTypes.container(type);
        // A class the bot declares is BotRecords' to read; an unknown type is not read.
        if (container.isEmpty()) return Optional.empty();
        return parts(type, node).flatMap(parts -> {
            List<Object> values = new ArrayList<>(parts.size());
            for (ValueGrammar.Part part : parts) {
                Optional<Object> value = read(part.form(), part.written());
                if (value.isEmpty()) return Optional.empty();
                values.add(value.get());
            }
            return Optional.ofNullable(container.get().build(values));
        });
    }

    Optional<List<ValueGrammar.Part>> parts(Type type, SourceNode node) {
        Optional<ValueContainer<?>> container = ValueTypes.container(type);
        if (container.isEmpty() || node == null || node.node() == null) return Optional.empty();
        List<Expression> arguments = switch (unwrap(node.node())) {
            case MethodInvocation call when container.get().factory().matches(call, false) -> arguments(call);
            case ClassInstanceCreation creation when container.get().factory().matches(creation) ->
                    arguments(creation);
            case null, default -> null;
        };
        if (arguments == null) return Optional.empty();
        List<Type> types = container.get().partTypes(ValueTypes.arguments(type), arguments.size());
        if (types.size() != arguments.size()) return Optional.empty();
        List<ValueGrammar.Part> parts = new ArrayList<>(arguments.size());
        for (int i = 0; i < arguments.size(); i++) {
            parts.add(new ValueGrammar.Part(types.get(i), node.child(arguments.get(i))));
        }
        return Optional.of(List.copyOf(parts));
    }

    /** A value whose type is a class: a JDK literal, or one a plugin declares or a component builds. */
    private Optional<Object> readDeclared(Class<?> cls, SourceNode node) {
        if (JdkLiterals.handles(cls)) return jdk(cls, node);
        PluginType<?> type = grammar.declaration(cls);
        // An interface no call builds itself is read by the calls that build its kinds: a Goal as Goal.of or Goal.done.
        if (type == null && grammar.canonical(cls) == null) {
            if (ChainReader.chainType(cls)) return value(node, cls, true).or(() -> chained(cls, node));
            return builtAsKind(cls) ? value(node, cls, true) : Optional.empty();
        }
        Optional<Object> read = value(node, cls, true);
        // A declared type nothing writes, such as an interface no call here constructs, crosses as written.
        if (read.isPresent() || type == null || cls.isEnum() || grammar.canonical(cls) != null) return read;
        return Optional.of(node.source());
    }

    /** One part of a call, read as the class its declaration gives it. */
    private Optional<Object> readPart(Class<?> type, SourceNode node) {
        if (type == null || isHostContainer(type)) return readAny(node);
        if (type == Supplier.class) {
            Optional<Object> lazy = lazily(node);
            if (lazy.isPresent()) return lazy;
        }
        if (JdkLiterals.handles(type)) return jdk(type, node);
        Optional<Object> read = value(node, type, true);
        if (read.isPresent() || type.isEnum() || grammar.canonical(type) != null) return read;
        // The plugin said this part is a type nothing here writes — a flow's Collect::body — so it crosses
        // as it is written.
        return Optional.of(node.source());
    }

    /**
     * A {@code Supplier} part written {@code () -> Screens.ARENA.fight}: a supplier answering what its body reads as,
     * by spelling (2026-11-06); empty for any other lambda, or a body that reads as nothing, which then crosses as it
     * is written.
     */
    private Optional<Object> lazily(SourceNode node) {
        if (!(unwrap(node.node()) instanceof LambdaExpression lambda) || !lambda.parameters().isEmpty()
                || !(lambda.getBody() instanceof Expression body)) {
            return Optional.empty();
        }
        return readAny(node.child(body)).map(Lazily::new);
    }

    /** What a {@code () -> …} part reads as: it answers the value its body names, and equals another answering it. */
    record Lazily(Object value) implements Supplier<Object> {
        @Override
        public Object get() {
            return value;
        }
    }

    /**
     * A JDK literal, or one of the bot's constants holding one: the writer spells any value a constant holds as
     * that constant, a {@code String} included, so reading has to accept what it wrote.
     */
    private Optional<Object> jdk(Class<?> type, SourceNode node) {
        Expression written = unwrap(node.node());
        return JdkLiterals.read(type, written).or(() -> written instanceof QualifiedName name
                ? bot.named(name).filter(value -> boxed(type).isInstance(value)) : Optional.empty());
    }

    // ---- by spelling ---------------------------------------------------------------------------------------

    /** The value {@code node} writes, typed by its own spelling. */
    Optional<Object> readAny(SourceNode node) {
        return node == null || node.node() == null ? Optional.empty() : value(node, null, false);
    }

    /**
     * The value {@code node} writes, when it is an {@code expected} (any class when {@code null}). A bare
     * factory or constant name, which a static import writes, is accepted only when {@code bare} and only for
     * the exact class expected: {@code of(…)} alone is every factory at once.
     */
    private Optional<Object> value(SourceNode node, Class<?> expected, boolean bare) {
        Expression expression = unwrap(node.node());
        Optional<Object> read = switch (expression) {
            case ClassInstanceCreation creation -> construct(node.child(creation), expected);
            case MethodInvocation call -> invoke(node.child(call), expected, bare);
            case QualifiedName qualified -> constant(qualified.getQualifier(),
                    qualified.getName().getIdentifier(), expected).or(() -> bot.named(qualified));
            // A managed enum's class literal stands for the plugin's value of it, which no Class<?> part could
            // hold: it is handed to the declaration's own build as that value (the SDK's Activities.Collect.class).
            case TypeLiteral literal -> bot.type(literal);
            case FieldAccess access when access.getExpression() instanceof Name owner ->
                    constant(owner, access.getName().getIdentifier(), expected);
            case SimpleName simple when bare && expected != null && expected.isEnum() ->
                    enumConstant(expected, simple.getIdentifier());
            default -> expected != null && JdkLiterals.handles(expected)
                    ? JdkLiterals.read(expected, expression)
                    : JdkLiterals.readAny(expression);
        };
        // A Class<?> part a class literal fills holds the plugin's value of that enum, which no Class is.
        boolean literal = expression instanceof TypeLiteral && expected == Class.class;
        return read.filter(value -> expected == null || literal || boxed(expected).isInstance(value));
    }

    private Optional<Object> construct(SourceNode node, Class<?> expected) {
        ClassInstanceCreation creation = (ClassInstanceCreation) node.node();
        // A woven type's constructor starts its chain: read by the chain reader, the value holds the call.
        if (expected != null && ChainReader.chainType(expected)) {
            Optional<Object> chain = chains.read(expected, node);
            if (chain.isPresent()) return chain;
        }
        for (ValueContainer<?> container : grammar.containers()) {
            if ((expected == null || expected.isAssignableFrom(container.type()))
                    && container.factory().matches(creation)) {
                return containerValue(container, arguments(creation), node);
            }
        }
        for (Call call : calls) {
            if (!assignable(expected, call) || !call.factory().matches(creation)) continue;
            Optional<Object> built = build(call, List.of(), arguments(creation), node);
            if (built.isPresent()) return built;
        }
        return Optional.empty();
    }

    private Optional<Object> invoke(SourceNode node, Class<?> expected, boolean bare) {
        MethodInvocation invocation = (MethodInvocation) node.node();
        for (ValueContainer<?> container : grammar.containers()) {
            if ((expected == null || expected.isAssignableFrom(container.type()))
                    && container.factory().matches(invocation, false)) {
                return containerValue(container, arguments(invocation), node);
            }
        }
        // A woven type is read by its own methods (spec 2026-12-11-recorded-chains-design.md § 3), before any
        // declared call: the value holds its calls, and the writer edits the bot's chain by them. A chain the reader
        // declines is still read by the type's declaration until the declarations go.
        if (expected != null && ChainReader.chainType(expected)) {
            Optional<Object> chain = chains.read(expected, node);
            if (chain.isPresent()) return chain;
        }
        // No type asked (a bot's constant, Pictures.X = new ImageTemplate(…).at(…)): the head says which woven type
        // the chain is, and its links run on it as when that type is asked (2026-12-12).
        if (expected == null) {
            Expression head = head(invocation);
            if (head != invocation) {
                Optional<Object> chain = value(node.child(head), null, false)
                        .map(Object::getClass)
                        .filter(ChainReader::chainType)
                        .flatMap(type -> chains.read(type, node));
                if (chain.isPresent()) return chain;
            }
        }
        for (Call call : calls) {
            if (call.factory().kind() != Factory.Kind.STATIC || !assignable(expected, call)) continue;
            boolean exact = expected != null && boxed(expected).equals(ValueGrammar.classOf(call.component()));
            if (!call.factory().matches(invocation, bare && exact)) continue;
            Optional<Object> built = build(call, List.of(), arguments(invocation), node);
            if (built.isPresent()) return built;
        }
        for (Call call : calls) {
            if (call.factory().kind() != Factory.Kind.RECEIVER || !assignable(expected, call)) continue;
            if (!call.factory().matches(invocation, false)) continue;
            Optional<Object> receiver = value(node.child(invocation.getExpression()), call.factory().owner(), false);
            if (receiver.isEmpty()) continue;
            Optional<Object> built = build(call, List.of(receiver.get()), arguments(invocation), node);
            if (built.isPresent()) return built;
        }
        return Optional.empty();
    }

    /**
     * Where {@code call}'s chain starts: the creation or value its links are called on, or the factory call written on
     * a class ({@code Button.of(…)}) or bare; {@code call} itself when it is that factory.
     */
    private static Expression head(MethodInvocation call) {
        Expression at = call;
        while (at instanceof MethodInvocation link && link.getExpression() != null
                && !(unwrap(link.getExpression()) instanceof Name)) {
            at = unwrap(link.getExpression());
        }
        return at;
    }

    /**
     * One argument of a woven method: what the grammar reads, else a chain or a bot's constant of a woven type. The
     * chain reader stands in for what is left.
     */
    private Optional<Object> chainArgument(Class<?> type, Type declared, SourceNode node) {
        // A container parameter (List<Inside>) reads its parts as their own type, so a part's links read too.
        if (declared != null && !(declared instanceof Class<?>) && ValueTypes.container(declared).isPresent()) {
            Optional<Object> parts = read(declared, node);
            if (parts.isPresent()) return parts;
        }
        Optional<Object> read = JdkLiterals.handles(type) ? jdk(type, node) : value(node, type, true);
        return read.filter(value -> boxed(type).isInstance(value)).or(() -> chained(type, node));
    }

    /**
     * {@code node} as a woven {@code type} that nothing else read: a name the bot declares ({@code Goals.GOOGLE_LINKED},
     * a screen's {@code linkGoogle} field) as the type's {@code $named} reference, which is written back as that name.
     * A call chain is {@link #invoke}'s.
     */
    private Optional<Object> chained(Class<?> type, SourceNode node) {
        if (!ChainReader.chainType(type)) return Optional.empty();
        return switch (unwrap(node.node())) {
            case Name ignored when Chains.woven(type) -> Optional.of(Chains.named(type, node.source()));
            case FieldAccess ignored when Chains.woven(type) -> Optional.of(Chains.named(type, node.source()));
            case null, default -> Optional.empty();
        };
    }

    /** A container's parts are read by their own spelling: the untyped counterpart of {@link #parts}. */
    private Optional<Object> containerValue(ValueContainer<?> container, List<Expression> arguments, SourceNode node) {
        List<Object> parts = new ArrayList<>(arguments.size());
        for (Expression argument : arguments) {
            Optional<Object> part = readAny(node.child(argument));
            if (part.isEmpty()) return Optional.empty();
            parts.add(part.get());
        }
        return Optional.ofNullable(container.build(parts));
    }

    /** {@code component.build(read parts)}, all or nothing, with the plugin's code contained. */
    private Optional<Object> build(Call call, List<Object> leading, List<Expression> arguments, SourceNode node) {
        List<Class<?>> types = ValueGrammar.componentTypesOf(call.component());
        int count = leading.size() + arguments.size();
        List<Object> parts = new ArrayList<>(leading);
        for (int i = 0; i < arguments.size(); i++) {
            int index = leading.size() + i;
            Optional<Object> part = readPart(ValueGrammar.partType(types, index, count), node.child(arguments.get(i)));
            if (part.isEmpty()) return Optional.empty();
            parts.add(part.get());
        }
        try {
            return Optional.ofNullable(call.component().build(List.copyOf(parts)));
        } catch (RuntimeException | LinkageError e) {
            return Optional.empty();
        }
    }

    /** {@code Owner.NAME}: an enum constant, or a public static final field of a declared class. */
    private Optional<Object> constant(Name owner, String name, Class<?> expected) {
        if (expected != null && expected.isEnum() && Factory.names(owner, expected)) {
            Optional<Object> constant = enumConstant(expected, name);
            if (constant.isPresent()) return constant;
        }
        for (Class<?> type : enums) {
            if (!Factory.names(owner, type)) continue;
            Optional<Object> constant = enumConstant(type, name);
            if (constant.isPresent()) return constant;
        }
        for (Class<?> type : declared) {
            if (type.isEnum() || !Factory.names(owner, type)) continue;
            try {
                Field field = type.getField(name);
                int modifiers = field.getModifiers();
                if (!Modifier.isStatic(modifiers) || !Modifier.isFinal(modifiers)
                        || !field.getDeclaringClass().equals(type)) continue;
                if (expected != null && !boxed(expected).isAssignableFrom(boxed(field.getType()))) continue;
                return Optional.ofNullable(field.get(null));
            } catch (NoSuchFieldException | IllegalAccessException | RuntimeException | LinkageError e) {
                // Not a constant this class declares, or its initialiser threw: declined.
            }
        }
        return Optional.empty();
    }

    private static Optional<Object> enumConstant(Class<?> type, String name) {
        Object[] constants = type.getEnumConstants();
        if (constants == null) return Optional.empty();
        for (Object each : constants) if (((Enum<?>) each).name().equals(name)) return Optional.of(each);
        return Optional.empty();
    }

    // ---- plumbing --------------------------------------------------------------------------------------------

    /** Whether a value {@code call} builds can be an {@code expected}. */
    private static boolean assignable(Class<?> expected, Call call) {
        Class<?> built = ValueGrammar.classOf(call.component());
        return built != null && (expected == null || boxed(expected).isAssignableFrom(built));
    }

    /** Whether {@code type} is an interface or an abstract class some declared call builds a kind of. */
    private boolean builtAsKind(Class<?> type) {
        if (!type.isInterface() && !Modifier.isAbstract(type.getModifiers())) return false;
        for (Call call : calls) {
            Class<?> built = ValueGrammar.classOf(call.component());
            if (built != null && built != type && type.isAssignableFrom(built)) return true;
        }
        return false;
    }

    private boolean isHostContainer(Class<?> type) {
        for (ValueContainer<?> container : grammar.containers()) if (container.type() == type) return true;
        return false;
    }

    private static Expression unwrap(Expression expression) {
        Expression out = expression;
        while (out instanceof ParenthesizedExpression parenthesized) out = parenthesized.getExpression();
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<Expression> arguments(MethodInvocation call) {
        return (List<Expression>) call.arguments();
    }

    @SuppressWarnings("unchecked")
    private static List<Expression> arguments(ClassInstanceCreation creation) {
        return (List<Expression>) creation.arguments();
    }

    private static Class<?> boxed(Class<?> type) {
        return MethodType.methodType(type).wrap().returnType();
    }
}
