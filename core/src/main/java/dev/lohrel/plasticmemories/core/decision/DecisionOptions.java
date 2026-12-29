package dev.lohrel.plasticmemories.core.decision;

import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Filters and orders runnable skills to place in front of a decision engine.
 *
 * <p>Affection and relationship-gated skills remain offered so they are recognized for what they
 * are and refused deterministically by {@link Willingness}, never misread as unrelated skills.
 */
public final class DecisionOptions {

    private DecisionOptions() {}

    /** Filters out NONE and retired skills while preserving caller order (deduplicated by ID). */
    public static List<SkillDefinition> offer(List<SkillDefinition> possible) {
        return offer(possible, List.of());
    }

    /**
     * Filters out NONE and retired skills and places adapter-specified priority IDs first so
     * single-stage engines with fixed slot limits keep everyday skills before rarer ones.
     */
    public static List<SkillDefinition> offer(List<SkillDefinition> possible, List<String> priorityIds) {
        Objects.requireNonNull(possible, "possible");
        Objects.requireNonNull(priorityIds, "priorityIds");
        Map<String, SkillDefinition> allowedById = new LinkedHashMap<>();
        for (SkillDefinition skill : possible) {
            Objects.requireNonNull(skill, "skill");
            if (!skill.isNone() && !skill.retired()) {
                allowedById.putIfAbsent(skill.id(), skill);
            }
        }
        List<SkillDefinition> offered = new ArrayList<>(allowedById.size());
        for (String priorityId : priorityIds) {
            SkillDefinition match = allowedById.remove(priorityId);
            if (match != null) {
                offered.add(match);
            }
        }
        offered.addAll(allowedById.values());
        return List.copyOf(offered);
    }
}
