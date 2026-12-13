// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.chains;

import com.botmaker.bot.chains.Call;
import com.botmaker.bot.chains.Chains;
import com.botmaker.java.grammar.SourceFormatter;
import com.botmaker.java.grammar.SourceNode;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.parse.JavaLevel;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTMatcher;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.SimpleType;
import org.eclipse.jdt.core.dom.FieldDeclaration;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;
import org.eclipse.jdt.core.dom.rewrite.ListRewrite;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.Document;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * A woven plugin value written as the calls it was built by (spec {@code 2026-12-11-recorded-chains-design.md} § 4).
 *
 * <p>The chain is {@linkplain Chains#compact compacted} first, so a link called twice is written once, at its first
 * place. With no old tree the whole chain is written. Over an old tree it is an edit, through {@code ASTRewrite} on the
 * text the old tree was read from: the longest common prefix of calls of the same name stays, a call in it whose
 * arguments changed has only its arguments replaced, and the rest is rebuilt after the last kept call. So a comment
 * between two calls and the author's line breaks stay. A {@code $named} reference is written as the name it holds, a
 * stand-in and an opaque call as the text they were read from.
 *
 * <p>A value with no recorded calls is never written: the host would have to guess its factory (an anti-goal).
 */
public final class ChainWriter {

    private ChainWriter() {}

    /** How one write spells what a chain holds: the tree it builds into, a class's name, an argument by its type. */
    public interface Spelling {

        AST ast();

        Name name(Class<?> type);

        /** {@code value} as an argument of a parameter of {@code type}, in {@link #ast()}; empty when it cannot be. */
        Optional<Expression> argument(Type type, Object value);

        /** Records {@code names}, classes a part copied as written needs imported where it is written. */
        default void imported(List<String> names) {
        }
    }

    /** Whether {@code value} holds the calls it was built by. */
    public static boolean chained(Object value) {
        return value != null && Chains.of(value).isPresent();
    }

    /**
     * The sentence a write of a woven value with no calls answers, or empty when {@code value} has calls or is of a
     * type no build wove: "Act has no calls: build it by Act.press(…) and its links."
     */
    public static Optional<String> chainless(Object value) {
        if (value == null || chained(value) || !ChainReader.chainType(value.getClass())) return Optional.empty();
        Class<?> type = value.getClass();
        String shown = type.getSimpleName();
        String factory = Arrays.stream(type.getMethods())
                .filter(m -> Modifier.isStatic(m.getModifiers()) && type.isAssignableFrom(m.getReturnType()))
                .filter(m -> !m.isSynthetic() && !m.getName().contains("$"))
                .sorted(Comparator.comparing((Method m) -> m.getParameterCount() == 0).thenComparing(Method::getName))
                .map(m -> shown + "." + m.getName() + (m.getParameterCount() == 0 ? "()" : "(…)"))
                .findFirst().orElse("its factories");
        return Optional.of(shown + " has no calls: build it by " + factory + " and its links.");
    }

    /** {@code value}'s chain written whole in {@code spelling}'s tree; empty with no chain or a part unwritable. */
    public static Optional<Expression> write(Object value, Spelling spelling) {
        return pieces(value, spelling, true).map(pieces -> whole(pieces, spelling));
    }

    /** {@code pieces} written whole in {@code spelling}'s tree, the first a reference or a factory. */
    public static Expression whole(List<Piece> pieces, Spelling spelling) {
        return whole(pieces, pieces.size(), null, spelling.ast(), spelling);
    }

    /**
     * {@code value}'s chain written as an edit of {@code old}, answering the edited expression's text: {@code old}'s
     * own slice, unchanged where the chain kept it. Empty with no chain, a part unwritable, or an old tree that does
     * not carry the text it was read from.
     */
    public static Optional<String> rewrite(Object value, SourceNode old, Spelling spelling) {
        Optional<List<Piece>> written = pieces(value, spelling, true);
        if (written.isEmpty()) return Optional.empty();
        // The calls as made, before compacting: a value read and written back unchanged keeps a call the author
        // repeated or one equality does not see.
        Optional<List<Piece>> made = pieces(value, spelling, false);
        return rewrite(written.get(), made.orElse(null), old, spelling,
                (argument, was) -> chained(argument) ? rewrite(argument, was, spelling) : Optional.empty());
    }

    /**
     * How an argument that is a chain of its own is written over the old argument it replaces, answering the text;
     * empty when the argument is no chain. Lets a call whose argument the bot names in full keep it as written.
     */
    @FunctionalInterface
    public interface Nested {
        Optional<String> rewrite(Object argument, SourceNode old);

        /**
         * An argument that is a chain of its own as its pieces, so a changed one is edited in place, in the same
         * rewrite, rather than written whole: a list given one more element keeps the others as written. Empty when
         * the argument is no chain.
         */
        default Optional<List<Piece>> pieces(Object argument) {
            return Optional.empty();
        }
    }

    /**
     * The steps {@code now} written as an edit of {@code old} (2026-12-13, plugin expressions): the longest prefix of
     * calls of the same name stays, a kept call whose arguments changed has only those replaced, the rest is rebuilt
     * after it. {@code made} is the same value's steps before any compacting, or {@code null}. Empty for an old tree
     * that does not carry the text it was read from.
     */
    public static Optional<String> rewrite(List<Piece> now, List<Piece> made, SourceNode old, Spelling spelling,
                                           Nested nested) {
        if (old == null || old.node() == null || old.text() == null || now.isEmpty()) return Optional.empty();
        Expression top = parented(old.node());
        String source = old.text();
        ASTRewrite rewrite = ASTRewrite.create(top.getAST());
        if (!edit(rewrite, now, made, top, source, spelling, nested)) return Optional.of(old.source());

        String text = old.text();
        Document document = new Document(text);
        try {
            rewrite.rewriteAST(document, SourceFormatter.rewriteOptions(JavaLevel.of(top))).apply(document);
            int length = top.getLength() + document.getLength() - text.length();
            return Optional.of(document.get(top.getStartPosition(), length));
        } catch (BadLocationException | RuntimeException unwritten) {
            return Optional.empty();
        }
    }

    /** {@code now} recorded in {@code rewrite} as an edit of {@code top}; false when there is nothing to change. */
    private static boolean edit(ASTRewrite rewrite, List<Piece> now, List<Piece> made, Expression top, String source,
                                Spelling spelling, Nested nested) {
        List<Expression> was = olds(top, now.getFirst() instanceof Head || now.getFirst() instanceof Link first
                && first.created());
        if (made != null && unchanged(was, made, source, spelling, nested)) return false;

        int kept = 0;
        while (kept < was.size() && kept < now.size() && sameSlot(was.get(kept), now.get(kept))) kept++;
        // As many calls, only the last one other: renamed in place, so the author's line break before it stays
        // (`.first()` on its own line becomes `.last()` there). A longer tail is rebuilt: its calls may have moved.
        boolean renamed = kept == was.size() - 1 && was.size() == now.size()
                && now.subList(kept, now.size()).stream().allMatch(piece -> piece instanceof Link link
                && !link.created() && link.owner() == null)
                && was.subList(kept, was.size()).stream().allMatch(MethodInvocation.class::isInstance);
        // As many calls, those of another name each renamed in place where it stands, its receiver kept: a factory
        // given way to another of its class (`Element.byHolding` to `byContaining`) keeps every step and comment after it.
        List<Integer> others = new ArrayList<>();
        for (int i = 0; i < Math.min(was.size(), now.size()); i++) if (!sameSlot(was.get(i), now.get(i))) others.add(i);
        boolean inPlace = !renamed && was.size() == now.size() && !others.isEmpty()
                && others.stream().allMatch(i -> now.get(i) instanceof Link link && !link.created()
                && was.get(i) instanceof MethodInvocation call && sameOwner(call, link));
        if (inPlace) renamed = true;
        boolean rebuilt = !renamed && (kept < was.size() || kept < now.size());
        if (!rebuilt && !renamed && unchanged(was, now, source, spelling, nested)) return false;

        AST ast = top.getAST();
        if (renamed) {
            List<Integer> at = inPlace ? others : IntStream.range(kept, was.size()).boxed().toList();
            for (int i : at) {
                MethodInvocation call = (MethodInvocation) was.get(i);
                Link link = (Link) now.get(i);
                rewrite.replace(call.getName(), ast.newSimpleName(link.name()), null);
                ListRewrite arguments = rewrite.getListRewrite(call, MethodInvocation.ARGUMENTS_PROPERTY);
                for (Object argument : call.arguments()) arguments.remove((ASTNode) argument, null);
                for (Expression argument : link.arguments()) arguments.insertLast(JavaLevel.copy(ast, argument), null);
            }
            if (inPlace) {
                // Every other call kept, only its changed arguments rewritten.
                for (int i = 0; i < was.size(); i++) {
                    if (!others.contains(i)) editStep(rewrite, was.get(i), now.get(i), source, spelling, nested);
                }
                return true;
            }
        }
        // A changed reference the rebuild starts from is written anew as its base, never replaced and moved at once.
        boolean headBase = rebuilt && kept > 0 && now.get(kept - 1) instanceof Head
                && !same(was.get(kept - 1), now.get(kept - 1), source, spelling, nested);
        for (int i = 0; i < kept; i++) {
            if (headBase && i == kept - 1) continue;
            editStep(rewrite, was.get(i), now.get(i), source, spelling, nested);
        }
        if (rebuilt && !headBase && kept > 0 && tail(rewrite, was, now, kept, top, source, spelling, nested)) {
            return true;
        }
        if (rebuilt) {
            // The whole old chain kept and calls added after it: a copy of it, since a node moved into its own
            // replacement is printed anew, losing its comments and line breaks.
            Expression keep = kept == 0 ? null : was.get(kept - 1);
            Expression base = keep == null ? null
                    : headBase ? JavaLevel.copy(ast, ((Head) now.get(kept - 1)).node())
                    : (Expression) (keep == top ? rewrite.createCopyTarget(keep) : rewrite.createMoveTarget(keep));
            rewrite.replace(top, whole(now, now.size() - kept, base, ast, spelling), null);
        }
        return true;
    }

    /** {@code old}, one step as written, edited into {@code now}'s: only its arguments that changed are rewritten. */
    private static void editStep(ASTRewrite rewrite, Expression old, Piece now, String source, Spelling spelling,
                                 Nested nested) {
        if (same(old, now, source, spelling, nested)) return;
        AST ast = old.getAST();
        switch (now) {
            case Head head -> rewrite.replace(old, JavaLevel.copy(ast, head.node()), null);
            case Link link -> {
                List<?> had = writtenArguments(old);
                if (had.size() == link.arguments().size()) {
                    // As many arguments: only the ones that changed are replaced, the rest kept as written.
                    for (int a = 0; a < had.size(); a++) {
                        Expression argument = (Expression) had.get(a);
                        if (sameArgument(argument, link, a, source, nested)) continue;
                        // A chain of its own, a list the most, is edited in place: its parts kept as written.
                        Optional<List<Piece>> inner = link.values().size() == link.arguments().size()
                                ? nested.pieces(link.values().get(a)) : Optional.empty();
                        if (inner.isPresent() && !inner.get().isEmpty()
                                && edit(rewrite, inner.get(), null, argument, source, spelling, nested)) continue;
                        rewrite.replace(argument, JavaLevel.copy(ast, link.arguments().get(a)), null);
                    }
                    return;
                }
                ListRewrite arguments = rewrite.getListRewrite(old, old instanceof ClassInstanceCreation
                        ? ClassInstanceCreation.ARGUMENTS_PROPERTY : MethodInvocation.ARGUMENTS_PROPERTY);
                realign(arguments, had, link, source, nested, ast);
            }
        }
    }

    /**
     * The calls of {@code was} after its first {@code kept}, made {@code now}'s by taking out in place each that
     * {@code now} no longer has and adding its new ones last: every call kept stays as written, its comments and line
     * breaks with it ({@code .dragged()} dropped and {@code .wheel(-3)} added leaves {@code .occasional()} and the
     * comment over it). False, recording nothing, when the calls kept moved or a new one comes between old ones.
     */
    private static boolean tail(ASTRewrite rewrite, List<Expression> was, List<Piece> now, int kept, Expression top,
                                String source, Spelling spelling, Nested nested) {
        List<int[]> pairs = new ArrayList<>();
        List<Integer> dropped = new ArrayList<>();
        int j = kept;
        for (int i = kept; i < was.size(); i++) {
            if (!(was.get(i) instanceof MethodInvocation)) return false;
            if (j < now.size() && sameSlot(was.get(i), now.get(j))) pairs.add(new int[] {i, j++});
            else dropped.add(i);
        }
        List<Piece> added = now.subList(j, now.size());
        if (added.stream().anyMatch(piece -> !(piece instanceof Link link) || link.created() || link.owner() != null)) {
            return false;
        }
        for (int[] pair : pairs) editStep(rewrite, was.get(pair[0]), now.get(pair[1]), source, spelling, nested);
        Expression base = top;
        for (int r = 0; r < dropped.size(); r++) {
            int start = dropped.get(r);
            int end = start;
            while (r + 1 < dropped.size() && dropped.get(r + 1) == end + 1) end = dropped.get(++r);
            // The last calls taken out with others added: the added ones read on what came before them.
            if (end == was.size() - 1 && !added.isEmpty()) {
                base = was.get(start - 1);
                continue;
            }
            // A run of calls taken out: the call after it reads on what came before it.
            rewrite.replace(was.get(end), rewrite.createMoveTarget(was.get(start - 1)), null);
        }
        if (!added.isEmpty()) {
            Expression on = (Expression) (base == top ? rewrite.createCopyTarget(top) : rewrite.createMoveTarget(base));
            rewrite.replace(top, whole(now, added.size(), on, top.getAST(), spelling), null);
        }
        return true;
    }

    // ---- the chain as pieces of Java ---------------------------------------------------------------------

    /** One step as it is written: a reference the chain starts on, or a call's name and its arguments. */
    public sealed interface Piece permits Head, Link {}

    /** What the chain starts on when it is no call: {@code Screens.HOME.tap}, a constant of the bot. */
    public record Head(Expression node) implements Piece {}

    /**
     * {@code owner} is the class a static factory is written on, or a constructor's class; {@code null} for a link.
     * {@code values} are the arguments as values, one per written argument, or none for a call held as its text;
     * {@link Nested} is handed each. {@code created}: a constructor, written {@code new Owner(…)}.
     */
    public record Link(String name, List<Expression> arguments, List<Object> values, Class<?> owner,
                       boolean created) implements Piece {}

    private static Optional<List<Piece>> pieces(Object value, Spelling spelling, boolean compacted) {
        Optional<List<Call>> calls = value == null ? Optional.empty() : Chains.of(value);
        if (calls.isEmpty() || calls.get().isEmpty()) return Optional.empty();
        List<Call> compact = calls.get();
        if (compacted) {
            try {
                compact = Chains.compact(compact);
            } catch (RuntimeException uncompacted) {
                compact = calls.get();
            }
        }
        List<Piece> out = new ArrayList<>();
        for (int i = 0; i < compact.size(); i++) {
            Optional<Piece> piece = piece(compact.get(i), i, spelling);
            if (piece.isEmpty()) return Optional.empty();
            out.add(piece.get());
        }
        return Optional.of(out);
    }

    private static Optional<Piece> piece(Call call, int index, Spelling spelling) {
        AST ast = spelling.ast();
        List<Object> values = new ArrayList<>();
        return switch (call) {
            case Call.Opaque opaque -> SourceParser.expression(ast, opaque.source()) instanceof MethodInvocation read
                    && read.getExpression() == null
                    ? Optional.of(new Link(read.getName().getIdentifier(), copies(ast, read.arguments()), List.of(),
                            null, false))
                    : Optional.empty();
            case Call.Invoked invoked when invoked.method().getName().equals("$named") ->
                    index == 0 && invoked.args().size() == 1 && invoked.args().getFirst() instanceof String name
                            ? Optional.ofNullable(SourceParser.expression(ast, name)).map(Head::new)
                            : Optional.empty();
            case Call.Invoked invoked when invoked.method() instanceof Constructor<?> constructor ->
                    index == 0 ? arguments(invoked, spelling, values).map(arguments -> new Link(
                            constructor.getDeclaringClass().getSimpleName(), arguments,
                            Collections.unmodifiableList(values), constructor.getDeclaringClass(), true))
                            : Optional.empty();
            case Call.Invoked invoked -> arguments(invoked, spelling, values).map(arguments -> new Link(
                    invoked.method().getName(), arguments, Collections.unmodifiableList(values),
                    Modifier.isStatic(invoked.method().getModifiers()) ? invoked.method().getDeclaringClass() : null,
                    false));
        };
    }

    private static List<Expression> copies(AST ast, List<?> nodes) {
        List<Expression> out = new ArrayList<>();
        for (Object node : nodes) out.add(JavaLevel.copy(ast, (Expression) node));
        return out;
    }

    /**
     * A call's arguments, each by its parameter's type; a varargs array as one argument per element. Each written
     * argument's value is added to {@code values}.
     */
    private static Optional<List<Expression>> arguments(Call.Invoked call, Spelling spelling, List<Object> values) {
        Executable method = call.method();
        Type[] types = method.getGenericParameterTypes();
        Class<?>[] raw = method.getParameterTypes();
        if (types.length != call.args().size()) return Optional.empty();
        List<Expression> out = new ArrayList<>();
        for (int i = 0; i < types.length; i++) {
            Object argument = call.args().get(i);
            if (method.isVarArgs() && i == types.length - 1 && argument != null && argument.getClass().isArray()) {
                Type each = types[i] instanceof GenericArrayType array ? array.getGenericComponentType()
                        : raw[i].getComponentType();
                for (int j = 0; j < Array.getLength(argument); j++) {
                    Optional<Expression> written = argument(each, Array.get(argument, j), spelling);
                    if (written.isEmpty()) return Optional.empty();
                    out.add(written.get());
                    values.add(Array.get(argument, j));
                }
                continue;
            }
            Optional<Expression> written = argument(types[i], argument, spelling);
            if (written.isEmpty()) return Optional.empty();
            out.add(written.get());
            values.add(argument);
        }
        return Optional.of(out);
    }

    private static Optional<Expression> argument(Type type, Object value, Spelling spelling) {
        if (value == null) return Optional.of(spelling.ast().newNullLiteral());
        Optional<String> source = StandIns.source(value);
        if (source.isPresent()) return Optional.ofNullable(SourceParser.expression(spelling.ast(), source.get()));
        return spelling.argument(type, value);
    }

    /**
     * The last {@code count} pieces built in {@code ast} on {@code base}, or on a static factory's class when
     * {@code base} is {@code null}.
     */
    private static Expression whole(List<Piece> pieces, int count, Expression base, AST ast, Spelling spelling) {
        Expression at = base;
        for (Piece piece : pieces.subList(pieces.size() - count, pieces.size())) {
            switch (piece) {
                case Head head -> at = JavaLevel.copy(ast, head.node());
                case Link link when link.created() -> {
                    ClassInstanceCreation created = ast.newClassInstanceCreation();
                    created.setType(ast.newSimpleType(JavaLevel.copy(ast, spelling.name(link.owner()))));
                    @SuppressWarnings("unchecked")
                    List<Expression> arguments = created.arguments();
                    for (Expression argument : link.arguments()) arguments.add(JavaLevel.copy(ast, argument));
                    at = created;
                }
                case Link link -> {
                    MethodInvocation call = ast.newMethodInvocation();
                    if (at != null) {
                        call.setExpression(at);
                    } else if (link.owner() != null) {
                        call.setExpression(JavaLevel.copy(ast, spelling.name(link.owner())));
                    }
                    call.setName(ast.newSimpleName(link.name()));
                    @SuppressWarnings("unchecked")
                    List<Expression> arguments = call.arguments();
                    for (Expression argument : link.arguments()) arguments.add(JavaLevel.copy(ast, argument));
                    at = call;
                }
            }
        }
        return at;
    }

    // ---- the old tree --------------------------------------------------------------------------------------

    /**
     * {@code node}, or — when it was parsed alone ({@link SourceNode#parse}, a value's stored text) — a copy of it,
     * offsets kept, as a field's initialiser in a unit of its own whose holders span the same text. {@code ASTRewrite}
     * needs a unit at the root and parents that span what it edits; JDT hangs an expression parsed alone under a
     * statement of no range, so replacing it there fails. The copy leaves the parsed tree, which {@code parse} shares,
     * untouched.
     */
    private static Expression parented(Expression node) {
        ASTNode parent = node.getParent();
        if (parent != null && parent.getStartPosition() >= 0 && parent.getStartPosition() <= node.getStartPosition()
                && parent.getStartPosition() + parent.getLength() >= node.getStartPosition() + node.getLength()) {
            return node;
        }
        AST ast = JavaLevel.of(node).newAst();
        Expression copy = JavaLevel.copy(ast, node);
        // ASTRewrite rewrites only a tree rooted at a unit: the copy as a field's initialiser, each holder over its text.
        VariableDeclarationFragment fragment = ast.newVariableDeclarationFragment();
        fragment.setName(ast.newSimpleName("held"));
        fragment.setInitializer(copy);
        FieldDeclaration field = ast.newFieldDeclaration(fragment);
        TypeDeclaration type = ast.newTypeDeclaration();
        type.setName(ast.newSimpleName("Held"));
        @SuppressWarnings("unchecked")
        List<Object> members = type.bodyDeclarations();
        members.add(field);
        CompilationUnit unit = ast.newCompilationUnit();
        @SuppressWarnings("unchecked")
        List<Object> types = unit.types();
        types.add(type);
        for (ASTNode holder : List.<ASTNode>of(fragment, field, type, unit)) {
            holder.setSourceRange(copy.getStartPosition(), copy.getLength());
        }
        // A copy is a new node to ASTRewrite, which would print it all anew: marked as read from the text, as it was.
        unit.accept(new ASTVisitor(true) {
            @Override
            public void preVisit(ASTNode child) {
                child.setFlags(child.getFlags() | ASTNode.ORIGINAL);
            }
        });
        return copy;
    }

    /**
     * The old tree's calls, innermost first, lined up with the pieces: the receiver of the innermost call first when
     * the chain starts at a {@code $named} reference ({@code Marks.A.then(…)}), and the whole tree when it is no call.
     */
    private static List<Expression> olds(Expression top, boolean headed) {
        List<Expression> calls = new ArrayList<>();
        Expression at = top;
        while (at instanceof MethodInvocation call) {
            calls.addFirst(call);
            at = call.getExpression();
        }
        if (headed && at != null) calls.addFirst(at);
        return calls;
    }

    /** Whether {@code old} stands where {@code now} is written: a reference for a reference, a call of its name. */
    private static boolean sameSlot(Expression old, Piece now) {
        return switch (now) {
            case Head head -> !(old instanceof MethodInvocation) && !(old instanceof ClassInstanceCreation);
            case Link link when link.created() -> old instanceof ClassInstanceCreation created
                    && created.getType() instanceof SimpleType simple
                    && (simple.getName() instanceof QualifiedName qualified ? qualified.getName()
                            : (SimpleName) simple.getName()).getIdentifier().equals(link.owner().getSimpleName());
            case Link link -> old instanceof MethodInvocation call
                    && call.getName().getIdentifier().equals(link.name()) && sameOwner(call, link);
        };
    }

    /** Whether {@code old} has every call of {@code now}, in order, each as it would be written. */
    private static boolean unchanged(List<Expression> was, List<Piece> now, String text, Spelling spelling,
                                     Nested nested) {
        if (was.size() != now.size()) return false;
        for (int i = 0; i < was.size(); i++) {
            if (!sameSlot(was.get(i), now.get(i)) || !same(was.get(i), now.get(i), text, spelling, nested)) return false;
        }
        return true;
    }

    /** A static factory's call written on its class, or statically imported; a link has no owner to check. */
    private static boolean sameOwner(MethodInvocation call, Link link) {
        if (link.owner() == null) return true;
        return switch (call.getExpression()) {
            case null -> true;
            case SimpleName name -> name.getIdentifier().equals(link.owner().getSimpleName());
            case QualifiedName name -> name.getName().getIdentifier().equals(link.owner().getSimpleName());
            default -> false;
        };
    }

    /**
     * Whether {@code old} is written as {@code now} would be: the same reference, or the same arguments, each as
     * {@link #sameArgument} says. {@code text} is the source {@code old} was read from.
     */
    private static boolean same(Expression old, Piece now, String text, Spelling spelling, Nested nested) {
        return switch (now) {
            case Head head -> old.subtreeMatch(new ASTMatcher(), head.node());
            case Link link -> {
                List<?> written = writtenArguments(old);
                if (written.size() != link.arguments().size()) yield false;
                for (int i = 0; i < written.size(); i++) {
                    if (!sameArgument((Expression) written.get(i), link, i, text, nested)) yield false;
                }
                yield true;
            }
        };
    }

    /** The arguments of an old call or {@code new}. */
    private static List<?> writtenArguments(Expression old) {
        return old instanceof ClassInstanceCreation created ? created.arguments()
                : ((MethodInvocation) old).arguments();
    }

    /**
     * Whether the old argument {@code old} stands for {@code link}'s argument {@code index}: written alike, or, when
     * that argument is a chain of its own, rewritten over {@code old} into the same text. So an argument the bot
     * names in full or by a static import ({@code ofFrame(…)}), or with a comment inside, is not spelled anew.
     */
    /**
     * A call's arguments, more or fewer than it had ({@code List.of(a, b)} given a third): each old one the new
     * arguments still hold, in order, stays as written; the others are removed and the new ones inserted where they
     * go. So an element added to or removed from a list leaves the other elements' text, comments included, alone.
     */
    private static void realign(ListRewrite arguments, List<?> had, Link link, String source, Nested nested, AST ast) {
        int at = 0;
        Expression before = null;
        for (int n = 0; n < link.arguments().size(); n++) {
            int found = -1;
            for (int o = at; o < had.size() && found < 0; o++) {
                if (sameArgument((Expression) had.get(o), link, n, source, nested)) found = o;
            }
            if (found < 0) {
                Expression added = JavaLevel.copy(ast, link.arguments().get(n));
                if (before == null) arguments.insertFirst(added, null);
                else arguments.insertAfter(added, before, null);
                before = added;
                continue;
            }
            for (int o = at; o < found; o++) arguments.remove((ASTNode) had.get(o), null);
            before = (Expression) had.get(found);
            at = found + 1;
        }
        for (int o = at; o < had.size(); o++) arguments.remove((ASTNode) had.get(o), null);
    }

    private static boolean sameArgument(Expression old, Link link, int index, String text, Nested nested) {
        if (old.subtreeMatch(new ASTMatcher(), link.arguments().get(index))) return true;
        if (link.values().size() != link.arguments().size()) return false;
        SourceNode was = new SourceNode(old, text);
        return nested.rewrite(link.values().get(index), was).filter(was.source()::equals).isPresent();
    }
}
