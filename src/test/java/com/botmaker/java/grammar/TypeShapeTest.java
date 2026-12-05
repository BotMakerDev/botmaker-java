// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar;

import com.botmaker.plugin.api.value.ComponentType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.lang.reflect.Type;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * A type's shape (plan {@code 2026-12-04-params-variants.md} phase 6): what two bots compare to share a plugin
 * parameter, read off each bot's own classes, never its plugin's version.
 */
class TypeShapeTest {

    @TempDir
    Path dir;

    public record Tone(int level, int reach) {}

    private static ComponentType<Tone> tone(List<Class<?>> parts) {
        return new ComponentType<>() {
            @Override public Class<Tone> type() { return Tone.class; }
            @Override public List<Class<?>> componentTypes() { return parts; }
            @Override public List<Object> components(Tone t) { return List.of(t.level(), t.reach()); }
            @Override public Tone build(List<Object> parts) { return new Tone(0, 0); }
        };
    }

    @Test
    void sameEnumSameShape() throws Exception {
        Class<?> mode = load("one", "public enum Mode { FAST, SLOW }", "shapes.Mode");

        TypeShape shape = TypeShape.of(mode, ValueGrammar.empty());
        assertEquals(new TypeShape.OfEnum("shapes.Mode", new TreeSet<>(List.of("FAST", "SLOW"))), shape);
        assertEquals(shape, TypeShape.of(mode, ValueGrammar.empty()));
    }

    @Test
    void addedConstantDiffers() throws Exception {
        Class<?> before = load("one", "public enum Mode { FAST, SLOW }", "shapes.Mode");
        Class<?> after = load("two", "public enum Mode { FAST, SLOW, IDLE }", "shapes.Mode");

        assertNotEquals(TypeShape.of(before, ValueGrammar.empty()), TypeShape.of(after, ValueGrammar.empty()));
    }

    @Test
    void addedFactoryDiffers() {
        ValueGrammar two = ValueGrammar.of(List.of(), List.of(tone(List.of(int.class, int.class))));
        ValueGrammar three = ValueGrammar.of(List.of(), List.of(tone(List.of(int.class, int.class, String.class))));

        TypeShape shape = TypeShape.of(Tone.class, two);
        assertEquals(TypeShape.OfCall.class, shape.getClass());
        assertEquals(shape, TypeShape.of(Tone.class, two));
        assertNotEquals(shape, TypeShape.of(Tone.class, three));
        assertNotEquals(shape, TypeShape.of(Tone.class, ValueGrammar.empty()), "a type no plugin writes is a name");
    }

    @Test
    void jdkTypeByName() throws NoSuchMethodException {
        assertEquals(new TypeShape.Named("java.lang.String"), TypeShape.of(String.class, ValueGrammar.empty()));
        assertEquals(new TypeShape.Named("int"), TypeShape.of(int.class, ValueGrammar.empty()));
        Type list = TypeShapeTest.class.getDeclaredMethod("names").getGenericReturnType();
        assertEquals(new TypeShape.Generic(new TypeShape.Named("java.util.List"),
                List.of(new TypeShape.Named("java.lang.String"))), TypeShape.of(list, ValueGrammar.empty()));
    }

    @Test
    void versionNotRead() throws Exception {
        String source = "public enum Mode { FAST, SLOW }";
        Class<?> v1 = load("v1", source, "shapes.Mode");
        Class<?> v2 = load("v2", source, "shapes.Mode");

        assertNotEquals(v1, v2, "two loaders, two classes");
        assertEquals(TypeShape.of(v1, ValueGrammar.empty()), TypeShape.of(v2, ValueGrammar.empty()));
    }

    @SuppressWarnings("unused")
    private static List<String> names() {
        return List.of();
    }

    /** {@code body} as {@code shapes/<name>.java}, compiled into its own folder and loaded by a loader of its own. */
    private Class<?> load(String version, String body, String binaryName) throws IOException, ClassNotFoundException {
        Path root = dir.resolve(version);
        Path file = root.resolve("shapes").resolve(binaryName.substring(binaryName.lastIndexOf('.') + 1) + ".java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "package shapes;\n" + body + "\n");
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertEquals(0, compiler.run(null, null, null, "-d", root.toString(), file.toString()));
        URLClassLoader loader = new URLClassLoader(new URL[]{root.toUri().toURL()},
                TypeShapeTest.class.getClassLoader());
        return Class.forName(binaryName, false, loader);
    }
}
