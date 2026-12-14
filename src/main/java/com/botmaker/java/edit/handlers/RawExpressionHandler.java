// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit.handlers;

import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.edit.helpers.AstRewriteHelper;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;

/**
 * Replaces an expression slot with a parsed Java <em>expression snippet</em> (e.g.
 * {@code com.example.plugin.CaptureSource.screen()}). Used where the exact source text is known up
 * front — a plugin's slot editor emits a fully-qualified inline call, which is simpler and more robust than
 * building the equivalent {@code MethodInvocation} AST by hand (a fully-qualified name needs no import mgmt).
 */
public final class RawExpressionHandler {

    private RawExpressionHandler() {}

    public static String replaceWithExpression(CompilationUnit cu, String originalCode,
                                               Expression toReplace, String exprCode) {
        if (exprCode == null || exprCode.isBlank()) return originalCode;
        AST ast = cu.getAST();
        Expression copied = SourceParser.expression(ast, exprCode);
        if (copied == null) return originalCode;
        ASTRewrite rewriter = ASTRewrite.create(ast);
        rewriter.replace(toReplace, copied, null);
        return AstRewriteHelper.applyRewrite(rewriter, originalCode);
    }
}
