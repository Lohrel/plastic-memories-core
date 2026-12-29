package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.lohrel.plasticmemories.core.npc.NpcDisposition;
import dev.lohrel.plasticmemories.core.npc.NpcMood;
import dev.lohrel.plasticmemories.core.npc.NpcState;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

final class HybridDecisionEngineTest {
    private static final NpcState FRIEND = new NpcState(
            "villager", 60, NpcMood.CONTENT, 100, Optional.empty(), NpcDisposition.NEUTRAL, false);
    private static final NpcState STRANGER = new NpcState(
            "villager", 0, NpcMood.CONTENT, 100, Optional.empty(), NpcDisposition.NEUTRAL, false);
    private static final List<SkillDefinition> IMPLEMENTED = V15TestCatalogue.CATALOG.implementedSkills();

    private static final class RecordingSkills implements DecisionEngine {
        List<SkillDefinition> offered;

        @Override
        public CompletableFuture<DecisionResult> decide(DecisionRequest request) {
            offered = request.availableSkills();
            return new WeightedDecisionEngine(V15TestCatalogue.CATALOG).decide(request);
        }
    }

    private static OptionScorer answers(Map<String, Double> probabilities) {
        return (text, options) -> probabilities;
    }

    private static List<SkillDefinition> offeredFor(OptionScorer gate, OptionScorer route, NpcState state) {
        RecordingSkills skills = new RecordingSkills();
        try (HybridDecisionEngine engine = new HybridDecisionEngine(
                gate, route, skills, V15TestCatalogue.CATALOG, V15TestCatalogue.TAXONOMY)) {
            engine.decide(new DecisionRequest(state, "anything", IMPLEMENTED)).join();
        }
        return skills.offered;
    }

    private static DecisionResult decided(OptionScorer gate, OptionScorer route) {
        try (HybridDecisionEngine engine = new HybridDecisionEngine(
                gate, route, new RecordingSkills(), V15TestCatalogue.CATALOG, V15TestCatalogue.TAXONOMY)) {
            return engine.decide(new DecisionRequest(FRIEND, "anything", IMPLEMENTED)).join();
        }
    }

    @Test
    void talkOffersNothing() {
        List<SkillDefinition> offered = offeredFor(answers(Map.of("TALKING", 0.9)), answers(Map.of("FOOD", 0.9)), FRIEND);

        assertEquals(List.of(), offered);
    }

    @Test
    void theRoutersSecondOpinionCanStillSayItIsTalk() {
        List<SkillDefinition> offered = offeredFor(
                answers(Map.of("WORK", 0.9)),
                answers(Map.of("TALKING", 0.7, "FOOD", 0.3)),
                FRIEND);

        assertEquals(List.of(), offered);
    }

    @Test
    void beyondHerOffersNothing() {
        assertEquals(List.of(), offeredFor(answers(Map.of("BEYOND", 0.9)), answers(Map.of("FOOD", 0.9)), FRIEND));
    }

    @Test
    void aRequestOffersTheRoutersGroup() {
        List<SkillDefinition> offered = offeredFor(answers(Map.of("WORK", 0.9)), answers(Map.of("FOOD", 0.9)), FRIEND);

        assertEquals(V15TestCatalogue.skills("COOK", "GIVE_FOOD", "EAT"), offered);
    }

    @Test
    void anUnsureRouterOffersTwoGroups() {
        List<SkillDefinition> offered = offeredFor(
                answers(Map.of("COMPANY", 0.9)),
                answers(Map.of("GOING", 0.5, "RESTING", 0.4, "FOOD", 0.1)),
                FRIEND);

        assertTrue(offered.contains(V15TestCatalogue.skill("FOLLOW")));
        assertTrue(offered.contains(V15TestCatalogue.skill("SIT")));
        assertFalse(offered.contains(V15TestCatalogue.skill("COOK")));
    }

    @Test
    void skillsTheRelationshipDoesNotAllowAreStillReadAndRefused() {
        List<SkillDefinition> offered = offeredFor(
                answers(Map.of("AFFECTION", 0.9)), answers(Map.of("TOUCH", 0.9)), STRANGER);

        SkillDefinition kiss = V15TestCatalogue.skill("KISS");
        assertTrue(offered.contains(kiss));
        assertEquals(Compliance.REFUSE, Willingness.of(STRANGER, kiss).choice());
    }

    @Test
    void beyondHerIsCarriedToTheReply() {
        assertTrue(decided(answers(Map.of("BEYOND", 0.9)), answers(Map.of("FOOD", 0.9))).beyond());
        assertTrue(decided(answers(Map.of("WORK", 0.9)), answers(Map.of("BEYOND", 0.8, "FOOD", 0.2))).beyond());
        assertFalse(decided(answers(Map.of("TALKING", 0.9)), answers(Map.of("FOOD", 0.9))).beyond());
    }

    @Test
    void builtSkillsMustBeRunnableWhilePlannedSkillsRemainOffered() {
        RecordingSkills skills = new RecordingSkills();
        try (HybridDecisionEngine engine = new HybridDecisionEngine(
                answers(Map.of("COMPANY", 0.9)),
                answers(Map.of("RESTING", 0.9)),
                skills,
                V15TestCatalogue.CATALOG,
                V15TestCatalogue.TAXONOMY)) {
            engine.decide(new DecisionRequest(FRIEND, "anything", V15TestCatalogue.skills("SIT"))).join();
        }

        assertEquals(V15TestCatalogue.skills("SIT", "SLEEP"), skills.offered);
    }

