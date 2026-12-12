// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.chains;

import java.lang.reflect.RecordComponent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Whether a value a plugin built and the value the host read back from what it wrote are the same, part by part
 * (2026-12-12): a plugin names the bot's own enum by its simple name only ({@link EnumStandIns}), and the host reads it
 * back as its own stand-in of the bot's class, so the two constants are of different classes yet the same constant.
 * Likewise a stand-in of a method reference ({@link StandIns}) is its text, whichever copy of the class made it.
 */
public final class Alike {

    private Alike() {}

    /**
     * {@code built} and {@code read} are equal, or each part is: an enum constant by its class's simple name and its
     * name, a proxy by its interface and its text, a record of one class by each component, a list by each element.
     */
    public static boolean same(Object built, Object read) {
        if (Objects.equals(built, read)) return true;
        if (built == null || read == null) return false;
        if (built instanceof Enum<?> a && read instanceof Enum<?> b) {
            return a.name().equals(b.name()) && sameEnum(a.getDeclaringClass(), b.getDeclaringClass());
        }
        Optional<String> stoodIn = StandIns.source(built);
        if (stoodIn.isPresent()) return stoodIn.equals(StandIns.source(read));
        if (built instanceof List<?> a && read instanceof List<?> b) {
            if (a.size() != b.size()) return false;
            for (int i = 0; i < a.size(); i++) if (!same(a.get(i), b.get(i))) return false;
            return true;
        }
        if (built instanceof Record && built.getClass() == read.getClass()) {
            try {
                for (RecordComponent component : built.getClass().getRecordComponents()) {
                    component.getAccessor().setAccessible(true);
                    if (!same(component.getAccessor().invoke(built), component.getAccessor().invoke(read))) return false;
                }
                return true;
            } catch (ReflectiveOperationException | RuntimeException unreadable) {
                return false;
            }
        }
        return false;
    }

    /**
     * The same enum: by binary name, but a plugin's stand-in, named without a package ({@code TwoStepWay}), is the
     * bot's of that simple name; two enums of one simple name in different packages are not.
     */
    private static boolean sameEnum(Class<?> a, Class<?> b) {
        if (a.getName().equals(b.getName())) return true;
        boolean aBare = !a.getName().contains(".");
        boolean bBare = !b.getName().contains(".");
        if (aBare == bBare) return false;
        return simple(aBare ? b : a).equals(aBare ? a.getName() : b.getName());
    }

    private static String simple(Class<?> type) {
        String name = type.getName();
        return name.substring(Math.max(name.lastIndexOf('.'), name.lastIndexOf('$')) + 1);
    }
}
