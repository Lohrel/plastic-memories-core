package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.List;
import org.junit.jupiter.api.Test;

final class DecisionOptionsTest {

    @Test
    void everyImplementedSkillIsOffered() {
        List<SkillDefinition> implemented = V15TestCatalogue.CATALOG.implementedSkills();
        List<SkillDefinition> options = DecisionOptions.offer(implemented);

        assertEquals(implemented.size(), options.size());
        assertTrue(options.containsAll(implemented));
    }

    @Test
    void neverOffersNoneOrRetiredSkills() {
        List<SkillDefinition> options = DecisionOptions.offer(V15TestCatalogue.CATALOG.allSkills());

        assertFalse(options.contains(V15TestCatalogue.CATALOG.none()));
        assertTrue(options.stream().noneMatch(SkillDefinition::retired));
    }

    @Test
    void affectionSkillsRemainOfferedSoWillingnessCanRefuseThemProperly() {
        List<SkillDefinition> options = DecisionOptions.offer(V15TestCatalogue.CATALOG.implementedSkills());

        assertTrue(options.contains(V15TestCatalogue.skill("KISS")));
        assertTrue(options.contains(V15TestCatalogue.skill("HUG")));
    }

    @Test
    void respectsCallerProvidedPriorityOrderWithoutHardcodingInCore() {
        List<SkillDefinition> implemented = V15TestCatalogue.CATALOG.implementedSkills();
        List<String> priority = List.of("GIVE_FOOD", "COOK", "FOLLOW", "DANCE");

        List<SkillDefinition> options = DecisionOptions.offer(implemented, priority);

        assertEquals(V15TestCatalogue.skill("GIVE_FOOD"), options.getFirst());
        assertTrue(options.indexOf(V15TestCatalogue.skill("FOLLOW"))
                < options.indexOf(V15TestCatalogue.skill("DANCE")));
        assertEquals(implemented.size(), options.size());
    }

    @Test
    void preservesSubsetProvidedByAdapter() {
        List<SkillDefinition> subset = V15TestCatalogue.skills("FOLLOW", "WAIT");

        assertEquals(subset, DecisionOptions.offer(subset));
    }
}
