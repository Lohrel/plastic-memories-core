package dev.lohrel.plasticmemories.core.decision;

import java.util.Map;

/** One stage of the decision cascade: scores each described option given the player's message. */
public interface OptionScorer {
    /**
     * @param options ordered option names and natural-language descriptions
     * @return each option's probability, summing to 1.0
     */
    Map<String, Double> probabilities(String message, Map<String, String> options) throws Exception;
}
