// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit;

import com.botmaker.java.edit.helpers.AstRewriteHelper;
import com.botmaker.java.parse.BotParser;
import com.botmaker.java.parse.JavaLevel;
import com.botmaker.java.parse.SourceSet;
import com.botmaker.java.types.ResolvedType;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A project file never drawn has no tree yet: where it lives is read off a parse of its text. */
class ImportManagerSourcesTest {

    private static String importFor(String helperSource) {
        Path helper = Path.of("/bot/Helper.java");
        SourceSet sources = new SourceSet() {
            @Override public Stream<Path> files() { return Stream.of(helper); }
            @Override public Optional<CompilationUnit> unit(Path file) { return Optional.empty(); }
            @Override public Optional<String> text(Path file) { return Optional.of(helperSource); }
            @Override public List<String> classpath() { return List.of(); }
            @Override public Path sourceRoot() { return null; }
            @Override public JavaLevel level() { return JavaLevel.LATEST; }
        };
        String source = "package com.bot;\nclass Here {}\n";
        CompilationUnit here = BotParser.syntax(source);
        ASTRewrite rewriter = ASTRewrite.create(here.getAST());
        ImportManager.addImport(here, rewriter, ResolvedType.named("Helper"), sources);
        CompilationUnit written = BotParser.syntax(AstRewriteHelper.applyRewrite(rewriter, source));
        return written.imports().isEmpty() ? null : written.imports().getFirst().toString().strip();
    }

    @Test
    void aFileWithNoTreeIsImportedFromItsPackage() {
        assertEquals("import com.bot.tools.Helper;",
                importFor("/* package com.old; */\npackage com.bot.tools;\nclass Helper {}\n"));
    }

    /** A type its plugin moved: the bot's old import of its simple name would collide, so it goes. */
    @Test
    void anImportOfAnotherTypeByTheSameSimpleNameIsReplaced() {
        String source = "package com.bot;\nimport com.old.Where;\nimport java.util.List;\nclass Here {}\n";
        CompilationUnit here = BotParser.syntax(source);
        ASTRewrite rewriter = ASTRewrite.create(here.getAST());
        ImportManager.addImportReplacing(here, rewriter, here.getAST().newName("com.now.Where"));
        List<String> imports = BotParser.syntax(AstRewriteHelper.applyRewrite(rewriter, source)).imports().stream()
                .map(each -> each.toString().strip()).toList();

        assertEquals(List.of("import java.util.List;", "import com.now.Where;"), imports);

        String both = "package com.bot;\nimport com.old.Where;\nimport com.now.Where;\nclass Here {}\n";
        CompilationUnit twice = BotParser.syntax(both);
        ASTRewrite healing = ASTRewrite.create(twice.getAST());
        ImportManager.addImportReplacing(twice, healing, twice.getAST().newName("com.now.Where"));
        assertEquals(List.of("import com.now.Where;"), BotParser.syntax(AstRewriteHelper.applyRewrite(healing, both))
                .imports().stream().map(each -> each.toString().strip()).toList());
    }

    /** Code the user writes keeps the file's import: its other lines may still mean that type. */
    @Test
    void aPlainImportRemovesNothing() {
        String source = "package com.bot;\nimport java.util.List;\nclass Here {}\n";
        CompilationUnit here = BotParser.syntax(source);
        ASTRewrite rewriter = ASTRewrite.create(here.getAST());
        ImportManager.addImport(here, rewriter, here.getAST().newName("java.awt.List"));
        assertEquals(List.of("import java.util.List;", "import java.awt.List;"),
                BotParser.syntax(AstRewriteHelper.applyRewrite(rewriter, source)).imports().stream()
                        .map(each -> each.toString().strip()).toList());
    }

    @Test
    void aLineInsideATextBlockIsNoPackage() {
        assertEquals(null, importFor("""
                class Helper {
                    String how = \"""
                            package com.old;
                            \""";
                }
                """));
    }
}
