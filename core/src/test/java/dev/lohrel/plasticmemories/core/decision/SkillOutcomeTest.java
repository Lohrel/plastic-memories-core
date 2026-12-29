package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

final class SkillOutcomeTest {

    @Test
    void factoriesProduceExpectedKindsAndDetails() {
        assertEquals(new SkillOutcome(SkillOutcome.Kind.STARTED, ""), SkillOutcome.started());
        assertEquals(new SkillOutcome(SkillOutcome.Kind.STARTED, "only 8 apples"), SkillOutcome.started("only 8 apples"));
        assertEquals(new SkillOutcome(SkillOutcome.Kind.DONE, ""), SkillOutcome.done());
        assertEquals(new SkillOutcome(SkillOutcome.Kind.DONE, "brought 8 apples"), SkillOutcome.done("brought 8 apples"));
        assertEquals(new SkillOutcome(SkillOutcome.Kind.FAILED, "no furnace nearby"), SkillOutcome.failed("no furnace nearby"));
        assertEquals(new SkillOutcome(SkillOutcome.Kind.NO_ANSWER, ""), SkillOutcome.noAnswer());
    }

    @Test
    void nullDetailNormalizesToEmptyAndNullKindIsRejected() {
        assertEquals("", SkillOutcome.started(null).detail());
        assertEquals("", SkillOutcome.failed(null).detail());
        assertThrows(NullPointerException.class, () -> new SkillOutcome(null, ""));
    }

    @Test
    void oversizedDetailIsTruncatedOnCodePointBoundary() {
        String longAscii = "a".repeat(SkillOutcome.MAX_DETAIL_LENGTH + 100);
        assertEquals(SkillOutcome.MAX_DETAIL_LENGTH, SkillOutcome.failed(longAscii).detail().length());

        String straddling = "a".repeat(SkillOutcome.MAX_DETAIL_LENGTH - 1) + "\uD83D\uDE00tail";
        String bounded = SkillOutcome.done(straddling).detail();
        assertEquals(SkillOutcome.MAX_DETAIL_LENGTH - 1, bounded.length());
        assertFalse(Character.isHighSurrogate(bounded.charAt(bounded.length() - 1)));
    }
}
