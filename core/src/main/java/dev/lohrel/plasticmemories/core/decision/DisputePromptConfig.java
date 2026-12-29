package dev.lohrel.plasticmemories.core.decision;

import java.util.List;
import java.util.Objects;

/**
 * Game-agnostic prompt framing for LLM dispute escalation ({@link SkillChoice}).
 *
 * <p>{@link #standard()} contains zero game-specific names or hardcoded skill IDs. Game adapters
 * may supply their own {@code DisputePromptConfig} (for example, matching a specific trained
 * benchmark prompt) while keeping {@code :core} completely portable.
 */
public record DisputePromptConfig(String preamble, List<String> rules, String beyondDescription) {

    private static final DisputePromptConfig STANDARD = new DisputePromptConfig(
            "You read one chat line a player wrote to their NPC companion and decide what, if anything, "
                    + "the player is asking the companion to do. Choose exactly one option ID.",
            List.of(
                    "Any form of asking counts: an order, a question, a wish, or a suggestion that the companion should act.",
                    "Doing something together counts as asking the companion to join.",
                    "Affection offered to the companion counts as asking to return it.",
                    "If two requests appear in one line, choose the one to act on right now.",
                    "Choose NONE when the player only describes their own doings or plans, hints at a need "
                            + "without asking, asks about the companion or the world, comments on an ongoing "
                            + "task, thanks, greets, reacts, sets a scene, or asks for a simple gesture."),
            "asked for something no companion could or would do: impossible, out-of-world, destructive, or unsupported actions");

    public DisputePromptConfig {
        Objects.requireNonNull(preamble, "preamble");
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(beyondDescription, "beyondDescription");
        if (preamble.isBlank()) {
            throw new IllegalArgumentException("preamble must not be blank.");
        }
        if (beyondDescription.isBlank()) {
            throw new IllegalArgumentException("beyondDescription must not be blank.");
        }
        List<String> copy = List.copyOf(rules);
        for (String rule : copy) {
            if (rule.isBlank()) {
                throw new IllegalArgumentException("rules must not contain blank entries.");
            }
        }
        rules = copy;
    }

    /** Clean game-agnostic default prompt framing with zero game-specific references. */
    public static DisputePromptConfig standard() {
        return STANDARD;
    }
}
