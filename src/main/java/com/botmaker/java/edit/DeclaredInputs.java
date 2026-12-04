// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit;

import com.botmaker.bot.params.ParamKey;
import com.botmaker.java.grammar.BotAnnotation;
import com.botmaker.java.grammar.ParamDeclarations;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.grammar.TypeNodes;
import com.botmaker.java.parse.JavaLevel;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.eclipse.jdt.core.dom.SimpleType;
import org.eclipse.jdt.core.dom.Type;
import org.eclipse.jdt.core.dom.TypeDeclaration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * What a bot's declarations let a caller give (spec {@code 2026-12-04-params-variants-design.md}): the {@code @Param}
 * methods of its groups, read off the sources and never run. A caller's {@code calls/Bots.java} writes a builder from
 * them, each setter sending the parameter's {@link ParamKey}; nothing is generated in the called bot. A parameter
 * with no known mark, or whose type the called bot declares itself, has no setter, and says why.
 */
public final class DeclaredInputs {

    /** The package segment a bot's parameter groups sit under: {@code <base>.params.bot}. */
    private static final String PARAMS = "params";

    private DeclaredInputs() {}

    /**
     * One parameter of the bot.
     *
     * @param key    its identity, which a call sends; empty when it carries no mark the host knows
     * @param group  its group class's simple name, which tells two setters of one method name apart
     * @param method its method's name
     * @param type   its type as Java, every class whole: {@code int}, {@code java.util.List<a.Point>}
     * @param why    empty when a caller can set it; otherwise the words saying why not
     */
    public record Input(Optional<ParamKey> key, String group, String method, String type, String why) {

        public Input {
            Objects.requireNonNull(key, "key");
            why = why == null ? "" : why;
            if (why.isEmpty() && key.isEmpty()) throw new IllegalArgumentException(method + " has no key to send");
        }

        public boolean settable() {
            return why.isEmpty();
        }
    }

    /** A setter of a caller's builder: its name, its type as written, and the key it sends. */
    public record Setter(String name, String type, ParamKey key) {}

    /**
     * Every parameter of the {@code @Param} groups among {@code sources}, each settable or said why not.
     *
     * @param sources the declarations' Java texts, in the order they are listed
     * @param known   whether a class name is a type some plugin or this process knows, which an on-demand import
     *                takes a type from
     * @param keyOf   a parameter method's identity, read off its one mark; empty with none the host knows, or several
     */
    public static List<Input> read(JavaLevel level, List<String> sources, Predicate<String> known,
                                   Function<MethodDeclaration, Optional<ParamKey>> keyOf) {
        List<Input> out = new ArrayList<>();
        for (String text : sources) {
            CompilationUnit unit = SourceParser.parse(level, text);
            if (SourceParser.hasSyntaxErrors(unit) || unit.getPackage() == null) continue;
            Name pack = unit.getPackage().getName();
            Optional<Name> base = base(pack);
            for (Object each : unit.types()) {
                if (!(each instanceof TypeDeclaration group) || group.isInterface()
                        || BotAnnotation.PARAM.on(group) == null) {
                    continue;
                }
                for (MethodDeclaration method : group.getMethods()) {
                    if (!ParamDeclarations.isParameter(method) || method.getReturnType2() == null) continue;
                    String type = wholeName(unit, method.getReturnType2(), pack.getFullyQualifiedName(), known);
                    out.add(input(level, group.getName().getIdentifier(), method, keyOf.apply(method), type, base));
                }
            }
        }
        return out;
    }

    private static Input input(JavaLevel level, String group, MethodDeclaration method, Optional<ParamKey> key,
                               String type, Optional<Name> base) {
        String name = method.getName().getIdentifier();
        if (key.isEmpty()) {
            return new Input(key, group, name, type, group + "." + name
                    + "() carries no mark this host knows, so a caller has no key for it");
        }
        if (base.isPresent() && classesOf(level, type).stream().anyMatch(each -> under(each, base.get()))) {
            return new Input(key, group, name, type, "its type, " + type
                    + ", is this bot's own, which a caller has no name for");
        }
        return new Input(key, group, name, type, "");
    }

