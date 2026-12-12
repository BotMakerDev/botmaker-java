// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.chains;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlikeTest {

    record Way(Enum<?> constant, String input) {}

    record Ranked(List<Way> ways, Object order) {}

    @Test
    void aPluginsSimpleNamedConstantIsTheBotsOwn() {
        Enum<?> plugin = EnumStandIns.of("TwoStepWay", List.of("TAP_YES", "SMS_CODE"), "SMS_CODE").orElseThrow();
        Enum<?> host = EnumStandIns.of("com.bot.params.bot.TwoStepWay", List.of("TAP_YES", "SMS_CODE"), "SMS_CODE")
                .orElseThrow();
        Enum<?> other = EnumStandIns.of("com.bot.params.bot.TwoStepWay", List.of("TAP_YES", "SMS_CODE"), "TAP_YES")
                .orElseThrow();

        assertTrue(Alike.same(new Ranked(List.of(new Way(plugin, "sms")), "x"),
                new Ranked(List.of(new Way(host, "sms")), "x")));
        assertFalse(Alike.same(new Way(plugin, "sms"), new Way(other, "sms")));
    }

    @Test
    void enumsOfOneSimpleNameInTwoPackagesAreNotAlike() {
        Enum<?> a = EnumStandIns.of("com.a.Mode", List.of("FAST"), "FAST").orElseThrow();
        Enum<?> b = EnumStandIns.of("com.b.Mode", List.of("FAST"), "FAST").orElseThrow();

        assertFalse(Alike.same(new Way(a, "x"), new Way(b, "x")));
    }

    @Test
    void aLostPartIsNotAlike() {
        Enum<?> plugin = EnumStandIns.of("TwoStepWay", List.of("TAP_YES"), "TAP_YES").orElseThrow();

        assertFalse(Alike.same(new Ranked(List.of(new Way(plugin, "yes")), "x"), new Ranked(List.of(), "x")));
        assertFalse(Alike.same(new Ranked(List.of(new Way(plugin, "yes")), "x"), new Ranked(null, "x")));
        assertFalse(Alike.same(new Way(plugin, "yes"), new Way(plugin, "no")));
    }
}
