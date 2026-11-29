// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit;

import com.botmaker.bot.calls.CalledBot;
import com.botmaker.java.edit.helpers.AstRewriteHelper;
import com.botmaker.java.edit.helpers.CommentText;
import com.botmaker.java.grammar.SourceFormatter;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.parse.JavaLevel;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.FieldDeclaration;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.Javadoc;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.PackageDeclaration;
import org.eclipse.jdt.core.dom.StringLiteral;
import org.eclipse.jdt.core.dom.TagElement;
import org.eclipse.jdt.core.dom.TextElement;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;
import org.eclipse.jdt.core.dom.rewrite.ListRewrite;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * A bot's {@code <base>.calls.Bots}, written by the host before each compile from the pom's bot links (spec
 * {@code 2026-11-29-bot-contract-design.md} §5.3): one {@code public static final CalledBot} per linked bot, named
 * UPPER_SNAKE after its artifactId, so a call names a constant and unlinking a bot fails every call of it at compile
 * time. Built as a JDT tree; never edited by hand.
 */
public final class BotsWriter {

    /** The class's simple name and the package below the bot's base package it lives in. */
    public static final String CLASS = "Bots";
    public static final String PACKAGE = "calls";

    /** A bot the pom links, at the version it pins. */
    public record Pinned(CalledBot bot, String version) {}

    private BotsWriter() {}

    /** The whole text of {@code <basePackage>.calls.Bots} naming {@code bots}, in their order. */
    public static String source(JavaLevel level, String basePackage, List<Pinned> bots) {
        // Inserted into an empty unit by a rewrite, so each node is laid out as an edit's is, javadoc included.
        CompilationUnit cu = SourceParser.parse(level, "");
        AST ast = cu.getAST();
        ASTRewrite rewrite = ASTRewrite.create(ast);
        PackageDeclaration pkg = ast.newPackageDeclaration();
        pkg.setName(ast.newName(basePackage + "." + PACKAGE));
        rewrite.set(cu, CompilationUnit.PACKAGE_PROPERTY, pkg, null);
        if (!bots.isEmpty()) {
            ImportDeclaration imp = ast.newImportDeclaration();
            imp.setName(ast.newName(CalledBot.class.getName()));
            rewrite.getListRewrite(cu, CompilationUnit.IMPORTS_PROPERTY).insertLast(imp, null);
        }
        TypeDeclaration type = ast.newTypeDeclaration();
        type.setName(ast.newSimpleName(CLASS));
        type.setJavadoc(javadoc(ast, "The bots this bot calls, one per link in its pom: written by BotMaker before"
                + " each compile, never by hand."));
        type.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PUBLIC_KEYWORD));
        type.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.FINAL_KEYWORD));
        MethodDeclaration hidden = ast.newMethodDeclaration();
        hidden.setConstructor(true);
        hidden.setName(ast.newSimpleName(CLASS));
        hidden.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PRIVATE_KEYWORD));
        hidden.setBody(ast.newBlock());
        type.bodyDeclarations().add(hidden);
        rewrite.getListRewrite(cu, CompilationUnit.TYPES_PROPERTY).insertLast(type, null);
        String skeleton = SourceFormatter.format(level, AstRewriteHelper.applyRewrite(rewrite, ""));
        // The constants go into the class as it is written, so each one's javadoc is laid out as a member's.
        CompilationUnit written = SourceParser.parse(level, skeleton);
        ASTRewrite members = ASTRewrite.create(written.getAST());
        ListRewrite body = members.getListRewrite((TypeDeclaration) written.types().getFirst(),
                TypeDeclaration.BODY_DECLARATIONS_PROPERTY);
        Set<String> taken = new HashSet<>();
        int at = 0;
        for (Pinned pinned : bots) {
            body.insertAt(constant(written.getAST(), pinned, uniqueName(pinned.bot(), taken)), at++, null);
        }
        return SourceFormatter.format(level, AstRewriteHelper.applyRewrite(members, skeleton));
    }

    /** {@code artifactId} in UPPER_SNAKE: {@code botmaker-google-sign-in} and {@code BotmakerGoogleSignIn} alike. */
    public static String constantName(String artifactId) {
        StringBuilder out = new StringBuilder();
        char previous = 0;
        for (int i = 0; i < artifactId.length(); i++) {
            char c = artifactId.charAt(i);
            if (!Character.isLetterOrDigit(c)) {
                if (!out.isEmpty() && out.charAt(out.length() - 1) != '_') out.append('_');
                previous = 0;
                continue;
            }
            char next = i + 1 < artifactId.length() ? artifactId.charAt(i + 1) : 0;
            boolean wordStarts = Character.isUpperCase(c) && previous != 0
                    && (Character.isLowerCase(previous) || Character.isDigit(previous)
                    || (Character.isUpperCase(previous) && Character.isLowerCase(next)));
            if (wordStarts && out.charAt(out.length() - 1) != '_') out.append('_');
            out.append(Character.toUpperCase(c));
            previous = c;
        }
        String name = out.toString().replaceAll("_+$", "");
        if (name.isEmpty() || !Character.isJavaIdentifierStart(name.charAt(0))) name = "BOT_" + name;
        return name;
    }

    /** The artifactId's name, or, when two linked bots share one, the second prefixed by its owner. */
    private static String uniqueName(CalledBot bot, Set<String> taken) {
        String name = constantName(bot.artifactId());
        if (taken.add(name)) return name;
        String group = bot.groupId().substring(bot.groupId().lastIndexOf('.') + 1);
        String owned = constantName(group).toUpperCase(Locale.ROOT) + "_" + name;
        for (int n = 2; !taken.add(owned); n++) owned = constantName(group) + "_" + name + "_" + n;
        return owned;
    }

    private static FieldDeclaration constant(AST ast, Pinned pinned, String name) {
        MethodInvocation from = ast.newMethodInvocation();
        from.setExpression(ast.newSimpleName(CalledBot.class.getSimpleName()));
        from.setName(ast.newSimpleName("from"));
        StringLiteral coordinate = ast.newStringLiteral();
        coordinate.setLiteralValue(pinned.bot().coordinate());
        from.arguments().add(coordinate);
        VariableDeclarationFragment fragment = ast.newVariableDeclarationFragment();
        fragment.setName(ast.newSimpleName(name));
        fragment.setInitializer(from);
        FieldDeclaration field = ast.newFieldDeclaration(fragment);
        field.setType(ast.newSimpleType(ast.newSimpleName(CalledBot.class.getSimpleName())));
        field.setJavadoc(javadoc(ast, CommentText.inside(
                pinned.bot().coordinate() + ", pinned in the pom (" + pinned.version() + ").")));
        field.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PUBLIC_KEYWORD));
        field.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.STATIC_KEYWORD));
        field.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.FINAL_KEYWORD));
        return field;
    }

    private static Javadoc javadoc(AST ast, String sentence) {
        Javadoc doc = ast.newJavadoc();
        TagElement tag = ast.newTagElement();
        TextElement text = ast.newTextElement();
        text.setText(sentence);
        tag.fragments().add(text);
        doc.tags().add(tag);
        return doc;
    }
}
