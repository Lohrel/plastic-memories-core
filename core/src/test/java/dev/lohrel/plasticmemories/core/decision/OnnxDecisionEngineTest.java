package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.lohrel.plasticmemories.core.npc.NpcDisposition;
import dev.lohrel.plasticmemories.core.npc.NpcMood;
import dev.lohrel.plasticmemories.core.npc.NpcState;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

/**
 * Runs the real ONNX model when configured via {@code -Dplasticmemories.decisionModel=/path/to/dir}
 * or {@code PLASTIC_MEMORIES_DECISION_MODEL}. Skipped otherwise so CI stays fast and self-contained.
 */
final class OnnxDecisionEngineTest {
    private static final double TOLERANCE = 0.02;
    private static final List<SkillDefinition> IMPLEMENTED = V15TestCatalogue.CATALOG.implementedSkills();

    private static Optional<Path> modelDirectory() {
        String configured = System.getProperty("plasticmemories.decisionModel",
                System.getenv("PLASTIC_MEMORIES_DECISION_MODEL"));
        return Optional.ofNullable(configured)
                .filter(s -> !s.isBlank())
                .map(Path::of)
                .filter(path -> new DecisionModelFiles(path).installed());
    }

    private static DecisionEngine openModel(Path directory) throws Exception {
        return OnnxDecisionEngine.open(
                new DecisionModelFiles(directory),
                V15TestCatalogue.CATALOG,
                V15TestCatalogue.TAXONOMY,
                rules());
    }

    @Test
    void answersMatchTheModelAsItWasMeasuredInPython() throws Exception {
        Optional<Path> directory = modelDirectory();
        assumeTrue(directory.isPresent(), "decision model not installed; set -Dplasticmemories.decisionModel");
        JsonObject golden = golden();

        try (DecisionEngine engine = openModel(directory.orElseThrow())) {
            for (var element : golden.getAsJsonArray("cases")) {
                JsonObject expected = element.getAsJsonObject();
                List<SkillDefinition> options = expected.getAsJsonObject("options").keySet().stream()
                        .map(V15TestCatalogue::skill)
                        .filter(skill -> !skill.isNone())
                        .toList();

                DecisionResult result = engine.decide(new DecisionRequest(
                        state(), expected.get("text").getAsString(), options)).join();

                String expectedBest = expected.get("best").getAsString();
                assertEquals(V15TestCatalogue.skill(expectedBest), result.intent().choice(),
                        "different choice for golden case expecting " + expectedBest);
                expected.getAsJsonObject("probabilities").entrySet().forEach(entry -> assertEquals(
                        entry.getValue().getAsDouble(),
                        result.intent().probabilityOf(V15TestCatalogue.skill(entry.getKey())),
                        TOLERANCE,
                        "probability mismatch for " + entry.getKey() + " on case expecting " + expectedBest));
            }
        }
    }

    @Test
    void understandsAskingForFoodInDifferentPhrasings() throws Exception {
        Optional<Path> directory = modelDirectory();
        assumeTrue(directory.isPresent(), "decision model not installed");

        try (DecisionEngine engine = openModel(directory.orElseThrow())) {
            for (String message : List.of(
                    "Could you cook something for me?",
                    "please roast this meat on the furnace",
                    "mind cooking us a hot meal?",
                    "hey, can you grill something for supper?")) {
                DecisionResult result = engine.decide(new DecisionRequest(state(), message, IMPLEMENTED)).join();

                assertEquals(V15TestCatalogue.skill("COOK"), result.intent().choice(), "misread cooking request");
            }
        }
    }

    @Test
    void theSameRequestReadsTheSameWhicheverSkillsAreOffered() throws Exception {
        Optional<Path> directory = modelDirectory();
        assumeTrue(directory.isPresent(), "decision model not installed");

        try (DecisionEngine engine = openModel(directory.orElseThrow())) {
            for (List<SkillDefinition> options : List.of(
                    IMPLEMENTED,
                    V15TestCatalogue.skills("COOK", "CHOP", "GUARD"),
                    V15TestCatalogue.skills("COOK", "HARVEST", "FISH", "HUNT", "GIVE_ITEM"))) {
                DecisionResult result = engine.decide(new DecisionRequest(
                        state(), "Could you cook something for me?", options)).join();

                assertEquals(V15TestCatalogue.skill("COOK"), result.intent().choice());
            }
        }
    }

