// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit;

import com.botmaker.java.edit.LinksFile.Entry;
import com.botmaker.java.edit.LinksFile.Ref;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.parse.JavaLevel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A bot's {@code calls/Links.java} (spec {@code 2026-11-30-linked-parameters-design.md}). */
class LinksFileTest {

    private static final String MINE = "com.mybot.params.bot.Google";
    private static final String SIGN_IN = "com.mybot.params.com_github_x.signin.Google";
    private static final String SIGN_OUT = "com.mybot.params.com_github_x.signout.Google";

    private static final List<Entry> TWO = List.of(
            new Entry(new Ref(MINE, "account"), List.of(new Ref(SIGN_IN, "account"), new Ref(SIGN_OUT, "account"))),
            new Entry(new Ref(MINE, "giveUpAfter"), List.of(new Ref(SIGN_IN, "patience"))));

    @Test
    void whatIsWrittenReadsBackEqual() {
        String source = LinksFile.source(JavaLevel.LATEST, "com.mybot", TWO);

        assertFalse(SourceParser.hasSyntaxErrors(SourceParser.parse(JavaLevel.LATEST, source)), source);
        assertTrue(source.startsWith("package com.mybot.calls;"), source);
        assertTrue(source.contains("import com.mybot.params.bot.Google;"), source);
        assertTrue(source.contains("public static final Link<?> ACCOUNT = Link.of(Google::account)"), source);
        assertTrue(source.contains(".into(" + SIGN_IN + "::account)"), source);
        assertTrue(source.contains(" GIVE_UP_AFTER = "), source);
        assertEquals(TWO, LinksFile.read(JavaLevel.LATEST, source));
        assertEquals(source, LinksFile.source(JavaLevel.LATEST, "com.mybot", TWO), "the same links write the same text");
    }

    @Test
    void clashingMethodNamesTakeTheirGroup() {
        String source = LinksFile.source(JavaLevel.LATEST, "com.mybot", List.of(
                new Entry(new Ref("com.mybot.params.bot.Game", "account"), List.of(new Ref(SIGN_IN, "login"))),
                new Entry(new Ref(MINE, "account"), List.of(new Ref(SIGN_IN, "account")))));

        assertTrue(source.contains(" GAME_ACCOUNT = "), source);
        assertTrue(source.contains(" GOOGLE_ACCOUNT = "), source);
        assertFalse(source.contains(" ACCOUNT = "), source);
    }

    @Test
    void noEntryReadsNothing() {
        assertEquals(List.of(), LinksFile.read(JavaLevel.LATEST, "package com.mybot.calls; public final class Links {}"));
        assertEquals(List.of(), LinksFile.read(JavaLevel.LATEST, "not java {"));
    }

    // theWrittenFileCompiles went with bot-api's Link (2026-12-03): no file written here compiles any more, and this
    // class goes in plan 2026-12-03-called-bot-inputs phase 4.
}
