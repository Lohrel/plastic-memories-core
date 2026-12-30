package dev.lohrel.plasticmemories.core.npc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class NpcProfileTest {

    @Test
    void enforcesFieldBoundsAndRedactsToString() {
        assertTrue(NpcProfile.empty().isEmpty());
        assertThrows(
                IllegalArgumentException.class,
                () -> NpcProfile.create("a".repeat(NpcProfile.MAX_DESCRIPTION_LENGTH + 1), "", "", ""));

        NpcProfile profile = NpcProfile.create("Town blacksmith", "Gruff", "Scarred hands", "Former soldier");
        assertFalse(profile.isEmpty());
        assertEquals("Town blacksmith", profile.description());

        String rendered = profile.toString();
        assertFalse(rendered.contains("Town blacksmith"));
        assertFalse(rendered.contains("Former soldier"));
        assertTrue(rendered.contains("NpcProfile["));
    }
}
