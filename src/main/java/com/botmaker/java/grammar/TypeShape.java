// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar;

import com.botmaker.plugin.api.value.ComponentType;

import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * What a value of a type can be made of, as a {@link ValueGrammar} declares it (spec
 * {@code 2026-12-04-params-variants-design.md} § Shared plugin parameters): two bots share a plugin parameter only when
 * its type's shapes are {@code equals}, whatever their plugin versions say. Read off the plugin's classes, which
 * come as jars without sources, the way the grammar reads them; never initialised (an enum's constants are its
 * fields).
 */
public sealed interface TypeShape {

    /** A JDK type, a primitive, a type nothing declares, or one met again inside itself: only its binary name. */
    record Named(String name) implements TypeShape {}

    /** An enum: its binary name and its constants' names. */
    record OfEnum(String name, SortedSet<String> constants) implements TypeShape {

        public OfEnum {
            constants = new TreeSet<>(constants);
        }
    }

    /** A type a plugin writes as a call: its binary name, its factory's name, and each part, withers included. */
    record OfCall(String name, String factory, List<Part> parts) implements TypeShape {

        public OfCall {
            parts = List.copyOf(parts);
        }
    }

    /** One part of a call: what a person reads it as, and its shape. */
    record Part(String label, TypeShape shape) {}

    /** A parameterized type: its raw shape and each argument's. */
    record Generic(TypeShape raw, List<TypeShape> arguments) implements TypeShape {

        public Generic {
            arguments = List.copyOf(arguments);
        }
    }

    /** An array of {@code component}. */
    record ArrayOf(TypeShape component) implements TypeShape {}

    /** The shape of {@code type} as {@code grammar} declares it. */
    static TypeShape of(Type type, ValueGrammar grammar) {
        return shape(type, grammar, new HashSet<>());
    }

    /** The walk behind {@link #of}: {@code seen} cuts a type met again inside itself. */
    private static TypeShape shape(Type type, ValueGrammar grammar, Set<String> seen) {
        return switch (type) {
            case ParameterizedType parameterized -> {
                List<TypeShape> arguments = new ArrayList<>();
                for (Type each : parameterized.getActualTypeArguments()) arguments.add(shape(each, grammar, seen));
                yield new Generic(shape(parameterized.getRawType(), grammar, seen), arguments);
            }
            case GenericArrayType array -> new ArrayOf(shape(array.getGenericComponentType(), grammar, seen));
            case Class<?> plain -> shapeOf(plain, grammar, seen);
            default -> new Named(type.getTypeName());
        };
    }

    private static TypeShape shapeOf(Class<?> type, ValueGrammar grammar, Set<String> seen) {
        if (type.isArray()) return new ArrayOf(shape(type.getComponentType(), grammar, seen));
        String name = type.getName();
        if (type.isPrimitive() || type.getPackageName().startsWith("java.") || !seen.add(name)) return new Named(name);
        try {
            if (type.isEnum()) {
                SortedSet<String> constants = new TreeSet<>();
                for (Field field : type.getDeclaredFields()) {
                    if (field.isEnumConstant()) constants.add(field.getName());
                }
                return new OfEnum(name, constants);
            }
            ComponentType<?> component = grammar.component(type).orElse(null);
            if (component == null) return new Named(name);
            List<Class<?>> types = component.componentTypes();
            List<String> labels = ValueGrammar.partLabels(component);
            List<Part> parts = new ArrayList<>();
            for (int i = 0; i < types.size(); i++) {
                parts.add(new Part(i < labels.size() ? labels.get(i) : "", shape(types.get(i), grammar, seen)));
            }
            Executable factory = component.factory();
            return new OfCall(name, factory == null ? "" : factory.getName(), parts);
        } catch (RuntimeException | LinkageError unread) {
            // A declaration that cannot be asked is its name: two bots share it only by name then.
            return new Named(name);
        } finally {
            seen.remove(name);
        }
    }
}
