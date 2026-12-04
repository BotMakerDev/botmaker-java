// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit;

import com.botmaker.java.edit.DeclaredInputs.Input;
import com.botmaker.java.parse.JavaLevel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeclaredInputsTest {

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

                public enum Plan { A }
            }
            """;

    private static List<Input> read(String... sources) {
        return DeclaredInputs.read(JavaLevel.LATEST, List.of(sources), name -> false);
    }

    @Test
    void listsSettableAndNamesWhyNot() {
        List<Input> inputs = read(GROUP);
        assertEquals(List.of("times", "names", "plan"), inputs.stream().map(Input::method).toList());
        assertEquals("int", inputs.get(0).type());
        assertEquals("java.util.List<java.lang.String>", inputs.get(1).type());
        assertTrue(inputs.get(0).settable());
        // Plan is a type of the bot's own: no caller has a name for it.
        assertFalse(inputs.get(2).settable());
        assertTrue(inputs.get(2).why().contains("this bot's own"), inputs.get(2).why());
        assertEquals("com.demo.params.bot.Run#times", inputs.get(0).key());
    }

    @Test
    void textThatIsNoGroupIsSkipped() {
        assertEquals(List.of(), read("package a; public class Plain { public int x() { return 1; } }", "not java {"));
    }

    @Test
    void clashingMethodNamesGetGroupPrefix() {
        List<Input> inputs = List.of(
                new Input("com.demo.params.bot.Google", "account", "com.demo.GoogleAccount", ""),
                new Input("com.demo.params.bot.Game", "account", "com.demo.GameAccount", ""),
                new Input("com.demo.params.bot.Run", "plan", "com.demo.Plan", "bot's own"),
                new Input("com.demo.params.bot.Run", "times", "int", ""));
        Map<Input, String> names = DeclaredInputs.names(inputs);
        assertEquals(List.of("googleAccount", "gameAccount", "times"), List.copyOf(names.values()));
        assertEquals(List.of(
                new DeclaredInputs.Setter("googleAccount", "com.demo.GoogleAccount", "com.demo.params.bot.Google#account"),
                new DeclaredInputs.Setter("gameAccount", "com.demo.GameAccount", "com.demo.params.bot.Game#account"),
                new DeclaredInputs.Setter("times", "int", "com.demo.params.bot.Run#times")),
                DeclaredInputs.setters(inputs));
    }
}
