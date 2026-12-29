package dev.lohrel.plasticmemories.core.npc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

final class NpcStateTest {

    @Test
    void clampsRelationshipAndEnergyToBounds() {
        NpcState high = new NpcState(
                "farmer", 250, NpcMood.HAPPY, 150, Optional.empty(), NpcDisposition.AGREEABLE, false);
        NpcState low = new NpcState(
                "farmer", -250, NpcMood.MISERABLE, -20, Optional.of("CHOP"), NpcDisposition.DIFFICULT, true);

        assertEquals(100, high.relationship());
        assertEquals(100, high.energy());
        assertFalse(high.busy());
        assertEquals(HungerState.FED, high.hunger());
        assertFalse(high.hungry());
        assertFalse(high.starving());

        assertEquals(-100, low.relationship());
        assertEquals(0, low.energy());
        assertTrue(low.busy());
    }

    @Test
    void hungerStateReflectsFedHungryAndStarving() {
        NpcState fed = new NpcState(
                "villager", 10, NpcMood.NEUTRAL, 50, Optional.empty(), NpcDisposition.NEUTRAL, false, HungerState.FED);
        NpcState hungry = new NpcState(
                "villager", 10, NpcMood.NEUTRAL, 50, Optional.empty(), NpcDisposition.NEUTRAL, false, HungerState.HUNGRY);
        NpcState starving = new NpcState(
                "villager", 10, NpcMood.NEUTRAL, 50, Optional.empty(), NpcDisposition.NEUTRAL, false, HungerState.STARVING);

        assertFalse(fed.hungry());
        assertFalse(fed.starving());
        assertTrue(hungry.hungry());
        assertFalse(hungry.starving());
        assertTrue(starving.hungry());
        assertTrue(starving.starving());
    }

    @Test
    void moodNearestPicksClosestBand() {
        assertEquals(NpcMood.MISERABLE, NpcMood.nearest(-90));
        assertEquals(NpcMood.ANNOYED, NpcMood.nearest(-40));
        assertEquals(NpcMood.NEUTRAL, NpcMood.nearest(10));
        assertEquals(NpcMood.CONTENT, NpcMood.nearest(45));
        assertEquals(NpcMood.HAPPY, NpcMood.nearest(90));
    }

    @Test
    void expressionsDistinguishConversationFromBodyState() {
        assertTrue(NpcExpression.HAPPY.fromConversation());
        assertTrue(NpcExpression.ANGRY.fromConversation());
        assertFalse(NpcExpression.NEUTRAL.fromConversation());
        assertFalse(NpcExpression.CLOSED.fromConversation());
        assertFalse(NpcExpression.SAD.fromConversation());
    }
}
