package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.lohrel.plasticmemories.core.npc.NpcDisposition;
import dev.lohrel.plasticmemories.core.npc.NpcMood;
import dev.lohrel.plasticmemories.core.npc.NpcState;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * Verifies the three-stage local cascade against real play lines (target: >= 0.95; v15 Ettin
 * 17M/32M/68M scored 193/200 = 0.965 in Python). Requires {@code plasticmemories.decisionModel} /
 * {@code PLASTIC_MEMORIES_DECISION_MODEL} and {@code plasticmemories.playSet} /
 * {@code PLASTIC_MEMORIES_PLAY_SET}. Never prints private player messages.
 */
final class HybridPlayParityTest {
    private static final NpcState FRIEND = new NpcState(
            "villager", 100, NpcMood.CONTENT, 100, Optional.empty(), NpcDisposition.NEUTRAL, false);
    private static final Map<String, String> FOLDED = Map.of(
            "SHARE_MEAL", "EAT",
            "SHOW_MOOD", "NONE",
            "WAVE", "NONE",
            "BOW", "NONE");

    @Test
    void theCascadeScoresWhatPythonMeasured() throws Exception {
        String model = System.getProperty("plasticmemories.decisionModel",
                System.getenv("PLASTIC_MEMORIES_DECISION_MODEL"));
        String set = System.getProperty("plasticmemories.playSet",
                System.getenv("PLASTIC_MEMORIES_PLAY_SET"));
        assumeTrue(model != null && !model.isBlank() && new DecisionModelFiles(Path.of(model)).hasRoute(),
                "no cascade model configured");
        assumeTrue(set != null && !set.isBlank() && Files.isRegularFile(Path.of(set)),
                "no play set configured");

        List<SkillDefinition> implemented = V15TestCatalogue.CATALOG.implementedSkills();
        Map<String, int[]> tally = new TreeMap<>();
        int disputed = 0;
        try (DecisionEngine engine = OnnxDecisionEngine.open(
                new DecisionModelFiles(Path.of(model)),
                V15TestCatalogue.CATALOG,
                V15TestCatalogue.TAXONOMY,
                new WeightedDecisionEngine(V15TestCatalogue.CATALOG))) {
            for (String line : Files.readAllLines(Path.of(set))) {
                if (line.isBlank()) {
                    continue;
                }
                JsonObject row = JsonParser.parseString(line).getAsJsonObject();
                if (row.get("arguable").getAsBoolean()) {
                    continue;
                }
                String expected = FOLDED.getOrDefault(
                        row.get("expected").getAsString(), row.get("expected").getAsString());
                DecisionResult decided = engine.decide(
                        new DecisionRequest(FRIEND, row.get("text").getAsString(), implemented)).join();
                SkillDefinition read = decided.intent().choice();
                disputed += decided.disputed() ? 1 : 0;
                boolean right = read.id().equals(expected) || (expected.equals("BEYOND") && read.isNone());
                String kind = expected.equals("BEYOND") ? "beyond" : expected.equals("NONE") ? "talk" : "request";
                for (String bucket : List.of("all", kind)) {
                    int[] counts = tally.computeIfAbsent(bucket, key -> new int[2]);
                    counts[0] += right ? 1 : 0;
                    counts[1]++;
                }
                // Privacy invariant (ADR 002): never log or print private player text.
                if (!right) {
                    System.out.println("  mismatch: " + expected + " -> " + read.id());
                }
            }
        }
        tally.forEach((bucket, counts) -> System.out.printf("%-10s %3d/%-3d = %.3f%n",
                bucket, counts[0], counts[1], (double) counts[0] / counts[1]));
        System.out.printf("disputed: %d%n", disputed);
        int[] all = tally.get("all");
        assertTrue((double) all[0] / all[1] >= 0.95,
                String.format("cascade parity %.3f (%d/%d) below 0.95",
                        (double) all[0] / all[1], all[0], all[1]));
    }
}
