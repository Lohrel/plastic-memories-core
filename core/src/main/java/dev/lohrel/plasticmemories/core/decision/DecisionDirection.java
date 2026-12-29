package dev.lohrel.plasticmemories.core.decision;

import dev.lohrel.plasticmemories.core.npc.NpcState;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Turns a {@link DecisionResult} and ground-truth {@link SkillOutcome} into plain second-person
 * direction for the reply LLM (ADR 003). The reply LLM never picks skills and never sees raw
 * {@link SkillDefinition#id()} names.
 */
public final class DecisionDirection {
    /** Hard character cap for any generated direction or follow-up sentence. */
    public static final int MAX_LENGTH = 1_024;
    /** Hard character cap for adapter-supplied scene text attached to an accepted task. */
    public static final int MAX_SCENE_LENGTH = 256;
    /** Default gesture tag suggested when refusing or turning down a request beyond the companion. */
    public static final String DEFAULT_REFUSAL_GESTURE_TAG = "shake-head";

    private static final Pattern HERSELF = Pattern.compile("\\bherself\\b");
    private static final Pattern HER = Pattern.compile("\\bher\\b");
    private static final Pattern SHE = Pattern.compile("\\bshe\\b");

    private DecisionDirection() {}

    public static String describe(DecisionResult decision, NpcState state) {
        return describe(decision, state, "", Optional.empty(), DEFAULT_REFUSAL_GESTURE_TAG);
    }

    public static String describe(DecisionResult decision, NpcState state, String scene) {
        return describe(decision, state, scene, Optional.empty(), DEFAULT_REFUSAL_GESTURE_TAG);
    }

    public static String describe(
            DecisionResult decision, NpcState state, String scene, Optional<SkillOutcome> outcome) {
        return describe(decision, state, scene, outcome, DEFAULT_REFUSAL_GESTURE_TAG);
    }

    public static String describe(
            DecisionResult decision,
            NpcState state,
            String scene,
            Optional<SkillOutcome> outcome,
            String refusalGestureTag) {
        return describe(decision, state, scene, outcome, refusalGestureTag, null);
    }

    /**
     * Builds bounded direction text from the decision, state, optional scene, optional server
     * outcome, and optional refusal gesture tag (validated against {@code gestures} when supplied,
     * or against {@link GestureDefinition#TAG_PATTERN} otherwise; invalid or blank tags are omitted).
     */
    public static String describe(
            DecisionResult decision,
            NpcState state,
            String scene,
            Optional<SkillOutcome> outcome,
            String refusalGestureTag,
            GestureCatalog gestures) {
        Objects.requireNonNull(decision, "decision");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(outcome, "outcome");

        String boundedScene = scene == null ? "" : SkillOutcome.truncate(scene.strip(), MAX_SCENE_LENGTH);
        String refusalHint = refusalTagSuffix(refusalGestureTag, gestures);
        StringBuilder direction = new StringBuilder();

        SkillDefinition skill = decision.intent().choice();
        boolean executable = !skill.isNone() && !skill.retired() && skill.implemented();
        String task = skill.isNone() ? "" : secondPerson(skill.description());

        SkillDefinition nearly = decision.intent().mostLikely();
        if (skill.isNone() && decision.beyond()) {
            direction.append("The player is asking for something that is beyond you: say so plainly, in your "
                    + "own words, and do not pretend to do it; do not act it out")
                    .append(refusalHint);
        } else if (skill.isNone()
                && !nearly.isNone()
                && !nearly.retired()
                && nearly.implemented()
                && Willingness.of(state, nearly).choice() == Compliance.OBEY) {
            direction.append("The player may be asking you to ")
                    .append(secondPerson(nearly.description()))
                    .append(", but you are not sure; you have not started anything. Ask what they mean, or "
                            + "offer to; do not say you are doing it.");
        } else if (skill.isNone()) {
            direction.append("The player is making conversation, not asking you to do anything.");
        } else if (!executable) {
            direction.append("The player wants you to ")
                    .append(task)
                    .append(", but that is beyond you: say so plainly, in your own words; do not act it out")
                    .append(refusalHint);
        } else {
            switch (decision.compliance().choice()) {
                case OBEY -> obey(direction, task, boundedScene, outcome.orElse(SkillOutcome.started()));
                case REFUSE -> direction.append("You are refusing to ")
                        .append(task)
                        .append(", and you are not going to do it. Say so; do not act it out")
                        .append(refusalHint);
                case IGNORE -> direction.append("You are ignoring the player.");
            }
        }

        // Unimplemented or retired skills are simply beyond the companion; no extra refusal reasons.
        List<String> reasons = decision.compliance().choice() == Compliance.OBEY || !executable
                ? List.of()
                : Willingness.reasons(state, skill);
        if (!reasons.isEmpty()) {
            direction.append(" Why: ").append(String.join("; ", reasons)).append('.');
        }
        if (state.hungry() && reasons.stream().noneMatch(r -> r.contains("hungry") || r.contains("starving"))) {
            direction.append(state.starving() ? " You are starving." : " You are hungry.");
        }
        tone(decision.tone().choice()).ifPresent(t -> direction.append(' ').append(t));
        return SkillOutcome.truncate(direction.toString(), MAX_LENGTH);
    }

    /** Reports what happened to an earlier task since the companion last spoke. */
    public static String since(SkillDefinition skill, SkillOutcome later) {
        Objects.requireNonNull(skill, "skill");
        Objects.requireNonNull(later, "later");
        if (skill.isNone()) {
            return "";
        }
        String task = secondPerson(skill.description());
        String result = switch (later.kind()) {
            case DONE -> "Since you last spoke, you finished what you set off to do: " + task + "." + note(later);
            case FAILED -> "Since you last spoke, you had set off to " + task + ", but you could not"
                    + (later.detail().isBlank() ? "." : ": " + withSentenceEnd(later.detail().strip()));
            default -> "";
        };
        return SkillOutcome.truncate(result, MAX_LENGTH);
    }

    private static void obey(StringBuilder direction, String task, String scene, SkillOutcome outcome) {
        switch (outcome.kind()) {
            case STARTED -> {
                direction.append("You have agreed to ").append(task)
                        .append(", and you are already setting off to do it. Write the words of "
                                + "someone doing it: grumble about it if that is who you are, but "
                                + "do not refuse and do not say you will not.")
                        .append(note(outcome));
                if (!scene.isBlank()) {
                    direction.append(' ').append(scene);
                }
            }
            case DONE -> {
                direction.append("You have just done it: ").append(task)
                        .append(". Write the words of someone who did it, as they do it.")
                        .append(note(outcome));
                if (!scene.isBlank()) {
                    direction.append(' ').append(scene);
                }
            }
            case FAILED -> {
                direction.append("You were willing to ").append(task).append(", and you tried, but you cannot");
                if (!outcome.detail().isBlank()) {
                    direction.append(": ").append(withSentenceEnd(outcome.detail().strip()));
                } else {
                    direction.append('.');
                }
                direction.append(" Say so plainly, in your own words; do not pretend you are doing it, and do not "
                        + "describe doing it or handing anything over (a gesture tag is fine).");
            }
            case NO_ANSWER -> direction.append("You are willing to ").append(task)
                    .append(", but it is not settled whether you can: do not say you have started or "
                            + "that you are doing it, only that you are willing.");
        }
    }

    private static String refusalTagSuffix(String rawTag, GestureCatalog gestures) {
        if (rawTag == null || rawTag.isBlank()) {
            return ".";
        }
        String validTag;
        if (gestures != null) {
            validTag = gestures.findByTag(rawTag).map(GestureDefinition::tag).orElse(null);
        } else {
            String trimmed = rawTag.strip();
            validTag = GestureDefinition.TAG_PATTERN.matcher(trimmed).matches() ? trimmed : null;
        }
        return validTag == null ? "." : "; a {" + validTag + "} tag is fine.";
    }

    private static String note(SkillOutcome outcome) {
        String detail = outcome.detail().strip();
        if (detail.isEmpty()) {
            return "";
        }
        String capitalized = Character.toUpperCase(detail.charAt(0)) + detail.substring(1);
        return " " + withSentenceEnd(capitalized);
    }

    private static String withSentenceEnd(String text) {
        char last = text.charAt(text.length() - 1);
        return (last == '.' || last == '!' || last == '?') ? text : text + ".";
    }

    private static String secondPerson(String description) {
        String step1 = HERSELF.matcher(description).replaceAll("yourself");
        String step2 = HER.matcher(step1).replaceAll("your");
        return SHE.matcher(step2).replaceAll("you");
    }

    private static Optional<String> tone(Tone tone) {
        return switch (tone) {
            case WARM -> Optional.of("Answer warmly.");
            case CURT -> Optional.of("Answer curtly.");
            case HOSTILE -> Optional.of("Answer with open hostility.");
            case NEUTRAL -> Optional.empty();
        };
    }
}
