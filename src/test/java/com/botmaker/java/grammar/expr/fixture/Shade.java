// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr.fixture;

/**
 * Kinds of a look, as the SDK's {@code ButtonState}: an open interface an enum implements, so a part taking a
 * {@code Shade} is written {@code Tone.DARK}, which no grammar declares.
 */
public interface Shade {

    /** The shades a bot names by constant. */
    enum Tone implements Shade { LIGHT, DARK }
}
