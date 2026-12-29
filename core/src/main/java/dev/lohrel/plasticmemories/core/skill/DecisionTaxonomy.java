package dev.lohrel.plasticmemories.core.skill;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * Data-driven taxonomy for the three-stage decision cascade (ADR 004): ordered gate categories,
 * ordered router groups and routes, stage instructions, non-action/beyond category labels, and
 * exported stage input shapes.
 *
 * <p>Compatible with {@code catalogue_v15.json} exported by {@code plastic-memories-models}, while
 * remaining completely game-agnostic.
 */
public final class DecisionTaxonomy {

    public static final String DEFAULT_TALKING_CATEGORY = "TALKING";
    public static final String DEFAULT_BEYOND_CATEGORY = "BEYOND";
    private static final Pattern ID_PATTERN = Pattern.compile("[A-Z][A-Z0-9_]{1,47}");

    private final String instructions;
    private final Map<String, String> categories;
    private final Map<String, Group> groups;
    private final Map<String, String> routes;
    private final String talkingCategory;
    private final String beyondCategory;
    private final CascadeConfig cascade;

    /** One ordered skill group read by the router stage. */
    public record Group(String id, String category, String description) {
        public Group {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(category, "category");
            Objects.requireNonNull(description, "description");
            validateId("group id", id);
            validateId("group category", category);
            if (description.isBlank()) {
                throw new IllegalArgumentException("Group description must not be blank: " + id);
            }
        }
    }

    /** Paired taxonomy and skill catalog loaded from a catalogue JSON document. */
    public record LoadedCatalogue(DecisionTaxonomy taxonomy, SkillCatalog catalog) {
        public LoadedCatalogue {
            Objects.requireNonNull(taxonomy, "taxonomy");
            Objects.requireNonNull(catalog, "catalog");
        }
    }

    private DecisionTaxonomy(
            String instructions,
            Map<String, String> categories,
            Map<String, Group> groups,
            Map<String, String> routes,
            String talkingCategory,
            String beyondCategory,
            CascadeConfig cascade) {
        this.instructions = instructions;
        this.categories = Collections.unmodifiableMap(categories);
        this.groups = Collections.unmodifiableMap(groups);
        this.routes = Collections.unmodifiableMap(routes);
        this.talkingCategory = talkingCategory;
        this.beyondCategory = beyondCategory;
        this.cascade = cascade;
    }

    /** Builds a taxonomy with default talking/beyond labels, synthesized routes, and v15 Ettin shapes. */
    public static DecisionTaxonomy of(
            String instructions, Map<String, String> categories, List<Group> groups) {
        return of(
                instructions,
                categories,
                groups,
                null,
                DEFAULT_TALKING_CATEGORY,
                DEFAULT_BEYOND_CATEGORY,
                CascadeConfig.V15_ETTIN);
    }

    /** Builds a validated taxonomy with explicit ordering for categories, groups, routes, and stage shapes. */
    public static DecisionTaxonomy of(
            String instructions,
            Map<String, String> categories,
            List<Group> groups,
            Map<String, String> explicitRoutes,
            String talkingCategory,
            String beyondCategory,
            CascadeConfig cascade) {
        Objects.requireNonNull(instructions, "instructions");
        Objects.requireNonNull(categories, "categories");
        Objects.requireNonNull(groups, "groups");
        Objects.requireNonNull(talkingCategory, "talkingCategory");
        Objects.requireNonNull(beyondCategory, "beyondCategory");
        Objects.requireNonNull(cascade, "cascade");

        if (instructions.isBlank()) {
            throw new IllegalArgumentException("Taxonomy instructions must not be blank");
        }
        if (categories.isEmpty()) {
            throw new IllegalArgumentException("Taxonomy must define at least two categories");
        }

        Map<String, String> orderedCategories = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : categories.entrySet()) {
            String key = Objects.requireNonNull(entry.getKey(), "category id");
            String desc = Objects.requireNonNull(entry.getValue(), "category description");
            validateId("category id", key);
            if (desc.isBlank()) {
                throw new IllegalArgumentException("Category description must not be blank: " + key);
            }
            orderedCategories.put(key, desc);
        }

