// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit;

import com.botmaker.bot.calls.CalledBot;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.parse.JavaLevel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BotsWriterTest {

    @Test
    void oneConstantPerBot() {
        String source = BotsWriter.source(JavaLevel.LATEST, "com.swordxstaff", List.of(
                new BotsWriter.Pinned(CalledBot.from("com.github.BotMakerDev:botmaker-google-sign-in"), "1.2.0"),
                new BotsWriter.Pinned(CalledBot.from("com.github.BotMakerDev:GoogleChooseAccount"), "1.1.0-SNAPSHOT")));

        assertFalse(SourceParser.hasSyntaxErrors(SourceParser.parse(JavaLevel.LATEST, source)), source);
        assertTrue(source.startsWith("package com.swordxstaff.calls;"), source);
        assertTrue(source.contains("import com.botmaker.bot.calls.CalledBot;"), source);
        assertTrue(source.contains("public static final CalledBot BOTMAKER_GOOGLE_SIGN_IN"), source);
        assertTrue(source.contains("from(\"com.github.BotMakerDev:botmaker-google-sign-in\");"), source);
        assertTrue(source.contains("    /**\n     * com.github.BotMakerDev:botmaker-google-sign-in"), source);
        assertTrue(source.contains("public static final CalledBot GOOGLE_CHOOSE_ACCOUNT"), source);
        assertTrue(source.contains("com.github.BotMakerDev:GoogleChooseAccount, pinned in the pom (1.1.0-SNAPSHOT)."),
                source);
        assertEquals(source, BotsWriter.source(JavaLevel.LATEST, "com.swordxstaff", List.of(
                new BotsWriter.Pinned(CalledBot.from("com.github.BotMakerDev:botmaker-google-sign-in"), "1.2.0"),
                new BotsWriter.Pinned(CalledBot.from("com.github.BotMakerDev:GoogleChooseAccount"), "1.1.0-SNAPSHOT"))),
                "the same links write the same text");
    }

    @Test
    void aBuilderPerBotWithTheSettersItsTakesHas() {
        String takes = TakesWriter.source(JavaLevel.LATEST, "com.signin", List.of(
                TakesWriter.Parameter.settable("com.signin.params.bot.Run", "times", "int"),
                TakesWriter.Parameter.settable("com.signin.params.bot.Run", "account", "com.demo.GoogleAccount")));
        List<TakesWriter.Setter> setters = TakesWriter.read(JavaLevel.LATEST, takes);
        assertEquals(List.of(
                new TakesWriter.Setter("times", "int", "com.signin.params.bot.Run#times"),
                new TakesWriter.Setter("account", "com.demo.GoogleAccount", "com.signin.params.bot.Run#account")),
                setters);
        String source = BotsWriter.source(JavaLevel.LATEST, "com.demo", List.of(new BotsWriter.Pinned(
                CalledBot.from("com.github.BotMakerDev:GoogleSignIn"), "1.0.0", setters)));
        assertFalse(SourceParser.hasSyntaxErrors(SourceParser.parse(JavaLevel.LATEST, source)), source);
        assertTrue(source.contains("public static GoogleSignIn googleSignIn()"), source);
        assertTrue(source.contains("public GoogleSignIn times(int v)"), source);
        assertTrue(source.contains("call = call.set(\"com.signin.params.bot.Run#account\", v);"), source);
        assertTrue(source.contains("public CallResult run()"), source);
    }

    @Test
    void namesAreUpperSnake() {
        assertEquals("SWORD_X_STAFF", BotsWriter.constantName("SwordXStaff"));
        assertEquals("GOOGLE_SIGN_OUT", BotsWriter.constantName("google_sign.out"));
        assertEquals("BOT_2048", BotsWriter.constantName("2048"));
        assertEquals("HTTP_BOT", BotsWriter.constantName("HTTPBot"));
    }

    @Test
    void twoBotsOfOneNameTakeTheirOwners() {
        String source = BotsWriter.source(JavaLevel.LATEST, "com.demo", List.of(
                new BotsWriter.Pinned(CalledBot.from("com.github.a:Farm"), "1.0.0"),
                new BotsWriter.Pinned(CalledBot.from("com.github.b:Farm"), "1.0.0")));
        assertTrue(source.contains(" FARM = "), source);
        assertTrue(source.contains(" B_FARM = "), source);
    }

    @Test
    void noLinksIsAnEmptyClass() {
        String source = BotsWriter.source(JavaLevel.LATEST, "com.demo", List.of());
        assertFalse(source.contains("import"), source);
        assertTrue(source.contains("public final class Bots"), source);
    }
}
