// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar;

import org.eclipse.jdt.core.dom.CompilationUnit;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.botmaker.java.parse.JavaLevel.LATEST;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a group of {@code params/} is to the tree: its parameters. */
class ParamDeclarationsTest {

    private static final String GROUP = """
            package com.refbot.params.bot;

            import com.botmaker.bot.params.Param;
            import java.time.Duration;

            @Param
            public class RunChoices {
                @Param.Shown(description = "Attempts before giving up")
                public int tries() { return 10; }

                public Duration rest() { return Duration.ofMinutes(1); }

                static int helper() { return 1; }

                private int hidden() { return 2; }

                public void act() {}

                public int sized(int n) { return n; }
            }
            """;

    @Test
    void aParameterIsANoArgumentNonVoidInstanceMethodWithABody() {
        CompilationUnit unit = SourceParser.parse(LATEST, GROUP);

        assertEquals(List.of("tries", "rest"), List.copyOf(ParamDeclarations.parameters(unit).keySet()));
        assertTrue(ParamDeclarations.isGroup(unit));
        assertFalse(ParamDeclarations.isGroup(SourceParser.parse(LATEST, "class Plain { int a() { return 1; } }")));
    }
}
