package dev.lohrel.plasticmemories.core.decision;

import java.util.Objects;

/**
 * One built model input: the token ids and the index of each option's mask marker.
 * The exported encoder scores exactly those marker positions, one per option.
 */
public record DecisionSequence(int[] ids, int[] markers) {
    public DecisionSequence {
        Objects.requireNonNull(ids, "ids");
        Objects.requireNonNull(markers, "markers");
    }
}
