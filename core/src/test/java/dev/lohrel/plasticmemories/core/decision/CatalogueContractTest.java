package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.lohrel.plasticmemories.core.skill.CascadeConfig;
import dev.lohrel.plasticmemories.core.skill.DecisionTaxonomy;
import dev.lohrel.plasticmemories.core.skill.SkillCatalog;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/**
 * Verifies that {@link DecisionTaxonomy} and {@link SkillCatalog} load the v15 training catalogue
 * JSON losslessly, preserving exact option order, descriptions, groups, routes, and stage shapes.
 */
final class CatalogueContractTest {

    private static JsonObject rawCatalogue() throws Exception {
        try (var reader = new InputStreamReader(
                Objects.requireNonNull(CatalogueContractTest.class.getResourceAsStream("/decision/catalogue_v15.json")),
                StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static DecisionTaxonomy.LoadedCatalogue loadV15() throws Exception {
        try (var reader = new InputStreamReader(
                Objects.requireNonNull(CatalogueContractTest.class.getResourceAsStream("/decision/catalogue_v15.json")),
                StandardCharsets.UTF_8)) {
            return DecisionTaxonomy.loadCatalogueJson(reader);
        }
    }

    private static Map<String, String> strings(JsonObject object) {
        Map<String, String> map = new LinkedHashMap<>();
        object.entrySet().forEach(entry -> map.put(entry.getKey(), entry.getValue().getAsString()));
        return map;
    }

    @Test
    void everySkillIsLoadedAsTrainedAndInItsGroup() throws Exception {
        JsonObject raw = rawCatalogue();
        JsonObject rawSkills = raw.getAsJsonObject("skills");
        DecisionTaxonomy.LoadedCatalogue loaded = loadV15();
        SkillCatalog catalog = loaded.catalog();
        DecisionTaxonomy taxonomy = loaded.taxonomy();

        taxonomy.validateCatalog(catalog);
        assertEquals(rawSkills.size(), catalog.size());

        for (var entry : rawSkills.entrySet()) {
            SkillDefinition skill = catalog.find(entry.getKey()).orElseThrow();
            JsonObject trained = entry.getValue().getAsJsonObject();
            assertEquals(trained.get("description").getAsString(), skill.description(), skill.id());
            String expectedGroup = trained.get("group").isJsonNull() ? "" : trained.get("group").getAsString();
            assertEquals(expectedGroup, skill.group(), skill.id());
            if (expectedGroup.isEmpty() && !skill.isNone()) {
                assertTrue(skill.retired(), skill.id() + " with null group must be retired");
            } else {
                assertFalse(skill.retired(), skill.id() + " must be active");
            }
        }
    }

    @Test
    void categoriesGroupsRoutesAndInstructionsMatchCatalogueOrderExactly() throws Exception {
        JsonObject raw = rawCatalogue();
        DecisionTaxonomy taxonomy = loadV15().taxonomy();

        assertEquals(raw.get("instructions").getAsString(), taxonomy.instructions());
        assertEquals(CascadeConfig.V15_ETTIN, taxonomy.cascade());
        assertEquals(
                List.copyOf(strings(raw.getAsJsonObject("categories")).entrySet()),
                List.copyOf(taxonomy.categories().entrySet()));
        assertEquals(
                List.copyOf(strings(raw.getAsJsonObject("routes")).entrySet()),
                List.copyOf(taxonomy.routes().entrySet()));

        JsonObject rawGroups = raw.getAsJsonObject("groups");
        assertEquals(rawGroups.size(), taxonomy.groups().size());
        for (var entry : rawGroups.entrySet()) {
            DecisionTaxonomy.Group group = taxonomy.group(entry.getKey()).orElseThrow();
            JsonObject trained = entry.getValue().getAsJsonObject();
            assertEquals(trained.get("description").getAsString(), group.description(), group.id());
            assertEquals(trained.get("category").getAsString(), group.category(), group.id());
        }
    }

    @Test
    void everyActiveSkillBelongsToExactlyOneCategory() throws Exception {
        DecisionTaxonomy.LoadedCatalogue loaded = loadV15();
        DecisionTaxonomy taxonomy = loaded.taxonomy();
        SkillCatalog catalog = loaded.catalog();

        for (SkillDefinition skill : catalog.allSkills()) {
            long kinds = taxonomy.categories().keySet().stream()
                    .filter(category -> taxonomy.categoryHolds(category, skill))
                    .count();
            long expected = skill.retired() ? 0 : 1;
            assertEquals(expected, kinds, skill.id() + " belongs to " + kinds + " categories");
        }
        assertTrue(taxonomy.categoryHolds("TALKING", catalog.none()));
        assertEquals(List.of(), taxonomy.narrowToCategory("BEYOND", catalog.allSkills()));
    }
}
