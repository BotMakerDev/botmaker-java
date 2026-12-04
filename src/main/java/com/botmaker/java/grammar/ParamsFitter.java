// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar;

import org.eclipse.jdt.core.dom.Annotation;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.PrimitiveType;
import org.eclipse.jdt.core.dom.Type;
import org.eclipse.jdt.core.dom.TypeDeclaration;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What a bot's {@code params/} groups look like to the tree (2026-11-04; the two-copy fit this class once ran went
 * with the starting copy, 2026-12-04, and a group's rename rules with parameter ids, which a method rename keeps):
 * which class is a group, and which method a parameter.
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
