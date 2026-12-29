package dev.lohrel.plasticmemories.core.decision;

import ai.onnxruntime.NodeInfo;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;
import dev.lohrel.plasticmemories.core.skill.CascadeConfig;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One exported ONNX stage model: packs player text and option descriptions into a fixed-length
 * sequence with one marker per option, runs local inference, and returns a softmax distribution.
 */
final class OptionModel implements OptionScorer, AutoCloseable {
    private final OrtEnvironment environment;
    private final OrtSession session;
    private final DecisionTokenizer tokenizer;
    private final String instructions;
    private final int length;
    private final int headLength;
    private final int slots;

    private OptionModel(
            OrtEnvironment environment,
            OrtSession session,
            DecisionTokenizer tokenizer,
            String instructions,
            CascadeConfig.StageShape shape) {
        this.environment = environment;
        this.session = session;
        this.tokenizer = tokenizer;
        this.instructions = Objects.requireNonNull(instructions, "instructions");
        this.length = shape.sequenceLength();
        this.headLength = shape.headLength();
        this.slots = shape.optionSlots();
    }

    static OptionModel open(
            Path model, DecisionTokenizer tokenizer, String instructions, CascadeConfig.StageShape shape)
            throws Exception {
        OrtEnvironment environment = OrtEnvironment.getEnvironment();
        OrtSession session;
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(Math.min(4, Math.max(1, Runtime.getRuntime().availableProcessors() / 4)));
            session = environment.createSession(model.toString(), options);
        }
        try {
            requireShape(session, "input_ids", shape.sequenceLength(), model);
            requireShape(session, "marker_pos", shape.optionSlots(), model);
        } catch (Exception | LinkageError wrongShape) {
            session.close();
            throw wrongShape;
        }
        return new OptionModel(environment, session, tokenizer, instructions, shape);
    }

    /** Verifies exported static tensor width matches the configured stage shape before inference. */
    static void requireShape(OrtSession session, String input, int expected, Path model) throws Exception {
        NodeInfo info = session.getInputInfo().get(input);
        if (info == null || !(info.getInfo() instanceof TensorInfo tensor) || tensor.getShape().length < 2) {
            throw new IOException(model.getFileName() + " has no " + input + " input");
        }
        long size = tensor.getShape()[1];
        if (size >= 0 && size != expected) {
            throw new IOException(model.getFileName() + " expects " + input + " of " + size + ", not " + expected
                    + ": it belongs to another version of the model");
        }
    }

    @Override
    public Map<String, Double> probabilities(String message, Map<String, String> options) throws Exception {
        if (options.size() > slots) {
            throw new IllegalArgumentException(options.size() + " options for a model with " + slots + " slots");
        }
        DecisionSequence sequence = DecisionSequenceBuilder.build(
                tokenizer, message, instructions, options, length, headLength);
        long[][] ids = new long[1][length];
        long[][] attention = new long[1][length];
        long[][] markers = new long[1][slots];
        boolean[][] markerMask = new boolean[1][slots];
        Arrays.fill(ids[0], tokenizer.padToken());
        for (int index = 0; index < sequence.ids().length; index++) {
            ids[0][index] = sequence.ids()[index];
            attention[0][index] = 1;
        }
        for (int index = 0; index < sequence.markers().length && index < slots; index++) {
            markers[0][index] = sequence.markers()[index];
            markerMask[0][index] = true;
        }
        float[] logits;
        try (OnnxTensor idsTensor = OnnxTensor.createTensor(environment, ids);
             OnnxTensor attentionTensor = OnnxTensor.createTensor(environment, attention);
             OnnxTensor markerTensor = OnnxTensor.createTensor(environment, markers);
             OnnxTensor maskTensor = OnnxTensor.createTensor(environment, markerMask);
             OrtSession.Result result = session.run(Map.of(
                     "input_ids", idsTensor,
                     "attention_mask", attentionTensor,
                     "marker_pos", markerTensor,
                     "marker_mask", maskTensor))) {
            logits = ((float[][]) result.get(0).getValue())[0];
        }
        return softmax(List.copyOf(options.keySet()), logits);
    }

    static Map<String, Double> softmax(List<String> names, float[] logits) {
        if (names.isEmpty()) {
            throw new IllegalStateException("No options to score");
        }
        double max = Double.NEGATIVE_INFINITY;
        for (int index = 0; index < names.size(); index++) {
            if (!Float.isFinite(logits[index])) {
                throw new IllegalStateException("Non-finite stage logit at index " + index);
            }
            max = Math.max(max, logits[index]);
        }
        double sum = 0;
        double[] exponentials = new double[names.size()];
        for (int index = 0; index < names.size(); index++) {
            exponentials[index] = Math.exp(logits[index] - max);
            sum += exponentials[index];
        }
        if (!Double.isFinite(sum) || sum <= 0.0) {
            throw new IllegalStateException("Non-finite softmax denominator");
        }
        Map<String, Double> probabilities = new LinkedHashMap<>();
        for (int index = 0; index < names.size(); index++) {
            probabilities.put(names.get(index), exponentials[index] / sum);
        }
        return probabilities;
    }

    @Override
    public void close() {
        try {
            session.close();
        } catch (Exception ignored) {
            // Closing a session that already failed is not worth reporting.
        }
    }
}
