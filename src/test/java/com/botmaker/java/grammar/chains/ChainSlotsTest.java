// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.java.grammar.chains;

import com.botmaker.java.grammar.SourceNode;
import com.botmaker.java.grammar.ValueGrammar;
import com.botmaker.java.grammar.chains.fixture.Act;
import com.botmaker.java.grammar.chains.fixture.Label;
import com.botmaker.java.grammar.chains.fixture.Mark;
import com.botmaker.java.grammar.chains.fixture.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The editor's view of a woven chain: a slot per call, and the links "+ add" offers (spec § 6). */
class ChainSlotsTest {

    private static final ValueGrammar EMPTY = ValueGrammar.empty();

    @Test
    void slotPerCall() {
        List<ChainSlots.Slot> slots = slots("""
                Act.press(Tag.of("a"))
                        .serves(Mark.of("m"), Mark.of("n"))
                        .then(Labels.B)""");

        assertEquals(List.of("press", "serves", "then"), slots.stream().map(ChainSlots.Slot::name).toList());
        assertTrue(slots.stream().noneMatch(ChainSlots.Slot::closed));
        ChainSlots.Slot serves = slots.get(1);
        assertEquals(2, serves.arguments().size(), "a varargs call: a part per element");
        assertEquals(Mark.class, serves.arguments().getFirst().form());
        assertEquals("Mark.of(\"n\")", serves.arguments().get(1).source());
        ChainSlots.Slot then = slots.get(2);
        assertEquals(Label.class, then.arguments().getFirst().form());
        assertEquals("Labels.B", then.arguments().getFirst().source());
        assertEquals(Tag.class, slots.getFirst().arguments().getFirst().form());
    }

    @Test
    void opaqueSlotClosed() {
        List<ChainSlots.Slot> slots = slots("Act.press(Tag.of(\"a\")).check(Facts::x).then(Labels.B)");

        ChainSlots.Slot check = slots.get(1);
        assertEquals("check", check.name());
        assertTrue(check.closed());
        assertEquals(List.of(), check.arguments());
        assertEquals("check(Facts::x)", check.text(), "the call alone, without the chain before it");
        assertFalse(slots.get(2).closed(), "the call after an opaque one still has its slot");
        assertEquals("then(Labels.B)", slots.get(2).text());
    }

    @Test
    void chainOnConstantSkipsTheConstant() {
        List<ChainSlots.Slot> slots = slots("Acts.START.then(Labels.B)");

        assertEquals(List.of("then"), slots.stream().map(ChainSlots.Slot::name).toList(),
                "the constant's $named reference is no call the bot wrote");
    }

    @Test
    void noSlotsForWhatIsNoChain() {
        assertEquals(Optional.empty(), EMPTY.callsOfInitializer(Label.class, parse("Labels.HELLO")));
        assertEquals(Optional.empty(), EMPTY.callsOfInitializer(String.class, parse("\"a\"")));
    }

    @Test
    void overloadsListedApart() {
        List<String> labels = ValueGrammar.links(Act.class).stream().map(ChainSlots.Link::label).toList();

        assertTrue(labels.contains("needs(Mark…)"), labels::toString);
        assertTrue(labels.contains("needs(Condition…)"), labels::toString);
        assertTrue(labels.contains("needs(Mark)"), labels::toString);
        assertTrue(labels.contains("or(Way, Tag)"), labels::toString);
        assertFalse(labels.stream().anyMatch(label -> label.startsWith("press(")), "a factory is no link");
        assertFalse(labels.stream().anyMatch(label -> label.startsWith("input(")), "an accessor is no link");
        assertEquals(List.of(), ValueGrammar.links(String.class));
    }

    @Test
    void saysFromTheAnnotation() {
        List<ChainSlots.Link> links = ValueGrammar.links(Act.class);
        ChainSlots.Link then = links.stream().filter(link -> link.name().equals("then")).findFirst().orElseThrow();
        ChainSlots.Link until = links.stream().filter(link -> link.name().equals("until")).findFirst().orElseThrow();

        assertEquals(Optional.of("Runs the label after it."), then.says());
        assertEquals(Optional.empty(), until.says(), "no annotation: the editor falls back to the javadoc");
        List<ChainSlots.Slot> slots = slots("Act.press(Tag.of(\"a\")).check(Facts::x).then(Labels.B)");
        assertEquals(Optional.of("Runs the label after it."), slots.get(2).says());
        assertEquals(Optional.empty(), slots.get(1).says(), "a closed slot has no method to ask");
        assertEquals(Optional.empty(), slots.getFirst().says());
    }

    private static List<ChainSlots.Slot> slots(String source) {
        return EMPTY.callsOfInitializer(Act.class, parse(source))
                .orElseThrow(() -> new AssertionError("no slots: " + source));
    }

    private static SourceNode parse(String source) {
        return SourceNode.parse(source).orElseThrow();
    }
}
