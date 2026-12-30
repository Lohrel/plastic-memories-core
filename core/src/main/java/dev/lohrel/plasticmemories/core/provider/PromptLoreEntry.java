package dev.lohrel.plasticmemories.core.provider;

import java.util.Objects;

/**
 * One resolved lore entry ready for {@link PromptBuilder} insertion. Story 004b's Lorebook Engine
 * produces these directly so {@link PromptBuilder} requires no refactoring when lorebooks land.
 */
public record PromptLoreEntry(Placement placement, int depth, Role role, String content) {
    public static final int MAX_DEPTH = 64;
    public static final int MAX_CONTENT_LENGTH = 16_384;

    public enum Placement {
        BEFORE_CHARACTER,
        AFTER_CHARACTER,
        AT_DEPTH
    }

    public enum Role {
        SYSTEM("system"),
        USER("user"),
        ASSISTANT("assistant");

        private final String wireName;

        Role(String wireName) {
            this.wireName = wireName;
        }

        public String wireName() {
            return wireName;
        }
    }

    public PromptLoreEntry {
        Objects.requireNonNull(placement, "placement");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(content, "content");
        if (depth < 0 || depth > MAX_DEPTH) {
            throw new IllegalArgumentException("Lore depth must be in 0.." + MAX_DEPTH);
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("Lore content exceeds " + MAX_CONTENT_LENGTH + " characters");
        }
    }

    public static PromptLoreEntry beforeCharacter(String content) {
        return new PromptLoreEntry(Placement.BEFORE_CHARACTER, 0, Role.SYSTEM, content);
    }

    public static PromptLoreEntry afterCharacter(String content) {
        return new PromptLoreEntry(Placement.AFTER_CHARACTER, 0, Role.SYSTEM, content);
    }

    public static PromptLoreEntry atDepth(int depth, Role role, String content) {
        return new PromptLoreEntry(Placement.AT_DEPTH, depth, role, content);
    }

    @Override
    public String toString() {
        return "PromptLoreEntry[placement=" + placement + ", depth=" + depth + ", role=" + role
                + ", content=<redacted length=" + content.length() + ">]";
    }
}
