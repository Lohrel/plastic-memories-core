package dev.lohrel.plasticmemories.core.decision;

import dev.lohrel.plasticmemories.core.skill.DecisionTaxonomy;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Two-stage cascade (gate -> skill model) used when the router stage is absent. Reads the gate
 * category from {@link DecisionTaxonomy} and narrows available skills before running the skill stage.
 */
public final class CoarseDecisionEngine implements DecisionEngine {

    private final OptionScorer gate;
    private final DecisionEngine skills;
    private final DecisionTaxonomy taxonomy;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "plastic-memories-categories");
        thread.setDaemon(true);
        return thread;
    });

    CoarseDecisionEngine(OptionScorer gate, DecisionEngine skills, DecisionTaxonomy taxonomy) {
        this.gate = Objects.requireNonNull(gate, "gate");
        this.skills = Objects.requireNonNull(skills, "skills");
        this.taxonomy = Objects.requireNonNull(taxonomy, "taxonomy");
    }

    @Override
    public String describe() {
        return "the model, reading the category first";
    }

    @Override
    public CompletableFuture<DecisionResult> decide(DecisionRequest request) {
        Objects.requireNonNull(request, "request");
        return CompletableFuture.supplyAsync(() -> readOrNull(request.playerMessage()), worker)
                .thenCompose(category -> category == null
                        ? skills.decide(request)
                        : narrowAndDecide(request, category));
    }

    private String readOrNull(String message) {
        try {
            Map<String, Double> probabilities = gate.probabilities(message, taxonomy.categories());
            String best = probabilities.entrySet().stream()
                    .max(Map.Entry.comparingByValue())
                    .orElseThrow()
                    .getKey();
            return taxonomy.categories().containsKey(best) ? best : null;
        } catch (Exception | LinkageError failure) {
            return null;
        }
    }

    private CompletableFuture<DecisionResult> narrowAndDecide(DecisionRequest request, String category) {
        List<SkillDefinition> narrowed = taxonomy.narrowToCategory(category, request.availableSkills());
        if (taxonomy.isTalking(category) || taxonomy.isBeyond(category) || narrowed.isEmpty()) {
            CompletableFuture<DecisionResult> nothing = skills.decide(
                    new DecisionRequest(request.state(), request.playerMessage(), List.of()));
            return taxonomy.isBeyond(category) ? nothing.thenApply(DecisionResult::beyondHer) : nothing;
        }
        return skills.decide(new DecisionRequest(request.state(), request.playerMessage(), narrowed));
    }

    @Override
    public void close() {
        worker.shutdownNow();
        try {
            worker.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        for (Object stage : new Object[] {gate, skills}) {
            if (stage instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                } catch (Exception ignored) {
                    // Closing a stage that already failed is not worth reporting.
                }
            }
        }
    }
}
