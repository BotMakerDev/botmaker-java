// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.chains;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A bot's enum constant the host cannot load, stood in for by a class made of its names (2026-12-12). */
class EnumStandInsTest {

    private static final List<String> WAYS = List.of("TAP_YES", "SMS_CODE");

    @Test
    void aConstantIsARealEnumConstantOfTheBotsName() {
        Enum<?> sms = EnumStandIns.of("com.bot.params.bot.TwoStepWay", WAYS, "SMS_CODE").orElseThrow();

        assertEquals("SMS_CODE", sms.name());
        assertEquals(1, sms.ordinal());
        assertEquals("com.bot.params.bot.TwoStepWay", sms.getDeclaringClass().getName());
        assertTrue(sms.getDeclaringClass().isEnum());
        assertEquals(2, sms.getDeclaringClass().getEnumConstants().length);
    }

    @Test
    void oneDeclarationOneClassAnotherDeclarationAnother() {
        Enum<?> once = EnumStandIns.of("com.bot.Ways", WAYS, "TAP_YES").orElseThrow();
        assertSame(once, EnumStandIns.of("com.bot.Ways", WAYS, "TAP_YES").orElseThrow());
        assertNotSame(once.getDeclaringClass(),
                EnumStandIns.of("com.bot.Ways", List.of("TAP_YES"), "TAP_YES").orElseThrow().getDeclaringClass());
    }

    @Test
    void aNameTheEnumLacksOrNoClassNameIsNone() {
        assertTrue(EnumStandIns.of("com.bot.Ways", WAYS, "BACKUP").isEmpty());
        assertTrue(EnumStandIns.of("com.bot.Ways;", WAYS, "TAP_YES").isEmpty());
    }
}
