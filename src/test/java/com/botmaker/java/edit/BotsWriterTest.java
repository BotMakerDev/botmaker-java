// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit;

import com.botmaker.bot.Coordinate;
import com.botmaker.bot.calls.CalledBot;
import com.botmaker.bot.params.ParamKey;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.parse.JavaLevel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BotsWriterTest {

    private static ParamKey key(String id) {
        return new ParamKey(Coordinate.of("com.github.BotMakerDev", "GoogleSignIn"), id);
    }

    private static final List<BotsWriter.Pinned> TWO = List.of(
            new BotsWriter.Pinned("BOTMAKER_GOOGLE_SIGN_IN",
                    CalledBot.from("com.github.BotMakerDev:botmaker-google-sign-in:1.2.0")),
            new BotsWriter.Pinned("GOOGLE_CHOOSE_ACCOUNT",
                    CalledBot.from("com.github.BotMakerDev:GoogleChooseAccount:1.1.0-SNAPSHOT")));

    @Test
    void oneConstantPerLink() {
        String source = BotsWriter.source(JavaLevel.LATEST, "com.swordxstaff", TWO);

        assertFalse(SourceParser.hasSyntaxErrors(SourceParser.parse(JavaLevel.LATEST, source)), source);
        assertTrue(source.startsWith("package com.swordxstaff.calls;"), source);
        assertTrue(source.contains("import com.botmaker.bot.calls.CalledBot;"), source);
        assertFalse(source.contains("import com.botmaker.bot.Coordinate;"), "no setter, no Coordinate: " + source);
        assertTrue(source.replaceAll("\\s+", " ").contains("public static final CalledBot BOTMAKER_GOOGLE_SIGN_IN ="
                + " CalledBot .from(\"com.github.BotMakerDev:botmaker-google-sign-in:1.2.0\");"), source);
        assertTrue(source.contains("    /**\n     * com.github.BotMakerDev:botmaker-google-sign-in"), source);
        assertTrue(source.contains("public static final CalledBot GOOGLE_CHOOSE_ACCOUNT"), source);
        assertTrue(source.contains("com.github.BotMakerDev:GoogleChooseAccount, pinned in the pom (1.1.0-SNAPSHOT)."),
                source);
        assertEquals(source, BotsWriter.source(JavaLevel.LATEST, "com.swordxstaff", TWO),
                "the same links write the same text");
    }

    @Test
    void twoCopiesOfOneBotAreTwoConstants() {
        String source = BotsWriter.source(JavaLevel.LATEST, "com.demo", List.of(
                new BotsWriter.Pinned("FARM_DEV", CalledBot.from("com.github.a:Farm:0.1.0-SNAPSHOT")),
                new BotsWriter.Pinned("FARM_0_2_0", CalledBot.from("com.github.a:Farm:0.2.0"))));

        assertFalse(SourceParser.hasSyntaxErrors(SourceParser.parse(JavaLevel.LATEST, source)), source);
        String flat = source.replaceAll("\\s+", "");
        assertTrue(flat.contains("FARM_DEV=CalledBot.from(\"com.github.a:Farm:0.1.0-SNAPSHOT\");"), source);
        assertTrue(flat.contains("FARM_0_2_0=CalledBot.from(\"com.github.a:Farm:0.2.0\");"), source);
        assertTrue(source.contains("public static FarmDev farmDev()"), source);
        assertTrue(source.contains("public static Farm0_2_0 farm0_2_0()"), source);
    }

    @Test
    void aBuilderPerBotWithTheSettersItsTakesHas() {
        List<DeclaredInputs.Setter> setters = DeclaredInputs.setters(List.of(
                new DeclaredInputs.Input(Optional.of(key("TIMES")), "Run", "times", "int", ""),
                new DeclaredInputs.Input(Optional.of(key("ACCOUNT")), "Run", "account", "com.demo.GoogleAccount", "")));
        String source = BotsWriter.source(JavaLevel.LATEST, "com.demo", List.of(new BotsWriter.Pinned(
                "GOOGLE_SIGN_IN", CalledBot.from("com.github.BotMakerDev:GoogleSignIn:1.0.0"), setters)));
        assertFalse(SourceParser.hasSyntaxErrors(SourceParser.parse(JavaLevel.LATEST, source)), source);
        assertTrue(source.contains("public static GoogleSignIn googleSignIn()"), source);
        assertTrue(source.contains("public GoogleSignIn times(int v)"), source);
        assertTrue(source.contains(
                "call = call.set(new ParamKey(Coordinate.of(\"com.github.BotMakerDev\", \"GoogleSignIn\"), \"ACCOUNT\"), v);"),
                source);
        assertTrue(source.contains("import com.botmaker.bot.Coordinate;"), source);
        assertTrue(source.contains("import com.botmaker.bot.params.ParamKey;"), source);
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
    void noLinksIsAnEmptyClass() {
        String source = BotsWriter.source(JavaLevel.LATEST, "com.demo", List.of());
        assertFalse(source.contains("import"), source);
        assertTrue(source.contains("public final class Bots"), source);
    }
}
