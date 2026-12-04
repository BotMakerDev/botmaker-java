// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar;

import com.botmaker.java.parse.JavaLevel;
import com.botmaker.plugin.api.meta.Migrate;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.Annotation;
import org.eclipse.jdt.core.dom.Block;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.MarkerAnnotation;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.PrimitiveType;
import org.eclipse.jdt.core.dom.ReturnStatement;
import org.eclipse.jdt.core.dom.SimpleName;
import org.eclipse.jdt.core.dom.SimpleType;
import org.eclipse.jdt.core.dom.SingleMemberAnnotation;
import org.eclipse.jdt.core.dom.SingleVariableDeclaration;
import org.eclipse.jdt.core.dom.Type;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.TypeLiteral;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * What a bot's {@code params/} groups look like to the tree (2026-11-04; the two-copy fit this class once ran went
 * with the starting copy, 2026-12-04): which class is a group, which method a parameter, and the rename rules a
 * group carries.
 *
 * <p>A parameter group is a Java file under the bot's {@code params} package, each parameter one no-argument instance
 * method whose body is its declared value.
 */
public final class ParamsFitter {

    /** The package segment, and the folder, the parameter files sit in. */
    public static final String PARAMS = "params";

    /** The bot-root folder that held the author's starting copy; a bot still holding it is moved on open. */
    public static final String STARTING = "starting-params";

    private ParamsFitter() {}

    /** The {@code @Param.Kept} on {@code method}, or null. */
    static Annotation keptOn(MethodDeclaration method) {
        return BotAnnotation.PARAM_KEPT.on(method);
    }

    /** Whether {@code unit} declares a top-level class marked {@code @Param} or {@code @Pools}: a group. */
    public static boolean isGroup(CompilationUnit unit) {
        for (Object each : unit.types()) {
            if (each instanceof TypeDeclaration type && isGroupType(type)) return true;
        }
        return false;
    }

    /**
     * The parameter a rename rule says {@code rule}'s name became (2026-11-04): {@code rule} is a static method of a
     * {@code @Param} group marked {@code @Migrate(Group.class)}, taking only its {@code @Migrate.Self Group} receiver and
     * returning that receiver's no-argument call of the new name, at the old type:
     *
     * <pre>{@code
     * @Migrate(RunChoices.class)
     * static int tries(@Migrate.Self RunChoices self) { return self.attempts(); }
     * }</pre>
     *
     * A committed rule in the group is how a renamed parameter keeps a value on every copy of the bot. Empty for any
     * other method.
     */
    public static Optional<String> renameTarget(MethodDeclaration rule) {
        if (!(rule.getParent() instanceof TypeDeclaration group) || !isGroupType(group)
                || !Modifier.isStatic(rule.getModifiers()) || rule.parameters().size() != 1 || rule.getBody() == null
                || rule.getBody().statements().size() != 1) {
            return Optional.empty();
        }
        Annotation mark = BotAnnotation.MIGRATE.on(rule);
        if (!(mark instanceof SingleMemberAnnotation single) || !(single.getValue() instanceof TypeLiteral owner)
                || !names(owner.getType(), group)) {
            return Optional.empty();
        }
        SingleVariableDeclaration self = (SingleVariableDeclaration) rule.parameters().getFirst();
        if (BotAnnotation.MIGRATE_SELF.on(self.modifiers()) == null || !names(self.getType(), group)
                || self.getExtraDimensions() != 0 || self.isVarargs()) {
            return Optional.empty();
        }
        if (rule.getBody().statements().getFirst() instanceof ReturnStatement returned
                && returned.getExpression() instanceof MethodInvocation call && call.arguments().isEmpty()
                && call.typeArguments().isEmpty() && call.getExpression() instanceof SimpleName receiver
                && receiver.getIdentifier().equals(self.getName().getIdentifier())) {
            return Optional.of(call.getName().getIdentifier());
        }
        return Optional.empty();
    }

    /**
     * The rename rule {@link #renameTarget} reads, as a tree of {@code ast}: {@code @Migrate(Group.class) static <type>
     * from(@Migrate.Self Group self) { return self.to(); }}. Its file must import {@link Migrate}.
     */
    @SuppressWarnings("unchecked")
    public static MethodDeclaration renameRule(AST ast, String group, String from, String to, Type type) {
        String migrate = Migrate.class.getSimpleName();
        SingleMemberAnnotation mark = ast.newSingleMemberAnnotation();
        mark.setTypeName(ast.newSimpleName(migrate));
        TypeLiteral owner = ast.newTypeLiteral();
        owner.setType(ast.newSimpleType(ast.newSimpleName(group)));
        mark.setValue(owner);
        MarkerAnnotation selfMark = ast.newMarkerAnnotation();
        selfMark.setTypeName(ast.newName(new String[] {migrate, Migrate.Self.class.getSimpleName()}));
        SingleVariableDeclaration self = ast.newSingleVariableDeclaration();
        self.modifiers().add(selfMark);
        self.setType(ast.newSimpleType(ast.newSimpleName(group)));
        self.setName(ast.newSimpleName("self"));
        MethodInvocation call = ast.newMethodInvocation();
        call.setExpression(ast.newSimpleName("self"));
        call.setName(ast.newSimpleName(to));
        ReturnStatement returned = ast.newReturnStatement();
        returned.setExpression(call);
        Block body = ast.newBlock();
        body.statements().add(returned);
        MethodDeclaration rule = ast.newMethodDeclaration();
        rule.modifiers().add(mark);
        rule.modifiers().add(ast.newModifier(Modifier.ModifierKeyword.STATIC_KEYWORD));
        rule.setReturnType2(JavaLevel.copy(ast, type));
        rule.setName(ast.newSimpleName(from));
        rule.parameters().add(self);
        rule.setBody(body);
        return rule;
    }

    /** Whether {@code written} names the class {@code group}, as the imports of its file resolve it. */
    private static boolean names(Type written, TypeDeclaration group) {
        return written instanceof SimpleType simple
                && SourceNames.refersTo(simple.getName(), SourceNames.canonicalOf(group));
    }

    /** Whether {@code type} is a group of {@code params/}: a class marked with the contract's {@code @Param}, or {@code @Pools}. */
    private static boolean isGroupType(TypeDeclaration type) {
        return !type.isInterface() && (BotAnnotation.PARAM.on(type) != null || BotAnnotation.POOLS.on(type) != null);
    }

    /**
     * Whether {@code method} is one parameter of its group: a no-argument, non-void instance method with a body. The
     * one predicate Studio's Parameters window and the readers read a group with.
     */
    public static boolean isParameter(MethodDeclaration method) {
        int modifiers = method.getModifiers();
        Type returned = method.getReturnType2();
        return !method.isConstructor() && method.parameters().isEmpty() && method.getBody() != null && returned != null
                && !(returned instanceof PrimitiveType primitive && primitive.getPrimitiveTypeCode() == PrimitiveType.VOID)
                && !Modifier.isStatic(modifiers) && !Modifier.isPrivate(modifiers);
    }

    /** Each parameter of the unit's group, by name: a non-static, non-private, no-argument method with a body. */
    static Map<String, MethodDeclaration> parameters(CompilationUnit unit) {
        Map<String, MethodDeclaration> out = new LinkedHashMap<>();
        for (Object each : unit.types()) {
            if (!(each instanceof TypeDeclaration type) || type.isInterface()) continue;
            for (MethodDeclaration method : type.getMethods()) {
                if (isParameter(method)) out.putIfAbsent(method.getName().getIdentifier(), method);
            }
            break;
        }
        return out;
    }
}
