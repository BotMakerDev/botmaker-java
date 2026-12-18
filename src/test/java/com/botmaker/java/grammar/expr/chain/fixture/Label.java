// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr.chain.fixture;

import java.util.Objects;

/** A final class whose constructor checks its argument: a bot's constant of it cannot be built by its factory. */
public final class Label {

    private final String text;

    private Label(String text) {
        if (text.isBlank()) throw new IllegalArgumentException("no text");
        this.text = text;
    }

    public static Label of(String text) {
        return new Label(text);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Label label && Objects.equals(label.text, text);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(text);
    }
}
