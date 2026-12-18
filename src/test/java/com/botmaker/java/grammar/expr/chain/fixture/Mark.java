// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr.chain.fixture;

/** A sealed interface: a bot's constant of it is held by its one permitted record. */
public sealed interface Mark permits Mark.Goal {

    static Mark of(String name) {
        return new Goal(name);
    }

    /** @param name the goal's name */
    record Goal(String name) implements Mark {}
}
