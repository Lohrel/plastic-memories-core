package dev.lohrel.plasticmemories.core.decision;

import dev.lohrel.plasticmemories.core.npc.NpcMood;
import dev.lohrel.plasticmemories.core.npc.NpcState;
import dev.lohrel.plasticmemories.core.skill.SkillCatalog;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Built-in offline decision engine: free, deterministic, and instant. Matches trigger phrases
 * configured on each {@link SkillDefinition}, derives compliance from {@link Willingness}, and
 * computes conversational tone from {@link NpcState}.
 */
public final class WeightedDecisionEngine implements DecisionEngine {
    private static final double MINIMUM_CONFIDENCE = 0.15;
    private static final double INTENT_MATCH_WEIGHT = 2.5;
    private static final double INTENT_NONE_BASE = 0.8;

    private final SkillCatalog catalog;

    public WeightedDecisionEngine(SkillCatalog catalog) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
    }

    @Override
    public CompletableFuture<DecisionResult> decide(DecisionRequest request) {
        Objects.requireNonNull(request, "request");
        DecisionAnswer<SkillDefinition> intent = intent(request);
        return CompletableFuture.completedFuture(new DecisionResult(
                Willingness.of(request.state(), intent.choice()), intent, tone(request.state())));
    }

    private DecisionAnswer<SkillDefinition> intent(DecisionRequest request) {
        SkillDefinition none = catalog.none();
        String message = normalise(request.playerMessage());
        Map<SkillDefinition, Double> scores = new LinkedHashMap<>();
        scores.put(none, INTENT_NONE_BASE);
        for (SkillDefinition skill : catalog.resolveActiveOffered(request.availableSkills())) {
            long matches = skill.triggers().stream()
                    .map(WeightedDecisionEngine::normalise)
                    .filter(normalised -> !normalised.isBlank())
                    .filter(message::contains)
                    .count();
            if (matches > 0) {
                scores.put(skill, INTENT_MATCH_WEIGHT * (1 + Math.log(matches)));
            }
        }
        DecisionAnswer<SkillDefinition> answer = best(softmax(scores));
        return DecisionEngine.onlyIfSure(answer, none, answer.confidence() >= MINIMUM_CONFIDENCE);
    }

    private DecisionAnswer<Tone> tone(NpcState state) {
        double warmth = state.relationship() / 100.0
                + 0.7 * state.mood().score() / 100.0
                + 0.5 * state.disposition().willingness();
        Map<Tone, Double> scores = new EnumMap<>(Tone.class);
        scores.put(Tone.WARM, 2.0 * warmth);
        scores.put(Tone.NEUTRAL, 0.6 - Math.abs(warmth) * 1.2);
        if (coldnessIsEarned(state)) {
            scores.put(Tone.CURT, -0.2 - 1.6 * warmth + (state.busy() ? 0.5 : 0) + (1 - state.energy() / 100.0));
            scores.put(Tone.HOSTILE, -1.0 - 3.0 * warmth);
        }
        return best(softmax(scores));
    }

    private static boolean coldnessIsEarned(NpcState state) {
        return state.relationship() < 0 || state.mood().score() <= NpcMood.ANNOYED.score();
    }

    /** Surrounding spaces let a phrase match on word boundaries without regular expressions. */
    private static String normalise(String text) {
        StringBuilder normalised = new StringBuilder(" ");
        for (char character : text.toLowerCase(Locale.ROOT).toCharArray()) {
            normalised.append(Character.isLetterOrDigit(character) ? character : ' ');
        }
        return normalised.append(' ').toString().replaceAll("\\s+", " ");
    }

    private static <T> DecisionAnswer<T> best(Map<T, Double> probabilities) {
        T best = probabilities.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .orElseThrow(() -> new IllegalArgumentException("no options to choose from"))
                .getKey();
        return new DecisionAnswer<>(best, probabilities, margin(probabilities));
    }

    private static <T> double margin(Map<T, Double> probabilities) {
        List<Double> sorted = new ArrayList<>(probabilities.values());
        sorted.sort(Comparator.reverseOrder());
        if (sorted.isEmpty()) {
            throw new IllegalArgumentException("no options to choose from");
        }
        return sorted.size() == 1 ? 1.0 : sorted.get(0) - sorted.get(1);
    }

    private static <T> Map<T, Double> softmax(Map<T, Double> scores) {
        double highest = scores.values().stream().mapToDouble(Double::doubleValue).max()
                .orElseThrow(() -> new IllegalArgumentException("no options to score"));
        Map<T, Double> exponentials = new LinkedHashMap<>();
        double total = 0;
        for (Map.Entry<T, Double> score : scores.entrySet()) {
            double value = Math.exp(score.getValue() - highest);
            exponentials.put(score.getKey(), value);
            total += value;
        }
        Map<T, Double> probabilities = new LinkedHashMap<>();
        for (Map.Entry<T, Double> exponential : exponentials.entrySet()) {
            probabilities.put(exponential.getKey(), exponential.getValue() / total);
        }
        return probabilities;
    }
}