        if (!orderedCategories.containsKey(talkingCategory)) {
            throw new IllegalArgumentException("Talking category missing from categories: " + talkingCategory);
        }
        if (!orderedCategories.containsKey(beyondCategory)) {
            throw new IllegalArgumentException("Beyond category missing from categories: " + beyondCategory);
        }
        if (talkingCategory.equals(beyondCategory)) {
            throw new IllegalArgumentException("Talking and beyond categories must be distinct");
        }
        if (orderedCategories.size() > cascade.gate().optionSlots()) {
            throw new IllegalArgumentException("Category count exceeds gate optionSlots");
        }

        Map<String, Group> orderedGroups = new LinkedHashMap<>();
        for (Group group : groups) {
            Objects.requireNonNull(group, "group");
            if (orderedGroups.putIfAbsent(group.id(), group) != null) {
                throw new IllegalArgumentException("Duplicate group id: " + group.id());
            }
            if (!orderedCategories.containsKey(group.category())) {
                throw new IllegalArgumentException(
                        "Group " + group.id() + " references unknown category: " + group.category());
            }
            if (talkingCategory.equals(group.category()) || beyondCategory.equals(group.category())) {
                throw new IllegalArgumentException(
                        "Group " + group.id() + " cannot belong to non-action category: " + group.category());
            }
        }

        Map<String, String> orderedRoutes = new LinkedHashMap<>();
        if (explicitRoutes == null) {
            for (Group group : orderedGroups.values()) {
                orderedRoutes.put(group.id(), group.description());
            }
            orderedRoutes.put(talkingCategory, orderedCategories.get(talkingCategory));
            orderedRoutes.put(beyondCategory, orderedCategories.get(beyondCategory));
        } else {
            for (Map.Entry<String, String> entry : explicitRoutes.entrySet()) {
                String routeId = Objects.requireNonNull(entry.getKey(), "route id");
                String desc = Objects.requireNonNull(entry.getValue(), "route description");
                if (!orderedGroups.containsKey(routeId)
                        && !talkingCategory.equals(routeId)
                        && !beyondCategory.equals(routeId)) {
                    throw new IllegalArgumentException("Route key is neither a group nor talking/beyond: " + routeId);
                }
                if (desc.isBlank()) {
                    throw new IllegalArgumentException("Route description must not be blank: " + routeId);
                }
                orderedRoutes.put(routeId, desc);
            }
        }
        if (orderedRoutes.isEmpty()) {
            throw new IllegalArgumentException("Taxonomy must define routes");
        }
        if (orderedRoutes.size() > cascade.route().optionSlots()) {
            throw new IllegalArgumentException("Route count exceeds route optionSlots");
        }