    @Test
    void aFailingStageFallsBackToTheSkillModel() {
        OptionScorer broken = (text, options) -> {
            throw new IllegalStateException("model gone");
        };
        List<SkillDefinition> offered = offeredFor(broken, answers(Map.of("FOOD", 0.9)), FRIEND);

        assertEquals(IMPLEMENTED, offered);
    }

    @Test
    void theGateHearingTalkAndTheRouterARequestIsADispute() {
        DecisionResult decided = decided(answers(Map.of("TALKING", 0.9)), answers(Map.of("GOING", 0.9)));

        assertTrue(decided.disputed());
        assertEquals(V15TestCatalogue.CATALOG.none(), decided.intent().choice());
    }

    @Test
    void theGateHearingARequestAndTheRouterTalkOrBeyondIsADispute() {
        assertTrue(decided(answers(Map.of("WORK", 0.9)), answers(Map.of("TALKING", 0.7, "FOOD", 0.3))).disputed());
        assertTrue(decided(answers(Map.of("WORK", 0.9)), answers(Map.of("BEYOND", 0.8, "FOOD", 0.2))).disputed());
    }

    @Test
    void theGateHearingBeyondHerAndTheRouterARequestIsADispute() {
        DecisionResult decided = decided(answers(Map.of("BEYOND", 0.9)), answers(Map.of("FOOD", 0.9)));

        assertTrue(decided.disputed());
        assertTrue(decided.beyond());
    }

    @Test
    void whenTheyAgreeThereIsNoDispute() {
        assertFalse(decided(answers(Map.of("WORK", 0.9)), answers(Map.of("FOOD", 0.9))).disputed());
        assertFalse(decided(answers(Map.of("TALKING", 0.9)), answers(Map.of("TALKING", 0.9))).disputed());
        assertFalse(decided(answers(Map.of("TALKING", 0.9)), answers(Map.of("BEYOND", 0.9))).disputed());
        assertFalse(decided(answers(Map.of("BEYOND", 0.9)), answers(Map.of("TALKING", 0.9))).disputed());
    }

    @Test
    void aRouterFailingOnTalkLeavesItTalk() {
        OptionScorer broken = (text, options) -> {
            throw new IllegalStateException("model gone");
        };
        RecordingSkills skills = new RecordingSkills();
        DecisionResult decided;
        try (HybridDecisionEngine engine = new HybridDecisionEngine(
                answers(Map.of("TALKING", 0.9)),
                broken,
                skills,
                V15TestCatalogue.CATALOG,
                V15TestCatalogue.TAXONOMY)) {
            decided = engine.decide(new DecisionRequest(FRIEND, "anything", IMPLEMENTED)).join();
        }

        assertEquals(List.of(), skills.offered);
        assertFalse(decided.disputed());
    }

    @Test
    void widenedGroupsSkipTalkAndBeyond() {
        List<SkillDefinition> offered = offeredFor(
                answers(Map.of("COMPANY", 0.9)),
                answers(Map.of("GOING", 0.45, "TALKING", 0.30, "RESTING", 0.15, "BEYOND", 0.10)),
                FRIEND);

        assertTrue(offered.contains(V15TestCatalogue.skill("FOLLOW")));
        assertTrue(offered.contains(V15TestCatalogue.skill("SIT")));
    }

    @Test
    void coarseEngineNarrowsToCategoryAndHandlesBeyondAndFailures() {
        RecordingSkills skills = new RecordingSkills();
        try (CoarseDecisionEngine coarse = new CoarseDecisionEngine(
                answers(Map.of("COMPANY", 0.9)), skills, V15TestCatalogue.TAXONOMY)) {
            coarse.decide(new DecisionRequest(FRIEND, "anything", IMPLEMENTED)).join();
        }
        assertTrue(skills.offered.contains(V15TestCatalogue.skill("FOLLOW")));
        assertFalse(skills.offered.contains(V15TestCatalogue.skill("COOK")));

        DecisionResult beyond;
        try (CoarseDecisionEngine coarse = new CoarseDecisionEngine(
                answers(Map.of("BEYOND", 0.9)), skills, V15TestCatalogue.TAXONOMY)) {
            beyond = coarse.decide(new DecisionRequest(FRIEND, "anything", IMPLEMENTED)).join();
        }
        assertTrue(beyond.beyond());
        assertEquals(List.of(), skills.offered);

        OptionScorer broken = (text, options) -> {
            throw new IllegalStateException("gate gone");
        };
        try (CoarseDecisionEngine coarse = new CoarseDecisionEngine(broken, skills, V15TestCatalogue.TAXONOMY)) {
            coarse.decide(new DecisionRequest(FRIEND, "anything", IMPLEMENTED)).join();
        }
        assertEquals(IMPLEMENTED, skills.offered);
    }

    @Test
    void unregisteredRetiredAndDuplicateSkillsInRequestAreNeverOfferedByHybrid() {
        SkillDefinition unregistered = new SkillDefinition(
                "TELEPORT", "COMPANY", "GOING", "unregistered", 0.1, -100, false);
        SkillDefinition retired = V15TestCatalogue.skill("WAVE");
        SkillDefinition sit = V15TestCatalogue.skill("SIT");
        RecordingSkills skills = new RecordingSkills();

        try (HybridDecisionEngine engine = new HybridDecisionEngine(
                answers(Map.of("COMPANY", 0.9)),
                answers(Map.of("RESTING", 0.9)),
                skills,
                V15TestCatalogue.CATALOG,
                V15TestCatalogue.TAXONOMY)) {
            engine.decide(new DecisionRequest(FRIEND, "anything", List.of(unregistered, retired, sit, sit))).join();
        }

        assertEquals(V15TestCatalogue.skills("SIT", "SLEEP"), skills.offered);
    }
}
