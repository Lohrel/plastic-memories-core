package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.lohrel.plasticmemories.core.npc.NpcDisposition;
import dev.lohrel.plasticmemories.core.npc.NpcMood;
import dev.lohrel.plasticmemories.core.npc.NpcState;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Both engines act only on a clear reading. Roleplay narration that barely leads resolves to NONE
 * while keeping its recorded probabilities for diagnostics.
 */
final class FailClosedTest {

    private static final SkillDefinition NONE = V15TestCatalogue.CATALOG.none();
    private static final SkillDefinition FOLLOW = V15TestCatalogue.skill("FOLLOW");
    private static final SkillDefinition COOK = V15TestCatalogue.skill("COOK");

    @Test
    void aReadingThatBarelyLeadsAsksForNothing() {
        DecisionAnswer<SkillDefinition> narrow = new DecisionAnswer<>(
                FOLLOW, Map.of(FOLLOW, 0.43, COOK, 0.33, NONE, 0.24), 0.10);

        DecisionAnswer<SkillDefinition> checked = DecisionEngine.onlyIfSure(narrow, NONE, false);

        assertEquals(NONE, checked.choice());
        assertEquals(narrow.probabilities(), checked.probabilities());
    }

    @Test
    void aClearReadingIsLeftAlone() {
        DecisionAnswer<SkillDefinition> clear = new DecisionAnswer<>(
                COOK, Map.of(COOK, 0.99, NONE, 0.01), 0.98);

        assertEquals(COOK, DecisionEngine.onlyIfSure(clear, NONE, true).choice());
    }

    @Test
    void doingNothingIsAlwaysAllowed() {
        DecisionAnswer<SkillDefinition> unsure = new DecisionAnswer<>(NONE, Map.of(NONE, 0.3), 0.01);

        assertEquals(NONE, DecisionEngine.onlyIfSure(unsure, NONE, false).choice());
    }

    @Test
    void decisionRequestToStringNeverLeaksPlayerMessage() {
        String secret = "private player confession about hidden treasure";
        DecisionRequest request = new DecisionRequest(
                new NpcState("villager", 0, NpcMood.NEUTRAL, 50, Optional.empty(), NpcDisposition.NEUTRAL, false),
                secret,
                List.of(FOLLOW));

        assertFalse(request.toString().contains(secret), "DecisionRequest.toString must redact private dialogue");
    }

    @Test
    void decisionRequestBoundsOversizedMessageOnCodePointBoundary() {
        NpcState state = new NpcState(
                "villager", 0, NpcMood.NEUTRAL, 50, Optional.empty(), NpcDisposition.NEUTRAL, false);

        String longAscii = "a".repeat(DecisionRequest.MAX_MESSAGE_LENGTH + 500);
        DecisionRequest clampedAscii = new DecisionRequest(state, longAscii, List.of(FOLLOW));
        assertEquals(DecisionRequest.MAX_MESSAGE_LENGTH, clampedAscii.playerMessage().length());

        String straddlingSurrogate = "a".repeat(DecisionRequest.MAX_MESSAGE_LENGTH - 1) + "\uD83D\uDE00tail";
        DecisionRequest clampedEmoji = new DecisionRequest(state, straddlingSurrogate, List.of(FOLLOW));
        assertEquals(DecisionRequest.MAX_MESSAGE_LENGTH - 1, clampedEmoji.playerMessage().length());
        assertFalse(Character.isHighSurrogate(
                clampedEmoji.playerMessage().charAt(clampedEmoji.playerMessage().length() - 1)));
    }

    @Test
    void plannedUnimplementedSkillDoesNotActOnSkill() {
        SkillDefinition planned = V15TestCatalogue.skill("CRAFT");
        assertFalse(planned.implemented());
        DecisionResult result = new DecisionResult(
                new DecisionAnswer<>(Compliance.OBEY, Map.of(Compliance.OBEY, 1.0), 1.0),
                new DecisionAnswer<>(planned, Map.of(planned, 0.95, NONE, 0.05), 0.90),
                new DecisionAnswer<>(Tone.NEUTRAL, Map.of(Tone.NEUTRAL, 1.0), 1.0));

        assertFalse(result.actsOnSkill());
    }

    @Test
    void optionModelSoftmaxRejectsNonFiniteLogits() {
        assertThrows(
                IllegalStateException.class,
                () -> OptionModel.softmax(List.of("WORK", "TALKING"), new float[] {Float.NaN, 1.0f}));
        assertThrows(
                IllegalStateException.class,
                () -> OptionModel.softmax(List.of("WORK", "TALKING"), new float[] {Float.POSITIVE_INFINITY, 1.0f}));
        assertTrue(OptionModel.softmax(List.of("WORK", "TALKING"), new float[] {1.0f, 0.0f}).get("WORK") > 0.5);
    }
}
