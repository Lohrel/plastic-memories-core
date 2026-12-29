package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.lohrel.plasticmemories.core.npc.NpcDisposition;
import dev.lohrel.plasticmemories.core.npc.NpcMood;
import dev.lohrel.plasticmemories.core.npc.NpcState;
import dev.lohrel.plasticmemories.core.skill.SkillCatalog;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class WeightedDecisionEngineTest {

    private static final SkillDefinition NONE = V15TestCatalogue.CATALOG.none();
    private static final SkillDefinition COOK = V15TestCatalogue.skill("COOK");
    private static final SkillDefinition CHOP = V15TestCatalogue.skill("CHOP");
    private static final SkillDefinition HARVEST = V15TestCatalogue.skill("HARVEST");
    private static final SkillDefinition GIVE_FOOD = V15TestCatalogue.skill("GIVE_FOOD");
    private static final SkillDefinition FOLLOW = V15TestCatalogue.skill("FOLLOW");
    private static final SkillDefinition WAIT = V15TestCatalogue.skill("WAIT");
    private static final SkillDefinition KISS = V15TestCatalogue.skill("KISS");
    private static final List<SkillDefinition> WORK_SKILLS = List.of(COOK, CHOP, HARVEST);

    private static WeightedDecisionEngine engine() {
        return new WeightedDecisionEngine(V15TestCatalogue.CATALOG);
    }

    @Test
    void askingForFoodIsNotTheSameAsAskingForCooking() {
        List<SkillDefinition> both = List.of(COOK, GIVE_FOOD);

        assertEquals(COOK, decide(
                state(60, NpcMood.HAPPY, 90, Optional.empty(), NpcDisposition.AGREEABLE),
                "cook dinner for me", both).intent().choice());
        assertEquals(GIVE_FOOD, decide(
                state(60, NpcMood.HAPPY, 90, Optional.empty(), NpcDisposition.AGREEABLE),
                "bring me food", both).intent().choice());
        assertEquals(GIVE_FOOD, decide(
                state(60, NpcMood.HAPPY, 90, Optional.empty(), NpcDisposition.AGREEABLE),
                "do you have something to eat", both).intent().choice());
    }

    @Test
    void aFriendlyRestedNpcAgreesToAReasonableRequest() {
        DecisionResult result = decide(
                state(60, NpcMood.HAPPY, 90, Optional.empty(), NpcDisposition.AGREEABLE),
                "I'm starving, could you cook something?");

        assertEquals(Compliance.OBEY, result.compliance().choice());
        assertEquals(COOK, result.intent().choice());
        assertTrue(result.actsOnSkill());
    }

    @Test
    void theAnnoyedFarmerRefusesHeavyWork() {
        DecisionResult result = decide(
                state(-30, NpcMood.ANNOYED, 22, Optional.of("HARVEST"), NpcDisposition.DIFFICULT),
                "We need wood, go to work.");

        assertEquals(CHOP, result.intent().choice());
        assertEquals(Compliance.REFUSE, result.compliance().choice());
    }

    @Test
    void aWillingNpcAgreesRatherThanPuttingItOff() {
        DecisionResult result = decide(
                state(70, NpcMood.CONTENT, 35, Optional.of("HARVEST"), NpcDisposition.AGREEABLE),
                "Could you chop some wood?");

        assertEquals(Compliance.OBEY, result.compliance().choice());
    }

    @Test
    void hatedPesteringIsIgnoredOutright() {
        DecisionResult result = decide(
                state(-95, NpcMood.MISERABLE, 10, Optional.of("HARVEST"), NpcDisposition.DIFFICULT),
                "Go chop wood, now.");

        assertEquals(Compliance.IGNORE, result.compliance().choice());
        assertTrue(result.compliance().probabilityOf(Compliance.IGNORE) > 0.15);
    }

    @Test
    void smallTalkAsksForNoSkill() {
        DecisionResult result = decide(
                state(40, NpcMood.CONTENT, 80, Optional.empty(), NpcDisposition.NEUTRAL),
                "Good morning! Lovely weather today.");

        assertEquals(NONE, result.intent().choice());
    }

    @Test
    void onlyAvailableSkillsCanBeChosen() {
        DecisionResult result = engine().decide(new DecisionRequest(
                state(40, NpcMood.CONTENT, 80, Optional.empty(), NpcDisposition.NEUTRAL),
                "Chop me some wood please.",
                List.of(COOK))).join();

        assertEquals(NONE, result.intent().choice());
    }

    @Test
    void probabilitiesAreADistributionAndConfidenceIsTheMargin() {
        DecisionResult result = decide(
                state(0, NpcMood.NEUTRAL, 50, Optional.empty(), NpcDisposition.NEUTRAL), "Hello there.");

        double total = result.compliance().probabilities().values().stream().mapToDouble(Double::doubleValue).sum();
        assertEquals(1.0, total, 1e-6);
        assertTrue(result.compliance().probabilities().values().stream().allMatch(value -> value >= 0));
        double top = result.compliance().probabilities().values().stream().mapToDouble(Double::doubleValue).max().orElseThrow();
        assertTrue(result.compliance().confidence() <= top);
    }

    @Test
    void theSameRequestInTheSameStateIsAnsweredDeterministically() {
        NpcState npc = state(20, NpcMood.NEUTRAL, 60, Optional.empty(), NpcDisposition.NEUTRAL);
        WeightedDecisionEngine rules = engine();

        Set<Compliance> seen = new HashSet<>();
        for (int attempt = 0; attempt < 50; attempt++) {
            seen.add(rules.decide(new DecisionRequest(npc, "Cook please.", WORK_SKILLS)).join().compliance().choice());
        }

        assertEquals(Set.of(Compliance.OBEY), seen);
    }

    @Test
    void smallTalkIsNeverRefusedOrIgnored() {
        for (String greeting : List.of("Good morning!", "Nice weather today.", "How is the village?")) {
            DecisionResult result = decide(
                    state(-80, NpcMood.MISERABLE, 20, Optional.of("HARVEST"), NpcDisposition.DIFFICULT), greeting);

            assertEquals(NONE, result.intent().choice());
            assertEquals(Compliance.OBEY, result.compliance().choice());
        }
    }

    @Test
    void talkingAboutViolenceIsNotAskingToBePunched() {
        DecisionResult result = decide(
                state(40, NpcMood.NEUTRAL, 80, Optional.empty(), NpcDisposition.NEUTRAL),
                "Did the zombie hit you? I had to fight three of them.");

        assertEquals(NONE, result.intent().choice());
    }

    @Test
    void aHintIsNotAnOrder() {
        assertEquals(NONE, decide(state(60, NpcMood.CONTENT, 80, Optional.empty(), NpcDisposition.AGREEABLE),
                "I'm starving.").intent().choice());
        assertEquals(COOK, decide(state(60, NpcMood.CONTENT, 80, Optional.empty(), NpcDisposition.AGREEABLE),
                "I'm starving, could you cook something?").intent().choice());
    }

    @Test
    void anAmbiguousRequestAsksForNothingRatherThanGuessing() {
        DecisionResult result = engine().decide(new DecisionRequest(
                state(50, NpcMood.CONTENT, 80, Optional.empty(), NpcDisposition.AGREEABLE),
                "Come here.", List.of(FOLLOW, WAIT))).join();

        assertEquals(NONE, result.intent().choice());
    }

    @Test
    void affectionNeedsAffection() {
        DecisionRequest fromStranger = new DecisionRequest(
                state(0, NpcMood.CONTENT, 80, Optional.empty(), NpcDisposition.AGREEABLE),
                "Kiss me.", List.of(KISS, COOK));
        DecisionRequest fromSweetheart = new DecisionRequest(
                state(90, NpcMood.HAPPY, 80, Optional.empty(), NpcDisposition.AGREEABLE),
                "Kiss me.", List.of(KISS, COOK));

        DecisionResult stranger = engine().decide(fromStranger).join();
        DecisionResult sweetheart = engine().decide(fromSweetheart).join();
        assertEquals(KISS, stranger.intent().choice());
        assertEquals(Compliance.REFUSE, stranger.compliance().choice());
        assertEquals(KISS, sweetheart.intent().choice());
        assertEquals(Compliance.OBEY, sweetheart.compliance().choice());
    }

    @Test
    void multiWordTriggersWork() {
        DecisionResult result = engine().decide(new DecisionRequest(
                state(40, NpcMood.CONTENT, 80, Optional.empty(), NpcDisposition.NEUTRAL),
                "Please look at me right now.", List.of(V15TestCatalogue.skill("FACE_PLAYER"), COOK))).join();

        assertEquals(V15TestCatalogue.skill("FACE_PLAYER"), result.intent().choice());
    }

    @Test
    void toneFollowsRelationshipMoodAndDisposition() {
        assertEquals(Tone.WARM, decide(state(80, NpcMood.HAPPY, 90, Optional.empty(), NpcDisposition.AGREEABLE),
                "Hello!").tone().choice());
        assertEquals(Tone.HOSTILE, decide(state(-90, NpcMood.MISERABLE, 30, Optional.empty(), NpcDisposition.DIFFICULT),
                "Hello!").tone().choice());

        for (NpcDisposition disposition : NpcDisposition.values()) {
            Tone tone = decide(state(0, NpcMood.NEUTRAL, 80, Optional.empty(), disposition),
                    "good morning").tone().choice();
            assertTrue(tone == Tone.NEUTRAL || tone == Tone.WARM, disposition + " met a stranger with " + tone);
        }

        assertEquals(Tone.CURT, decide(state(-20, NpcMood.NEUTRAL, 40, Optional.empty(),
                NpcDisposition.DIFFICULT), "cook for me").tone().choice());

        Tone badDay = decide(state(10, NpcMood.MISERABLE, 40, Optional.empty(), NpcDisposition.NEUTRAL),
                "cook for me").tone().choice();
        assertTrue(badDay == Tone.CURT || badDay == Tone.HOSTILE);
    }

    @Test
    void theRulesEngineDescribesItself() {
        assertEquals("the built-in rules", engine().describe());
    }

    @Test
    void ignoresUnregisteredRetiredAndDuplicateOfferedSkillsAndUsesCanonicalTriggers() {
        SkillDefinition unregistered = new SkillDefinition(
                "TELEPORT", "COMPANY", "GOING", "unregistered", 0.0, -100, true, false, false, false,
                Set.of("beam me up"));
        SkillDefinition retired = V15TestCatalogue.skill("WAVE");
        SkillDefinition forgedCook = new SkillDefinition(
                "COOK", "WORK", "FOOD", "forged", 0.0, -100, true, false, false, false,
                Set.of("secret forged trigger"));

        DecisionResult fromUnregistered = engine().decide(new DecisionRequest(
                state(60, NpcMood.HAPPY, 90, Optional.empty(), NpcDisposition.AGREEABLE),
                "beam me up please",
                List.of(unregistered, retired))).join();
        assertEquals(NONE, fromUnregistered.intent().choice());

        DecisionResult fromForged = engine().decide(new DecisionRequest(
                state(60, NpcMood.HAPPY, 90, Optional.empty(), NpcDisposition.AGREEABLE),
                "secret forged trigger",
                List.of(forgedCook, COOK, COOK))).join();
        assertEquals(NONE, fromForged.intent().choice());

        DecisionResult fromCanonical = engine().decide(new DecisionRequest(
                state(60, NpcMood.HAPPY, 90, Optional.empty(), NpcDisposition.AGREEABLE),
                "cook dinner for me",
                List.of(forgedCook, COOK, COOK))).join();
        assertEquals(COOK, fromCanonical.intent().choice());
    }

    @Test
    void punctuationOnlyTriggerDoesNotMatchEveryMessage() {
        SkillDefinition punctuationSkill = new SkillDefinition(
                "PING", "COMPANY", "GOING", "ping test", 0.1, -100, true, false, false, false, Set.of("???"));
        SkillCatalog custom = SkillCatalog.of(List.of(NONE, punctuationSkill));
        WeightedDecisionEngine customEngine = new WeightedDecisionEngine(custom);

        DecisionResult result = customEngine.decide(new DecisionRequest(
                state(40, NpcMood.CONTENT, 80, Optional.empty(), NpcDisposition.NEUTRAL),
                "ordinary greeting",
                List.of(punctuationSkill))).join();

        assertEquals(NONE, result.intent().choice());
    }

    private static DecisionResult decide(NpcState state, String message) {
        return decide(state, message, WORK_SKILLS);
    }

    private static DecisionResult decide(NpcState state, String message, List<SkillDefinition> options) {
        return engine().decide(new DecisionRequest(state, message, options)).join();
    }

    private static NpcState state(
            int relationship, NpcMood mood, int energy, Optional<String> activity, NpcDisposition disposition) {
        return new NpcState("farmer", relationship, mood, energy, activity, disposition, false);
    }
}
