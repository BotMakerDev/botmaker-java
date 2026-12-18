// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.index;

import com.botmaker.bot.params.Choice;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The choices of a {@code @Choices} class read off the bot's bound trees (2026-12-18). */
class ChoiceReaderTest {

    @TempDir
    Path root;

    private static final String SEEN = """
            package com.bot.params.bot;

            import com.botmaker.bot.params.Facts;
            import com.botmaker.bot.params.Param;
            import java.util.List;

            @Param
            @Facts
            public final class Seen {
                public List<String> devices() { return List.of(); }
                public String last() { return ""; }
            }
            """;

    private static final String ACCOUNT = """
            package com.bot.params.bot;

            import com.botmaker.bot.params.Param;
            import java.util.List;

            @Param
            public final class Account {
                public List<String> codeDevices() { return List.of(); }
            }
            """;

    private List<ChoiceReader.Reading> read(String... choices) {
        StringBuilder body = new StringBuilder();
        for (String choice : choices) body.append("    ").append(choice).append('\n');
        String group = """
                package com.bot.params.bot;

                import com.botmaker.bot.params.Choice;
                import com.botmaker.bot.params.Choices;

                @Choices
                public final class Offered {
                """ + body + "}\n";
        Map<Path, String> sources = new LinkedHashMap<>();
        sources.put(root.resolve("com/bot/params/bot/Seen.java"), SEEN);
        sources.put(root.resolve("com/bot/params/bot/Account.java"), ACCOUNT);
        Path file = root.resolve("com/bot/params/bot/Offered.java");
        sources.put(file, group);
        BotIndex index = BotIndex.uncached(sources, List.of(botApi()), root);
        return index.read(units -> ChoiceReader.read(units.get(file), group));
    }

    private static String botApi() {
        try {
            return Path.of(Choice.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void readsTheFactAndTheParameterItRanks() {
        ChoiceReader.Reading choice = read("public Choice<String> devices() {"
                + " return Choice.from(Seen::devices).ranks(Account::codeDevices); }").getFirst();
        assertTrue(choice.reads(), choice.problem());
        assertEquals("com.bot.params.bot.Offered", choice.group());
        assertEquals("devices", choice.method());
        assertEquals(new ChoiceReader.Named("com.bot.params.bot.Seen", "devices"), choice.fact().orElseThrow());
        assertEquals(new ChoiceReader.Named("com.bot.params.bot.Account", "codeDevices"), choice.ranks().orElseThrow());
    }

    @Test
    void refusesWhatChoiceItselfWouldRefuse() {
        List<ChoiceReader.Reading> read = read(
                "public Choice<String> none() { return Choice.from(Seen::devices); }",
                "public Choice<String> notAFact() { return Choice.from(Account::codeDevices).ranks(Account::codeDevices); }",
                "public Choice<String> intoAFact() { return Choice.from(Seen::devices).ranks(Seen::devices); }");
        assertEquals(3, read.size());
        read.forEach(choice -> assertFalse(choice.reads(), choice.method()));
        assertTrue(read.get(0).problem().startsWith("ranks no parameter"), read.get(0).problem());
        assertTrue(read.get(1).problem().contains("names no list fact"), read.get(1).problem());
        assertTrue(read.get(2).problem().contains("names no list parameter"), read.get(2).problem());
    }
}
