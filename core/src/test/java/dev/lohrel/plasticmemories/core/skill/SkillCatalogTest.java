package dev.lohrel.plasticmemories.core.skill;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class SkillCatalogTest {

    private static final SkillDefinition NONE = new SkillDefinition(
            "NONE", "TALKING", "", "nothing is asked of the companion", 0.0, -100, false);
    private static final SkillDefinition FOLLOW = new SkillDefinition(
            "FOLLOW", "COMPANY", "GOING", "come along with the player, follow them",
            0.2, -100, true, false, false, false, Set.of("follow me"));
    private static final SkillDefinition STOP = new SkillDefinition(
            "STOP", "COMPANY", "GOING", "stop whatever is being done right now",
            0.0, -100, true, false, true, false, Set.of("stop it"));
    private static final SkillDefinition COOK = new SkillDefinition(
            "COOK", "WORK", "FOOD", "cook raw food and bring the meal",
            0.7, -100, true, false, false, true, Set.of("cook dinner"));
    private static final SkillDefinition PLANNED_CRAFT = new SkillDefinition(
            "CRAFT", "WORK", "CRAFTING", "craft or make an item",
            0.4, 0, false, false, false, false, Set.of());
    private static final SkillDefinition RETIRED_WAVE = new SkillDefinition(
            "WAVE", "", "", "wave at the player", 0.0, -80, true);

    @Test
    void requiresNoneEntry() {
        assertThrows(IllegalArgumentException.class, () -> SkillCatalog.of(List.of(FOLLOW)));
    }

    @Test
    void rejectsDuplicateIds() {
        assertThrows(IllegalArgumentException.class, () -> SkillCatalog.of(List.of(NONE, FOLLOW, FOLLOW)));
    }

    @Test
    void rejectsInvalidSkillIds() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new SkillDefinition("follow", "COMPANY", "GOING", "lowercase not allowed", 0.1, 0, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new SkillDefinition("FOLLOW", "company", "GOING", "lowercase category", 0.1, 0, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new SkillDefinition("FOLLOW", "COMPANY", "going", "lowercase group", 0.1, 0, false));
    }

    @Test
    void resolveActiveOfferedDeduplicatesAndRejectsUnknownOrRetired() {
        SkillCatalog catalog = SkillCatalog.of(List.of(NONE, FOLLOW, STOP, PLANNED_CRAFT, RETIRED_WAVE));
        SkillDefinition forgedFollow = new SkillDefinition(
                "FOLLOW", "COMPANY", "GOING", "forged description", 0.0, -100, true, false, true, true, Set.of("x"));
        SkillDefinition unknown = new SkillDefinition(
                "TELEPORT", "COMPANY", "GOING", "unregistered skill", 0.1, 0, false);

        List<SkillDefinition> resolved = catalog.resolveActiveOffered(
                List.of(NONE, forgedFollow, unknown, RETIRED_WAVE, PLANNED_CRAFT, FOLLOW));

        assertEquals(List.of(FOLLOW, PLANNED_CRAFT), resolved);
        assertEquals(FOLLOW.description(), resolved.getFirst().description());
    }

    @Test
    void rejectsOutOfRangeRelationshipOrBlankTrigger() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new SkillDefinition("FOLLOW", "COMPANY", "GOING", "valid desc", 0.1, 101, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new SkillDefinition(
                        "FOLLOW", "COMPANY", "GOING", "valid desc", 0.1, 0, true, false, false, false, Set.of(" ")));
    }

    @Test
    void resolvesActiveSkillsAndFailsClosedToNone() {
        SkillCatalog catalog = SkillCatalog.of(List.of(NONE, FOLLOW, STOP, COOK, PLANNED_CRAFT, RETIRED_WAVE));

        assertEquals(FOLLOW, catalog.resolveOrNone("FOLLOW"));
        assertEquals(NONE, catalog.resolveOrNone(null));
        assertEquals(NONE, catalog.resolveOrNone(""));
        assertEquals(NONE, catalog.resolveOrNone("UNKNOWN_COMMAND"));
        assertEquals(NONE, catalog.resolveOrNone("WAVE"));
        assertEquals(List.of(NONE, FOLLOW, STOP, COOK, PLANNED_CRAFT), catalog.activeSkills());
        assertEquals(List.of(FOLLOW, STOP, COOK), catalog.implementedSkills());
        assertEquals(List.of(RETIRED_WAVE), catalog.retiredSkills());
        assertEquals(List.of(FOLLOW, STOP), catalog.skillsInGroup("GOING"));
        assertEquals(List.of(COOK), catalog.skillsInGroup("FOOD"));
        assertTrue(STOP.neverRefused());
        assertTrue(COOK.allowedWhenHungry());
        assertFalse(PLANNED_CRAFT.implemented());
        assertEquals(Set.of("follow me"), FOLLOW.triggers());
    }

    @Test
    void cascadeConfigDefaultsMatchV15Ettin() {
        CascadeConfig v15 = CascadeConfig.V15_ETTIN;

        assertEquals(new CascadeConfig.StageShape(256, 192, 5), v15.gate());
        assertEquals(new CascadeConfig.StageShape(384, 304, 16), v15.route());
        assertEquals(new CascadeConfig.StageShape(320, 220, 16), v15.skills());
    }

    @Test
    void taxonomyValidatesCategoriesGroupsRoutesAndCatalog() {
        Map<String, String> categories = new LinkedHashMap<>();
        categories.put("WORK", "work tasks");
        categories.put("COMPANY", "company tasks");
        categories.put("TALKING", "nothing asked");
        categories.put("BEYOND", "impossible requests");

        List<DecisionTaxonomy.Group> groups = List.of(
                new DecisionTaxonomy.Group("FOOD", "WORK", "food tasks"),
                new DecisionTaxonomy.Group("CRAFTING", "WORK", "crafting tasks"),
                new DecisionTaxonomy.Group("GOING", "COMPANY", "movement tasks"));

        DecisionTaxonomy taxonomy = DecisionTaxonomy.of("What is the player asking for?", categories, groups);
        SkillCatalog catalog = SkillCatalog.of(List.of(NONE, FOLLOW, STOP, COOK, PLANNED_CRAFT, RETIRED_WAVE));

        taxonomy.validateCatalog(catalog);
        assertTrue(taxonomy.isGroup("FOOD"));
        assertFalse(taxonomy.isGroup("TALKING"));
        assertTrue(taxonomy.isTalking("TALKING"));
        assertTrue(taxonomy.isBeyond("BEYOND"));
        assertEquals(List.of("FOOD", "CRAFTING", "GOING", "TALKING", "BEYOND"),
                List.copyOf(taxonomy.routes().keySet()));
        assertTrue(taxonomy.categoryHolds("TALKING", NONE));
        assertTrue(taxonomy.categoryHolds("COMPANY", FOLLOW));
        assertFalse(taxonomy.categoryHolds("WORK", FOLLOW));
        assertFalse(taxonomy.categoryHolds("BEYOND", FOLLOW));
        assertFalse(taxonomy.categoryHolds("COMPANY", RETIRED_WAVE));
        assertEquals(List.of(FOLLOW, STOP), taxonomy.narrowToCategory("COMPANY", catalog.implementedSkills()));
        assertEquals(List.of(), taxonomy.narrowToCategory("BEYOND", catalog.allSkills()));
    }
}
