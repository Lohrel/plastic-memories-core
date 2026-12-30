package dev.lohrel.plasticmemories.core.lorebook;

import dev.lohrel.plasticmemories.core.card.ArtifactDecoder;

/** Hard structural, runtime, and prompt-budget bounds for the lorebook engine. */
public final class LorebookLimits {
    public static final int MAX_RAW_INPUT_BYTES = ArtifactDecoder.MAX_RAW_INPUT_BYTES;
    public static final int MAX_NORMALIZED_DOCUMENT_BYTES = 10 * 1024 * 1024;
    public static final int MAX_ENTRIES_PER_LOREBOOK = 2_000;
    public static final int MAX_KEYWORDS_PER_ENTRY = 256;
    public static final int MAX_KEYWORD_LENGTH = 256;
    public static final int MAX_ENTRY_CONTENT_LENGTH = 8_192;
    public static final int MAX_SCAN_DEPTH = 64;
    public static final int MAX_INSERTION_DEPTH = 256;
    public static final int MAX_RECURSION_SWEEPS = 128;
    public static final int MAX_PROMPT_LORE_ENTRIES = 32;
    public static final int MAX_PROMPT_LORE_CHARACTERS = 16_384;

    private LorebookLimits() {}
}
