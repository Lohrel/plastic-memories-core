package dev.lohrel.plasticmemories.core.decision;

import dev.lohrel.plasticmemories.core.skill.DecisionTaxonomy;
import dev.lohrel.plasticmemories.core.skill.SkillCatalog;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Loads the frozen v15 catalogue fixture and overlays gameplay metadata (effort, relationship
 * thresholds, implemented set, willingness flags, and offline trigger phrases) strictly for tests.
 */
final class V15TestCatalogue {

    private static final Set<String> IMPLEMENTED = Set.of(
            "COOK", "GIVE_FOOD", "CHOP", "FISH", "FOLLOW", "WAIT", "STOP", "FACE_PLAYER",
            "HUG", "KISS", "PUNCH_PLAYER", "DANCE", "SIT", "BATH",
            "LOOK_THERE", "WATCH_SKY", "PET_ANIMAL", "SHOW_ME", "EAT", "FETCH_ITEM");

    private static final Map<String, Double> EFFORTS = Map.ofEntries(
            Map.entry("COOK", 0.7),
            Map.entry("CHOP", 0.6),
            Map.entry("HARVEST", 0.6),
            Map.entry("FISH", 0.5),
            Map.entry("HUNT", 0.8),
            Map.entry("PROSPECT", 0.9),
            Map.entry("FOLLOW", 0.2),
            Map.entry("WAIT", 0.1),
            Map.entry("FACE_PLAYER", 0.0),
            Map.entry("GUARD", 0.7),
            Map.entry("GO_HOME", 0.2),
            Map.entry("HUG", 0.1),
            Map.entry("KISS", 0.2),
            Map.entry("DANCE", 0.2),
            Map.entry("PUNCH_PLAYER", 0.3),
            Map.entry("SIT", 0.1),
            Map.entry("GIVE_ITEM", 0.3),
            Map.entry("TRADE", 0.3),
            Map.entry("GIVE_FOOD", 0.4),
            Map.entry("STOP", 0.0),
            Map.entry("BATH", 0.3),
            Map.entry("LOOK_THERE", 0.0),
            Map.entry("WATCH_SKY", 0.1),
            Map.entry("PET_ANIMAL", 0.1),
            Map.entry("SHOW_ME", 0.3),
            Map.entry("EAT", 0.1),
            Map.entry("FETCH_ITEM", 0.3),
            Map.entry("STORE_ITEM", 0.3),
            Map.entry("SORT_CHEST", 0.4),
            Map.entry("CRAFT", 0.4),
            Map.entry("SMELT", 0.4),
            Map.entry("REPAIR", 0.4),
            Map.entry("PLANT", 0.5),
            Map.entry("FEED_ANIMALS", 0.3),
            Map.entry("BREED_ANIMALS", 0.4),
            Map.entry("TEND_ANIMALS", 0.4),
            Map.entry("SLEEP", 0.1),
            Map.entry("DEFEND_ME", 0.6),
            Map.entry("KEEP_WATCH", 0.5),
            Map.entry("TAKE_SHELTER", 0.2),
            Map.entry("HOLD_HANDS", 0.1),
            Map.entry("SING", 0.2),
            Map.entry("GIVE_GIFT", 0.3));

    private static final Map<String, Integer> MIN_RELATIONSHIP = Map.ofEntries(
            Map.entry("FACE_PLAYER", -80),
            Map.entry("HUG", 20),
            Map.entry("KISS", 70),
            Map.entry("DANCE", 0),
            Map.entry("PUNCH_PLAYER", -20),
            Map.entry("GIVE_ITEM", 0),
            Map.entry("TRADE", -20),
            Map.entry("WATCH_SKY", 0),
            Map.entry("FETCH_ITEM", 0),
            Map.entry("STORE_ITEM", 0),
            Map.entry("SORT_CHEST", 0),
            Map.entry("CRAFT", 0),
            Map.entry("SMELT", 0),
            Map.entry("REPAIR", 0),
            Map.entry("PLANT", 0),
            Map.entry("FEED_ANIMALS", 0),
            Map.entry("BREED_ANIMALS", 0),
            Map.entry("TEND_ANIMALS", 0),
            Map.entry("DEFEND_ME", 0),
            Map.entry("KEEP_WATCH", 0),
            Map.entry("HOLD_HANDS", 40),
            Map.entry("SING", 0),
            Map.entry("GIVE_GIFT", 30));

