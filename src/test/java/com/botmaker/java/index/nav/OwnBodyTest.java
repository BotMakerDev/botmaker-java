// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.index.nav;

import com.botmaker.plugin.api.meta.Migrate;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which deprecated elements' own bodies say what replaces them, and how a bot writes it. */
class OwnBodyTest {

    private static final List<String> CLASSPATH =
            List.of(System.getProperty("java.class.path").split(File.pathSeparator));

    private static final String AREA = """
            package lib.api;

            import java.util.List;
            import com.botmaker.plugin.api.meta.Migrate;
            import static java.util.Objects.requireNonNullElse;

            public class Area {
                public static final int WIDE = 4;
                @Deprecated(forRemoval = true) public static final int BROAD = WIDE;
                @Deprecated(forRemoval = true) public static final int FIVE = 5;
                private int secret;
                public int size;

                public Area(int wide, int tall) {}
                @Deprecated(forRemoval = true) public Area(int side) { this(side, side + WIDE); }
                @Deprecated(forRemoval = true) public Area() { secret = 1; }

                public static Area of(int wide) { return new Area(wide, 1); }
                public Area members(List<String> members) { return this; }
                public void clear() {}

                @Deprecated(forRemoval = true)
                public Area holding(List<String> members) { return members(members); }
                @Deprecated(forRemoval = true)
                public Area same(String self) { return this.members(List.of(self)); }
                @Deprecated(forRemoval = true)
                public int total() { return size + WIDE; }
                @Deprecated(forRemoval = true)
                public static Area square(int side) { return of(requireNonNullElse(side, 1)); }
                @Deprecated(forRemoval = true)
                public void empty() { clear(); }
                @Deprecated(forRemoval = true)
                public final void nothing() {}
                @Deprecated(forRemoval = true)
                public void hook() {}

                @Deprecated(forRemoval = true)
                public int hidden() { return secret; }
                @Deprecated(forRemoval = true)
                public Area chained() { return holding(null); }
                @Deprecated(forRemoval = true)
                public Area again(int n) { return n == 0 ? this : again(n - 1); }
                @Deprecated(forRemoval = true)
                public int two() { int a = 1; return a; }
                @Deprecated(forRemoval = true)
                public <T> List<T> listed() { return new java.util.ArrayList<T>(); }
                @Deprecated(forRemoval = true)
                public String text() { return super.toString(); }
                @Deprecated(forRemoval = true)
                public Object made() { return new Object() {}; }
                @Deprecated(forRemoval = true)
                protected Area kept() { return this; }
                @Deprecated(forRemoval = true) @Migrate.Dropped("no more")
                public Area dropped() { return this; }
                @Deprecated
                public Area old() { return this; }
                @Deprecated(forRemoval = true)
                Area internal() { return this; }
            }
            """;

    private static Map<String, OwnBody> read(Map<String, String> sources, BiPredicate<String, String> nameable) {
        Map<String, OwnBody> out = new LinkedHashMap<>();
        for (OwnBody each : OwnBody.read(sources, CLASSPATH, nameable)) {
            out.put(each.name() + (each.kind() == Migrate.Kind.CONSTRUCTOR ? each.types().size() : ""), each);
        }
        return out;
    }

    private static Map<String, OwnBody> area() {
        return read(Map.of("lib/api/Area.java", AREA), (from, named) -> true);
    }

    private static void serves(OwnBody body, String text, String... imports) {
        assertNull(body.problem(), body::toString);
        assertEquals(text, body.body());
        assertEquals(Set.of(imports), body.imports());
    }

    @Test
    void aBodyIsWrittenAsABotWouldWriteIt() {
        Map<String, OwnBody> area = area();
        serves(area.get("holding"), "self.members(members)");
        assertEquals(List.of("self", "members"), area.get("holding").params());
        assertEquals(List.of("lib.api.Area", "java.util.List"), area.get("holding").types());
        assertTrue(area.get("holding").self());
        serves(area.get("same"), "self2.members(List.of(self))", "java.util.List");
        serves(area.get("total"), "self.size + Area.WIDE", "lib.api.Area");
        serves(area.get("square"), "Area.of(Objects.requireNonNullElse(side, 1))", "lib.api.Area",
                "java.util.Objects");
        serves(area.get("empty"), "self.clear();");
        assertTrue(area.get("empty").statement());
        serves(area.get("nothing"), "");
        serves(area.get("Area1"), "new Area(side, side + Area.WIDE)", "lib.api.Area");
        serves(area.get("BROAD"), "Area.WIDE", "lib.api.Area");
    }

