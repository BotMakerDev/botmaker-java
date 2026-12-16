// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.plugin.api.value.Expr;
import com.botmaker.plugin.api.value.Ref;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.Name;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The host's {@link Expr} (spec {@code 2026-12-13-plugin-expressions-design.md} § 5.3): a value as the bot wrote it,
 * one of the sealed {@link Part parts}. Immutable: every edit answers a new one, sharing what it did not change, so an
 * argument read off the bot keeps the tree it was read from and is written back as it was.
 *
 * <p>A part the bot wrote ({@link Constant}, {@link Parameter}, {@link MethodRef}, {@link Kept}) holds its node and a
 * reading of its value, made when first asked; a {@link Chain} is evaluated by invoking its steps, in the plugin's own
 * class loader, when {@link #value()} is asked.
 */
public final class HostExpr<T> implements Expr<T> {

    /** What an expression is. */
    public sealed interface Part permits Chain, Constant, Parameter, MethodRef, Plain, Kept, Supplied {}

    /** {@code () -> body}: a supplier a plugin built ({@code Expr.supplier}), its body an expression of its own. */
    public record Supplied(HostExpr<?> body) implements Part {}

    /**
     * Calls one after another. {@code base} is what the first step is made on when it is no factory
     * ({@code Screens.HOME.tap.then(…)}), else {@code null} and the first step is a static factory or a constructor.
     */
    public record Chain(HostExpr<?> base, List<Step> steps) implements Part {
        public Chain {
            steps = List.copyOf(steps);
        }
    }

    /** One call: its method or constructor and its arguments as written, a varargs method's elements one by one. */
    public record Step(Executable method, List<HostExpr<?>> args) {
        public Step {
            args = List.copyOf(args);
        }
    }

    /**
     * One of the bot's constants: {@code Pictures.OK}, with the imports it needs written in another file (none when
     * read where it was written).
     */
    public record Constant(String label, Expression node, List<Name> imports) implements Part {
        public Constant {
            imports = List.copyOf(imports);
        }

        public Constant(String label, Expression node) {
            this(label, node, List.of());
        }
    }

    /**
     * One of the bot's parameters or facts: {@code Farm::name}, labelled {@code Farm › name}, with the imports it
     * needs written in another file.
     */
    public record Parameter(String label, Expression node, List<Name> imports) implements Part {
        public Parameter {
            imports = List.copyOf(imports);
        }

        public Parameter(String label, Expression node) {
            this(label, node, List.of());
        }
    }

    /**
     * A method reference that is no parameter: {@code Puzzles::solve}, with the imports it needs written in another
     * file (none when read where it was written).
     */
    public record MethodRef(String label, Expression node, List<Name> imports) implements Part {
        public MethodRef {
            imports = List.copyOf(imports);
        }

        public MethodRef(String label, Expression node) {
            this(label, node, List.of());
        }
    }

    /** A value the grammar reads and writes: a literal, an enum constant, a declared value. */
    public record Plain(Object value) implements Part {}

    /**
     * What the host keeps as written and never builds: {@code base * 2}, a lambda. {@code body} is what a
     * {@code () -> body} given as a {@code Supplier} answers, for {@link #all} to look through; null for any other.
     */
    public record Kept(String label, Expression node, HostExpr<?> body) implements Part {
        public Kept(String label, Expression node) {
            this(label, node, null);
        }
    }

    private final Class<T> type;
    private final Part part;
    private final Supplier<Optional<Object>> reading;
    private volatile Optional<Object> read;
    private volatile Ran ran;

    /**
     * What a chain's calls made when first asked, or why they could not. Kept, as the chain never changes:
     * {@link #is} asks the value of every part {@link #all} looks through.
     */
    private record Ran(Object value, Unreadable failed) {

        static Ran of(Chain chain) {
            try {
                return new Ran(run(chain), null);
            } catch (Unreadable failed) {
                return new Ran(null, failed);
            }
        }
    }

    private HostExpr(Class<T> type, Part part, Supplier<Optional<Object>> reading) {
        this.type = Objects.requireNonNull(type, "type");
        this.part = Objects.requireNonNull(part, "part");
        this.reading = reading;
    }

    /** A plain value of {@code type}. */
    public static <T> HostExpr<T> plain(Class<T> type, Object value) {
        return new HostExpr<>(type, new Plain(value), null);
    }

    /**
     * A part the bot wrote, {@code reading} its value when first asked (empty when it has none here: a parameter's
     * value is the run's).
     */
    public static <T> HostExpr<T> written(Class<T> type, Part part, Supplier<Optional<Object>> reading) {
        if (part instanceof Plain || part instanceof Chain)
            throw new IllegalArgumentException("A plain value or a chain is no written part: " + part);
        return new HostExpr<>(type, part, reading);
    }

    /** A chain of {@code type}. */
    public static <T> HostExpr<T> chain(Class<T> type, HostExpr<?> base, List<Step> steps) {
        return new HostExpr<>(type, new Chain(base, steps), null);
    }

    /** A call of a static factory or a constructor, its arguments already checked: what {@code Expr.call} builds. */
    @SuppressWarnings("unchecked")
    public static <T> HostExpr<T> call(Executable factory, List<? extends Expr<?>> args) {
        Class<T> type = (Class<T>) (factory instanceof Method method ? method.getReturnType()
                : factory.getDeclaringClass());
        return chain(type, null, List.of(new Step(factory, adopt(args))));
    }

    /** {@code () -> body}: what {@code Expr.supplier} builds. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> HostExpr<Supplier<T>> supplied(Expr<? extends T> body) {
        return new HostExpr<>((Class<Supplier<T>>) (Class) Supplier.class, new Supplied(adopt(body)), null);
    }

    /** {@code List.of(E...)}, what {@link #list} calls. */
    private static final Method LIST_OF = listOf();

    private static Method listOf() {
        try {
            return List.class.getMethod("of", Object[].class);
        } catch (NoSuchMethodException absent) {
            throw new IllegalStateException(absent);
        }
    }

    /** A list of {@code elements}, written {@code List.of(a, b)}: what {@code Expr.list} builds. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <E> HostExpr<List<E>> list(List<? extends Expr<?>> elements) {
        return (HostExpr<List<E>>) (HostExpr) chain(List.class, null,
                List.of(new Step(LIST_OF, adopt(elements))));
    }

    /** {@code expr} as the host's own: a plugin's {@code Expr} that is not, by its value. */
    public static HostExpr<?> adopt(Expr<?> expr) {
        if (expr instanceof HostExpr<?> host) return host;
        return plain(expr.type(), expr.value());
    }

    private static List<HostExpr<?>> adopt(List<? extends Expr<?>> args) {
        List<HostExpr<?>> out = new ArrayList<>(args.size());
        for (Expr<?> arg : args) out.add(adopt(arg));
        return out;
    }

    public Part part() {
        return part;
    }

    /** This chain's steps, a factory first when it has no base; none when it is no chain. */
    public List<Step> steps() {
        return part instanceof Chain chain ? chain.steps() : List.of();
    }

    // ---- reading ------------------------------------------------------------------------------------------

    @Override
    public Class<T> type() {
        return type;
    }

    @Override
    public Optional<String> label() {
        return switch (part) {
            case Constant constant -> Optional.of(constant.label());
            case Parameter parameter -> Optional.of(parameter.label());
            case MethodRef reference -> Optional.of(reference.label());
            case Kept kept -> Optional.of(kept.label());
            case Supplied supplied -> supplied.body().label().map(body -> "() -> " + body);
            case Plain ignored -> Optional.empty();
            case Chain ignored -> Optional.empty();
        };
    }

    @Override
    public boolean kept() {
        return part instanceof Kept;
    }

    @Override
    public boolean parameter() {
        return part instanceof Parameter;
    }

    /** A list's elements: a chain of one static {@code of} of {@code List} or {@code Set}, {@code List.of(a, b)}. */
    @Override
    public List<Expr<?>> elements() {
        if (!(part instanceof Chain chain) || chain.base() != null || chain.steps().size() != 1) return List.of();
        Executable factory = chain.steps().getFirst().method();
        Class<?> owner = factory.getDeclaringClass();
        if (!(factory instanceof Method) || !Modifier.isStatic(factory.getModifiers()) || !factory.getName().equals("of")
                || owner != List.class && owner != Set.class) return List.of();
        return List.copyOf(chain.steps().getFirst().args());
    }

    /** Every part of {@code kind}: this one, else each call's base and arguments and a supplier's body, looked through. */
    @Override
    public <A> List<Expr<A>> all(Class<A> kind) {
        if (is(kind)) return List.of(as(kind));
        List<Expr<A>> found = new ArrayList<>();
        switch (part) {
            case Chain chain -> {
                if (chain.base() != null) found.addAll(chain.base().all(kind));
                for (Step step : chain.steps()) for (HostExpr<?> arg : step.args()) found.addAll(arg.all(kind));
            }
            case Supplied supplied -> found.addAll(supplied.body().all(kind));
            case Kept kept when kept.body() != null -> found.addAll(kept.body().all(kind));
            default -> {}
        }
        return List.copyOf(found);
    }

    @Override
    @SuppressWarnings("unchecked")
    public T value() {
        return (T) evaluate();
    }

    private Object evaluate() {
        return switch (part) {
            case Plain plain -> plain.value();
            case Chain chain -> {
                Ran known = ran;
                if (known == null) {
                    known = Ran.of(chain);
                    ran = known;
                }
                if (known.failed() != null) throw known.failed();
                yield known.value();
            }
            // Asked lazily, as the bot's own supplier is: a field declared after the one naming it.
            case Supplied supplied -> (Supplier<Object>) supplied.body()::evaluate;
            default -> {
                Optional<Object> known = read;
                if (known == null) {
                    known = reading == null ? Optional.empty() : reading.get();
                    read = known;
                }
                yield known.orElseThrow(() -> new Unreadable(label().orElse("This part") + " has no value here",
                        null));
            }
        };
    }

    private static Object run(Chain chain) {
        Object at = chain.base() == null ? null : chain.base().evaluate();
        for (Step step : chain.steps()) {
            Executable method = step.method();
            Object[] values = values(step);
            try {
                at = method instanceof Constructor<?> constructor ? constructor.newInstance(values)
                        : ((Method) method).invoke(at, values);
            } catch (InvocationTargetException thrown) {
                throw new Unreadable(name(method) + " threw " + thrown.getCause(), thrown.getCause());
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failed) {
                if (failed instanceof Unreadable unreadable) throw unreadable;
                throw new Unreadable(name(method) + " could not run: " + failed, failed);
            }
        }
        return at;
    }

    /** A step's arguments as its method takes them: a varargs method's elements gathered into one array. */
    private static Object[] values(Step step) {
        Executable method = step.method();
        Class<?>[] parameters = method.getParameterTypes();
        List<HostExpr<?>> args = step.args();
        if (!method.isVarArgs()) return args.stream().map(HostExpr::evaluate).toArray();
        int fixed = parameters.length - 1;
        Object[] out = new Object[parameters.length];
        for (int i = 0; i < fixed; i++) out[i] = args.get(i).evaluate();
        if (args.size() == parameters.length && parameters[fixed].isAssignableFrom(args.get(fixed).type())) {
            out[fixed] = args.get(fixed).evaluate();
            return out;
        }
        Object spread = Array.newInstance(parameters[fixed].getComponentType(), args.size() - fixed);
        for (int i = fixed; i < args.size(); i++) Array.set(spread, i - fixed, args.get(i).evaluate());
        out[fixed] = spread;
        return out;
    }

    private static String name(Executable method) {
        return method.getDeclaringClass().getSimpleName() + "." + (method instanceof Constructor<?> ? "new"
                : method.getName());
    }

    // ---- editing --------------------------------------------------------------------------------------------

    @Override
    public boolean has(Ref call) {
        return stepOf(call).isPresent();
    }

    @Override
    public List<Expr<?>> args(Ref call) {
        return stepOf(call).<List<Expr<?>>>map(step -> List.copyOf(step.args())).orElse(List.of());
    }

    @Override
    public List<Expr<?>> allArgs(Ref call) {
        Optional<Step> first = stepOf(call);
        if (first.isEmpty()) return List.of();
        // A factory or a constructor is called once, where the chain starts: no later step is the same executable.
        return steps().stream().filter(step -> same(step.method(), first.get().method()))
                .<Expr<?>>flatMap(step -> step.args().stream()).toList();
    }

    @Override
    public Optional<Ref> last(List<? extends Ref> calls) {
        for (Step step : steps().reversed()) {
            for (Ref call : calls) {
                if (stepOf(call).filter(first -> same(first.method(), step.method())).isPresent()) {
                    return Optional.of(call);
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public Expr<T> add(Ref call, List<? extends Expr<?>> args) {
        Method target = Ref.step(call, type);
        Ref.check(target, args);
        List<Step> steps = new ArrayList<>(steps());
        steps.add(new Step(target, adopt(args)));
        return withSteps(steps);
    }

    @Override
    public Expr<T> set(Ref call, List<? extends Expr<?>> args) {
        Method target = Ref.step(call, type);
        Ref.check(target, args);
        if (steps().stream().noneMatch(step -> same(step.method(), target))) return add(call, args);
        // The first such call, the one args reads; a second the bot wrote stays as it is.
        List<Step> steps = new ArrayList<>(steps());
        for (int i = 0; i < steps.size(); i++) {
            if (!same(steps.get(i).method(), target)) continue;
            steps.set(i, new Step(steps.get(i).method(), adopt(args)));
            break;
        }
        return withSteps(steps);
    }

    @Override
    public Expr<T> remove(Ref call) {
        Method target = Ref.step(call, type);
        if (steps().stream().noneMatch(step -> same(step.method(), target))) return this;
        return withSteps(steps().stream().filter(step -> !same(step.method(), target)).toList());
    }

    @Override
    public Expr<T> made(Ref factory, List<? extends Expr<?>> args) {
        Executable target = Ref.callable(factory);
        boolean builds = target instanceof Constructor<?> made ? type.isAssignableFrom(made.getDeclaringClass())
                : Modifier.isStatic(target.getModifiers()) && type.isAssignableFrom(((Method) target).getReturnType());
        if (!builds) {
            throw new IllegalArgumentException(name(target) + " is no factory of a " + type.getSimpleName()
                    + ": a factory is a public static method or a constructor answering one");
        }
        Ref.check(target, args);
        if (!(part instanceof Chain chain) || chain.base() != null || chain.steps().isEmpty()) {
            throw new IllegalArgumentException("This " + type.getSimpleName() + " starts with no factory ("
                    + this + "): only a value the bot builds by a factory is made by another");
        }
        List<Step> steps = new ArrayList<>(chain.steps());
        Class<?> made = target instanceof Method method ? method.getReturnType() : target.getDeclaringClass();
        // Another kind (Button.of → TextField.of): the expression is one, and each step is the made kind's own method
        // of that name and parameters.
        Executable was = steps.getFirst().method();
        Class<?> before = was instanceof Method method ? method.getReturnType() : was.getDeclaringClass();
        Class<?> kind = before == made ? type : made;
        for (int i = 1; i < steps.size(); i++) {
            Executable step = steps.get(i).method();
            if (step.getDeclaringClass().isAssignableFrom(made)) continue;
            Method own = ownStep(made, step);
            if (own == null) {
                throw new IllegalArgumentException(name(target) + " answers a " + made.getSimpleName() + ", which "
                        + name(step) + " is no step of");
            }
            steps.set(i, new Step(own, steps.get(i).args()));
        }
        steps.set(0, new Step(target, adopt(args)));
        @SuppressWarnings("unchecked")
        Class<T> now = (Class<T>) kind;
        return chain(now, null, steps);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <R> Expr<R> then(Ref call, List<? extends Expr<?>> args) {
        Method target = Ref.then(call, type);
        Ref.check(target, args);
        List<Step> steps = new ArrayList<>(steps());
        steps.add(new Step(target, adopt(args)));
        HostExpr<?> base = part instanceof Chain chain ? chain.base() : this;
        return chain((Class<R>) target.getReturnType(), base, steps);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <S> Expr<S> as(Class<S> kind) {
        if (kind == type) return (Expr<S>) this;
        if (!is(kind)) {
            throw new IllegalArgumentException("This " + type.getSimpleName() + " (" + this + ") is no "
                    + kind.getSimpleName());
        }
        HostExpr<S> as = new HostExpr<>(kind, part, reading);
        as.read = read;
        return as;
    }

    /**
     * Whether this expression is a {@code kind}: its last call answers one, or its factory makes one and every step
     * after it is one of {@code kind}'s own (an {@code Input} step on a {@code Button.of}, read before its value), else
     * its value is one.
     */
    @Override
    public boolean is(Class<?> kind) {
        if (kind.isAssignableFrom(type)) return true;
        List<Step> steps = steps();
        if (!steps.isEmpty()) {
            Executable last = steps.getLast().method();
            if (kind.isAssignableFrom(answer(last))) return true;
            Executable first = steps.getFirst().method();
            if (Modifier.isStatic(first.getModifiers()) || first instanceof Constructor<?>) {
                if (kind.isAssignableFrom(answer(first)) && steps.stream().skip(1)
                        .allMatch(s -> ownStep(kind, s.method()) != null)) {
                    return true;
                }
            }
        }
        try {
            return kind.isInstance(evaluate());
        } catch (Unreadable unread) {
            return false;
        }
    }

    /** {@code kind}'s public step named and taking as {@code step} does, answering a {@code kind}; null when none. */
    /** What {@code call} answers: a method its return type, a constructor its class. */
    private static Class<?> answer(Executable call) {
        return call instanceof Method method ? method.getReturnType() : call.getDeclaringClass();
    }

    private static Method ownStep(Class<?> kind, Executable step) {
        try {
            Method own = kind.getMethod(step.getName(), step.getParameterTypes());
            return !Modifier.isStatic(own.getModifiers()) && kind.isAssignableFrom(own.getReturnType()) ? own : null;
        } catch (NoSuchMethodException none) {
            return null;
        }
    }

    /**
     * {@code call} as a step of this expression, or, a static factory or a constructor, as the factory it starts with:
     * {@code has(Button::of)} asks how the bot built it.
     */
    private Optional<Step> stepOf(Ref call) {
        Executable target = Ref.callable(call);
        if (target instanceof Constructor<?> || Modifier.isStatic(target.getModifiers())) {
            return part instanceof Chain chain && chain.base() == null && !chain.steps().isEmpty()
                    && same(chain.steps().getFirst().method(), target)
                    && chain.steps().getFirst().method().getDeclaringClass() == target.getDeclaringClass()
                    ? Optional.of(chain.steps().getFirst()) : Optional.empty();
        }
        Method method;
        try {
            method = Ref.step(call, type);
        } catch (IllegalArgumentException notThisType) {
            // A step on a type the chain passes through, a builder's then: Need.when(fact).has(a, b), read for has's
            // arguments on the Condition it answers. Only reading takes one; an edit adds a step of this type.
            // A method of a type it passed through and does not call is absent, not refused. The types passed through
            // are what its steps answered before the last, never a factory's owner (Foo.make() answering a Bar).
            List<Step> all = steps();
            boolean passes = all.stream().limit(Math.max(0, all.size() - 1)).map(step -> answer(step.method()))
                    .anyMatch(was -> !was.isAssignableFrom(type) && target.getDeclaringClass().isAssignableFrom(was));
            if (!passes) throw notThisType;
            return steps().stream().filter(step -> same(step.method(), target)
                    && target.getDeclaringClass().isAssignableFrom(step.method().getDeclaringClass())).findFirst();
        }
        return steps().stream().filter(step -> same(step.method(), method)).findFirst();
    }

    /** This expression with {@code steps}: a part that is no chain becomes the base they are made on. */
    private HostExpr<T> withSteps(List<Step> steps) {
        HostExpr<?> base = part instanceof Chain chain ? chain.base() : this;
        return chain(type, base, steps);
    }

    /**
     * One method by its name, parameters and being static or not, whichever class reflection found it on: a static
     * factory {@code first()} is no step {@code first()}.
     */
    static boolean same(Executable a, Executable b) {
        return a.getName().equals(b.getName()) && a.getClass() == b.getClass()
                && Modifier.isStatic(a.getModifiers()) == Modifier.isStatic(b.getModifiers())
                && Arrays.equals(a.getParameterTypes(), b.getParameterTypes());
    }

    // ---- identity -------------------------------------------------------------------------------------------

    /** Equal when written alike: a part the bot wrote by its kind and text, a chain by its steps, a plain value by it. */
    @Override
    public boolean equals(Object other) {
        return other instanceof HostExpr<?> that && type == that.type && key(part).equals(key(that.part));
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, key(part));
    }

    /** A part with its nodes as their text, since a JDT node is equal only to itself. */
    private static Object key(Part part) {
        return switch (part) {
            case Constant constant -> List.of(Constant.class, constant.node().toString());
            case Parameter parameter -> List.of(Parameter.class, parameter.node().toString());
            case MethodRef reference -> List.of(MethodRef.class, reference.node().toString());
            case Kept kept -> List.of(Kept.class, kept.node().toString());
            case Supplied supplied -> List.of(Supplied.class, supplied.body());
            case Plain plain -> part;
            case Chain chain -> chain;
        };
    }

    @Override
    public String toString() {
        return type.getSimpleName() + " " + part;
    }
}
