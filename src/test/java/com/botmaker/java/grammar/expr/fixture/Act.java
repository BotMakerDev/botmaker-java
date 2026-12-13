// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr.fixture;

/**
 * Two kinds of one thing built by chains, as the SDK's {@code Button} and {@code TextField} are: each kind has its own
 * factory, and both answer a step of the same name, {@code tried()}.
 */
public sealed interface Act {

    /** This act, tried. */
    Act tried();

    /** An act pressed. */
    record Tap(Do.Picture picture, boolean isTried) implements Act {

        public static Tap of(Do.Picture picture) {
            return new Tap(picture, false);
        }

        @Override
        public Tap tried() {
            return new Tap(picture, true);
        }

        /** Only a tap is held. */
        public Tap held() {
            return this;
        }
    }

    /** An act typed into. */
    record Typed(Do.Picture picture, boolean isTried) implements Act {

        public static Typed of(Do.Picture picture) {
            return new Typed(picture, false);
        }

        @Override
        public Typed tried() {
            return new Typed(picture, true);
        }
    }
}
