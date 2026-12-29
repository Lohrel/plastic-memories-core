package dev.lohrel.plasticmemories.core.decision;

import dev.lohrel.plasticmemories.core.npc.NpcMood;
import dev.lohrel.plasticmemories.core.npc.NpcState;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Deterministic willingness checks (ADR 003): refusals come strictly from real state and skill
 * metadata, never random draws. Asked the same thing in the same state, the answer is identical.
 */
public final class Willingness {
    /** Below this the NPC dislikes the player enough to turn down anything except never-refused skills. */
    private static final int DISLIKES = -50;
    /** At or below this the NPC ignores requests completely. */
    private static final int HATES = -80;
    /** Effort threshold (0 to 1) at or above which tired, foul-tempered, or hungry NPCs refuse. */
    private static final double HEAVY_WORK = 0.5;
    private static final int WORN_OUT = 20;

    private Willingness() {}

    public static DecisionAnswer<Compliance> of(NpcState state, SkillDefinition asked) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(asked, "asked");
        Compliance compliance = asked.isNone() || asked.neverRefused() ? Compliance.OBEY
                : state.relationship() <= HATES ? Compliance.IGNORE
                : reasons(state, asked).isEmpty() ? Compliance.OBEY
                : Compliance.REFUSE;
        return new DecisionAnswer<>(compliance, Map.of(compliance, 1.0), 1.0);
    }

    /** Plain-English reasons for refusal supplied to the reply LLM; empty when complying. */
    public static List<String> reasons(NpcState state, SkillDefinition asked) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(asked, "asked");
        List<String> reasons = new ArrayList<>();
        if (asked.isNone() || asked.neverRefused()) {
            return List.of();
        }
        if (state.relationship() < DISLIKES) {
            reasons.add("you dislike this player");
        } else if (!asked.allowedAt(state.relationship())) {
            reasons.add("you are not close enough to this player for that");
        }
        if (asked.effort() >= HEAVY_WORK) {
            if (state.mood().score() <= NpcMood.ANNOYED.score()) {
                reasons.add("you are in a foul mood");
            }
            if (state.energy() < WORN_OUT) {
                reasons.add("you are worn out");
            }
            if (state.hungry() && !asked.allowedWhenHungry()) {
                reasons.add(state.starving() ? "you are starving" : "you are too hungry for hard work");
            }
        }
        return List.copyOf(reasons);
    }
}
