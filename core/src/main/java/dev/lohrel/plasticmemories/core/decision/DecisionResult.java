package dev.lohrel.plasticmemories.core.decision;

import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.Objects;

/**
 * The answers for one turn: whether the NPC complies, what skill was asked for, and how it reads.
 *
 * @param beyond   something was asked for that no skill covers: nothing is done, and the reply says
 *                 it is beyond the companion rather than chatting past it
 * @param disputed the gate and router models disagreed whether anything was asked at all
 */
public record DecisionResult(
        DecisionAnswer<Compliance> compliance,
        DecisionAnswer<SkillDefinition> intent,
        DecisionAnswer<Tone> tone,
        boolean beyond,
        boolean disputed) {

    public DecisionResult {
        Objects.requireNonNull(compliance, "compliance");
        Objects.requireNonNull(intent, "intent");
        Objects.requireNonNull(tone, "tone");
    }

    public DecisionResult(
            DecisionAnswer<Compliance> compliance,
            DecisionAnswer<SkillDefinition> intent,
            DecisionAnswer<Tone> tone) {
        this(compliance, intent, tone, false, false);
    }

    public DecisionResult(
            DecisionAnswer<Compliance> compliance,
            DecisionAnswer<SkillDefinition> intent,
            DecisionAnswer<Tone> tone,
            boolean beyond) {
        this(compliance, intent, tone, beyond, false);
    }

    /** The same answer, read as a request beyond the companion. */
    public DecisionResult beyondHer() {
        return new DecisionResult(compliance, intent, tone, true, disputed);
    }

    /** The same answer, marked as one the decision models disagreed on. */
    public DecisionResult disputedByModels() {
        return new DecisionResult(compliance, intent, tone, beyond, true);
    }

    /** True when an active, implemented, non-NONE skill should be requested from the server. */
    public boolean actsOnSkill() {
        return compliance.choice() == Compliance.OBEY
                && !intent.choice().isNone()
                && !intent.choice().retired()
                && intent.choice().implemented();
    }
}
