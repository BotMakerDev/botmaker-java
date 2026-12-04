// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit;

import com.botmaker.bot.Coordinate;
import com.botmaker.bot.params.ParamKey;
import com.botmaker.java.edit.DeclaredInputs.Input;
import com.botmaker.java.parse.JavaLevel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeclaredInputsTest {

    private static final Coordinate BOT = Coordinate.of("com.demo", "Demo");

    private static final String GROUP = """
            package com.demo.params.bot;

            import com.botmaker.bot.params.Param;
            import java.util.List;

            @Param
            public class Run {
                public int times() {
                    return 3;
                }

                public List<String> names() {
                    return List.of();
                }

                public Plan plan() {
                    return Plan.A;
                }

                public int unmarked() {
                    return 0;
                }

                public enum Plan { A }
            }
            """;

    private static ParamKey key(String id) {
        return new ParamKey(BOT, id);
    }

    /** Every method but {@code unmarked} keyed by its name in capitals, as a mark would key it. */
    private static List<Input> read(String... sources) {
        return DeclaredInputs.read(JavaLevel.LATEST, List.of(sources), name -> false, method -> {
            String name = method.getName().getIdentifier();
            return name.equals("unmarked") ? Optional.empty() : Optional.of(key(name.toUpperCase(Locale.ROOT)));
        });
    }

    @Test
    void listsSettableAndNamesWhyNot() {
        List<Input> inputs = read(GROUP);
        assertEquals(List.of("times", "names", "plan", "unmarked"), inputs.stream().map(Input::method).toList());
        assertEquals("int", inputs.get(0).type());
        assertEquals("java.util.List<java.lang.String>", inputs.get(1).type());
        assertTrue(inputs.get(0).settable());
        assertTrue(inputs.get(1).settable());
        assertEquals(Optional.of(key("TIMES")), inputs.get(0).key());
        assertEquals("Run", inputs.get(0).group());
        // Plan is a type of the bot's own: no caller has a name for it.
        assertFalse(inputs.get(2).settable());
        assertTrue(inputs.get(2).why().contains("this bot's own"), inputs.get(2).why());
        // No mark, no key to send.
        assertFalse(inputs.get(3).settable());
        assertTrue(inputs.get(3).why().contains("no mark"), inputs.get(3).why());
    }

    @Test
    void textThatIsNoGroupIsSkipped() {
        assertEquals(List.of(), read("package a; public class Plain { public int x() { return 1; } }", "not java {"));
    }

    @Test
    void clashingMethodNamesGetGroupPrefix() {
        List<Input> inputs = List.of(
                new Input(Optional.of(key("GOOGLE")), "Google", "account", "com.demo.GoogleAccount", ""),
                new Input(Optional.of(key("GAME")), "Game", "account", "com.demo.GameAccount", ""),
                new Input(Optional.of(key("PLAN")), "Run", "plan", "com.demo.Plan", "bot's own"),
                new Input(Optional.of(key("TIMES")), "Run", "times", "int", ""));
        Map<Input, String> names = DeclaredInputs.names(inputs);
        assertEquals(List.of("googleAccount", "gameAccount", "times"), List.copyOf(names.values()));
        assertEquals(List.of(
                new DeclaredInputs.Setter("googleAccount", "com.demo.GoogleAccount", key("GOOGLE")),
                new DeclaredInputs.Setter("gameAccount", "com.demo.GameAccount", key("GAME")),
                new DeclaredInputs.Setter("times", "int", key("TIMES"))),
                DeclaredInputs.setters(inputs));
    }
}
