package dev.lohrel.plasticmemories.core.decision;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import dev.lohrel.plasticmemories.core.skill.CascadeConfig;
import dev.lohrel.plasticmemories.core.skill.DecisionTaxonomy;
import dev.lohrel.plasticmemories.core.skill.SkillCatalog;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Local ONNX skill-scoring stage (ADR 003). Scores registered {@link SkillDefinition} descriptions
 * locally with zero network calls; compliance comes deterministically from {@link Willingness} and
 * conversational tone from the fallback rules engine.
 */
public final class OnnxDecisionEngine implements DecisionEngine, AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(OnnxDecisionEngine.class);
    /** Minimum top probability and runner-up margin required before proposing a non-NONE skill. */
    private static final double MINIMUM_PROBABILITY = 0.5;
    private static final double MINIMUM_MARGIN = 0.15;

    private final OrtEnvironment environment;
    private final OrtSession session;
    private final DecisionTokenizer tokenizer;
    private final SkillCatalog catalog;
    private final String instructions;
    private final int sequenceLength;
    private final int headLength;
    private final int optionSlots;
    private final DecisionEngine complianceEngine;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "plastic-memories-decisions");
        thread.setDaemon(true);
        return thread;
    });

    private OnnxDecisionEngine(
            OrtEnvironment environment,
            OrtSession session,
            DecisionTokenizer tokenizer,
            SkillCatalog catalog,
            String instructions,
            CascadeConfig.StageShape shape,
            DecisionEngine complianceEngine) {
        this.environment = environment;
        this.session = session;
        this.tokenizer = tokenizer;
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.instructions = Objects.requireNonNull(instructions, "instructions");
        this.sequenceLength = shape.sequenceLength();
        this.headLength = shape.headLength();
        this.optionSlots = shape.optionSlots();
        this.complianceEngine = Objects.requireNonNull(complianceEngine, "complianceEngine");
    }

    /**
     * Opens the local ONNX cascade (full 3-stage hybrid, 2-stage coarse, or single skill stage
     * depending on which exported stage files are present). Strictly offline.
     */
    public static DecisionEngine open(
            DecisionModelFiles files,
            SkillCatalog catalog,
            DecisionTaxonomy taxonomy,
            DecisionEngine complianceEngine) throws Exception {
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(taxonomy, "taxonomy");
        Objects.requireNonNull(complianceEngine, "complianceEngine");
        taxonomy.validateCatalog(catalog);

        if (!files.installed()) {
            throw new IOException("The decision model is not installed.");
        }
        DecisionNativeLibraries.ensureOffline();
        DecisionNativeLibraries natives = files.resolvedNatives();
        if (natives.installed()) {
            natives.apply();
        }
        DecisionTokenizer tokenizer = new HuggingFaceDecisionTokenizer(files.tokenizer());
        OnnxDecisionEngine skills;
        try {
            skills = open(files.model(), tokenizer, catalog, taxonomy, complianceEngine);
        } catch (Exception | LinkageError failure) {
            closeQuietly(tokenizer);
            throw failure;
        }
        if (!files.hasCoarse()) {
            return skills;
        }
        OptionModel gate = openStage(files.coarse(), tokenizer, taxonomy.instructions(), taxonomy.cascade().gate());
        if (gate == null) {
            return skills;
        }
        if (files.hasRoute()) {
            OptionModel route = openStage(files.route(), tokenizer, taxonomy.instructions(), taxonomy.cascade().route());
            if (route != null) {
                return new HybridDecisionEngine(gate, route, skills, catalog, taxonomy);
            }
        }
        return new CoarseDecisionEngine(gate, skills, taxonomy);
    }

    private static OptionModel openStage(
            Path model, DecisionTokenizer tokenizer, String instructions, CascadeConfig.StageShape shape) {
        try {
            return OptionModel.open(model, tokenizer, instructions, shape);
        } catch (Exception | LinkageError failure) {
            LOGGER.warn("Plastic Memories: {} left out of the decision cascade: {}",
                    model.getFileName(), failure.getMessage());
            return null;
        }
    }

    private static void closeQuietly(DecisionTokenizer tokenizer) {
        if (tokenizer instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception ignored) {
                // Best-effort cleanup after open failure.
            }
        }
    }

    static OnnxDecisionEngine open(
            Path model,
            DecisionTokenizer tokenizer,
            SkillCatalog catalog,
            DecisionTaxonomy taxonomy,
            DecisionEngine complianceEngine) throws Exception {
        CascadeConfig.StageShape shape = taxonomy.cascade().skills();
        OrtEnvironment environment = OrtEnvironment.getEnvironment();
        OrtSession session;
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(Math.min(4, Math.max(1, Runtime.getRuntime().availableProcessors() / 4)));
            session = environment.createSession(model.toString(), options);
        }
        try {
            OptionModel.requireShape(session, "input_ids", shape.sequenceLength(), model);
            OptionModel.requireShape(session, "marker_pos", shape.optionSlots(), model);
        } catch (Exception | LinkageError wrongShape) {
            session.close();
            throw wrongShape;
        }
        return new OnnxDecisionEngine(
                environment, session, tokenizer, catalog, taxonomy.instructions(), shape, complianceEngine);
    }

    @Override
    public String describe() {
        return "the model";
    }

    @Override
    public CompletableFuture<DecisionResult> decide(DecisionRequest request) {
        Objects.requireNonNull(request, "request");
        return CompletableFuture
                .supplyAsync(() -> intent(request), worker)
                .thenCombine(complianceEngine.decide(request), (intent, rules) -> combine(request, intent, rules))
                .exceptionallyCompose(failure -> complianceEngine.decide(request));
    }

    private static DecisionResult combine(
            DecisionRequest request, DecisionAnswer<SkillDefinition> intent, DecisionResult rules) {
        return new DecisionResult(Willingness.of(request.state(), intent.choice()), intent, rules.tone());
    }

    private DecisionAnswer<SkillDefinition> intent(DecisionRequest request) {
        SkillDefinition none = catalog.none();
        List<SkillDefinition> options = catalog.resolveActiveOffered(request.availableSkills()).stream()
                .limit(optionSlots - 1L)
                .toList();
        if (options.isEmpty()) {
            return new DecisionAnswer<>(none, Map.of(none, 1.0), 1.0);
        }
        LinkedHashMap<String, String> criteria = new LinkedHashMap<>();
        for (SkillDefinition skill : options) {
            criteria.put(skill.id(), skill.description());
        }
        criteria.put(none.id(), none.description());

        DecisionSequence sequence = DecisionSequenceBuilder.build(
                tokenizer, request.playerMessage(), instructions, criteria, sequenceLength, headLength);
        float[] logits = run(sequence, criteria.size());

        List<SkillDefinition> ordered = new ArrayList<>(options);
        ordered.add(none);
        DecisionAnswer<SkillDefinition> answer = answer(ordered, logits);
        return DecisionEngine.onlyIfSure(
                answer,
                none,
                answer.probabilityOf(answer.choice()) >= MINIMUM_PROBABILITY
                        && answer.confidence() >= MINIMUM_MARGIN);
    }

    private float[] run(DecisionSequence sequence, int optionCount) {
        long[][] ids = new long[1][sequenceLength];
        long[][] attention = new long[1][sequenceLength];
        long[][] markers = new long[1][optionSlots];
        boolean[][] markerMask = new boolean[1][optionSlots];
        Arrays.fill(ids[0], tokenizer.padToken());
        for (int index = 0; index < sequence.ids().length; index++) {
            ids[0][index] = sequence.ids()[index];
            attention[0][index] = 1;
        }
        for (int index = 0; index < sequence.markers().length && index < optionSlots; index++) {
            markers[0][index] = sequence.markers()[index];
            markerMask[0][index] = true;
        }

        try (OnnxTensor idsTensor = OnnxTensor.createTensor(environment, ids);
             OnnxTensor attentionTensor = OnnxTensor.createTensor(environment, attention);
             OnnxTensor markerTensor = OnnxTensor.createTensor(environment, markers);
             OnnxTensor maskTensor = OnnxTensor.createTensor(environment, markerMask);
             OrtSession.Result result = session.run(Map.of(
                     "input_ids", idsTensor,
                     "attention_mask", attentionTensor,
                     "marker_pos", markerTensor,
                     "marker_mask", maskTensor))) {
            float[][] output = (float[][]) result.get(0).getValue();
            return Arrays.copyOf(output[0], optionCount);
        } catch (Exception exception) {
            throw new IllegalStateException("The decision model could not be run.", exception);
        }
    }

    private static DecisionAnswer<SkillDefinition> answer(List<SkillDefinition> options, float[] logits) {
        double highest = Double.NEGATIVE_INFINITY;
        for (float logit : logits) {
            if (!Float.isFinite(logit)) {
                throw new IllegalStateException("Non-finite skill model logit");
            }
            highest = Math.max(highest, logit);
        }
        double total = 0;
        double[] exponentials = new double[logits.length];
        for (int index = 0; index < logits.length; index++) {
            exponentials[index] = Math.exp(logits[index] - highest);
            total += exponentials[index];
        }
        if (!Double.isFinite(total) || total <= 0.0) {
            throw new IllegalStateException("Non-finite skill model softmax denominator");
        }
        LinkedHashMap<SkillDefinition, Double> probabilities = new LinkedHashMap<>();
        SkillDefinition best = options.getFirst();
        double bestValue = -1;
        double runnerUp = -1;
        for (int index = 0; index < options.size(); index++) {
            double probability = exponentials[index] / total;
            probabilities.put(options.get(index), probability);
            if (probability > bestValue) {
                runnerUp = bestValue;
                best = options.get(index);
                bestValue = probability;
            } else if (probability > runnerUp) {
                runnerUp = probability;
            }
        }
        return new DecisionAnswer<>(best, probabilities, Math.min(1, Math.max(0, bestValue - Math.max(0, runnerUp))));
    }

    @Override
    public void close() {
        worker.shutdownNow();
        try {
            worker.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        try {
            session.close();
        } catch (Exception ignored) {
            // Best-effort cleanup.
        }
        closeQuietly(tokenizer);
    }
}
