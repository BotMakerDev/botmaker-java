// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit;

import com.botmaker.bot.Coordinate;
import com.botmaker.bot.calls.Call;
import com.botmaker.bot.calls.CallResult;
import com.botmaker.bot.calls.CalledBot;
import com.botmaker.bot.calls.Calls;
import com.botmaker.bot.params.ParamKey;
import com.botmaker.java.edit.helpers.AstRewriteHelper;
import com.botmaker.java.edit.helpers.CommentText;
import com.botmaker.java.grammar.SourceFormatter;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.parse.JavaLevel;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.Assignment;
import org.eclipse.jdt.core.dom.Block;
import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.ReturnStatement;
import org.eclipse.jdt.core.dom.SingleVariableDeclaration;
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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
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
    public record Pinned(CalledBot bot, String version, List<DeclaredInputs.Setter> takes) {
        public Pinned {
            takes = List.copyOf(takes);
        }

        public Pinned(CalledBot bot, String version) {
            this(bot, version, List.of());
        }
    }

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
            List<Class<?>> imports = new ArrayList<>(List.of(Coordinate.class, Call.class, CallResult.class,
                    CalledBot.class, Calls.class));
            if (bots.stream().anyMatch(pinned -> !pinned.takes().isEmpty())) imports.add(ParamKey.class);
            for (Class<?> used : imports) {
                ImportDeclaration more = ast.newImportDeclaration();
                more.setName(ast.newName(used.getName()));
                rewrite.getListRewrite(cu, CompilationUnit.IMPORTS_PROPERTY).insertLast(more, null);
            }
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
        Map<Pinned, String> names = new LinkedHashMap<>();
        for (Pinned pinned : bots) {
            String name = uniqueName(pinned.bot(), taken);
            body.insertAt(constant(written.getAST(), pinned, name), at++, null);
            names.put(pinned, name);
        }
        for (Pinned pinned : bots) {
            String name = names.get(pinned);
            body.insertLast(builderMethod(written.getAST(), camel(name, true), camel(name, false)), null);
            body.insertLast(builder(written.getAST(), pinned, name), null);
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

    /** {@code public static final CalledBot NAME = CalledBot.of(Coordinate.of("g", "a"));} */
    private static FieldDeclaration constant(AST ast, Pinned pinned, String name) {
        MethodInvocation from = call(ast, CalledBot.class, "of", coordinate(ast, pinned.bot().coordinate()));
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

    /** {@code Coordinate.of("g", "a")}. */
    private static MethodInvocation coordinate(AST ast, Coordinate coordinate) {
        return call(ast, Coordinate.class, "of", literal(ast, coordinate.groupId()),
                literal(ast, coordinate.artifactId()));
    }

    /** {@code new ParamKey(Coordinate.of("g", "a"), "ID")}. */
    private static ClassInstanceCreation key(AST ast, ParamKey key) {
        ClassInstanceCreation made = ast.newClassInstanceCreation();
        made.setType(ast.newSimpleType(ast.newSimpleName(ParamKey.class.getSimpleName())));
        made.arguments().add(coordinate(ast, key.owner()));
        made.arguments().add(literal(ast, key.id()));
        return made;
    }

    /** {@code Owner.method(arguments…)}, {@code Owner} imported. */
    private static MethodInvocation call(AST ast, Class<?> owner, String method, Expression... arguments) {
        MethodInvocation call = ast.newMethodInvocation();
        call.setExpression(ast.newSimpleName(owner.getSimpleName()));
        call.setName(ast.newSimpleName(method));
        for (Expression argument : arguments) call.arguments().add(argument);
        return call;
    }

    private static StringLiteral literal(AST ast, String value) {
        StringLiteral literal = ast.newStringLiteral();
        literal.setLiteralValue(value);
        return literal;
    }

    /** {@code GOOGLE_SIGN_IN} as {@code GoogleSignIn} ({@code upper}) or {@code googleSignIn}. */
    static String camel(String constant, boolean upper) {
        StringBuilder out = new StringBuilder();
        for (String word : constant.split("_")) {
            if (word.isEmpty()) continue;
            String lower = word.toLowerCase(Locale.ROOT);
            boolean capital = upper || !out.isEmpty();
            out.append(capital ? Character.toUpperCase(lower.charAt(0)) + lower.substring(1) : lower);
        }
        return out.isEmpty() ? "bot" : out.toString();
    }


    /** {@code public static Name name() { return new Name(); }} */
    private static MethodDeclaration builderMethod(AST ast, String type, String method) {
        MethodDeclaration m = ast.newMethodDeclaration();
        m.setName(ast.newSimpleName(method));
        m.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PUBLIC_KEYWORD));
        m.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.STATIC_KEYWORD));
        m.setReturnType2(ast.newSimpleType(ast.newSimpleName(type)));
        ClassInstanceCreation made = ast.newClassInstanceCreation();
        made.setType(ast.newSimpleType(ast.newSimpleName(type)));
        ReturnStatement result = ast.newReturnStatement();
        result.setExpression(made);
        Block block = ast.newBlock();
        block.statements().add(result);
        m.setBody(block);
        return m;
    }

    /** The builder of one linked bot: a setter per thing it takes, then {@code run()}. */
    private static TypeDeclaration builder(AST ast, Pinned pinned, String constant) {
        String name = camel(constant, true);
        TypeDeclaration type = ast.newTypeDeclaration();
        type.setName(ast.newSimpleName(name));
        type.setJavadoc(javadoc(ast, CommentText.inside("A call of " + pinned.bot().coordinate()
                + ", with what its parameters let a caller set: written by BotMaker, never by hand.")));
        type.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PUBLIC_KEYWORD));
        type.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.STATIC_KEYWORD));
        type.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.FINAL_KEYWORD));
        MethodInvocation start = ast.newMethodInvocation();
        start.setExpression(ast.newSimpleName(Calls.class.getSimpleName()));
        start.setName(ast.newSimpleName("bot"));
        start.arguments().add(ast.newSimpleName(constant));
        VariableDeclarationFragment fragment = ast.newVariableDeclarationFragment();
        fragment.setName(ast.newSimpleName("call"));
        fragment.setInitializer(start);
        FieldDeclaration field = ast.newFieldDeclaration(fragment);
        field.setType(ast.newSimpleType(ast.newSimpleName(Call.class.getSimpleName())));
        field.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PRIVATE_KEYWORD));
        type.bodyDeclarations().add(field);
        MethodDeclaration hidden = ast.newMethodDeclaration();
        hidden.setConstructor(true);
        hidden.setName(ast.newSimpleName(name));
        hidden.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PRIVATE_KEYWORD));
        hidden.setBody(ast.newBlock());
        type.bodyDeclarations().add(hidden);
        for (DeclaredInputs.Setter setter : pinned.takes()) type.bodyDeclarations().add(setter(ast, name, setter));
        MethodDeclaration run = ast.newMethodDeclaration();
        run.setName(ast.newSimpleName("run"));
        run.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PUBLIC_KEYWORD));
        run.setReturnType2(ast.newSimpleType(ast.newSimpleName(CallResult.class.getSimpleName())));
        MethodInvocation go = ast.newMethodInvocation();
        go.setExpression(ast.newSimpleName("call"));
        go.setName(ast.newSimpleName("run"));
        ReturnStatement result = ast.newReturnStatement();
        result.setExpression(go);
        Block block = ast.newBlock();
        block.statements().add(result);
        run.setBody(block);
        type.bodyDeclarations().add(run);
        return type;
    }

    /** {@code public Name x(T v) { call = call.set(new ParamKey(Coordinate.of("g", "a"), "ID"), v); return this; }} */
    private static MethodDeclaration setter(AST ast, String builder, DeclaredInputs.Setter setter) {
        MethodDeclaration m = ast.newMethodDeclaration();
        m.setName(ast.newSimpleName(setter.name()));
        m.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PUBLIC_KEYWORD));
        m.setReturnType2(ast.newSimpleType(ast.newSimpleName(builder)));
        SingleVariableDeclaration value = ast.newSingleVariableDeclaration();
        value.setType(DeclaredInputs.typeOf(ast, setter.type()));
        value.setName(ast.newSimpleName("v"));
        m.parameters().add(value);
        MethodInvocation set = ast.newMethodInvocation();
        set.setExpression(ast.newSimpleName("call"));
        set.setName(ast.newSimpleName("set"));
        set.arguments().add(key(ast, setter.key()));
        set.arguments().add(ast.newSimpleName("v"));
        Assignment assign = ast.newAssignment();
        assign.setLeftHandSide(ast.newSimpleName("call"));
        assign.setRightHandSide(set);
        ReturnStatement result = ast.newReturnStatement();
        result.setExpression(ast.newThisExpression());
        Block block = ast.newBlock();
        block.statements().add(ast.newExpressionStatement(assign));
        block.statements().add(result);
        m.setBody(block);
        return m;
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
