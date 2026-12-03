// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit;

import com.botmaker.java.edit.TakesWriter.Parameter;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.parse.JavaLevel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TakesWriterTest {

    private static String write(List<Parameter> parameters) {
        String source = TakesWriter.source(JavaLevel.LATEST, "com.demo", parameters);
        assertFalse(SourceParser.hasSyntaxErrors(SourceParser.parse(JavaLevel.LATEST, source)), source);
        return source;
    }

    @Test
    void oneSetterPerParameterWithItsKey() {
        List<Parameter> parameters = List.of(
                Parameter.settable("com.demo.params.bot.Google", "account", "com.demo.GoogleAccount"),
                Parameter.settable("com.demo.params.bot.Running", "doSetup", "boolean"));
        String source = write(parameters);
        assertTrue(source.startsWith("package com.demo.calls;"), source);
        assertTrue(source.contains("public Takes account(com.demo.GoogleAccount v)"), source);
        assertTrue(source.contains("return set(\"com.demo.params.bot.Google#account\", v);"), source);
        assertTrue(source.contains("public Takes doSetup(boolean v)"), source);
        assertEquals(source, write(parameters), "the same parameters write the same text");
    }

    @Test
    void twoGroupsWithOneMethodNameTakeTheirGroup() {
        String source = write(List.of(
                Parameter.settable("com.demo.params.bot.Google", "account", "com.demo.GoogleAccount"),
                Parameter.settable("com.demo.params.bot.Game", "account", "com.demo.GameAccount")));
        assertTrue(source.contains("public Takes googleAccount("), source);
        assertTrue(source.contains("public Takes gameAccount("), source);
        assertFalse(source.contains("public Takes account("), source);
    }

    @Test
    void aParameterNoCallerCanSetHasNoSetterAndASaidWhy() {
        String source = write(List.of(
                Parameter.settable("com.demo.params.bot.Run", "times", "int"),
                Parameter.fixed("com.demo.params.bot.Run", "plan", "com.demo.Plan", "a constant only the bot names")));
        assertTrue(source.contains("public Takes times(int v)"), source);
        assertFalse(source.contains("Takes plan("), source);
        assertTrue(source.contains("com.demo.params.bot.Run#plan: a constant only the bot names"), source);
    }

    @Test
    void noParametersIsAClassWithNoSetters() {
        String source = write(List.of());
        assertTrue(source.contains("public final class Takes"), source);
    }
}
