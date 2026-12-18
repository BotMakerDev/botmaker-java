// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr.chain.fixture;

/** What {@link Act#check} calls: a link that uses its argument, so a stand-in for it makes the call opaque. */
@FunctionalInterface
public interface Checked {
    boolean check();
}
