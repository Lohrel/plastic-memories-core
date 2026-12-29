package dev.lohrel.plasticmemories.core.decision;

/**
 * The tokenizer the decision model was trained with. Kept as an interface so sequence building can
 * be tested without loading the full vocabulary file or native library.
 */
public interface DecisionTokenizer {
    /** Token ids for this text, with no special tokens added. */
    int[] encode(String text);

    int clsToken();

    int sepToken();

    int maskToken();

    int padToken();
}
