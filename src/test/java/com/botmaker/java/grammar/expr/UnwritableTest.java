// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.expr;

import com.botmaker.java.grammar.BotNames;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.java.grammar.expr.chain.fixture.Act;
import com.botmaker.java.grammar.expr.chain.fixture.Tag;
import com.botmaker.java.grammar.expr.fixture.Do;
import com.botmaker.plugin.api.value.ComponentType;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Executable;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A value a run made, of a chain type with no declared factory: nothing writes it, and the refusal names its type. */
class UnwritableTest {

    private static final ValueGrammar EMPTY = ValueGrammar.empty();

    @Test
    void runsChainWithNoFactoryRefusedNamingItsType() {
        Act made = Act.press(Tag.of("a")).wait(3);

        assertEquals(Optional.empty(), EMPTY.write(Act.class, made, BotNames.NONE));
        String why = EMPTY.unwritable(made).orElseThrow();
        assertTrue(why.startsWith("Act has no declared factory"), why);
    }

    /** The SDK's case (spec §5.3): a {@code Do} a run built, with links, is never written by a guess. */
    @Test
    void runsDoIsRefusedNamingDo() {
        Do made = Do.press(new Do.Picture("chest")).serves(new Do.Goal("gold")).first();

        assertEquals(Optional.empty(), EMPTY.write(Do.class, made, BotNames.NONE));
        String why = EMPTY.unwritable(made).orElseThrow();
        assertTrue(why.startsWith("Do has no declared factory"), why);
    }

    /**
     * A chain type equal by identity alone is never built back equal, so nothing can tell its links were dropped:
     * it is written by its factory, as before, never refused.
     */
    @Test
    void aChainEqualByIdentityIsWrittenByItsFactory() {
        ValueGrammar grammar = ValueGrammar.of(List.of(), List.of(BELL));
        Bell made = Bell.of(3).louder();

        assertTrue(grammar.write(Bell.class, made, BotNames.NONE).isPresent());
        assertEquals(Optional.empty(), grammar.unwritable(made));
    }

    /** A plugin type with a factory and a link, and no {@code equals} of its own. */
    public static final class Bell {
        private final int tone;

        private Bell(int tone) {
            this.tone = tone;
        }

        public static Bell of(int tone) {
            return new Bell(tone);
        }

        public Bell louder() {
            return new Bell(tone + 1);
        }

        public int tone() {
            return tone;
        }
    }

    private static final ComponentType<Bell> BELL = new ComponentType<>() {
        @Override public Class<Bell> type() { return Bell.class; }
        @Override public Executable factory() {
            try {
                return Bell.class.getMethod("of", int.class);
            } catch (NoSuchMethodException e) {
                throw new AssertionError(e);
            }
        }
        @Override public List<Class<?>> componentTypes() { return List.of(int.class); }
        @Override public List<Object> components(Bell bell) { return List.of(bell.tone()); }
        @Override public Bell build(List<Object> parts) { return Bell.of(((Number) parts.get(0)).intValue()); }
    };

    @Test
    void whatIsNoChainIsNotRefused() {
        assertEquals(Optional.empty(), EMPTY.unwritable("text"));
        assertEquals(Optional.empty(), EMPTY.unwritable(null));
    }
}