    private static final Map<String, Set<String>> TRIGGERS = Map.ofEntries(
            Map.entry("COOK", Set.of("cook", "cook me", "cook something", "cook dinner", "cook supper",
                    "roast", "grill", "cook a meal", "prepare a meal")),
            Map.entry("CHOP", Set.of("chop wood", "chop some wood", "cut wood", "cut down trees", "gather wood",
                    "get wood", "get firewood", "fetch wood", "gather logs", "cut timber", "chop logs",
                    "need wood", "need logs", "need firewood")),
            Map.entry("HARVEST", Set.of("harvest", "harvest the wheat", "work the field", "work the fields",
                    "farm", "tend the farm", "gather the crops", "collect the crops", "plant seeds")),
            Map.entry("FISH", Set.of("go fishing", "catch fish", "catch some fish", "fish for", "take the rod")),
            Map.entry("FOLLOW", Set.of("follow me", "come with me", "come along", "walk with me", "stay close")),
            Map.entry("WAIT", Set.of("wait here", "stay here", "stay put", "wait there", "hold position", "wait for me")),
            Map.entry("FACE_PLAYER", Set.of("look at me", "face me", "pay attention", "listen to me")),
            Map.entry("HUG", Set.of("hug me", "give me a hug", "hold me")),
            Map.entry("KISS", Set.of("kiss me", "give me a kiss")),
            Map.entry("DANCE", Set.of("dance for me", "do a dance", "let's celebrate")),
            Map.entry("PUNCH_PLAYER", Set.of("punch me", "hit me", "fight me", "spar with me")),
            Map.entry("SIT", Set.of("sit down", "take a seat", "have a seat")),
            Map.entry("GIVE_FOOD", Set.of("bring food", "bring me food", "give me food", "something to eat",
                    "get me food", "i need food", "hand me food", "share your food", "fetch me food",
                    "anything to eat")),
            Map.entry("STOP", Set.of("stop it", "stop that", "stop following", "cut it out", "never mind",
                    "forget it", "that's enough")),
            Map.entry("LOOK_THERE", Set.of("look at that", "look over there", "look there", "check that out",
                    "see that", "look at this")),
            Map.entry("WATCH_SKY", Set.of("watch the sunset", "watch the sunrise", "watch the stars",
                    "look at the stars", "watch the sky", "look at the sky", "stargaze")),
            Map.entry("PET_ANIMAL", Set.of("pet the", "pet my", "stroke the", "pet him", "pet her", "pet it")),
            Map.entry("SHOW_ME", Set.of("show me the way", "take me to", "lead me to", "show me where",
                    "show me around", "lead the way")));

    static final DecisionTaxonomy.LoadedCatalogue LOADED = load();
    static final DecisionTaxonomy TAXONOMY = LOADED.taxonomy();
    static final SkillCatalog CATALOG = LOADED.catalog();

    private V15TestCatalogue() {}

    static SkillDefinition skill(String id) {
        return CATALOG.find(id).orElseThrow(() -> new IllegalArgumentException("Unknown test skill: " + id));
    }

    static List<SkillDefinition> skills(String... ids) {
        return java.util.Arrays.stream(ids).map(V15TestCatalogue::skill).toList();
    }

    private static DecisionTaxonomy.LoadedCatalogue load() {
        try (var reader = new InputStreamReader(
                Objects.requireNonNull(V15TestCatalogue.class.getResourceAsStream("/decision/catalogue_v15.json")),
                StandardCharsets.UTF_8)) {
            return DecisionTaxonomy.loadCatalogueJson(reader, def -> {
                if (def.isNone() || def.retired()) {
                    return def;
                }
                return def.withRuntime(
                        EFFORTS.getOrDefault(def.id(), 0.0),
                        MIN_RELATIONSHIP.getOrDefault(def.id(), -100),
                        IMPLEMENTED.contains(def.id()),
                        "STOP".equals(def.id()),
                        "COOK".equals(def.id()),
                        TRIGGERS.getOrDefault(def.id(), Set.of()));
            });
        } catch (Exception e) {
            throw new IllegalStateException("Failed to load test v15 catalogue", e);
        }
    }
}
