package dev.lohrel.plasticmemories.core.skill;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Data-driven, fail-closed registry of skills supplied by a game adapter to the core brain. */
public final class SkillCatalog {

    private final Map<String, SkillDefinition> byId;
    private final SkillDefinition none;

    private SkillCatalog(Map<String, SkillDefinition> byId, SkillDefinition none) {
        this.byId = Collections.unmodifiableMap(byId);
        this.none = none;
    }

    public static SkillCatalog of(Collection<SkillDefinition> definitions) {
        Objects.requireNonNull(definitions, "definitions");
        Map<String, SkillDefinition> map = new LinkedHashMap<>();
        for (SkillDefinition def : definitions) {
            Objects.requireNonNull(def, "skill definition");
            if (map.putIfAbsent(def.id(), def) != null) {
                throw new IllegalArgumentException("Duplicate skill id: " + def.id());
            }
        }
        SkillDefinition none = map.get(SkillDefinition.NONE_ID);
        if (none == null) {
            throw new IllegalArgumentException("SkillCatalog must contain a NONE skill definition");
        }
        if (none.retired()) {
            throw new IllegalArgumentException("NONE skill cannot be retired");
        }
        return new SkillCatalog(map, none);
    }

    public SkillDefinition none() {
        return none;
    }

    /** Resolves an untrusted skill ID, failing closed to NONE for null, unknown, or retired IDs. */
    public SkillDefinition resolveOrNone(String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return none;
        }
        SkillDefinition found = byId.get(rawId);
        if (found == null || found.retired()) {
            return none;
        }
        return found;
    }

    public Optional<SkillDefinition> find(String id) {
        return Optional.ofNullable(id).map(byId::get);
    }

    public List<SkillDefinition> allSkills() {
        return List.copyOf(byId.values());
    }

    public List<SkillDefinition> activeSkills() {
        return byId.values().stream().filter(s -> !s.retired()).toList();
    }

    /** Active non-NONE skills that the host adapter can execute now. */
    public List<SkillDefinition> implementedSkills() {
        return byId.values().stream()
                .filter(s -> !s.isNone() && !s.retired() && s.implemented())
                .toList();
    }

    public List<SkillDefinition> retiredSkills() {
        return byId.values().stream().filter(SkillDefinition::retired).toList();
    }

    /** Active non-NONE skills assigned to the given group, preserving registration order. */
    public List<SkillDefinition> skillsInGroup(String groupId) {
        Objects.requireNonNull(groupId, "groupId");
        return byId.values().stream()
                .filter(s -> !s.isNone() && !s.retired() && groupId.equals(s.group()))
                .toList();
    }

    /** Active skills assigned to the given category, preserving registration order. */
    public List<SkillDefinition> skillsInCategory(String categoryId) {
        Objects.requireNonNull(categoryId, "categoryId");
        return byId.values().stream()
                .filter(s -> !s.retired() && categoryId.equals(s.category()))
                .toList();
    }

    /**
     * Resolves and deduplicates offered skills against this catalog, returning canonical active
     * non-NONE definitions in caller order (skipping null, unregistered, NONE, retired, and
     * duplicate entries). Planned ({@code !implemented}) active skills are preserved so the cascade
     * can recognize requests for them.
     */
    public List<SkillDefinition> resolveActiveOffered(List<SkillDefinition> offered) {
        Objects.requireNonNull(offered, "offered");
        Map<String, SkillDefinition> seen = new LinkedHashMap<>();
        for (SkillDefinition skill : offered) {
            if (skill == null) {
                continue;
            }
            SkillDefinition canonical = byId.get(skill.id());
            if (canonical != null && !canonical.isNone() && !canonical.retired()) {
                seen.putIfAbsent(canonical.id(), canonical);
            }
        }
        return List.copyOf(seen.values());
    }

    public int size() {
        return byId.size();
    }
}
