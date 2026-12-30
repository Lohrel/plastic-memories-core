package dev.lohrel.plasticmemories.core.lorebook;

import dev.lohrel.plasticmemories.core.provider.PromptLoreEntry;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Immutable, bounded lorebook entry with redacted {@code toString()} and direct {@link PromptLoreEntry} conversion. */
public record LorebookEntry(
        String id,
        int sourceOrder,
        List<String> primaryKeys,
        List<String> secondaryKeys,
        String content,
        int order,
        boolean enabled,
        boolean constant,
        boolean selective,
        SecondaryKeyLogic secondaryKeyLogic,
        MatchOptions matchOptions,
        Insertion insertion,
        ActivationState activationState,
        RecursionOptions recursionOptions) {

    public static final int MAX_ID_LENGTH = 128;
    public static final int MAX_GROUP_LENGTH = 128;
    public static final int MAX_OUTLET_LENGTH = 128;

    public enum SecondaryKeyLogic {
        AND_ANY,
        NOT_ALL,
        NOT_ANY,
        AND_ALL;

        public static SecondaryKeyLogic fromSillyTavernValue(int value) {
            return switch (value) {
                case 0 -> AND_ANY;
                case 1 -> NOT_ALL;
                case 2 -> NOT_ANY;
                case 3 -> AND_ALL;
                default -> AND_ANY;
            };
        }
    }

    public enum SourceRole {
        SYSTEM,
        USER,
        ASSISTANT,
        UNKNOWN;

        public static SourceRole fromSourceValue(int value) {
            return switch (value) {
                case 0 -> SYSTEM;
                case 1 -> USER;
                case 2 -> ASSISTANT;
                default -> UNKNOWN;
            };
        }

        public PromptLoreEntry.Role toPromptRole() {
            return switch (this) {
                case USER -> PromptLoreEntry.Role.USER;
                case ASSISTANT -> PromptLoreEntry.Role.ASSISTANT;
                case SYSTEM, UNKNOWN -> PromptLoreEntry.Role.SYSTEM;
            };
        }
    }

    public record MatchOptions(boolean caseSensitive, boolean wholeWord, boolean regex, int scanDepth) {
        public static final int DEFAULT_SCAN_DEPTH = 3;

        public MatchOptions {
            if (scanDepth < 0 || scanDepth > LorebookLimits.MAX_SCAN_DEPTH) {
                throw new IllegalArgumentException("scanDepth out of bounds");
            }
        }
    }

    public record Insertion(int sourcePosition, int depth, SourceRole role, String outletName) {
        public Insertion {
            Objects.requireNonNull(role, "role");
            Objects.requireNonNull(outletName, "outletName");
            if (depth < 0 || depth > LorebookLimits.MAX_INSERTION_DEPTH) {
                throw new IllegalArgumentException("insertion depth out of bounds");
            }
            if (outletName.length() > MAX_OUTLET_LENGTH) {
                throw new IllegalArgumentException("outletName exceeds bound");
            }
        }
    }

    public record ActivationState(
            int probabilityPercent,
            int stickyTurns,
            int cooldownTurns,
            int delayTurns,
            String group,
            int groupWeight) {
        public ActivationState {
            Objects.requireNonNull(group, "group");
            if (probabilityPercent < 0 || probabilityPercent > 100) {
                throw new IllegalArgumentException("probabilityPercent must be 0..100");
            }
            if (stickyTurns < 0 || cooldownTurns < 0 || delayTurns < 0 || groupWeight < 0) {
                throw new IllegalArgumentException("negative activation state value");
            }
            if (group.length() > MAX_GROUP_LENGTH) {
                throw new IllegalArgumentException("group exceeds bound");
            }
        }
    }

    public record RecursionOptions(
            boolean recursive, boolean preventRecursion, boolean excludeRecursion, boolean delayUntilRecursion) {}

    public LorebookEntry {
        Objects.requireNonNull(id, "id");
        if (id.isBlank() || id.length() > MAX_ID_LENGTH) {
            throw new IllegalArgumentException("Invalid lorebook entry id");
        }
        if (sourceOrder < 0) {
            throw new IllegalArgumentException("sourceOrder must be >= 0");
        }
        primaryKeys = validateKeywords(primaryKeys, "primaryKeys");
        secondaryKeys = validateKeywords(secondaryKeys, "secondaryKeys");
        Objects.requireNonNull(content, "content");
        if (content.length() > LorebookLimits.MAX_ENTRY_CONTENT_LENGTH) {
            throw new IllegalArgumentException("Lorebook entry content exceeds bound");
        }
        Objects.requireNonNull(secondaryKeyLogic, "secondaryKeyLogic");
        Objects.requireNonNull(matchOptions, "matchOptions");
        Objects.requireNonNull(insertion, "insertion");
        Objects.requireNonNull(activationState, "activationState");
        Objects.requireNonNull(recursionOptions, "recursionOptions");
    }

    /**
     * Resolves prompt placement for {@code profile}. Returns empty for unsupported placements
     * (author's notes, outlets, unknown roles) and for regex entries (intentionally skipped).
     */
    public Optional<PromptLoreEntry.Placement> placementFor(CompatibilityProfile profile) {
        Objects.requireNonNull(profile, "profile");
        if (matchOptions.regex()) {
            return Optional.empty();
        }
        int atDepthPosition = profile == CompatibilityProfile.MARINARA ? 2 : 4;
        int pos = insertion.sourcePosition();
        if (pos == 0) {
            return Optional.of(PromptLoreEntry.Placement.BEFORE_CHARACTER);
        }
        if (pos == 1) {
            return Optional.of(PromptLoreEntry.Placement.AFTER_CHARACTER);
        }
        if (pos == atDepthPosition && insertion.role() != SourceRole.UNKNOWN) {
            return Optional.of(PromptLoreEntry.Placement.AT_DEPTH);
        }
        return Optional.empty();
    }

    /** Converts this entry to a {@link PromptLoreEntry}, clamping {@code AT_DEPTH} to {@link PromptLoreEntry#MAX_DEPTH}. */
    public Optional<PromptLoreEntry> toPromptLoreEntry(CompatibilityProfile profile) {
        return placementFor(profile).map(placement -> switch (placement) {
            case BEFORE_CHARACTER -> PromptLoreEntry.beforeCharacter(content);
            case AFTER_CHARACTER -> PromptLoreEntry.afterCharacter(content);
            case AT_DEPTH -> PromptLoreEntry.atDepth(
                    Math.min(insertion.depth(), PromptLoreEntry.MAX_DEPTH),
                    insertion.role().toPromptRole(),
                    content);
        });
    }

    @Override
    public String toString() {
        return "LorebookEntry[id=" + id
                + ", order=" + order
                + ", enabled=" + enabled
                + ", constant=" + constant
                + ", primaryKeys=" + primaryKeys.size()
                + ", secondaryKeys=" + secondaryKeys.size()
                + ", content=<redacted length=" + content.length() + ">]";
    }

    private static List<String> validateKeywords(List<String> keywords, String field) {
        Objects.requireNonNull(keywords, field);
        if (keywords.size() > LorebookLimits.MAX_KEYWORDS_PER_ENTRY) {
            throw new IllegalArgumentException(field + " exceeds max keyword count");
        }
        for (String keyword : keywords) {
            if (keyword == null || keyword.isBlank() || keyword.length() > LorebookLimits.MAX_KEYWORD_LENGTH) {
                throw new IllegalArgumentException(field + " contains invalid keyword");
            }
        }
        return List.copyOf(keywords);
    }
}
