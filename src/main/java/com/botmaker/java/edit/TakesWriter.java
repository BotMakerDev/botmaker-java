// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit;

import com.botmaker.java.edit.helpers.AstRewriteHelper;
import com.botmaker.java.edit.helpers.CommentText;
import com.botmaker.java.grammar.SourceFormatter;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.parse.JavaLevel;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.Block;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.Javadoc;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.PackageDeclaration;
import org.eclipse.jdt.core.dom.ReturnStatement;
import org.eclipse.jdt.core.dom.SingleVariableDeclaration;
import org.eclipse.jdt.core.dom.StringLiteral;
import org.eclipse.jdt.core.dom.TagElement;
import org.eclipse.jdt.core.dom.TextElement;
import org.eclipse.jdt.core.dom.ThisExpression;
import org.eclipse.jdt.core.dom.Type;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;
import org.eclipse.jdt.core.dom.rewrite.ListRewrite;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A bot's {@code <base>.calls.Takes}, written by the host (spec {@code 2026-12-03-called-bot-takes-design.md}): one
 * setter per parameter whose value a caller can write, named after its method, with the key the call sends
 * ({@code pkg.Group#method}) as its body. The called bot's own code never uses it; a caller's builder in
 * {@code Bots.java} is written from it. A parameter no caller can set is left out and named in the class's comment, with
 * why. Built as a JDT tree; never edited by hand.
 */
public final class TakesWriter {

    public static final String CLASS = "Takes";
    public static final String PACKAGE = "calls";

    /**
     * One parameter of the bot.
     *
     * @param group  its group's qualified name
     * @param method its method's name
     * @param type   its type as Java, every class whole: {@code int}, {@code java.util.List<a.Point>}
     * @param why    empty when a caller can set it; otherwise the words saying why not
     */
    public record Parameter(String group, String method, String type, String why) {

        public Parameter {
            why = why == null ? "" : why;
        }

        public static Parameter settable(String group, String method, String type) {
            return new Parameter(group, method, type, "");
        }

        public static Parameter fixed(String group, String method, String type, String why) {
            return new Parameter(group, method, type, why.isEmpty() ? "no caller can write it" : why);
        }

        /** The key a call sends. */
        public String key() {
            return group + "#" + method;
        }

        boolean settable() {
            return why.isEmpty();
        }
    }

    private TakesWriter() {}

    /** The whole text of {@code <basePackage>.calls.Takes} for {@code parameters}, in their order. */
    public static String source(JavaLevel level, String basePackage, List<Parameter> parameters) {
        CompilationUnit cu = SourceParser.parse(level, "");
        AST ast = cu.getAST();
        ASTRewrite rewrite = ASTRewrite.create(ast);
        PackageDeclaration pkg = ast.newPackageDeclaration();
        pkg.setName(ast.newName(basePackage + "." + PACKAGE));
        rewrite.set(cu, CompilationUnit.PACKAGE_PROPERTY, pkg, null);
        TypeDeclaration type = ast.newTypeDeclaration();
        type.setName(ast.newSimpleName(CLASS));
        type.setJavadoc(classDoc(ast, parameters));
        type.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PUBLIC_KEYWORD));
        type.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.FINAL_KEYWORD));
        type.bodyDeclarations().add(setter(ast));
        rewrite.getListRewrite(cu, CompilationUnit.TYPES_PROPERTY).insertLast(type, null);
        String skeleton = SourceFormatter.format(level, AstRewriteHelper.applyRewrite(rewrite, ""));
        CompilationUnit written = SourceParser.parse(level, skeleton);
        ASTRewrite members = ASTRewrite.create(written.getAST());
        ListRewrite body = members.getListRewrite((TypeDeclaration) written.types().getFirst(),
                TypeDeclaration.BODY_DECLARATIONS_PROPERTY);
        for (Map.Entry<Parameter, String> named : names(parameters).entrySet()) {
            body.insertLast(takes(written.getAST(), named.getKey(), named.getValue()), null);
        }
        return SourceFormatter.format(level, AstRewriteHelper.applyRewrite(members, skeleton));
    }

    /** A setter of a written {@code Takes}: its name, its type as written, and the key it sends. */
    public record Setter(String name, String type, String key) {}

    /** The setters of a {@code Takes.java}'s text, in order; none for text that is no such class. */
    public static List<Setter> read(JavaLevel level, String source) {
        CompilationUnit cu = SourceParser.parse(level, source);
        List<Setter> out = new ArrayList<>();
        if (cu.types().isEmpty() || !(cu.types().getFirst() instanceof TypeDeclaration type)) return out;
        for (MethodDeclaration method : type.getMethods()) {
            if (!Modifier.isPublic(method.getModifiers()) || method.parameters().size() != 1
                    || method.getBody() == null || method.getBody().statements().size() != 1) continue;
            if (!(method.getBody().statements().getFirst() instanceof ReturnStatement result)
                    || !(result.getExpression() instanceof MethodInvocation call)
                    || call.arguments().isEmpty() || !(call.arguments().getFirst() instanceof StringLiteral key)) {
                continue;
            }
            SingleVariableDeclaration param = (SingleVariableDeclaration) method.parameters().getFirst();
            out.add(new Setter(method.getName().getIdentifier(), param.getType().toString(), key.getLiteralValue()));
        }
        return out;
    }

    /**
     * The setter each settable parameter gets, in order: its method's name; where two groups have a method of one
     * name, the group's simple name first ({@code googleAccount}, {@code gameAccount}).
     */
    static Map<Parameter, String> names(List<Parameter> parameters) {
        Map<String, Integer> uses = new HashMap<>();
        for (Parameter parameter : parameters) if (parameter.settable()) uses.merge(parameter.method(), 1, Integer::sum);
        Map<Parameter, String> out = new LinkedHashMap<>();
        Set<String> taken = new HashSet<>();
        for (Parameter parameter : parameters) {
            if (!parameter.settable()) continue;
            String name = uses.get(parameter.method()) > 1 ? prefixed(parameter) : parameter.method();
            for (int n = 2; !taken.add(name); n++) name = prefixed(parameter) + n;
            out.put(parameter, name);
        }
        return out;
    }

    private static String prefixed(Parameter parameter) {
        String simple = parameter.group().substring(parameter.group().lastIndexOf('.') + 1);
        String method = parameter.method();
        return simple.substring(0, 1).toLowerCase(Locale.ROOT) + simple.substring(1)
                + method.substring(0, 1).toUpperCase(Locale.ROOT) + method.substring(1);
    }

    private static Javadoc classDoc(AST ast, List<Parameter> parameters) {
        Javadoc doc = ast.newJavadoc();
        doc.tags().add(line(ast, "What a caller can set of this bot's parameters: written by BotMaker, never by hand."));
        List<String> fixed = new ArrayList<>();
        for (Parameter parameter : parameters) {
            if (!parameter.settable()) fixed.add(parameter.key() + ": " + parameter.why());
        }
        if (!fixed.isEmpty()) {
            doc.tags().add(line(ast, "Not set by a caller, so run at the bot's starting value:"));
            for (String each : fixed) doc.tags().add(line(ast, "- " + CommentText.inside(each)));
        }
        return doc;
    }

    private static TagElement line(AST ast, String sentence) {
        TagElement tag = ast.newTagElement();
        TextElement text = ast.newTextElement();
        text.setText(sentence);
        tag.fragments().add(text);
        return tag;
    }

    /** {@code private Takes set(String key, Object value) { return this; }}: the setters' one body. */
    private static MethodDeclaration setter(AST ast) {
        MethodDeclaration set = ast.newMethodDeclaration();
        set.setName(ast.newSimpleName("set"));
        set.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PRIVATE_KEYWORD));
        set.setReturnType2(ast.newSimpleType(ast.newSimpleName(CLASS)));
        set.parameters().add(parameter(ast, ast.newSimpleType(ast.newSimpleName("String")), "key"));
        set.parameters().add(parameter(ast, ast.newSimpleType(ast.newSimpleName("Object")), "value"));
        set.setBody(returnThis(ast));
        return set;
    }

    private static MethodDeclaration takes(AST ast, Parameter parameter, String name) {
        MethodDeclaration method = ast.newMethodDeclaration();
        method.setName(ast.newSimpleName(name));
        method.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PUBLIC_KEYWORD));
        method.setReturnType2(ast.newSimpleType(ast.newSimpleName(CLASS)));
        method.parameters().add(parameter(ast, typeOf(ast, parameter.type()), "v"));
        MethodInvocation call = ast.newMethodInvocation();
        call.setName(ast.newSimpleName("set"));
        StringLiteral key = ast.newStringLiteral();
        key.setLiteralValue(parameter.key());
        call.arguments().add(key);
        call.arguments().add(ast.newSimpleName("v"));
        ReturnStatement result = ast.newReturnStatement();
        result.setExpression(call);
        Block block = ast.newBlock();
        block.statements().add(result);
        method.setBody(block);
        return method;
    }

    private static Block returnThis(AST ast) {
        ReturnStatement result = ast.newReturnStatement();
        ThisExpression self = ast.newThisExpression();
        result.setExpression(self);
        Block block = ast.newBlock();
        block.statements().add(result);
        return block;
    }

    private static SingleVariableDeclaration parameter(AST ast, Type type, String name) {
        SingleVariableDeclaration declared = ast.newSingleVariableDeclaration();
        declared.setType(type);
        declared.setName(ast.newSimpleName(name));
        return declared;
    }

    /** {@code written}, any type with its names whole, as a node of {@code ast}: generics and arrays too. */
    static Type typeOf(AST ast, String written) {
        Type parsed = SourceParser.type(JavaLevel.of(ast), written);
        if (parsed == null) throw new IllegalArgumentException("not a type: " + written);
        return JavaLevel.copy(ast, parsed);
    }
}
