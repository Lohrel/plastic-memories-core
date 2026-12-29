package dev.lohrel.plasticmemories.core.skill;

import java.util.Objects;

/**
 * Fixed input shapes for the three stages of the local decision cascade.
 * Defaults match the exported v15 Ettin models (17M gate, 32M router, 68M skills).
 */
public record CascadeConfig(StageShape gate, StageShape route, StageShape skills) {

    public static final CascadeConfig V15_ETTIN = new CascadeConfig(
            new StageShape(256, 192, 5),
            new StageShape(384, 304, 16),
            new StageShape(320, 220, 16));

    public CascadeConfig {
        Objects.requireNonNull(gate, "gate");
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(skills, "skills");
    }

    /** Fixed sequence width, head budget, and option slot count for one exported ONNX stage. */
    public record StageShape(int sequenceLength, int headLength, int optionSlots) {
        public StageShape {
            if (sequenceLength <= 0) {
                throw new IllegalArgumentException("sequenceLength must be positive");
            }
            if (headLength <= 0 || headLength > sequenceLength) {
                throw new IllegalArgumentException("headLength must be in 1..sequenceLength");
            }
            if (optionSlots < 2) {
                throw new IllegalArgumentException("optionSlots must be at least 2");
            }
        }
    }
}
