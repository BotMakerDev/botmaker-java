// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.edit;

import com.botmaker.java.edit.helpers.AstRewriteHelper;
import com.botmaker.java.grammar.SourceFormatter;
import com.botmaker.java.grammar.SourceParser;
import com.botmaker.java.parse.JavaLevel;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.ExpressionMethodReference;
import org.eclipse.jdt.core.dom.FieldDeclaration;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.Javadoc;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.PackageDeclaration;
import org.eclipse.jdt.core.dom.ParameterizedType;
import org.eclipse.jdt.core.dom.TagElement;
import org.eclipse.jdt.core.dom.TextElement;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.VariableDeclarationFragment;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;
import org.eclipse.jdt.core.dom.rewrite.ListRewrite;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A bot's {@code <base>.calls.Links} (spec {@code 2026-11-30-linked-parameters-design.md}): one {@code Link} constant
 * per parameter of the bot whose value called bots' parameters take, each {@code into} line one of theirs. Written by
 * the host as a JDT tree, committed, never edited by hand; read back as source, never run.
 */
public final class LinksFile {

    /** The class's simple name; it lives beside {@link BotsWriter#CLASS} in {@link BotsWriter#PACKAGE}. */
    public static final String CLASS = "Links";

    /** bot-api's {@code Link}, removed 2026-12-03; this class goes in plan {@code 2026-12-03-called-bot-inputs} phase 4. */
    private static final String LINK = "com.botmaker.bot.calls.Link";
    private static final String LINK_SIMPLE = "Link";

    /** A parameter: the qualified name of its {@code @Param} group and its method's name. */
    public record Ref(String owner, String method) {
        /** The group's simple name. */
        public String group() {
            return owner.substring(owner.lastIndexOf('.') + 1);
        }
    }

    /** One of the bot's parameters, {@code mine}, and the called bots' parameters that take its value, in order. */
    public record Entry(Ref mine, List<Ref> theirs) {
        public Entry {
            theirs = List.copyOf(theirs);
        }
    }

    private LinksFile() {}

    /** The whole text of {@code <basePackage>.calls.Links} holding {@code entries}, in their order. */
    public static String source(JavaLevel level, String basePackage, List<Entry> entries) {
        // The skeleton is inserted into an empty unit by a rewrite, so it is laid out as BotsWriter's is.
        CompilationUnit cu = SourceParser.parse(level, "");
        AST ast = cu.getAST();
        ASTRewrite rewrite = ASTRewrite.create(ast);
        PackageDeclaration pkg = ast.newPackageDeclaration();
        pkg.setName(ast.newName(basePackage + "." + BotsWriter.PACKAGE));
        rewrite.set(cu, CompilationUnit.PACKAGE_PROPERTY, pkg, null);
        Map<String, String> written = spelling(entries);
        ListRewrite imports = rewrite.getListRewrite(cu, CompilationUnit.IMPORTS_PROPERTY);
        if (!entries.isEmpty()) imports.insertLast(importOf(ast, LINK), null);
        for (Map.Entry<String, String> each : written.entrySet()) {
            if (!each.getKey().equals(each.getValue())) imports.insertLast(importOf(ast, each.getKey()), null);
        }
        TypeDeclaration type = ast.newTypeDeclaration();
        type.setName(ast.newSimpleName(CLASS));
        type.setJavadoc(javadoc(ast, "Called bots' parameters that take one of this bot's own: written by BotMaker"
                + " when its user links them, never by hand."));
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

        CompilationUnit unit = SourceParser.parse(level, skeleton);
        ASTRewrite members = ASTRewrite.create(unit.getAST());
        ListRewrite body = members.getListRewrite((TypeDeclaration) unit.types().getFirst(),
                TypeDeclaration.BODY_DECLARATIONS_PROPERTY);
        Set<String> clashing = clashing(entries);
        int at = 0;
        for (Entry entry : entries) {
            String name = BotsWriter.constantName(entry.mine().method());
            if (clashing.contains(entry.mine().method())) {
                name = BotsWriter.constantName(entry.mine().group()) + "_" + name;
            }
            body.insertAt(constant(unit.getAST(), entry, name, written), at++, null);
        }
        return SourceFormatter.format(level, AstRewriteHelper.applyRewrite(members, skeleton));
    }