    @Test
    void aBodyABotCannotWriteSaysWhy() {
        Map<String, OwnBody> area = area();
        assertEquals("it names secret, which is not public", area.get("hidden").problem());
        assertEquals("it names holding, which is deprecated for removal too", area.get("chained").problem());
        assertEquals("it names itself", area.get("again").problem());
        assertEquals("it is not one return", area.get("two").problem());
        assertEquals("it names its type parameter T", area.get("listed").problem());
        assertEquals("it names super", area.get("text").problem());
        assertEquals("it declares a class", area.get("made").problem());
        assertEquals("it does nothing, and a bot may override it", area.get("hook").problem());
        assertEquals("it is protected", area.get("kept").problem());
        assertEquals("it is not one this(…)", area.get("Area0").problem());
        assertEquals("its value is not another constant", area.get("FIVE").problem());
        for (String unlisted : List.of("dropped", "old", "internal", "of")) assertNull(area.get(unlisted), unlisted);
    }

    @Test
    void theRuleOwedIsWrittenWithTheElementsSignature() {
        Map<String, OwnBody> area = area();
        assertEquals("@Migrate(value=Area.class) static Area holding(@Migrate.Self Area self,List<String> members){ }",
                area.get("holding").skeleton());
        assertEquals("@Migrate(value=Area.class,kind=Migrate.Kind.FIELD) static int FIVE(){ }",
                area.get("FIVE").skeleton());
        assertEquals("@Migrate(value=Area.class,kind=Migrate.Kind.CONSTRUCTOR) static Area made(){ }",
                area.get("Area0").skeleton());
    }

    @Test
    void aTypeHasNoBodyAndItsStaticMembersServe() {
        Map<String, OwnBody> read = read(Map.of("lib/api/Words.java", """
                package lib.api;
                @Deprecated(forRemoval = true)
                public final class Words {
                    public static String of(int n) { return String.valueOf(n); }
                    public static Words none() { return new Words(); }
                    public int size() { return 0; }
                }
                """), (from, named) -> true);
        assertEquals(Set.of("Words", "of"), read.keySet());
        assertEquals("it is a whole type", read.get("Words").problem());
        serves(read.get("of"), "String.valueOf(n)", "java.lang.String");
    }

    @Test
    void aMemberOfADroppedTypeGoesWithItAndAGenericConstructorOwesARule() {
        Map<String, OwnBody> read = read(Map.of("lib/api/Old.java", """
                package lib.api;
                import com.botmaker.plugin.api.meta.Migrate;
                @Migrate.Dropped("gone")
                public class Old {
                    @Deprecated(forRemoval = true) public static int length(String s) { return s.length(); }
                    @Deprecated(forRemoval = true)
                    public static class Inner {
                        public static int size(String s) { return s.length(); }
                    }
                }
                """, "lib/api/Box.java", """
                package lib.api;
                public class Box<T> {
                    public Box(T value, int count) {}
                    @Deprecated(forRemoval = true) public Box(T value) { this(value, 1); }
                }
                """), (from, named) -> true);
        assertEquals(Set.of("Box1"), read.keySet());
        assertEquals("its type is generic", read.get("Box1").problem());
    }

    @Test
    void aPackageTheCallerKeepsFromABotIsNotNamed() {
        String tool = """
                package lib.plugin;
                public class Tool {
                    public static int size() { return 1; }
                    @Deprecated(forRemoval = true) public static int count() { return size(); }
                }
                """;
        String use = """
                package lib;
                public class Use {
                    @Deprecated(forRemoval = true) public static int used() { return lib.plugin.Tool.size(); }
                }
                """;
        Map<String, OwnBody> read = read(Map.of("lib/plugin/Tool.java", tool, "lib/Use.java", use),
                (from, named) -> !named.equals("lib.plugin") || from.equals("lib.plugin"));
        assertTrue(read.get("count").serves(), read::toString);
        assertEquals("it names Tool of lib.plugin, which is not for a bot", read.get("used").problem());
    }
}
