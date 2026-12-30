package dev.lohrel.plasticmemories.core.lorebook;

/** Detected container/schema format of an imported lorebook or character-book source. */
public enum LorebookSourceFormat {
    CLASSIC_WORLD_INFO,
    CHARACTER_CARD_V1,
    CHARACTER_CARD_V2,
    CHARACTER_CARD_V3,
    PNG_CHARACTER_CARD,
    CHARX_CHARACTER_CARD,
    MARINARA_LOREBOOK,
    MARINARA_CHARACTER,
    UNSUPPORTED
}