    /** The entries a {@code Links} source holds, in its order; none when it does not parse. */
    public static List<Entry> read(JavaLevel level, String source) {
        CompilationUnit unit = SourceParser.parse(level, source);
        if (SourceParser.hasSyntaxErrors(unit) || unit.types().isEmpty()
                || !(unit.types().getFirst() instanceof TypeDeclaration type)) {
            return List.of();
        }
        Map<String, String> imported = new HashMap<>();
        for (Object each : unit.imports()) {
            ImportDeclaration imp = (ImportDeclaration) each;
            if (imp.isOnDemand() || imp.isStatic()) continue;
            String name = imp.getName().getFullyQualifiedName();
            imported.put(name.substring(name.lastIndexOf('.') + 1), name);
        }
        String here = unit.getPackage() == null ? "" : unit.getPackage().getName().getFullyQualifiedName() + ".";
        List<Entry> entries = new ArrayList<>();
        for (FieldDeclaration field : type.getFields()) {
            for (Object each : field.fragments()) {
                Expression init = ((VariableDeclarationFragment) each).getInitializer();
                List<Ref> theirs = new ArrayList<>();
                while (init instanceof MethodInvocation call && call.getName().getIdentifier().equals("into")
                        && call.arguments().size() == 1) {
                    Ref ref = ref((Expression) call.arguments().getFirst(), imported, here);
                    if (ref != null) theirs.addFirst(ref);
                    init = call.getExpression();
                }
                if (init instanceof MethodInvocation of && of.getName().getIdentifier().equals("of")
                        && of.arguments().size() == 1) {
                    Ref mine = ref((Expression) of.arguments().getFirst(), imported, here);
                    if (mine != null) entries.add(new Entry(mine, theirs));
                }
            }
        }
        return List.copyOf(entries);
    }

    private static Ref ref(Expression argument, Map<String, String> imported, String here) {
        if (!(argument instanceof ExpressionMethodReference reference)
                || !(reference.getExpression() instanceof Name owner)) {
            return null;
        }
        String written = owner.getFullyQualifiedName();
        String qualified = owner.isQualifiedName() ? written : imported.getOrDefault(written, here + written);
        return new Ref(qualified, reference.getName().getIdentifier());
    }

    /** Each group's qualified name and how the file writes it: its simple name for the first of that name. */
    private static Map<String, String> spelling(List<Entry> entries) {
        Map<String, String> written = new LinkedHashMap<>();
        Set<String> taken = new HashSet<>(Set.of(LINK_SIMPLE, CLASS));
        for (Entry entry : entries) {
            List<Ref> all = new ArrayList<>(List.of(entry.mine()));
            all.addAll(entry.theirs());
            for (Ref ref : all) {
                if (written.containsKey(ref.owner())) continue;
                written.put(ref.owner(), taken.add(ref.group()) ? ref.group() : ref.owner());
            }
        }
        return written;
    }

    /** The methods two entries of the bot's share, whose constants then take their group's name too. */
    private static Set<String> clashing(List<Entry> entries) {
        Set<String> seen = new HashSet<>();
        Set<String> twice = new HashSet<>();
        for (Entry entry : entries) {
            if (!seen.add(entry.mine().method())) twice.add(entry.mine().method());
        }
        return twice;
    }

    private static FieldDeclaration constant(AST ast, Entry entry, String name, Map<String, String> written) {
        MethodInvocation chain = ast.newMethodInvocation();
        chain.setExpression(ast.newSimpleName(LINK_SIMPLE));
        chain.setName(ast.newSimpleName("of"));
        chain.arguments().add(reference(ast, entry.mine(), written));
        for (Ref theirs : entry.theirs()) {
            MethodInvocation into = ast.newMethodInvocation();
            into.setExpression(chain);
            into.setName(ast.newSimpleName("into"));
            into.arguments().add(reference(ast, theirs, written));
            chain = into;
        }
        VariableDeclarationFragment fragment = ast.newVariableDeclarationFragment();
        fragment.setName(ast.newSimpleName(name));
        fragment.setInitializer(chain);
        FieldDeclaration field = ast.newFieldDeclaration(fragment);
        ParameterizedType linkType = ast.newParameterizedType(
                ast.newSimpleType(ast.newSimpleName(LINK_SIMPLE)));
        linkType.typeArguments().add(ast.newWildcardType());
        field.setType(linkType);
        field.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.PUBLIC_KEYWORD));
        field.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.STATIC_KEYWORD));
        field.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.FINAL_KEYWORD));
        return field;
    }

    private static ExpressionMethodReference reference(AST ast, Ref ref, Map<String, String> written) {
        ExpressionMethodReference reference = ast.newExpressionMethodReference();
        reference.setExpression(ast.newName(written.get(ref.owner())));
        reference.setName(ast.newSimpleName(ref.method()));
        return reference;
    }

    private static ImportDeclaration importOf(AST ast, String qualified) {
        ImportDeclaration imp = ast.newImportDeclaration();
        imp.setName(ast.newName(qualified));
        return imp;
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
