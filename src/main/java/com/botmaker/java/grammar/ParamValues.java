// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar;

import com.botmaker.java.parse.JavaLevel;
import com.botmaker.bot.params.Param;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.Annotation;
import org.eclipse.jdt.core.dom.Block;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.ImportDeclaration;
import org.eclipse.jdt.core.dom.MemberValuePair;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.Name;
import org.eclipse.jdt.core.dom.NormalAnnotation;
import org.eclipse.jdt.core.dom.QualifiedName;
import org.eclipse.jdt.core.dom.ReturnStatement;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.StringLiteral;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.rewrite.ASTRewrite;
import org.eclipse.jdt.core.dom.rewrite.ListRewrite;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.Document;
import org.eclipse.text.edits.MalformedTreeException;
import org.eclipse.text.edits.TextEdit;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * One parameter's value written into its group's source, for every host that writes one: Studio's Parameters window
 * and a running bot (2026-11-04).
 */
public final class ParamValues {

    private ParamValues() {}

    /**
     * {@code source} with the parameter {@code method} of the class {@code group} returning {@code value}, and the
     * imports {@code value} names; empty when the source does not parse, or there is no such class or method, or the
     * method's body is not one {@code return}.
     */
    public static Optional<String> withReturned(JavaLevel level, String source, String group, String method,
                                                JavaValue value) {
        return written(level, source, group, method, value, null);
    }

    /** The same for a value a run wrote at {@code at}: the method carries that time, {@code @Param.Kept}. */
    public static Optional<String> withReturned(JavaLevel level, String source, String group, String method,
                                                JavaValue value, Instant at) {
        return written(level, source, group, method, value, at);
    }

    private static Optional<String> written(JavaLevel level, String source, String group, String method,
                                            JavaValue value, Instant at) {
        CompilationUnit unit = SourceParser.parse(level, source);
        if (value == null || SourceParser.hasSyntaxErrors(unit)) return Optional.empty();
        Optional<MethodDeclaration> declared = declared(unit, group, method);
        Optional<Expression> returned = declared.flatMap(ParamValues::returned);
        if (returned.isEmpty()) return Optional.empty();
        AST ast = unit.getAST();
        ASTRewrite rewrite = ASTRewrite.create(ast);
        rewrite.replace(returned.get(), value.copyInto(ast), null);
        if (at != null) writeTime(declared.get(), at, rewrite);
        addImports(unit, rewrite, value.imports());
        Document document = new Document(source);
        try {
            TextEdit edits = rewrite.rewriteAST(document, SourceFormatter.rewriteOptions(level));
            edits.apply(document);
        } catch (MalformedTreeException | BadLocationException | IllegalArgumentException unwritable) {
            return Optional.empty();
        }
        return Optional.of(document.get());
    }

    /**
     * The time on {@code group}'s parameter {@code method}, {@code @Param.Kept}: when a run last wrote its value.
     * Empty when it has none, or the source or the time does not read.
     */
    public static Optional<Instant> keptAt(JavaLevel level, String source, String group, String method) {
        CompilationUnit unit = SourceParser.parse(level, source);
        if (SourceParser.hasSyntaxErrors(unit)) return Optional.empty();
        return declared(unit, group, method).map(ParamDeclarations::keptOn)
                .filter(NormalAnnotation.class::isInstance).map(NormalAnnotation.class::cast)
                .flatMap(ParamValues::timeOf);
    }

    private static Optional<Instant> timeOf(NormalAnnotation kept) {
        for (Object each : kept.values()) {
            if (each instanceof MemberValuePair pair && pair.getName().getIdentifier().equals("at")
                    && pair.getValue() instanceof StringLiteral time) {
                try {
                    return Optional.of(Instant.parse(time.getLiteralValue()));
                } catch (DateTimeParseException garbled) {
                    return Optional.empty();
                }
            }
        }
        return Optional.empty();
    }

