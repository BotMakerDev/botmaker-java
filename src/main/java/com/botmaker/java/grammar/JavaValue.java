// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar;

import com.botmaker.java.parse.JavaLevel;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTMatcher;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.Name;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A value written as Java: one expression <em>node</em>, and the classes it names by their simple names.
 *
 * <p><b>What this replaced (2026-09-24)</b> is {@code ValueGrammar.Written}, a {@code String} of source that
 * every sink parsed again or placed into its rewrite verbatim through {@code createStringPlaceholder}. The
 * grammar now builds the tree — {@code ast.newClassInstanceCreation()}, not {@code "new " + name + "("} — and
 * a sink copies it into the file's own tree ({@link #copyInto}), where {@code ASTRewrite} lays it out. Nothing
 * on the way from a value to a file is text.
 *
 * <p>{@link #source()} is for <b>showing</b> the value — a cell's label, a kept part's {@code Expr.label()} — and
 * for nothing else: a built node is shown as the formatter lays it out, and an expression kept from a file as
 * its author wrote it.
 *
 * @param imports the classes {@code node} writes by simple name, first reached first, each its {@link Name} node
 *                ({@link ImportNodes}) — taken from a {@link Class}, a binding or a declaration's own name, never read
 *                out of text
 */
public record JavaValue(Expression node, List<Name> imports, String source) {

    public JavaValue {
        Objects.requireNonNull(node, "node");
        imports = imports == null ? List.of() : ImportNodes.distinct(imports);
        source = source == null ? "" : source;
    }

    /** A node the host built, shown as the formatter lays it out. */
    public static JavaValue built(Expression node, Collection<? extends Name> imports) {
        return new JavaValue(node, List.copyOf(imports),
                SourceFormatter.expression(JavaLevel.of(node), node.toString()));
    }

    /**
     * An expression kept as its author wrote it — a part the grammar could not read, handed back untouched.
     * It needs no import: the file it came from already has them.
     */
    public static JavaValue kept(SourceNode written) {
        return new JavaValue(written.node(), List.of(), written.source());
    }

    /**
     * {@link #kept}, but detached from the file it was read out of (2026-11-05): the node is copied into a tree of its
     * own, its offsets moved to index {@link #source()}, so the value pins no file's tree or text and still reads as
     * written ({@link #written()}). Copied, never parsed again. What a value held past its file's parse uses.
     */
    public static JavaValue detached(SourceNode written) {
        Expression node = written.node();
        String source = written.source();
        int base = node.getStartPosition();
        Expression copy = JavaLevel.copy(JavaLevel.of(node).newAst(), node);
        copy.accept(new ASTVisitor(true) {
            @Override
            public void preVisit(ASTNode child) {
                if (child.getStartPosition() >= base) {
                    child.setSourceRange(child.getStartPosition() - base, child.getLength());
                }
            }
        });
        return new JavaValue(copy, List.of(), source);
    }

    /**
     * Source that is already some file's text, as a value to write back — the Java a row was snapshotted
     * with. Empty unless it is exactly one expression.
     */
    public static Optional<JavaValue> parse(String source) {
        return SourceNode.parse(source).map(JavaValue::kept);
    }

    /**
     * {@link #node()} as a node of {@code ast}: what a rewrite of that tree may be handed. A value is built at
     * {@code JavaLevel.LATEST}, so a tree before Java 15 gets each text block as the plain literal of its value.
     */
    public Expression copyInto(AST ast) {
        return JavaLevel.copy(ast, node);
    }

    /**
     * {@link #node()} as the grammar reads it, over the text it is shown as: {@link #source()} when the node's offsets
     * index it (a {@link #detached} value, or one parsed from exactly its text), so a part shows as written; otherwise
     * none, and a part shows as JDT prints it.
     */
    public SourceNode written() {
        boolean indexesSource = node.getStartPosition() == 0 && node.getLength() == source.length();
        return new SourceNode(node, indexesSource ? source : null);
    }

    /**
     * Whether {@code other} writes the same Java, compared as trees — two values the grammar spells alike are
     * the same value, which a plugin's own {@code equals} cannot be trusted to say.
     */
    public boolean sameJava(JavaValue other) {
        return other != null && node.subtreeMatch(new ASTMatcher(), other.node);
    }
}
