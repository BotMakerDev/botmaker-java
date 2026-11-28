// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.index.nav;

import com.botmaker.java.edit.helpers.AstRewriteHelper;
import com.botmaker.java.index.BotIndex;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.AbstractTypeDeclaration;
import org.eclipse.jdt.core.dom.AnnotationTypeDeclaration;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.EnumDeclaration;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.RecordDeclaration;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Deleting a file of the bot (2026-10-13): allowed only when nothing is left pointing at what it declares.
 *
 * <p>Two checks, the first for the person, the second for the bot. The uses of every class the file declares,
 * nested ones included, from the bot's other files: a refusal lists them, each a place to go and remove it. Then
 * the bot parsed without the file: any new error refuses too, which catches what no binding names — a method
 * reference whose class went, an import of a nested type.
 *
 * <p>Whether the file is one Studio or a plugin needs (the entry point, a plugin's holder) is the caller's to
 * say: this class knows the bot's sources and nothing about who wrote them.
 */
public final class TypeDelete {

    private TypeDelete() {}

    /**
     * Why {@code file} cannot go, or empty when deleting it leaves the bot compiling as well as before. An import of
     * what it declares is no reason to keep it (2026-11-28): {@link #withoutImportsOf} takes those out with it.
     */
    public static Optional<Refactor.Refused> refusal(BotIndex index, Path file) {
        Path at = file.toAbsolutePath().normalize();
        if (!index.sources().containsKey(at)) return Optional.empty();
        String name = at.getFileName().toString();

        Imports imports = index.read(units -> importsOf(units, at));
        List<Integer> starts = index.read(units -> typeNameStarts(units.get(at)));
        // By line: Helper.Mode.FAST is a use of Helper and of Mode, and one place to go.
        Map<String, Usages.Usage> byLine = new LinkedHashMap<>();
        for (int start : starts) {
            Refactor.uses(index, at, start).ifPresent(found -> found.stream()
                    .filter(use -> !use.file().toAbsolutePath().normalize().equals(at))
                    .filter(use -> !imports.covers(use))
                    .forEach(use -> byLine.putIfAbsent(use.file() + ":" + use.line(), use)));
        }
        List<Usages.Usage> uses = List.copyOf(byLine.values());
        if (!uses.isEmpty()) {
            return Optional.of(new Refactor.Refused(uses.size() == 1
                    ? "One place in another file uses what " + name + " declares. Remove that use first."
                    : uses.size() + " places in other files use what " + name + " declares. Remove those uses first.",
                    uses, List.of()));
        }

        Map<Path, String> without = new LinkedHashMap<>(index.sources());
        without.remove(at);
        without.putAll(imports.rewritten(index.sources()));
        return index.firstNewError(index.replacing(without)).map(error -> new Refactor.Refused(
                "Deleting " + name + " would stop the bot compiling (" + error + "), so it was kept."));
    }

    /**
     * The bot's other files that import a class {@code file} declares, each rewritten without those imports: what
     * deleting the file writes beside it. Empty when none does.
     */
    public static Map<Path, String> withoutImportsOf(BotIndex index, Path file) {
        Path at = file.toAbsolutePath().normalize();
        if (!index.sources().containsKey(at)) return Map.of();
        return index.read(units -> importsOf(units, at)).rewritten(index.sources());
    }

    /** The single-type imports, in the other files, of each class {@code at}'s file declares, by file. */
    private static Imports importsOf(Map<Path, CompilationUnit> units, Path at) {
        CompilationUnit unit = units.get(at);
        Set<String> declared = new HashSet<>();
        if (unit != null) {
            unit.accept(new ASTVisitor() {
                @Override
                public void preVisit(ASTNode node) {
                    if (node instanceof AbstractTypeDeclaration type && type.resolveBinding() != null) {
                        declared.add(type.resolveBinding().getErasure().getQualifiedName());
                    }
                }
            });
        }
        Map<Path, List<ImportDeclaration>> found = new LinkedHashMap<>();
        units.forEach((path, other) -> {
            if (path.toAbsolutePath().normalize().equals(at) || other == null) return;
            for (Object each : other.imports()) {
                ImportDeclaration imported = (ImportDeclaration) each;
                if (imported.isStatic() || imported.isOnDemand()) continue;
                if (declared.contains(imported.getName().getFullyQualifiedName())) {
                    found.computeIfAbsent(path, p -> new ArrayList<>()).add(imported);
                }
            }
        });
        return new Imports(found);
    }

    /** Imports to take out, by file: their nodes in the index's trees. */
    private record Imports(Map<Path, List<ImportDeclaration>> byFile) {

        /** Whether {@code use} lies inside one of them. */
        boolean covers(Usages.Usage use) {
            for (ImportDeclaration imported : byFile.getOrDefault(use.file(), List.of())) {
                int from = imported.getStartPosition();
                if (use.start() >= from && use.start() < from + imported.getLength()) return true;
            }
            return false;
        }

        /** Each file of {@code sources} that has some, its text without them. */
        Map<Path, String> rewritten(Map<Path, String> sources) {
            Map<Path, String> out = new LinkedHashMap<>();
            byFile.forEach((path, imports) -> {
                ASTRewrite rewriter = ASTRewrite.create(imports.getFirst().getAST());
                imports.forEach(imported -> rewriter.remove(imported, null));
                out.put(path, AstRewriteHelper.applyRewrite(rewriter, sources.get(path)));
            });
            return out;
        }
    }

    /** Where each class's name starts in {@code unit}, nested ones included. */
    private static List<Integer> typeNameStarts(CompilationUnit unit) {
        List<Integer> out = new ArrayList<>();
        if (unit == null) return out;
        unit.accept(new ASTVisitor() {
            @Override
            public boolean visit(TypeDeclaration node) {
                return add(node);
            }

            @Override
            public boolean visit(EnumDeclaration node) {
                return add(node);
            }

            @Override
            public boolean visit(RecordDeclaration node) {
                return add(node);
            }

            @Override
            public boolean visit(AnnotationTypeDeclaration node) {
                return add(node);
            }

            private boolean add(AbstractTypeDeclaration node) {
                out.add(node.getName().getStartPosition());
                return true;
            }
        });
        return out;
    }
}
