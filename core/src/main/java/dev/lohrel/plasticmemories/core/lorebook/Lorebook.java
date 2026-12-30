package dev.lohrel.plasticmemories.core.lorebook;

import java.util.List;
import java.util.Objects;

/** Immutable, bounded lorebook containing entries plus book-level scanning and recursion settings. */
public record Lorebook(
        LorebookSourceFormat format,
        CompatibilityProfile profile,
        int sourceVersion,
        int defaultScanDepth,
        boolean recursiveScanning,
        int maxRecursionSteps,
        List<LorebookEntry> entries) {

    public Lorebook {
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(profile, "profile");
        if (sourceVersion < 0) {
            throw new IllegalArgumentException("sourceVersion must be >= 0");
        }
        if (defaultScanDepth < 0 || defaultScanDepth > LorebookLimits.MAX_SCAN_DEPTH) {
            throw new IllegalArgumentException("defaultScanDepth out of bounds");
        }
        if (maxRecursionSteps < 0 || maxRecursionSteps > LorebookLimits.MAX_RECURSION_SWEEPS) {
            throw new IllegalArgumentException("maxRecursionSteps out of bounds");
        }
        Objects.requireNonNull(entries, "entries");
        if (entries.size() > LorebookLimits.MAX_ENTRIES_PER_LOREBOOK) {
            throw new IllegalArgumentException("entries exceeds MAX_ENTRIES_PER_LOREBOOK");
        }
        entries = List.copyOf(entries);
    }

    @Override
    public String toString() {
        return "Lorebook[format=" + format
                + ", profile=" + profile
                + ", entries=" + entries.size()
                + ", recursive=" + recursiveScanning + "]";
    }
}