    /** The bot's base package: what stands before the leftmost {@code params} segment of {@code pack}. */
    private static Optional<Name> base(Name pack) {
        Optional<Name> found = Optional.empty();
        for (Name at = pack; at instanceof QualifiedName qualified; at = qualified.getQualifier()) {
            if (qualified.getQualifier() instanceof QualifiedName above && above.getName().getIdentifier().equals(PARAMS)) {
                found = Optional.of(above.getQualifier());
            } else if (qualified.getName().getIdentifier().equals(PARAMS)) {
                found = Optional.of(qualified.getQualifier());
            }
        }
        return found;
    }

    /** Whether {@code name} is a class in {@code pack} or below it. */
    private static boolean under(Name name, Name pack) {
        for (Name at = name; at instanceof QualifiedName qualified; at = qualified.getQualifier()) {
            if (qualified.getQualifier().getFullyQualifiedName().equals(pack.getFullyQualifiedName())) return true;
        }
        return false;
    }

    /** Every class name the whole type {@code written} names, generics and arrays included. */
    private static List<Name> classesOf(JavaLevel level, String written) {
        Type type = SourceParser.type(level, written);
        if (type == null) return List.of();
        List<Name> out = new ArrayList<>();
        type.accept(new ASTVisitor() {
            @Override
            public boolean visit(SimpleType simple) {
                out.add(simple.getName());
                return true;
            }
        });
        return out;
    }

    /** Its type as another file writes it, every class whole; a name its file did not make whole is looked for in turn. */
    private static String wholeName(CompilationUnit unit, Type type, String pkg, Predicate<String> known) {
        return TypeNodes.wholeName(type, bare -> {
            // A nested name, Map.Entry, is made whole by its first segment.
            int dot = bare.indexOf('.');
            String first = dot < 0 ? bare : bare.substring(0, dot);
            String rest = bare.substring(first.length());
            String found = javaLang(first);
            if (found == null) {
                for (Object each : unit.imports()) {
                    ImportDeclaration imp = (ImportDeclaration) each;
                    if (!imp.isOnDemand() || imp.isStatic()) continue;
                    String candidate = qualified(imp.getName().getFullyQualifiedName(), first);
                    if (known.test(candidate)) {
                        found = candidate;
                        break;
                    }
                }
            }
            return (found != null ? found : qualified(pkg, first)) + rest;
        });
    }

    private static String qualified(String pkg, String bare) {
        return pkg.isEmpty() ? bare : pkg + "." + bare;
    }

    private static String javaLang(String simple) {
        try {
            Class.forName("java.lang." + simple, false, DeclaredInputs.class.getClassLoader());
            return "java.lang." + simple;
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }

    /**
     * The setter each settable input gets, in order: its method's name; where two groups have a method of one name,
     * the group's simple name first ({@code googleAccount}, {@code gameAccount}).
     */
    public static Map<Input, String> names(List<Input> inputs) {
        Map<String, Integer> uses = new HashMap<>();
        for (Input input : inputs) if (input.settable()) uses.merge(input.method(), 1, Integer::sum);
        Map<Input, String> out = new LinkedHashMap<>();
        Set<String> taken = new HashSet<>();
        for (Input input : inputs) {
            if (!input.settable()) continue;
            String name = uses.get(input.method()) > 1 ? prefixed(input) : input.method();
            for (int n = 2; !taken.add(name); n++) name = prefixed(input) + n;
            out.put(input, name);
        }
        return out;
    }

    /** {@link #names} as setters. */
    public static List<Setter> setters(List<Input> inputs) {
        List<Setter> out = new ArrayList<>();
        names(inputs).forEach((input, name) -> out.add(new Setter(name, input.type(), input.key().orElseThrow())));
        return out;
    }

    private static String prefixed(Input input) {
        String simple = input.group();
        String method = input.method();
        return simple.substring(0, 1).toLowerCase(Locale.ROOT) + simple.substring(1)
                + method.substring(0, 1).toUpperCase(Locale.ROOT) + method.substring(1);
    }

    /** {@code written}, any type with its names whole, as a node of {@code ast}: generics and arrays too. */
    static Type typeOf(AST ast, String written) {
        Type parsed = SourceParser.type(JavaLevel.of(ast), written);
        if (parsed == null) throw new IllegalArgumentException("not a type: " + written);
        return JavaLevel.copy(ast, parsed);
    }
}
