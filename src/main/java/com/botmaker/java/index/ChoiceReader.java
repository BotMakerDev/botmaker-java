// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.index;

import com.botmaker.bot.params.Choice;
import com.botmaker.bot.params.Facts;
import com.botmaker.bot.params.Param;
import com.botmaker.java.grammar.BotAnnotation;
import com.botmaker.java.grammar.ParamDeclarations;
import com.botmaker.java.grammar.SourceNode;
import org.eclipse.jdt.core.dom.Block;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.Expression;
import org.eclipse.jdt.core.dom.IAnnotationBinding;
import org.eclipse.jdt.core.dom.IMethodBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.MethodReference;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.ReturnStatement;
import org.eclipse.jdt.core.dom.TypeDeclaration;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The choices of a bot's {@code @Choices} classes, read off their bound trees without running them (2026-12-18, plan
 * {@code 2026-12-12-ask-once-choices.md} phase 6b): which list parameter's entries are picked from which list fact, so
 * the Parameters window can offer the names runs have seen.
 *
 * <pre>{@code
 * @Choices
 * public final class Offered {
 *     public Choice<String> devices() { return Choice.from(Seen::devices).ranks(Account::codeDevices); }
 * }
 * }</pre>
 *
 * <p>Each choice is checked by the rules {@link Choice} itself applies: {@code from} names a list method of a
 * {@code @Facts} group, {@code ranks} a list parameter of a {@code @Param} group that is no fact. A choice that does not
 * read says why. Bindings decide which class each name is, so the unit must be parsed against the project's classpath
 * ({@link BotIndex}).
 */
public final class ChoiceReader {

    private static final String CHOICE = Choice.class.getCanonicalName();
    private static final String PARAM = Param.class.getCanonicalName();
    private static final String FACTS = Facts.class.getCanonicalName();
    private static final String LIST = List.class.getCanonicalName();

    private ChoiceReader() {}

    /**
     * One end of a choice, a method of a group.
     *
     * @param owner  the group's binary name, {@code com.bot.params.bot.Seen}
     * @param method the method, {@code devices}
     */
    public record Named(String owner, String method) {}

    /**
     * One choice, read.
     *
     * @param group   the {@code @Choices} class's binary name
     * @param method  the choice's method in it
     * @param fact    the list fact the entries are picked from, once it reads
     * @param ranks   the list parameter that holds the picked entries, once it reads
     * @param problem why the choice does not read; empty when it does
     */
    public record Reading(String group, String method, Optional<Named> fact, Optional<Named> ranks, String problem) {

        public Reading {
            problem = problem == null ? "" : problem;
        }

        /** Whether the choice reads: it names both its fact and its parameter. */
        public boolean reads() {
            return problem.isEmpty();
        }
    }

    /** Every choice of {@code unit}'s {@code @Choices} classes, in file order; {@code source} is the unit's text. */
    public static List<Reading> read(CompilationUnit unit, String source) {
        List<Reading> out = new ArrayList<>();
        for (Object each : unit.types()) {
            if (!(each instanceof TypeDeclaration type) || type.isInterface() || BotAnnotation.CHOICES.on(type) == null) {
                continue;
            }
            ITypeBinding binding = type.resolveBinding();
            if (binding == null || binding.getBinaryName() == null) continue;
            String group = binding.getBinaryName();
            for (MethodDeclaration method : type.getMethods()) {
                if (!ParamDeclarations.isParameter(method)) continue;
                String name = method.getName().getIdentifier();
                try {
                    Named[] ends = ends(method, source);
                    out.add(new Reading(group, name, Optional.of(ends[0]), Optional.of(ends[1]), ""));
                } catch (Unread unread) {
                    out.add(new Reading(group, name, Optional.empty(), Optional.empty(), unread.getMessage()));
                }
            }
        }
        return List.copyOf(out);
    }

    /** The fact and the parameter {@code method}'s one return names: {@code Choice.from(…).ranks(…)}. */
    private static Named[] ends(MethodDeclaration method, String source) {
        IMethodBinding binding = method.resolveBinding();
        ITypeBinding returns = binding == null ? null : binding.getReturnType();
        if (returns == null || returns.isRecovered()) {
            throw new Unread("does not resolve: a choice reads against the project's classpath, which holds bot-api's"
                    + " Choice");
        }
        if (!returns.getErasure().getQualifiedName().equals(CHOICE)) return unread("returns no Choice");
        if (!(returned(method) instanceof MethodInvocation ranks) || !isChoice(ranks)
                || !ranks.getName().getIdentifier().equals("ranks")) {
            return unread("ranks no parameter: end it with .ranks(Group::parameter)");
        }
        if (!(ranks.getExpression() instanceof MethodInvocation from) || !isChoice(from)
                || !from.getName().getIdentifier().equals("from")) {
            return unread("does not start at Choice.from(Facts::fact)");
        }
        IMethodBinding fact = named((Expression) from.arguments().getFirst(), source);
        if (!annotated(fact.getDeclaringClass(), FACTS) || !isList(fact.getReturnType())) {
            return unread(said(from, source) + " names no list fact: a List method of a @Facts group");
        }
        IMethodBinding parameter = named((Expression) ranks.arguments().getFirst(), source);
        if (!annotated(parameter.getDeclaringClass(), PARAM) || annotated(parameter.getDeclaringClass(), FACTS)
                || !isList(parameter.getReturnType())) {
            return unread(said(ranks, source).substring(said(from, source).length())
                    + " names no list parameter: a List method of a @Param group that keeps no facts");
        }
        return new Named[] {of(fact), of(parameter)};
    }

    private static Named[] unread(String why) {
        throw new Unread(why);
    }

    private static Named of(IMethodBinding method) {
        return new Named(method.getDeclaringClass().getErasure().getBinaryName(), method.getName());
    }

    /** The no-argument instance method {@code reference} names. */
    private static IMethodBinding named(Expression reference, String source) {
        if (!(reference instanceof MethodReference named)) {
            throw new Unread("takes a method reference, as Seen::devices, not " + new SourceNode(reference, source).source());
        }
        IMethodBinding binding = named.resolveMethodBinding();
        if (binding == null || binding.isRecovered()) {
            throw new Unread(new SourceNode(reference, source).source() + " names no method of this bot");
        }
        if (Modifier.isStatic(binding.getModifiers()) || binding.getParameterTypes().length != 0 || binding.isConstructor()) {
            throw new Unread(new SourceNode(reference, source).source() + " is not a method of a group with no parameter");
        }
        return binding;
    }

    private static boolean isChoice(MethodInvocation call) {
        IMethodBinding binding = call.resolveMethodBinding();
        return binding != null && binding.getDeclaringClass().getErasure().getQualifiedName().equals(CHOICE);
    }

    private static boolean isList(ITypeBinding type) {
        return type != null && type.getErasure().getQualifiedName().equals(LIST);
    }

    private static boolean annotated(ITypeBinding type, String annotation) {
        for (IAnnotationBinding each : type.getAnnotations()) {
            if (each.getAnnotationType().getQualifiedName().equals(annotation)) return true;
        }
        return false;
    }

    private static String said(Expression node, String source) {
        return new SourceNode(node, source).source();
    }

    private static Expression returned(MethodDeclaration method) {
        Block body = method.getBody();
        if (body.statements().size() == 1 && body.statements().getFirst() instanceof ReturnStatement ret
                && ret.getExpression() != null) {
            return ret.getExpression();
        }
        throw new Unread("is not one return of a choice");
    }

    /** Why a choice does not read. */
    private static final class Unread extends RuntimeException {
        Unread(String why) {
            super(why, null, false, false);
        }
    }
}
