package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.lohrel.plasticmemories.core.npc.NpcDisposition;
import dev.lohrel.plasticmemories.core.npc.NpcMood;
import dev.lohrel.plasticmemories.core.npc.NpcState;
import dev.lohrel.plasticmemories.core.skill.SkillCatalog;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class ReplyActionTest {

    private static final GestureCatalog GESTURES = GestureCatalog.standard();
    private static final SkillCatalog CATALOG = V15TestCatalogue.CATALOG;
    private static final Optional<SkillOutcome> NOTHING_ASKED = Optional.empty();

    private static NpcState state(int relationship, Optional<String> doing) {
        return new NpcState("", relationship, NpcMood.CONTENT, 80, doing, NpcDisposition.NEUTRAL, false);
    }

    private static GestureDefinition gesture(String tag) {
        return GESTURES.findByTag(tag).orElseThrow();
    }

    @Test
    void aFreeWillingNpcStartsWhatHerActionTagNames() {
        assertEquals(
                Optional.of(V15TestCatalogue.skill("HUG")),
                ReplyAction.toStart(gesture("hug"), state(50, Optional.empty()), NOTHING_ASKED, CATALOG));
        assertEquals(
                Optional.of(V15TestCatalogue.skill("DANCE")),
                ReplyAction.toStart(gesture("dance"), state(50, Optional.empty()), NOTHING_ASKED, CATALOG));
    }

    @Test
    void pureEmotesIncludingWaveAndBowStartNoSkill() {
        assertEquals(Optional.empty(), ReplyAction.toStart(gesture("nod"), state(50, Optional.empty()), NOTHING_ASKED, CATALOG));
        assertEquals(Optional.empty(), ReplyAction.toStart(gesture("pat-head"), state(90, Optional.empty()), NOTHING_ASKED, CATALOG));
        assertEquals(Optional.empty(), ReplyAction.toStart(gesture("wave"), state(90, Optional.empty()), NOTHING_ASKED, CATALOG));
        assertEquals(Optional.empty(), ReplyAction.toStart(gesture("bow"), state(90, Optional.empty()), NOTHING_ASKED, CATALOG));
        assertEquals(Optional.empty(), ReplyAction.toStart(null, state(90, Optional.empty()), NOTHING_ASKED, CATALOG));
    }

    @Test
    void unimplementedRetiredAndUnknownSkillsFailClosed() {
        assertEquals(
                Optional.empty(),
                ReplyAction.toStart(gesture("hold-hands"), state(90, Optional.empty()), NOTHING_ASKED, CATALOG));
        assertEquals(
                Optional.empty(),
                ReplyAction.toStart(gesture("sing"), state(90, Optional.empty()), NOTHING_ASKED, CATALOG));

        // Even if a custom gesture links to a retired or missing skill, ReplyAction fails closed.
        GestureDefinition retiredLinked = GestureDefinition.action("wave", "WAVE");
        GestureDefinition missingLinked = GestureDefinition.action("teleport", "TELEPORT");
        assertEquals(Optional.empty(), ReplyAction.toStart(retiredLinked, state(100, Optional.empty()), NOTHING_ASKED, CATALOG));
        assertEquals(Optional.empty(), ReplyAction.toStart(missingLinked, state(100, Optional.empty()), NOTHING_ASKED, CATALOG));
    }

    @Test
    void aTagNeverReplacesAnActiveTaskOrAnythingAskedThisTurn() {
        assertEquals(
                Optional.empty(),
                ReplyAction.toStart(gesture("dance"), state(50, Optional.of("cooking")), NOTHING_ASKED, CATALOG));
        for (SkillOutcome outcome : List.of(
                SkillOutcome.started(),
                SkillOutcome.done(),
                SkillOutcome.failed("there is no furnace nearby"),
                SkillOutcome.noAnswer())) {
            assertEquals(
                    Optional.empty(),
                    ReplyAction.toStart(gesture("hug"), state(50, Optional.empty()), Optional.of(outcome), CATALOG),
                    outcome.kind().name());
        }
    }

    @Test
    void willingnessGatesReplyActionsJustLikePlayerRequests() {
        assertEquals(Optional.empty(), ReplyAction.toStart(gesture("kiss"), state(30, Optional.empty()), NOTHING_ASKED, CATALOG));
        assertEquals(
                Optional.of(V15TestCatalogue.skill("KISS")),
                ReplyAction.toStart(gesture("kiss"), state(80, Optional.empty()), NOTHING_ASKED, CATALOG));
    }

    @Test
    void offeredIncludesAllPureEmotesAndOnlyStartableActions() {
        List<GestureDefinition> offered = ReplyAction.offered(GESTURES, state(30, Optional.empty()), NOTHING_ASKED, CATALOG);

        assertTrue(offered.contains(gesture("nod")));
        assertTrue(offered.contains(gesture("pat-head")));
        assertTrue(offered.contains(gesture("wave")));
        assertTrue(offered.contains(gesture("bow")));
        assertTrue(offered.contains(gesture("hug")));
        assertFalse(offered.contains(gesture("kiss")));
        assertFalse(offered.contains(gesture("sing")));
        assertFalse(offered.contains(gesture("hold-hands")));

        List<GestureDefinition> busyOffered = ReplyAction.offered(
                GESTURES, state(90, Optional.of("cooking")), NOTHING_ASKED, CATALOG);
        assertFalse(busyOffered.contains(gesture("dance")));
        assertTrue(busyOffered.contains(gesture("nod")));
    }
}
