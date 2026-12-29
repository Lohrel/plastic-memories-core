package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class GestureCatalogTest {

    @Test
    void validatesTagAndSkillIdBounds() {
        assertThrows(IllegalArgumentException.class, () -> GestureDefinition.emote(""));
        assertThrows(IllegalArgumentException.class, () -> GestureDefinition.emote("Nod"));
        assertThrows(IllegalArgumentException.class, () -> GestureDefinition.emote("shake_head"));
        assertThrows(IllegalArgumentException.class, () -> GestureDefinition.emote("a".repeat(25)));
        assertThrows(IllegalArgumentException.class, () -> GestureDefinition.action("hug", "NONE"));
        assertThrows(IllegalArgumentException.class, () -> GestureDefinition.action("hug", "hug"));
    }

    @Test
    void rejectsDuplicateTags() {
        GestureDefinition first = GestureDefinition.emote("nod");
        GestureDefinition duplicate = GestureDefinition.emote("nod");

        assertThrows(IllegalArgumentException.class, () -> GestureCatalog.of(List.of(first, duplicate)));
    }

    @Test
    void standardCatalogContainsAll33GesturesWithExpectedActionLinks() {
        GestureCatalog standard = GestureCatalog.standard();

        assertEquals(33, standard.size());
        assertEquals(28, standard.emotesOnly().size());

        for (String actionTag : List.of("hug", "kiss", "hold-hands", "dance", "sing")) {
            GestureDefinition def = standard.findByTag(actionTag).orElseThrow();
            assertTrue(def.isAction(), actionTag + " should be action-linked");
        }
        assertEquals(Optional.of("HUG"), standard.findByTag("hug").orElseThrow().skillId());
        assertEquals(Optional.of("KISS"), standard.findByTag("kiss").orElseThrow().skillId());
        assertEquals(Optional.of("HOLD_HANDS"), standard.findByTag("hold-hands").orElseThrow().skillId());
        assertEquals(Optional.of("DANCE"), standard.findByTag("dance").orElseThrow().skillId());
        assertEquals(Optional.of("SING"), standard.findByTag("sing").orElseThrow().skillId());

        // Retired skills (wave, bow) are pure animation emotes so ADR 004's retired-skill rule holds.
        assertFalse(standard.findByTag("wave").orElseThrow().isAction());
        assertFalse(standard.findByTag("bow").orElseThrow().isAction());
        assertFalse(standard.findByTag("nod").orElseThrow().isAction());
        assertFalse(standard.findByTag("shake-head").orElseThrow().isAction());
        assertFalse(standard.findByTag("pat-head").orElseThrow().isAction());
    }

    @Test
    void normalizesLookupInputAndFormatsPromptLists() {
        GestureCatalog standard = GestureCatalog.standard();

        assertEquals("shake-head", standard.findByTag("  Shake Head ").orElseThrow().tag());
        assertEquals("shake-head", standard.findByTag("SHAKE_HEAD").orElseThrow().tag());
        assertEquals(Optional.empty(), standard.findByTag(null));
        assertEquals(Optional.empty(), standard.findByTag("   "));
        assertEquals(Optional.empty(), standard.findByTag("backflip"));
        assertEquals(Optional.empty(), standard.findByTag("a".repeat(1_000)));

        assertEquals("{nod}", standard.findByTag("nod").orElseThrow().token());
        assertEquals(
                "{nod} {shake-head}",
                GestureCatalog.promptList(List.of(
                        standard.findByTag("nod").orElseThrow(),
                        standard.findByTag("shake-head").orElseThrow())));
        assertTrue(standard.promptList().contains("{wave}"));
        assertTrue(standard.promptList().contains("{sing}"));
    }
}
