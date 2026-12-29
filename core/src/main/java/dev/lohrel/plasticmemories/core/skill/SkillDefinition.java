package dev.lohrel.plasticmemories.core.skill;

import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Immutable definition of one registered high-level skill read by the decision engine. */
public record SkillDefinition(
        String id,
        String category,
        String group,
        String description,
        double effort,
        int minRelationship,
        boolean implemented,
        boolean retired,
        boolean neverRefused,
        boolean allowedWhenHungry,
        Set<String> triggers) {

    public static final String NONE_ID = "NONE";
    private static final Pattern ID_PATTERN = Pattern.compile("[A-Z][A-Z0-9_]{1,47}");
    private static final int MAX_DESCRIPTION_LENGTH = 512;

    public SkillDefinition {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(description, "description");
        triggers = Set.copyOf(Objects.requireNonNull(triggers, "triggers"));
        if (!ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid skill id: " + id);
        }
        if (!category.isEmpty() && !ID_PATTERN.matcher(category).matches()) {
            throw new IllegalArgumentException("Invalid skill category: " + category);
        }
        if (!group.isEmpty() && !ID_PATTERN.matcher(group).matches()) {
            throw new IllegalArgumentException("Invalid skill group: " + group);
        }
        if (description.isBlank() || description.length() > MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("Skill description must be 1.." + MAX_DESCRIPTION_LENGTH + " chars");
        }
        if (Double.isNaN(effort) || effort < 0.0 || effort > 1.0) {
            throw new IllegalArgumentException("Skill effort must be in [0.0, 1.0]");
        }
        if (minRelationship < -100 || minRelationship > 100) {
            throw new IllegalArgumentException("Skill minRelationship must be in [-100, 100]");
        }
        for (String trigger : triggers) {
            if (trigger.isBlank()) {
                throw new IllegalArgumentException("Skill triggers must not be blank");
            }
        }
    }

    /** Convenience constructor for skills without custom willingness flags or offline triggers. */
    public SkillDefinition(
            String id,
            String category,
            String group,
            String description,
            double effort,
            int minRelationship,
            boolean retired) {
        this(id, category, group, description, effort, minRelationship, !retired, retired, false, false, Set.of());
    }

    public boolean isNone() {
        return NONE_ID.equals(id);
    }

    public boolean allowedAt(int relationship) {
        return relationship >= minRelationship;
    }

    /** Returns a copy of this definition with updated runtime metadata while preserving identity and description. */
    public SkillDefinition withRuntime(
            double effort,
            int minRelationship,
            boolean implemented,
            boolean neverRefused,
            boolean allowedWhenHungry,
            Set<String> triggers) {
        return new SkillDefinition(
                id,
                category,
                group,
                description,
                effort,
                minRelationship,
                implemented,
                retired,
                neverRefused,
                allowedWhenHungry,
                triggers);
    }
}
