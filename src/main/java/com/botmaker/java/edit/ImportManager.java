// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit;

import com.botmaker.java.grammar.ImportNodes;
import com.botmaker.java.parse.BotParser;
import com.botmaker.java.parse.JavaLevel;
import com.botmaker.java.parse.SourceSet;
import com.botmaker.java.types.ProjectAnalyzer;
import com.botmaker.java.types.ResolvedType;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;
import org.eclipse.jdt.core.dom.rewrite.ListRewrite;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class ImportManager {

    /**
     * The packages the JDK probe walks, in priority order, when a simple name resolves to nothing else.
     *
     * <p>This replaced a hand-written map of 14 simple-name→FQN entries. Two things make a probe strictly
     * better than that map: it deduces every name in these packages rather than the fourteen someone thought
     * to list ({@code Optional}, {@code Instant}, {@code Files}, {@code Pattern}, {@code BigDecimal},
     * {@code Collectors}…), and it cannot go stale.
     *
     * <p><b>Order is the disambiguation.</b> First hit wins, so {@code java.util} ahead of {@code java.awt}
     * settles {@code List} on {@code java.util.List}. The names that used to make this tier dangerous —
     * {@code Point}, {@code Window}, {@code Desktop}, {@code Text}, all of which the SDK also ships — never
     * reach it at all: the plugins' catalogs are consulted first (see {@link #resolveQualifiedName}). The old map
     * had to omit {@code Point} entirely and explain why in a comment; the tier above now handles that.
     */
    private static final List<String> JDK_PACKAGES = List.of(
            "java.util",
            "java.util.function",
            "java.util.stream",
            "java.io",
            "java.nio.file",
            "java.time",
            "java.math",
            "java.util.regex",
            "java.awt",
            "java.awt.image");

    /**
     * Memoized results of {@link #probeJdkPackages} — <em>including misses</em>, held as {@link #NOT_FOUND}.
     * Every keystroke-driven edit can ask about the same unresolvable name, and an uncached miss costs one
     * failed {@code Class.forName} per package in {@link #JDK_PACKAGES}.
     */
    private static final Map<String, String> JDK_PROBE_CACHE = new ConcurrentHashMap<>();

    /** Sentinel for a cached miss — {@link ConcurrentHashMap} cannot hold a null value. */
    private static final String NOT_FOUND = "";

    /**
     * Ensures that the specific class is imported.
     * Attempts to resolve simple names to FQNs using ApplicationState.
     */
    /**
     * Adds an import for the given type.
     * Uses the resolved FQN for {@link ResolvedType.Bound}/{@link ResolvedType.FromIndex},
     * otherwise attempts to resolve the simple name.
     */
    public static void addImport(CompilationUnit cu, ASTRewrite rewriter, ResolvedType type, SourceSet sources) {
        if (cu == null || type == null || type.isPrimitive() || type.isVoid()) return;

        String qualifiedName = importable(switch (type) {
            case ResolvedType.Bound b     -> b.qualifiedName();
            case ResolvedType.FromIndex f -> f.qualifiedName();
            default                       -> resolveQualifiedName(type.simpleName(), sources);
        });

        if (qualifiedName == null || shouldSkipImport(cu, qualifiedName)) {
            return;
        }

        addImportInternal(cu, rewriter, qualifiedName);
    }

    /**
     * Resolves a (possibly already-qualified) type name to its fully-qualified name via the
     * {@code analyzer} (project source first, then the library index) and imports it. This is the
     * import path for palette/menu-created references — static call scopes, {@code new T(...)} types,
     * variable-declaration types and enum-constant scopes — which only carry a simple name.
     *
     * <p>Best-effort: a no-op when the type is primitive/{@code java.lang}/same-package/already-imported.
     * When the analyzer is absent or resolves nothing, this falls through to
     * {@link #resolveQualifiedName}, which still knows the project's own classes, the SDK and the JDK — that
     * fallback is what makes a name-only {@code Color} importable.
     *
     * <p>Use this only where the name genuinely <em>is</em> all the caller has: a pasted snippet's type, an
     * enum constant's scope, the leaf of an unbound {@link ResolvedType}. When the type is known at compile
     * time, call {@link #addImport(CompilationUnit, ASTRewrite, Class)} instead — searching for an answer
     * you already hold is how an import ends up silently missing.
     */
    public static void addImportForSimpleName(CompilationUnit cu, ASTRewrite rewriter, String typeName,
                                              ProjectAnalyzer analyzer, SourceSet sources) {
        if (cu == null || typeName == null || typeName.isBlank()) return;
        String name = typeName.trim();
        ResolvedType resolved = analyzer != null ? analyzer.findTypeByName(name) : null;
        if (resolved != null && !resolved.isUnknown()) {
            addImport(cu, rewriter, resolved, sources);
            return;
        }
        addImport(cu, rewriter, ResolvedType.named(name), sources);
    }

    /**
     * Imports {@code type} using the strongest resolution available: a {@link ResolvedType.Bound} or
     * {@link ResolvedType.FromIndex} already carries its FQN, so it is used directly; anything else is
     * looked up by simple name through the {@code analyzer}. Arrays import their <em>leaf</em> — a
     * {@code Color[]} parameter needs {@code java.awt.Color}.
     *
     * <p>This is the entry point for importing a method/constructor's <em>parameter</em> types, which the
     * insert and overload-switch paths both build default arguments for.
     */
    public static void addImportForType(CompilationUnit cu, ASTRewrite rewriter, ResolvedType type,
                                        ProjectAnalyzer analyzer, SourceSet sources) {
        if (cu == null || type == null) return;
        ResolvedType leaf = type.leafType();
        if (leaf.isPrimitive() || leaf.isVoid() || leaf.isUnknown()) return;
        if (leaf instanceof ResolvedType.Bound || leaf instanceof ResolvedType.FromIndex) {
            addImport(cu, rewriter, leaf, sources);
            return;
        }
        addImportForSimpleName(cu, rewriter, leaf.simpleName(), analyzer, sources);
    }

    /**
     * Imports an SDK type by identity — the one call that <em>cannot</em> fail to resolve.
     *
     * <p>Prefer this wherever the type being written into the source is known at compile time (the block
     * factories and handlers that emit {@code new ImageTemplate(…)}, {@code ImageTemplateGroup.of(…)}, a
     * {@code Matches} switch). Those sites used to call {@link #addImportForSimpleName} with a string
     * literal, which then had to <em>search</em> the analyzer index for a name the caller already knew — and
     * silently emitted nothing when the index was cold or the bot's classpath had not resolved yet.
     */
    public static void addImport(CompilationUnit cu, ASTRewrite rewriter, Class<?> type) {
        if (type == null) return;
        addQualified(cu, rewriter, type.getCanonicalName());
    }

    /**
     * Imports the class {@code name} names, the node a value or the grammar handed over ({@code JavaValue.imports},
     * {@code ImportNodes}): copied into {@code cu}'s tree, never read as text. Nothing for a simple name, a class in
     * {@code java.lang} or {@code cu}'s package, or one {@code cu} or this rewrite imports already.
     */
    public static void addImport(CompilationUnit cu, ASTRewrite rewriter, Name name) {
        if (cu == null || !(name instanceof QualifiedName qualified) || skipped(cu, qualified)) return;
        ListRewrite listRewrite = rewriter.getListRewrite(cu, CompilationUnit.IMPORTS_PROPERTY);
        for (Object queued : listRewrite.getRewrittenList()) {
            ImportDeclaration imp = (ImportDeclaration) queued;
            if (!imp.isOnDemand() && ImportNodes.same(imp.getName(), name)) return;
        }
        ImportDeclaration newImport = cu.getAST().newImportDeclaration();
        newImport.setName(JavaLevel.copy(cu.getAST(), name));
        listRewrite.insertLast(newImport, null);
    }

    /** Each of {@code names}, as {@link #addImport(CompilationUnit, ASTRewrite, Name)}. */
    public static void addImports(CompilationUnit cu, ASTRewrite rewriter, Collection<? extends Name> names) {
        for (Name each : names) addImport(cu, rewriter, each);
    }

    /**
     * {@link #addImport(CompilationUnit, ASTRewrite, Name)}, first removing each single import of another type by the
     * same simple name (2026-11-29), for a write that replaces a whole value the host owns, a plugin's: the value
     * names the type as the plugin declares it now, so an import left from a package the plugin moved it out of could
     * only collide. Done before the already-imported check, so a file that holds both already loses the old one too.
     * Not for code the user writes, whose other lines may still mean the old type.
     */
    public static void addImportReplacing(CompilationUnit cu, ASTRewrite rewriter, Name name) {
        if (cu == null || !(name instanceof QualifiedName qualified)) return;
        if (!implicit(cu, qualified.getQualifier())) {
            ListRewrite listRewrite = rewriter.getListRewrite(cu, CompilationUnit.IMPORTS_PROPERTY);
            for (Object queued : listRewrite.getRewrittenList()) {
                ImportDeclaration imp = (ImportDeclaration) queued;
                if (imp.isOnDemand() || imp.isStatic() || ImportNodes.same(imp.getName(), name)) continue;
                if (ImportNodes.simple(imp.getName()).equals(ImportNodes.simple(name))) listRewrite.remove(imp, null);
            }
        }
        addImport(cu, rewriter, name);
    }

    /** Whether {@code cu} needs no import of a class in {@code pkg}: {@code java.lang}, or its own package. */
    private static boolean implicit(CompilationUnit cu, Name pkg) {
        return pkg.getFullyQualifiedName().equals("java.lang")
                || cu.getPackage() != null && ImportNodes.same(cu.getPackage().getName(), pkg);
    }

    /** Whether {@code cu} needs no import of {@code name}: implicit, or imported by name or by its package's star. */
    private static boolean skipped(CompilationUnit cu, QualifiedName name) {
        if (implicit(cu, name.getQualifier())) return true;
        for (Object each : cu.imports()) {
            ImportDeclaration imp = (ImportDeclaration) each;
            if (imp.isStatic()) continue;
            if (ImportNodes.same(imp.getName(), imp.isOnDemand() ? name.getQualifier() : name)) return true;
        }
        return false;
    }

    /**
     * {@code qualifiedName} as an import declaration spells it: {@code a.B.C} for the binary name
     * {@code a.B$C}, which is what the library index ({@code ClassInfo.getName()}) and {@link Class#getName()}
     * answer for a nested type. {@code import a.B$C;} does not compile. Null for a local or anonymous class
     * ({@code a.B$1}), which no import can name.
     */
    public static String importable(String qualifiedName) {
        if (qualifiedName == null || qualifiedName.indexOf('$') < 0) return qualifiedName;
        String[] nested = qualifiedName.split("\\$", -1);
        for (int i = 1; i < nested.length; i++) {
            if (nested[i].isEmpty() || Character.isDigit(nested[i].charAt(0))) return null;
        }
        return String.join(".", nested);
    }

    // addTemplatesImport stood here until 2026-09-01. It imported the project's generated `Templates` class,
    // deriving the base package from the file's own — and it existed because Studio wrote `Templates.YTUJ`
    // into bot source itself, at three call sites that are all gone now: the guarded switch's seed, its
    // factory, and ListHandler's ImageTemplate arm. A picture is the SDK plugin's concept, so a reference to
    // one is written by that plugin, through SlotContext.replaceWith, which carries its own imports.
    //
    // This was the last thing in Studio that named the SDK's picture-naming class.

    /** A class's import by the name a {@link Class} or a {@link ResolvedType} gave, binary or canonical. */
    private static void addQualified(CompilationUnit cu, ASTRewrite rewriter, String binaryOrCanonicalName) {
        String qualifiedClassName = importable(binaryOrCanonicalName);
        if (cu == null || qualifiedClassName == null || !qualifiedClassName.contains(".")) {
            return;
        }
        if (shouldSkipImport(cu, qualifiedClassName)) {
            return;
        }
        addImportInternal(cu, rewriter, qualifiedClassName);
    }

    /**
     * Resolves a simple class name to its fully-qualified name, in three ordered tiers:
     *
     * <ol>
     *   <li><b>the project's own sources</b> — a class the user wrote always wins over anything on a
     *       classpath, exactly as {@code javac} would resolve it;</li>
     *   <li><b>{@link SourceSet#ownerOf the bound libraries}</b> — the names the SDK (and any future plugin) owns.
     *       This is what
     *       makes the tier below safe, and it is the only tier that can supply a <em>sub-package</em> FQN
     *       ({@code api.vision.ImageFinder}) from a bare name;</li>
     *   <li><b>{@link #probeJdkPackages the JDK probe}</b> — a last resort for names like {@code Color} or
     *       {@code Duration} that no index carries.</li>
     * </ol>
     *
     * <p>Returns {@code null} when nothing matches, which the callers treat as "same package or already
     * available" and skip. Guessing wrong here writes an import that does not compile, so a miss is the
     * safer answer than a plausible one.
     */
    private static String resolveQualifiedName(String className, SourceSet sources) {
        // If already qualified, return as-is
        if (className.contains(".")) {
            return className;
        }

        // Tier 1: the project's own sources.
        if (sources != null) {
            for (Path file : sources.files().toList()) {
                if (SourceSet.className(file).equals(className)) {
                    // A file never drawn has no tree yet; a parse of its text says the same. Parameters.java is
                    // one (2026-10-13): in its own package, a block naming it needs this import.
                    CompilationUnit cu = sources.unit(file)
                            .or(() -> sources.text(file).map(text -> BotParser.syntax(sources.level(), text)))
                            .orElse(null);
                    if (cu != null && cu.getPackage() != null) {
                        return cu.getPackage().getName().getFullyQualifiedName() + "." + className;
                    }
                }
            }
        }

        // Tier 2: the plugins. Must precede the probe — Point/Window/Desktop/Text all collide with java.awt.
        String owned = sources == null ? null : sources.ownerOf(className).orElse(null);
        if (owned != null) {
            return owned;
        }

        // Tier 3: the JDK.
        return probeJdkPackages(className);
    }

    /**
     * The first package in {@link #JDK_PACKAGES} that actually declares {@code simpleName}, or {@code null}.
     *
     * <p>Loads with {@code initialize = false} and the <em>platform</em> class loader: this asks "does the JDK
     * declare this name?", so it must not see Studio's own classpath (where it would happily resolve some
     * unrelated internal class of the same name), and must not run a static initializer as a side effect of
     * the user typing a type name.
     */
    private static String probeJdkPackages(String simpleName) {
        String cached = JDK_PROBE_CACHE.computeIfAbsent(simpleName, name -> {
            for (String pkg : JDK_PACKAGES) {
                String candidate = pkg + "." + name;
                try {
                    Class.forName(candidate, false, ClassLoader.getPlatformClassLoader());
                    return candidate;
                } catch (ClassNotFoundException | LinkageError ignored) {
                    // Not in this package — try the next one.
                }
            }
            return NOT_FOUND;
        });
        return NOT_FOUND.equals(cached) ? null : cached;
    }

    /**
     * Checks if an import should be skipped (same package or already imported).
     */
    private static boolean shouldSkipImport(CompilationUnit cu, String qualifiedName) {
        if (qualifiedName.isEmpty()) return true;

        String targetPackage = packageOf(qualifiedName);

        // Unqualified (default package) imports are meaningless; java.lang is implicitly imported.
        if (targetPackage.isEmpty() || targetPackage.equals("java.lang")) {
            return true;
        }

        // Check if in same package
        if (cu.getPackage() != null) {
            String currentPackage = cu.getPackage().getName().getFullyQualifiedName();
            if (currentPackage.equals(targetPackage)) {
                return true;
            }
        }

        // Check existing imports
        return isAlreadyImported(cu, qualifiedName);
    }

    /** Package portion of a qualified name, or {@code ""} when it has no package (no dot). */
    private static String packageOf(String qualifiedName) {
        int lastDot = qualifiedName.lastIndexOf('.');
        return lastDot < 0 ? "" : qualifiedName.substring(0, lastDot);
    }

    /**
     * Checks if a class is already imported.
     */
    private static boolean isAlreadyImported(CompilationUnit cu, String qualifiedClassName) {
        List<ImportDeclaration> imports = cu.imports();

        for (ImportDeclaration imp : imports) {
            if (imp.isOnDemand()) {
                // e.g., java.util.*
                String packageName = imp.getName().getFullyQualifiedName();
                String targetPackage = packageOf(qualifiedClassName);
                if (packageName.equals(targetPackage)) {
                    return true; // Covered by wildcard
                }
            } else {
                // Exact match
                if (imp.getName().getFullyQualifiedName().equals(qualifiedClassName)) {
                    return true;
                }
            }
        }

        return false;
    }

    /**
     * Removes the on-demand-or-single import matching {@code qualifiedClassName}, if present.
     */
    public static void removeImport(CompilationUnit cu, ASTRewrite rewriter, String qualifiedClassName) {
        if (cu == null || qualifiedClassName == null) return;
        ListRewrite listRewrite = rewriter.getListRewrite(cu, CompilationUnit.IMPORTS_PROPERTY);
        for (Object o : cu.imports()) {
            ImportDeclaration imp = (ImportDeclaration) o;
            if (imp.getName().getFullyQualifiedName().equals(qualifiedClassName)) {
                listRewrite.remove(imp, null);
            }
        }
    }

    // repairSdkImports stood here until 2026-09-02, with two hard-coded package prefixes:
    // "com.botmaker.sdk.api." and "com.botmaker.shared.ocr.". It repointed a bot's stale import lines at
    // wherever the catalog said those simple names lived now, so that SDK 1.1.0's api reorganisation and
    // 1.2.0's move of the OCR package did not open every existing project with a wall of red.
    //
    // It goes because those two constants are the editor holding one library's package-move history, and
    // because the editor no longer resolves that library at all: with no bundled plugin the catalog it
    // consulted is empty until a project binds, and a repair that runs on open would have nothing to look
    // names up in. A renamed type is the bot author's @Migrate TYPE rule (2026-10-16); with none it is a
    // compile error on a line the user can read, which is the honest outcome and the one this method's own
    // javadoc preferred for unrecognised names anyway.

    /**
     * Internal method to add import declaration — once per rewrite: {@link #isAlreadyImported} reads the
     * original tree, so an import this same rewrite already queued (one per function a refactor marks) is
     * looked for in the rewritten list.
     */
    private static void addImportInternal(CompilationUnit cu, ASTRewrite rewriter, String qualifiedClassName) {
        ListRewrite listRewrite = rewriter.getListRewrite(cu, CompilationUnit.IMPORTS_PROPERTY);
        for (Object queued : listRewrite.getRewrittenList()) {
            ImportDeclaration imp = (ImportDeclaration) queued;
            if (!imp.isOnDemand() && imp.getName().getFullyQualifiedName().equals(qualifiedClassName)) return;
        }
        AST ast = cu.getAST();
        ImportDeclaration newImport = ast.newImportDeclaration();
        newImport.setName(ast.newName(qualifiedClassName));
        listRewrite.insertLast(newImport, null);
    }
}
