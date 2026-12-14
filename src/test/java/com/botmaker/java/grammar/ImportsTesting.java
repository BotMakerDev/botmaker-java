// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar;

import org.eclipse.jdt.core.dom.Name;

import java.util.List;

/** A value's imports as the names a test compares, the nodes being compared as trees nowhere else. */
public final class ImportsTesting {

    private ImportsTesting() {}

    public static List<String> named(JavaValue value) {
        return value.imports().stream().map(Name::getFullyQualifiedName).toList();
    }
}
