package dev.lohrel.plasticmemories.core.decision;

import dev.lohrel.plasticmemories.core.skill.DecisionTaxonomy;
import dev.lohrel.plasticmemories.core.skill.SkillCatalog;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Three-stage local decision cascade (ADR 003):
 * <ol>
 *   <li>Gate scores taxonomy categories (action categories, talking, beyond).</li>
 *   <li>Router scores ordered skill groups plus talking/beyond as a second opinion; disagreement
 *       with the gate marks the result as disputed for bounded reply-LLM tie-breaking.</li>
 *   <li>Skill stage picks among the chosen group's skills (two groups when router confidence is
 *       below {@value #WIDEN_BELOW}) plus {@code NONE}.</li>
 * </ol>
 */
public final class HybridDecisionEngine implements DecisionEngine {
    /** Router top-group probability below this widens the offer to include the runner-up group. */
    private static final double WIDEN_BELOW = 0.6;

    private final OptionScorer gate;
    private final OptionScorer route;
    private final DecisionEngine skills;
    private final SkillCatalog catalog;
    private final DecisionTaxonomy taxonomy;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "plastic-memories-cascade");
        thread.setDaemon(true);
        return thread;
    });

    HybridDecisionEngine(
            OptionScorer gate,
            OptionScorer route,
            DecisionEngine skills,
            SkillCatalog catalog,
            DecisionTaxonomy taxonomy) {
        this.gate = Objects.requireNonNull(gate, "gate");
        this.route = Objects.requireNonNull(route, "route");
        this.skills = Objects.requireNonNull(skills, "skills");
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.taxonomy = Objects.requireNonNull(taxonomy, "taxonomy");
    }

    @Override
    public String describe() {
        return "the model: talk or request, then the group, then the skill";
    }

    @Override
    public CompletableFuture<DecisionResult> decide(DecisionRequest request) {
        Objects.requireNonNull(request, "request");
        return CompletableFuture.supplyAsync(() -> offerOrNull(request), worker)
                .thenCompose(offer -> offer == null
                        ? skills.decide(request)
                        : skills.decide(new DecisionRequest(request.state(), request.playerMessage(), offer.skills()))
                                .thenApply(result -> offer.beyond() ? result.beyondHer() : result)
                                .thenApply(result -> offer.disputed() ? result.disputedByModels() : result));
    }

    private record Offer(List<SkillDefinition> skills, boolean beyond, boolean disputed) {
        static final Offer TALK = new Offer(List.of(), false, false);
        static final Offer BEYOND = new Offer(List.of(), true, false);

        Offer inDispute() {
            return new Offer(skills, beyond, true);
        }
    }

    private Offer offerOrNull(DecisionRequest request) {
        try {
            return offer(request);
        } catch (Exception | LinkageError failure) {
            return null;
        }
    }

    private Offer offer(DecisionRequest request) throws Exception {
        String category = best(gate.probabilities(request.playerMessage(), taxonomy.categories()));
        if (taxonomy.isTalking(category) || taxonomy.isBeyond(category)) {
            Offer answer = taxonomy.isTalking(category) ? Offer.TALK : Offer.BEYOND;
            // Router still evaluates talk/beyond to detect gate-vs-router disputes.
            return routerHearsARequest(request) ? answer.inDispute() : answer;
        }
        List<Map.Entry<String, Double>> ranked = new ArrayList<>(
                route.probabilities(request.playerMessage(), taxonomy.routes()).entrySet());
        ranked.sort(Map.Entry.<String, Double>comparingByValue().reversed());
        if (ranked.isEmpty()) {
            return Offer.TALK;
        }
        String topRoute = ranked.getFirst().getKey();
        if (!taxonomy.isGroup(topRoute)) {
            return (taxonomy.isBeyond(topRoute) ? Offer.BEYOND : Offer.TALK).inDispute();
        }
        // Runner-up is the next group, skipping talking or beyond entries ranked in between.
        List<Map.Entry<String, Double>> groups = ranked.stream()
                .filter(entry -> taxonomy.isGroup(entry.getKey()))
                .toList();
        List<String> chosenGroups = new ArrayList<>(List.of(groups.getFirst().getKey()));
        if (groups.getFirst().getValue() < WIDEN_BELOW && groups.size() > 1) {
            chosenGroups.add(groups.get(1).getKey());
        }
        Set<String> availableIds = new HashSet<>();
        for (SkillDefinition available : request.availableSkills()) {
            availableIds.add(available.id());
        }
        List<SkillDefinition> offered = new ArrayList<>();
        for (String groupId : chosenGroups) {
            for (SkillDefinition skill : catalog.skillsInGroup(groupId)) {
                // Implemented skills must be runnable now; unimplemented skills remain offered so
                // requests for planned skills are recognized rather than misclassified.
                boolean runnable = !skill.implemented() || availableIds.contains(skill.id());
                if (runnable) {
                    offered.add(skill);
                }
            }
        }
        return new Offer(offered, false, false);
    }

    private boolean routerHearsARequest(DecisionRequest request) {
        try {
            Map<String, Double> routes = route.probabilities(request.playerMessage(), taxonomy.routes());
            return !routes.isEmpty() && taxonomy.isGroup(best(routes));
        } catch (Exception | LinkageError failure) {
            return false;
        }
    }

    private static String best(Map<String, Double> probabilities) {
        return probabilities.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .orElseThrow(() -> new IllegalStateException("no options"))
                .getKey();
    }

    @Override
    public void close() {
        worker.shutdownNow();
        try {
            worker.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        for (Object stage : new Object[] {gate, route, skills}) {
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
