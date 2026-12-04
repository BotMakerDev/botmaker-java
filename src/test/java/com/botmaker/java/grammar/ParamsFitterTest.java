// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar;

import com.botmaker.java.edit.helpers.AstRewriteHelper;
import com.botmaker.plugin.api.meta.Migrate;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static com.botmaker.java.parse.JavaLevel.LATEST;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a group of {@code params/} is to the tree: its parameters and its rename rules. */
class ParamsFitterTest {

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

        assertEquals(List.of("tries", "rest"), List.copyOf(ParamsFitter.parameters(unit).keySet()));
        assertTrue(ParamsFitter.isGroup(unit));
        assertFalse(ParamsFitter.isGroup(SourceParser.parse(LATEST, "class Plain { int a() { return 1; } }")));
    }

    @Test
    void aRuleItWritesIsOneItReads() {
        CompilationUnit unit = SourceParser.parse(LATEST, GROUP);
        AST ast = unit.getAST();
        TypeDeclaration group = (TypeDeclaration) unit.types().getFirst();
        MethodDeclaration tries = group.getMethods()[0];
        ASTRewrite rewrite = ASTRewrite.create(ast);
        rewrite.getListRewrite(group, TypeDeclaration.BODY_DECLARATIONS_PROPERTY)
                .insertLast(ParamsFitter.renameRule(ast, "RunChoices", "attempts", "tries", tries.getReturnType2()), null);
        ImportDeclaration migrate = ast.newImportDeclaration();
        migrate.setName(ast.newName(Migrate.class.getName()));
        rewrite.getListRewrite(unit, CompilationUnit.IMPORTS_PROPERTY).insertLast(migrate, null);
        String written = AstRewriteHelper.applyRewrite(rewrite, GROUP);

        TypeDeclaration back = (TypeDeclaration) SourceParser.parse(LATEST, written).types().getFirst();
        MethodDeclaration rule = back.getMethods()[back.getMethods().length - 1];
        assertEquals("attempts", rule.getName().getIdentifier());
        assertEquals(Optional.of("tries"), ParamsFitter.renameTarget(rule), written);
    }
}
