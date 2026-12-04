// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit;

import com.botmaker.java.grammar.BotAnnotation;
import com.botmaker.java.grammar.ParamDeclarations;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.grammar.TypeNodes;
import com.botmaker.java.parse.JavaLevel;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.Type;
import org.eclipse.jdt.core.dom.TypeDeclaration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What a bot's declarations let a caller give (spec {@code 2026-12-04-per-run-values-design.md}): the {@code @Param}
 * methods of its groups, read off the sources and never run. A caller's {@code calls/Bots.java} writes a builder from
 * them; nothing is generated in the called bot. A parameter whose type the called bot declares itself has no setter,
 * and says why.
 */
public final class DeclaredInputs {

    /** Everything between the class names of a written type: {@code <}, {@code ,}, {@code ? extends}, {@code []}. */
    private static final Pattern BETWEEN_NAMES = Pattern.compile("[^\\w.$]+");

    private DeclaredInputs() {}

    /**
     * One parameter of the bot.
     *
     * @param group  its group's qualified name
     * @param method its method's name
     * @param type   its type as Java, every class whole: {@code int}, {@code java.util.List<a.Point>}
     * @param why    empty when a caller can set it; otherwise the words saying why not
     */
    public record Input(String group, String method, String type, String why) {

        public Input {
            why = why == null ? "" : why;
        }

        /** The key a call sends: {@code pkg.Group#method}. */
        public String key() {
            return group + "#" + method;
        }

        public boolean settable() {
            return why.isEmpty();
        }
    }

    /** A setter of a caller's builder: its name, its type as written, and the key it sends. */
    public record Setter(String name, String type, String key) {}

    /**
     * Every parameter of the {@code @Param} groups among {@code sources}, each settable or said why not.
     *
     * @param sources the declarations' Java texts, in the order they are listed
     * @param known   whether a class name is a type some plugin or this process knows, which an on-demand import
     *                takes a type from
     */
    public static List<Input> read(JavaLevel level, List<String> sources, Predicate<String> known) {
        List<Input> out = new ArrayList<>();
        for (String text : sources) {
            CompilationUnit unit = SourceParser.parse(level, text);
            if (SourceParser.hasSyntaxErrors(unit) || unit.getPackage() == null) continue;
            String pack = unit.getPackage().getName().getFullyQualifiedName();
            for (Object each : unit.types()) {
                if (!(each instanceof TypeDeclaration group) || group.isInterface()
                        || BotAnnotation.PARAM.on(group) == null) {
                    continue;
                }
                String owner = pack + "." + group.getName().getIdentifier();
                for (MethodDeclaration method : group.getMethods()) {
                    if (!ParamDeclarations.isParameter(method) || method.getReturnType2() == null) continue;
                    out.add(input(owner, method, wholeName(unit, method.getReturnType2(), pack, known)));
                }
            }
        }
        return out;
    }

    private static Input input(String owner, MethodDeclaration method, String type) {
        String name = method.getName().getIdentifier();
        int params = owner.indexOf(".params.");
        String own = params < 0 ? null : owner.substring(0, params + 1);
        if (own != null && Stream.of(BETWEEN_NAMES.split(type)).anyMatch(each -> each.startsWith(own))) {
            return new Input(owner, name, type, "its type, " + type
                    + ", is this bot's own, which a caller has no name for");
        }
        return new Input(owner, name, type, "");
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
        names(inputs).forEach((input, name) -> out.add(new Setter(name, input.type(), input.key())));
        return out;
    }

    private static String prefixed(Input input) {
        String simple = input.group().substring(input.group().lastIndexOf('.') + 1);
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
