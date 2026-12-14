// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar;

import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTMatcher;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.eclipse.jdt.core.dom.SimpleName;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * An import as it crosses between the grammar, the host and a file's rewrite: the imported class's {@link Name} node
 * (2026-12-14, the user's call: an import is a node, never a string). The node is detached, in any tree; whoever
 * writes the import copies it into the file's own ({@code ImportManager.addImport}). Text becomes such a node at the
 * edge only: a value's JSON form, a binding's or a {@link Class}'s own name.
 */
public final class ImportNodes {

    private ImportNodes() {}

    /** The import {@code cls} needs, in {@code ast}; empty for a primitive, an array or {@code java.lang}. */
    public static Optional<Name> of(AST ast, Class<?> cls) {
        String name = JavaNames.importName(cls);
        return name.isEmpty() ? Optional.empty() : Optional.of(ast.newName(name));
    }

    /** The imports {@code classes} need, in {@code ast}, once each: what a new file names by class. */
    public static List<Name> all(AST ast, Class<?>... classes) {
        List<Name> out = new ArrayList<>();
        for (Class<?> each : classes) of(ast, each).ifPresent(name -> add(out, name));
        return List.copyOf(out);
    }

    /**
     * The import a class's name asks for, in {@code ast}, at an edge only: a binding's or a library index's name, binary
     * ({@code a.B$C}) or canonical. Empty for a simple name, or a local or anonymous class no import can name.
     */
    public static Optional<Name> named(AST ast, String binaryOrCanonical) {
        if (binaryOrCanonical == null) return Optional.empty();
        String[] nested = binaryOrCanonical.split("\\$", -1);
        for (int i = 1; i < nested.length; i++) {
            if (nested[i].isEmpty() || Character.isDigit(nested[i].charAt(0))) return Optional.empty();
        }
        String canonical = String.join(".", nested);
        return canonical.indexOf('.') < 0 ? Optional.empty() : Optional.of(ast.newName(canonical));
    }

    /** The class's own name, {@code Type} of {@code com.x.Type}. */
    public static String simple(Name name) {
        return switch (name) {
            case QualifiedName qualified -> qualified.getName().getIdentifier();
            case SimpleName simple -> simple.getIdentifier();
            default -> throw new IllegalArgumentException(name.toString());
        };
    }

    /** Whether the two name one class, compared as trees. */
    public static boolean same(Name one, Name other) {
        return one.subtreeMatch(new ASTMatcher(), other);
    }

    /** {@code name} added to {@code into} unless one there names the same class. */
    public static void add(List<Name> into, Name name) {
        if (into.stream().noneMatch(each -> same(each, name))) into.add(name);
    }

    /** {@code names} once each, first reached first. */
    public static List<Name> distinct(Collection<? extends Name> names) {
        List<Name> out = new ArrayList<>();
        for (Name each : names) add(out, each);
        return List.copyOf(out);
    }

    /** Whether {@code names} holds one naming the same class as {@code name}. */
    public static boolean contains(Collection<? extends Name> names, Name name) {
        return names.stream().anyMatch(each -> same(each, name));
    }
}
