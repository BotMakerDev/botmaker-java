// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar;

import com.botmaker.java.parse.BotParser;
import org.eclipse.jdt.core.dom.Name;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A value written into another of the bot's files: its classes by simple name, each imported. */
class ShortNamesTest {

    private static final List<String> BOT = List.of("com.bot.Research", "com.bot.plugins.sdk.Activities",
            "com.bot.Flow");

    private static JavaValue imported(String source, String... imports) {
        JavaValue kept = JavaValue.parse(source).orElseThrow();
        List<Name> names = Stream.of(imports).map(kept.node().getAST()::newName).toList();
        return ShortNames.imported(new JavaValue(kept.node(), names, kept.source()), BOT);
    }

    private static List<String> named(JavaValue value) {
        return value.imports().stream().map(Name::getFullyQualifiedName).toList();
    }

    @Test
    void aBodyOfTheBotsImportsItsClass() {
        JavaValue written = imported("Flow.activity(Activities.Research.class, Research::body)",
                "com.botmaker.sdk.api.flow.Flow");
        assertEquals("Flow.activity(Activities.Research.class,Research::body)", written.node().toString());
        // Flow is the SDK's, as the value imports it, though the bot has a Flow of its own.
        assertEquals(List.of("com.botmaker.sdk.api.flow.Flow", "com.bot.plugins.sdk.Activities", "com.bot.Research"),
                named(written));
    }

    @Test
    void aFullNameIsWrittenShort() {
        JavaValue written = imported("Flow.activity(Activities.Research.class, "
                + "com.botmaker.sdk.api.flow.ActivityBody.none())");
        assertEquals("Flow.activity(Activities.Research.class,ActivityBody.none())", written.node().toString());
        assertEquals(List.of("com.bot.Flow", "com.bot.plugins.sdk.Activities", "com.botmaker.sdk.api.flow.ActivityBody"),
                named(written));
    }

    @Test
    void aWholeValueIsANameToo() {
        assertEquals("ActivityBody", imported("com.botmaker.sdk.api.flow.ActivityBody").node().toString());
        JavaValue field = imported("settings.DEFAULT");
        assertEquals("settings.DEFAULT", field.node().toString(), "a variable's field, not a package's class");
        assertEquals(List.of(), field.imports());
    }

    @Test
    void aNameTakenByAnotherClassStaysFull() {
        JavaValue written = imported("other.Research.go(com.x.Research::body)", "com.y.Research");
        assertEquals("other.Research.go(com.x.Research::body)", written.node().toString());
        assertEquals(List.of("com.y.Research"), named(written));
    }

    /**
     * A file's own type hides an import of its name inside it (2026-12-01: GoogleSignOut's {@code Screens.Account}
     * screen hid the SDK's {@code Account}, and {@code Account::login} named the screen).
     */
    @Test
    void aNameTheFileDeclaresIsWrittenInFull() {
        var unit = BotParser.syntax("package com.bot; public final class Screens {"
                + " public static final class Account {} }");
        JavaValue value = imported("Pick.where(Shapes.Row::email, Account::login)",
                "com.botmaker.sdk.api.signin.Account", "com.botmaker.sdk.api.screens.Pick");
        JavaValue fitted = ShortNames.fittedTo(value, unit);
        assertEquals("Pick.where(Shapes.Row::email,com.botmaker.sdk.api.signin.Account::login)",
                fitted.node().toString());
        assertEquals(List.of("com.botmaker.sdk.api.screens.Pick"), named(fitted));
        assertEquals(value, ShortNames.fittedTo(value, BotParser.syntax("package com.bot; class Other {}")),
                "a file that hides nothing takes the value as it is");
    }
}
