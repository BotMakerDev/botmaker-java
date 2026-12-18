// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr.chain.fixture;

/** @param field the screen's field it names */
public record Tag(String field) {

    public static Tag of(String field) {
        return new Tag(field);
    }
}