        return new DecisionTaxonomy(
                instructions,
                orderedCategories,
                orderedGroups,
                orderedRoutes,
                talkingCategory,
                beyondCategory,
                cascade);
    }

    public static DecisionTaxonomy fromJson(String json) {
        return fromJson(new StringReader(Objects.requireNonNull(json, "json")));
    }

    public static DecisionTaxonomy fromJson(Reader reader) {
        JsonObject root = JsonParser.parseReader(Objects.requireNonNull(reader, "reader")).getAsJsonObject();
        return parseTaxonomy(root);
    }

    public static LoadedCatalogue loadCatalogueJson(String json) {
        return loadCatalogueJson(new StringReader(Objects.requireNonNull(json, "json")), UnaryOperator.identity());
    }

    public static LoadedCatalogue loadCatalogueJson(String json, UnaryOperator<SkillDefinition> skillCustomizer) {
        return loadCatalogueJson(new StringReader(Objects.requireNonNull(json, "json")), skillCustomizer);
    }

    public static LoadedCatalogue loadCatalogueJson(Reader reader) {
        return loadCatalogueJson(reader, UnaryOperator.identity());
    }

    /**
     * Loads a {@code catalogue_v15.json}-compatible document into a validated {@link DecisionTaxonomy}
     * and {@link SkillCatalog}, optionally overlaying runtime skill metadata via {@code skillCustomizer}.
     */
    public static LoadedCatalogue loadCatalogueJson(Reader reader, UnaryOperator<SkillDefinition> skillCustomizer) {
        Objects.requireNonNull(reader, "reader");
        Objects.requireNonNull(skillCustomizer, "skillCustomizer");

        JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
        DecisionTaxonomy taxonomy = parseTaxonomy(root);
        JsonObject skillsObj = requireObject(root, "skills");

        List<SkillDefinition> definitions = new ArrayList<>(skillsObj.size());
        for (Map.Entry<String, JsonElement> entry : skillsObj.entrySet()) {
            String skillId = entry.getKey();
            JsonObject obj = entry.getValue().getAsJsonObject();
            String description = requireString(obj, "description");
            JsonElement groupEl = obj.get("group");
            String groupId = (groupEl == null || groupEl.isJsonNull()) ? "" : groupEl.getAsString();

            String category;
            boolean retired;
            boolean implemented;
            if (SkillDefinition.NONE_ID.equals(skillId)) {
                category = taxonomy.talkingCategory();
                retired = optionalBoolean(obj, "retired", false);
                implemented = optionalBoolean(obj, "implemented", true);
            } else if (groupId.isEmpty()) {
                category = "";
                retired = optionalBoolean(obj, "retired", true);
                implemented = optionalBoolean(obj, "implemented", false);
            } else {
                Group group = taxonomy.group(groupId)
                        .orElseThrow(() -> new IllegalArgumentException(
                                "Skill " + skillId + " references unknown group: " + groupId));
                category = group.category();
                retired = optionalBoolean(obj, "retired", false);
                implemented = optionalBoolean(obj, "implemented", !retired);
            }

            double effort = optionalDouble(obj, "effort", 0.0);
            int minRelationship = optionalInt(obj, "minRelationship", -100);
            boolean neverRefused = optionalBoolean(obj, "neverRefused", false);
            boolean allowedWhenHungry = optionalBoolean(obj, "allowedWhenHungry", false);
            Set<String> triggers = optionalStringSet(obj, "triggers");

            SkillDefinition base = new SkillDefinition(
                    skillId,
                    category,
                    groupId,
                    description,
                    effort,
                    minRelationship,
                    implemented,
                    retired,
                    neverRefused,
                    allowedWhenHungry,
                    triggers);
            definitions.add(Objects.requireNonNull(skillCustomizer.apply(base), "customized skill definition"));
        }

        SkillCatalog catalog = SkillCatalog.of(definitions);
        taxonomy.validateCatalog(catalog);
        return new LoadedCatalogue(taxonomy, catalog);
    }

    public String instructions() {
        return instructions;
    }

    public Map<String, String> categories() {
        return categories;
    }

    public Map<String, Group> groups() {
        return groups;
    }

    public Map<String, String> routes() {
        return routes;
    }

    public String talkingCategory() {
        return talkingCategory;
    }

    public String beyondCategory() {
        return beyondCategory;
    }

    public CascadeConfig cascade() {
        return cascade;
    }

    public boolean isTalking(String id) {
        return talkingCategory.equals(id);
    }

    public boolean isBeyond(String id) {
        return beyondCategory.equals(id);
    }

    public boolean isGroup(String id) {
        return id != null && groups.containsKey(id);
    }

    public Optional<Group> group(String id) {
        return Optional.ofNullable(id).map(groups::get);
    }

    /** Whether a skill belongs to the given gate category; NONE belongs to talking, nothing to beyond. */
    public boolean categoryHolds(String categoryId, SkillDefinition skill) {
        Objects.requireNonNull(categoryId, "categoryId");
        Objects.requireNonNull(skill, "skill");
        if (skill.isNone()) {
            return talkingCategory.equals(categoryId);
        }
        if (skill.retired() || skill.group().isEmpty()) {
            return false;
        }
        Group group = groups.get(skill.group());
        return group != null && group.category().equals(categoryId);
    }

    /** Filters available skills to those belonging to the given gate category. */
    public List<SkillDefinition> narrowToCategory(String categoryId, List<SkillDefinition> available) {
        Objects.requireNonNull(categoryId, "categoryId");
        Objects.requireNonNull(available, "available");
        return available.stream().filter(skill -> categoryHolds(categoryId, skill)).toList();
    }

    /** Verifies every active non-NONE skill in the catalog belongs to a known group in this taxonomy. */
    public void validateCatalog(SkillCatalog catalog) {
        Objects.requireNonNull(catalog, "catalog");
        for (SkillDefinition skill : catalog.activeSkills()) {
            if (skill.isNone()) {
                continue;
            }
            Group group = groups.get(skill.group());
            if (group == null) {
                throw new IllegalArgumentException(
                        "Active skill " + skill.id() + " references unknown group: " + skill.group());
            }
            if (!group.category().equals(skill.category())) {
                throw new IllegalArgumentException(
                        "Skill " + skill.id() + " category " + skill.category()
                                + " does not match group " + group.id() + " category " + group.category());
            }
        }
    }

    private static DecisionTaxonomy parseTaxonomy(JsonObject root) {
        String instructions = requireString(root, "instructions");
        String talking = optionalString(root, "talkingCategory", DEFAULT_TALKING_CATEGORY);
        String beyond = optionalString(root, "beyondCategory", DEFAULT_BEYOND_CATEGORY);
        CascadeConfig cascade = parseCascade(root);

        Map<String, String> categories = parseStringMap(requireObject(root, "categories"));
        JsonObject groupsObj = requireObject(root, "groups");
        List<Group> groups = new ArrayList<>(groupsObj.size());
        for (Map.Entry<String, JsonElement> entry : groupsObj.entrySet()) {
            JsonObject obj = entry.getValue().getAsJsonObject();
            groups.add(new Group(
                    entry.getKey(),
                    requireString(obj, "category"),
                    requireString(obj, "description")));
        }

        Map<String, String> routes = root.has("routes") && !root.get("routes").isJsonNull()
                ? parseStringMap(requireObject(root, "routes"))
                : null;

        return of(instructions, categories, groups, routes, talking, beyond, cascade);
    }

    private static CascadeConfig parseCascade(JsonObject root) {
        if (!root.has("cascade") || root.get("cascade").isJsonNull()) {
            return CascadeConfig.V15_ETTIN;
        }
        JsonObject cascadeObj = requireObject(root, "cascade");
        return new CascadeConfig(
                parseStageShape(cascadeObj, "gate", CascadeConfig.V15_ETTIN.gate()),
                parseStageShape(cascadeObj, "route", CascadeConfig.V15_ETTIN.route()),
                parseStageShape(cascadeObj, "skills", CascadeConfig.V15_ETTIN.skills()));
    }

    private static CascadeConfig.StageShape parseStageShape(
            JsonObject parent, String key, CascadeConfig.StageShape fallback) {
        if (!parent.has(key) || parent.get(key).isJsonNull()) {
            return fallback;
        }
        JsonObject obj = requireObject(parent, key);
        return new CascadeConfig.StageShape(
                optionalInt(obj, "sequenceLength", fallback.sequenceLength()),
                optionalInt(obj, "headLength", fallback.headLength()),
                optionalInt(obj, "optionSlots", fallback.optionSlots()));
    }

    private static Map<String, String> parseStringMap(JsonObject obj) {
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
            result.put(entry.getKey(), entry.getValue().getAsString());
        }
        return result;
    }

    private static JsonObject requireObject(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        if (el == null || !el.isJsonObject()) {
            throw new IllegalArgumentException("Missing required JSON object: " + key);
        }
        return el.getAsJsonObject();
    }

    private static String requireString(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        if (el == null || !el.isJsonPrimitive()) {
            throw new IllegalArgumentException("Missing required JSON string: " + key);
        }
        return el.getAsString();
    }

    private static String optionalString(JsonObject obj, String key, String fallback) {
        JsonElement el = obj.get(key);
        return el == null || el.isJsonNull() ? fallback : el.getAsString();
    }

    private static boolean optionalBoolean(JsonObject obj, String key, boolean fallback) {
        JsonElement el = obj.get(key);
        return el == null || el.isJsonNull() ? fallback : el.getAsBoolean();
    }

    private static int optionalInt(JsonObject obj, String key, int fallback) {
        JsonElement el = obj.get(key);
        return el == null || el.isJsonNull() ? fallback : el.getAsInt();
    }

    private static double optionalDouble(JsonObject obj, String key, double fallback) {
        JsonElement el = obj.get(key);
        return el == null || el.isJsonNull() ? fallback : el.getAsDouble();
    }

    private static Set<String> optionalStringSet(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull()) {
            return Set.of();
        }
        JsonArray arr = el.getAsJsonArray();
        Set<String> set = new LinkedHashSet<>(arr.size());
        for (JsonElement item : arr) {
            set.add(item.getAsString());
        }
        return set;
    }

    private static void validateId(String label, String value) {
        if (!ID_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid " + label + ": " + value);
        }
    }
}
