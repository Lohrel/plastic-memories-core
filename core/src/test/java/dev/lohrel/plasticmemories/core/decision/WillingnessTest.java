package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.lohrel.plasticmemories.core.npc.HungerState;
import dev.lohrel.plasticmemories.core.npc.NpcDisposition;
import dev.lohrel.plasticmemories.core.npc.NpcMood;
import dev.lohrel.plasticmemories.core.npc.NpcState;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class WillingnessTest {

    private static NpcState state(int relationship, NpcMood mood, int energy, boolean night) {
        return new NpcState("villager", relationship, mood, energy, Optional.empty(), NpcDisposition.NEUTRAL, night);
    }

    @Test
    void aFriendAlwaysAgrees() {
        NpcState friend = state(70, NpcMood.CONTENT, 80, true);
        for (SkillDefinition skill : V15TestCatalogue.CATALOG.activeSkills()) {
            if (!skill.isNone()) {
                assertEquals(Compliance.OBEY, Willingness.of(friend, skill).choice(), skill.id());
                assertTrue(Willingness.reasons(friend, skill).isEmpty(), skill.id());
            }
        }
    }

    @Test
    void aSkillTheRelationshipDoesNotAllowIsRefused() {
        NpcState acquaintance = state(30, NpcMood.CONTENT, 80, false);
        SkillDefinition kiss = V15TestCatalogue.skill("KISS");
        SkillDefinition hug = V15TestCatalogue.skill("HUG");

        assertEquals(Compliance.REFUSE, Willingness.of(acquaintance, kiss).choice());
        assertEquals(List.of("you are not close enough to this player for that"),
                Willingness.reasons(acquaintance, kiss));
        assertEquals(Compliance.OBEY, Willingness.of(acquaintance, hug).choice());
    }

    @Test
    void someoneSheDislikesIsRefusedAndSomeoneSheHatesIgnored() {
        SkillDefinition follow = V15TestCatalogue.skill("FOLLOW");
        assertEquals(Compliance.REFUSE, Willingness.of(state(-60, NpcMood.CONTENT, 80, false), follow).choice());
        assertEquals(Compliance.IGNORE, Willingness.of(state(-90, NpcMood.CONTENT, 80, false), follow).choice());
    }

    @Test
    void neverRefusedSkillIsAlwaysObeyed() {
        SkillDefinition stop = V15TestCatalogue.skill("STOP");
        assertTrue(stop.neverRefused());
        assertEquals(Compliance.OBEY, Willingness.of(state(-100, NpcMood.MISERABLE, 0, true), stop).choice());
        assertTrue(Willingness.reasons(state(-100, NpcMood.MISERABLE, 0, true), stop).isEmpty());
    }

    @Test
    void heavyWorkWaitsForAFreshAndWillingNpc() {
        SkillDefinition chop = V15TestCatalogue.skill("CHOP");
        SkillDefinition follow = V15TestCatalogue.skill("FOLLOW");
        SkillDefinition hug = V15TestCatalogue.skill("HUG");

        NpcState foul = state(70, NpcMood.ANNOYED, 80, false);
        assertEquals(Compliance.REFUSE, Willingness.of(foul, chop).choice());
        assertEquals(List.of("you are in a foul mood"), Willingness.reasons(foul, chop));
        assertEquals(Compliance.OBEY, Willingness.of(foul, follow).choice());

        NpcState tired = state(70, NpcMood.CONTENT, 10, false);
        assertEquals(Compliance.REFUSE, Willingness.of(tired, chop).choice());
        assertEquals(List.of("you are worn out"), Willingness.reasons(tired, chop));
        assertEquals(Compliance.OBEY, Willingness.of(tired, hug).choice());
    }

    @Test
    void aHungryNpcLeavesHardWorkForLaterUnlessAllowedWhenHungry() {
        SkillDefinition chop = V15TestCatalogue.skill("CHOP");
        SkillDefinition follow = V15TestCatalogue.skill("FOLLOW");
        SkillDefinition cook = V15TestCatalogue.skill("COOK");

        NpcState hungry = new NpcState(
                "villager", 70, NpcMood.CONTENT, 80, Optional.empty(), NpcDisposition.NEUTRAL, false, HungerState.HUNGRY);
        assertEquals(Compliance.REFUSE, Willingness.of(hungry, chop).choice());
        assertEquals(List.of("you are too hungry for hard work"), Willingness.reasons(hungry, chop));
        assertEquals(Compliance.OBEY, Willingness.of(hungry, follow).choice());
        assertEquals(Compliance.OBEY, Willingness.of(hungry, cook).choice(), "allowedWhenHungry skills proceed");

        NpcState starving = new NpcState(
                "villager", 70, NpcMood.CONTENT, 80, Optional.empty(), NpcDisposition.NEUTRAL, false, HungerState.STARVING);
        assertEquals(List.of("you are starving"), Willingness.reasons(starving, chop));
        assertEquals(Compliance.OBEY, Willingness.of(state(70, NpcMood.CONTENT, 80, false), chop).choice(),
                "a fed NPC takes on heavy work");
    }
}
