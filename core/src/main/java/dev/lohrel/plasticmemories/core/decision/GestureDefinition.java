package dev.lohrel.plasticmemories.core.decision;

import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Immutable definition of one bounded reply gesture tag (e.g. {@code {nod}} or {@code {hug}}),
 * optionally linked to a registered catalog skill ID that the NPC may self-initiate.
 */
public record GestureDefinition(String tag, Optional<String> skillId) {
    static final int MAX_TAG_LENGTH = 24;
    static final Pattern TAG_PATTERN = Pattern.compile("[a-z][a-z0-9-]{0,23}");
    private static final Pattern SKILL_ID_PATTERN = Pattern.compile("[A-Z][A-Z0-9_]{1,47}");

    public GestureDefinition {
        Objects.requireNonNull(tag, "tag");
        Objects.requireNonNull(skillId, "skillId");
        if (!TAG_PATTERN.matcher(tag).matches()) {
            throw new IllegalArgumentException("Invalid gesture tag: " + tag);
        }
        if (skillId.isPresent()) {
            String id = skillId.get();
            if (SkillDefinition.NONE_ID.equals(id)) {
                throw new IllegalArgumentException("Gesture cannot link to NONE");
            }
            if (!SKILL_ID_PATTERN.matcher(id).matches()) {
                throw new IllegalArgumentException("Invalid gesture skill id: " + id);
            }
        }
    }

    /** Creates a pure animation/emote gesture with no linked catalog skill. */
    public static GestureDefinition emote(String tag) {
        return new GestureDefinition(tag, Optional.empty());
    }

    /** Creates a gesture linked to a catalog skill ID. */
    public static GestureDefinition action(String tag, String skillId) {
        return new GestureDefinition(tag, Optional.of(Objects.requireNonNull(skillId, "skillId")));
    }

    /** True when this gesture links to a skill ID rather than being a pure emote. */
    public boolean isAction() {
        return skillId.isPresent();
    }

    /** The braced tag syntax as it appears in prompts and replies, e.g. {@code {nod}}. */
    public String token() {
        return "{" + tag + "}";
    }
}