    /**
     * When the parameter {@code method} changes, as the contract's {@code @Param.Shown(changes = …)} on it says, read
     * by the constant's name; outside a run without one. Another library's {@code @Shown} says nothing.
     */
    public static Param.Changes changesOf(MethodDeclaration method) {
        if (!(BotAnnotation.PARAM_SHOWN.on(method) instanceof NormalAnnotation shown)) return Param.Changes.OUTSIDE_RUN;
        for (Object each : shown.values()) {
            MemberValuePair pair = (MemberValuePair) each;
            if (pair.getName().getIdentifier().equals("changes") && pair.getValue() instanceof Name constant) {
                return Param.Changes.fromId(identifier(constant));
            }
        }
        return Param.Changes.OUTSIDE_RUN;
    }

    /** The last identifier of {@code name}: {@code DURING_RUN} of {@code Param.Changes.DURING_RUN}. */
    private static String identifier(Name name) {
        return name instanceof QualifiedName qualified ? qualified.getName().getIdentifier()
                : ((SimpleName) name).getIdentifier();
    }

    /** {@code group}'s parameter {@code method}. */
    private static Optional<MethodDeclaration> declared(CompilationUnit unit, String group, String method) {
        for (Object each : unit.types()) {
            if (!(each instanceof TypeDeclaration type) || !type.getName().getIdentifier().equals(group)) continue;
            for (MethodDeclaration declared : type.getMethods()) {
                if (declared.getName().getIdentifier().equals(method) && declared.parameters().isEmpty()) {
                    return Optional.of(declared);
                }
            }
        }
        return Optional.empty();
    }

    /** What the one {@code return} of {@code method} returns. */
    static Optional<Expression> returned(MethodDeclaration method) {
        Block body = method.getBody();
        if (body == null || body.statements().size() != 1) return Optional.empty();
        return body.statements().getFirst() instanceof ReturnStatement ret
                ? Optional.ofNullable(ret.getExpression()) : Optional.empty();
    }

    /** {@code @Param.Kept(at = …)} on {@code method}, replacing the one there, spelling {@code Param} as its class does. */
    private static void writeTime(MethodDeclaration method, Instant at, ASTRewrite rewrite) {
        AST ast = method.getAST();
        StringLiteral time = ast.newStringLiteral();
        time.setLiteralValue(at.toString());
        MemberValuePair pair = ast.newMemberValuePair();
        pair.setName(ast.newSimpleName("at"));
        pair.setValue(time);
        NormalAnnotation kept = ast.newNormalAnnotation();
        kept.setTypeName(ast.newName(paramSpelling((TypeDeclaration) method.getParent()) + ".Kept"));
        kept.values().add(pair);
        ListRewrite modifiers = rewrite.getListRewrite(method, MethodDeclaration.MODIFIERS2_PROPERTY);
        Annotation there = ParamDeclarations.keptOn(method);
        if (there != null) modifiers.replace(there, kept, null);
        else modifiers.insertFirst(kept, null);
    }

    private static String paramSpelling(TypeDeclaration group) {
        Annotation param = BotAnnotation.PARAM.on(group);
        return param == null ? "Param" : param.getTypeName().getFullyQualifiedName();
    }

    private static void addImports(CompilationUnit unit, ASTRewrite rewrite, List<Name> imports) {
        List<Name> present = new ArrayList<>();
        for (Object each : unit.imports()) {
            ImportDeclaration declared = (ImportDeclaration) each;
            if (!declared.isOnDemand() && !declared.isStatic()) present.add(declared.getName());
        }
        Name ownPackage = unit.getPackage() == null ? null : unit.getPackage().getName();
        AST ast = unit.getAST();
        ListRewrite list = rewrite.getListRewrite(unit, CompilationUnit.IMPORTS_PROPERTY);
        for (Name name : imports) {
            if (!(name instanceof QualifiedName qualified) || ImportNodes.contains(present, name)) continue;
            Name packageOf = qualified.getQualifier();
            if (packageOf.getFullyQualifiedName().equals("java.lang")
                    || ownPackage != null && ImportNodes.same(packageOf, ownPackage)) {
                continue;
            }
            present.add(name);
            ImportDeclaration added = ast.newImportDeclaration();
            added.setName(JavaLevel.copy(ast, name));
            list.insertLast(added, null);
        }
    }
}