    @Test
    void askingForFoodFallsBackToCookingWhenNothingCanBeFetched() throws Exception {
        Optional<Path> directory = modelDirectory();
        assumeTrue(directory.isPresent(), "decision model not installed");

        try (DecisionEngine engine = openModel(directory.orElseThrow())) {
            assertEquals(
                    V15TestCatalogue.skill("GIVE_FOOD"),
                    engine.decide(new DecisionRequest(state(), "bring me something to eat", IMPLEMENTED))
                            .join().intent().choice());
            assertEquals(
                    V15TestCatalogue.skill("COOK"),
                    engine.decide(new DecisionRequest(
                            state(), "bring me something to eat", V15TestCatalogue.skills("COOK", "CHOP", "GUARD")))
                            .join().intent().choice());
        }
    }

    @Test
    void roleplayNarrationIsNotARequest() throws Exception {
        Optional<Path> directory = modelDirectory();
        assumeTrue(directory.isPresent(), "decision model not installed");

        try (DecisionEngine engine = openModel(directory.orElseThrow())) {
            DecisionResult result = engine.decide(new DecisionRequest(
                    state(),
                    "*Next day arrives, I'm giving food for the orphans that live nearby.\"",
                    IMPLEMENTED)).join();

            assertEquals(V15TestCatalogue.CATALOG.none(), result.intent().choice(),
                    "narration must not start a task");
        }
    }

    @Test
    void loadsFromAThreadWithPlatformClassLoader() throws Exception {
        Optional<Path> directory = modelDirectory();
        assumeTrue(directory.isPresent(), "decision model not installed");

        DecisionResult result = CompletableFuture.supplyAsync(() -> {
            Thread thread = Thread.currentThread();
            ClassLoader previous = thread.getContextClassLoader();
            thread.setContextClassLoader(ClassLoader.getPlatformClassLoader());
            try (DecisionEngine engine = openModel(directory.orElseThrow())) {
                return engine.decide(new DecisionRequest(
                        state(), "could you cook something?", V15TestCatalogue.skills("COOK", "FOLLOW"))).join();
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            } finally {
                thread.setContextClassLoader(previous);
            }
        }).join();

        assertEquals(V15TestCatalogue.skill("COOK"), result.intent().choice());
    }

    @Test
    void aMissingFolderNeverLooksInstalled() {
        assertFalse(new DecisionModelFiles(Path.of("does", "not", "exist")).installed());
    }

    @Test
    void aBrokenModelStillGetsTheNpcToAnswer() throws Exception {
        Optional<Path> directory = modelDirectory();
        assumeTrue(directory.isPresent(), "decision model not installed");
        DecisionModelFiles files = new DecisionModelFiles(directory.orElseThrow());
        DecisionNativeLibraries.ensureOffline();
        DecisionNativeLibraries natives = files.resolvedNatives();
        if (natives.installed()) {
            natives.apply();
        }
        DecisionTokenizer broken = new DecisionTokenizer() {
            @Override
            public int[] encode(String text) {
                throw new IllegalStateException("the tokenizer is broken");
            }

            @Override
            public int clsToken() {
                return 1;
            }

            @Override
            public int sepToken() {
                return 2;
            }

            @Override
            public int maskToken() {
                return 3;
            }

            @Override
            public int padToken() {
                return 0;
            }
        };

        try (DecisionEngine engine = OnnxDecisionEngine.open(
                files.model(), broken, V15TestCatalogue.CATALOG, V15TestCatalogue.TAXONOMY, rules())) {
            DecisionResult result = engine.decide(new DecisionRequest(
                    state(), "could you cook something?", IMPLEMENTED)).join();

            assertEquals(V15TestCatalogue.skill("COOK"), result.intent().choice(),
                    "fallback rules engine must still answer");
        }
    }

    private static DecisionEngine rules() {
        return new WeightedDecisionEngine(V15TestCatalogue.CATALOG);
    }

    private static NpcState state() {
        return new NpcState("farmer", 40, NpcMood.CONTENT, 80, Optional.empty(), NpcDisposition.NEUTRAL, false);
    }

    private static JsonObject golden() throws Exception {
        try (var stream = Objects.requireNonNull(
                OnnxDecisionEngineTest.class.getResourceAsStream("/decision/golden.json"))) {
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
