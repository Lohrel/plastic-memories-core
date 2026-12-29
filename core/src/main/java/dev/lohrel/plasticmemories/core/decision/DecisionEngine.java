package dev.lohrel.plasticmemories.core.decision;

import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Decides what an NPC does so the reply LLM only has to speak (ADR 003).
 *
 * <p>Whatever decides, deterministic server code still validates every skill request; this only proposes.
 */
public interface DecisionEngine extends AutoCloseable {
    CompletableFuture<DecisionResult> decide(DecisionRequest request);

    /** Human-readable name of the active engine backend. */
    default String describe() {
        return "the built-in rules";
    }

    @Override
    default void close() {}

    /**
     * Fails closed to {@code none} when a reading is not clear enough, preserving the probability
     * distribution for diagnostics and tests.
     */
    static DecisionAnswer<SkillDefinition> onlyIfSure(
            DecisionAnswer<SkillDefinition> intent, SkillDefinition none, boolean sure) {
        Objects.requireNonNull(intent, "intent");
        Objects.requireNonNull(none, "none");
        if (!none.isNone()) {
            throw new IllegalArgumentException("Fallback skill must be NONE");
        }
        if (intent.choice().isNone() || sure) {
            return intent;
        }
        return new DecisionAnswer<>(none, intent.probabilities(), intent.confidence());
    }
}
