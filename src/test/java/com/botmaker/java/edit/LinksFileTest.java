// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit;

import com.botmaker.java.edit.LinksFile.Entry;
import com.botmaker.java.edit.LinksFile.Ref;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.parse.JavaLevel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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

    @Test
    void theWrittenFileCompiles(@TempDir Path root) throws IOException {
        Map<String, String> groups = Map.of(
                MINE, group(MINE, "String account() { return \"\"; }\n    public java.time.Duration giveUpAfter() {"
                        + " return java.time.Duration.ZERO; }"),
                SIGN_IN, group(SIGN_IN, "String account() { return \"\"; }\n    public java.time.Duration patience() {"
                        + " return java.time.Duration.ZERO; }"),
                SIGN_OUT, group(SIGN_OUT, "String account() { return \"\"; }"));
        List<String> files = new ArrayList<>();
        for (Map.Entry<String, String> each : groups.entrySet()) files.add(write(root, each.getKey(), each.getValue()));
        files.add(write(root, "com.mybot.calls.Links", LinksFile.source(JavaLevel.LATEST, "com.mybot", TWO)));

        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        List<String> args = new ArrayList<>(List.of("-d", root.resolve("out").toString(),
                "-cp", System.getProperty("java.class.path")));
        args.addAll(files);
        int exit = javac.run(null, null, errors, args.toArray(String[]::new));
        assertEquals(0, exit, errors.toString());
    }

    private static String group(String qualified, String members) {
        int dot = qualified.lastIndexOf('.');
        return "package " + qualified.substring(0, dot) + ";\n\nimport com.botmaker.bot.params.Param;\n\n@Param\npublic class "
                + qualified.substring(dot + 1) + " {\n    public " + members + "\n}\n";
    }

    private static String write(Path root, String qualified, String source) throws IOException {
        Path file = root.resolve(qualified.replace('.', '/') + ".java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, source);
        return file.toString();
    }
}
