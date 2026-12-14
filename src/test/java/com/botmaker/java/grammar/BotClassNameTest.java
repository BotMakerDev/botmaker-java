// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar;

import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.Name;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A class the bot declares is written as its file would name it, its outermost type imported — never by its full
 * name in the bot's code (2026-10-13).
 */
class BotClassNameTest {

    private static final AST AST_ = AST.newAST(AST.getJLSLatest(), false);

    private static List<String> named(List<Name> imports) {
        return imports.stream().map(Name::getFullyQualifiedName).toList();
    }

    @Test
    void aMemberTypeIsWrittenByItsOuterTypeWhichIsImported() {
        List<Name> imports = new ArrayList<>();
        assertEquals("Activities.Research",
                ValueTypes.botName(AST_, "com.firestone.plugins.sdk.Activities.Research", imports)
                        .getFullyQualifiedName());
        assertEquals(List.of("com.firestone.plugins.sdk.Activities"), named(imports));
    }

    @Test
    void aTopLevelTypeIsWrittenByItsSimpleName() {
        List<Name> imports = new ArrayList<>();
        assertEquals("Point", ValueTypes.botName(AST_, "com.example.bot.Point", imports).getFullyQualifiedName());
        assertEquals(List.of("com.example.bot.Point"), named(imports));
    }

    @Test
    void aNameWithNoPackageIsWrittenAsItIs() {
        List<Name> imports = new ArrayList<>();
        assertEquals("Subject.Outcomes", ValueTypes.botName(AST_, "Subject.Outcomes", imports).getFullyQualifiedName());
        assertEquals(List.of(), imports);
    }
}
