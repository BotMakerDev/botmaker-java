// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.chains;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A constant of the bot's own enum, which the host cannot load ({@code TwoStepWay.TAP_YES} of GoogleSignIn's
 * {@code params/bot/}), stood in for by a class made from what the bot declares: the enum's binary name and its
 * constants' names, nothing else (2026-12-12). A plugin's value holding one ({@code Do.pressFirst(Running::twoStepWays,
 * TwoStepWay.TAP_YES, …)}) is then built, read and written like any other: the writer spells an enum constant by its
 * class's name, which is the bot's. The run uses the bot's real class; a constant's body, fields and methods are left
 * out here. {@link StandIns} does the same for an interface.
 */
public final class EnumStandIns {

    private EnumStandIns() {}

    /**
     * The class made for each enum name, of its latest declaration only, so two reads of the same enum hold the same
     * constants and an enum typed one constant at a time keeps one class, not one per state.
     */
    private static final Map<String, Made> MADE = new ConcurrentHashMap<>();

    private record Declared(String binaryName, List<String> constants) {
        Declared {
            constants = List.copyOf(constants);
        }
    }

    private record Made(Declared declared, Class<?> type) {
    }

    /**
     * The constant {@code name} of the enum {@code binaryName} ({@code com.bot.params.bot.TwoStepWay}) declaring
     * {@code constants} in that order; empty when {@code name} is none of them or no class can be made of the names.
     */
    public static Optional<Enum<?>> of(String binaryName, List<String> constants, String name) {
        if (binaryName == null || constants == null || !constants.contains(name)) return Optional.empty();
        Declared declared = new Declared(binaryName, constants);
        try {
            Made made = MADE.compute(binaryName, (key, was) -> was != null && was.declared().equals(declared)
                    ? was : new Made(declared, make(declared)));
            return Optional.of((Enum<?>) made.type().getField(name).get(null));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unmade) {
            // A name the JVM refuses (java.*, a duplicate constant) is no stand-in, never a failure of the caller's read.
            return Optional.empty();
        }
    }

    /** The class of {@code declared}: {@code public final enum}, its constants and {@code values()}. */
    private static Class<?> make(Declared declared) {
        ClassDesc self = ClassDesc.of(declared.binaryName());
        MethodTypeDesc init = MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_String, ConstantDescs.CD_int);
        List<String> constants = declared.constants();
        byte[] bytes = ClassFile.of().build(self, type -> {
            type.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL | ClassFile.ACC_SUPER | ClassFile.ACC_ENUM)
                    .withSuperclass(ConstantDescs.CD_Enum);
            for (String constant : constants) {
                type.withField(constant, self,
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC | ClassFile.ACC_FINAL | ClassFile.ACC_ENUM);
            }
            type.withMethodBody(ConstantDescs.INIT_NAME, init, ClassFile.ACC_PRIVATE, code -> code
                    .aload(0).aload(1).iload(2)
                    .invokespecial(ConstantDescs.CD_Enum, ConstantDescs.INIT_NAME, init)
                    .return_());
            type.withMethodBody(ConstantDescs.CLASS_INIT_NAME, ConstantDescs.MTD_void, ClassFile.ACC_STATIC, code -> {
                for (int i = 0; i < constants.size(); i++) {
                    code.new_(self).dup().ldc(constants.get(i)).ldc(i)
                            .invokespecial(self, ConstantDescs.INIT_NAME, init)
                            .putstatic(self, constants.get(i), self);
                }
                code.return_();
            });
            type.withMethodBody("values", MethodTypeDesc.of(self.arrayType()),
                    ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                        code.ldc(constants.size()).anewarray(self);
                        for (int i = 0; i < constants.size(); i++) {
                            code.dup().ldc(i).getstatic(self, constants.get(i), self).aastore();
                        }
                        code.areturn();
                    });
        });
        return new Defining().define(declared.binaryName(), bytes);
    }

    /** A loader of one made class, over the platform's: the class names nothing but the JDK. */
    private static final class Defining extends ClassLoader {
        Defining() {
            super(ClassLoader.getPlatformClassLoader());
        }

        Class<?> define(String name, byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
