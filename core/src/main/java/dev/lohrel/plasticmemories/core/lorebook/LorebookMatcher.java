package dev.lohrel.plasticmemories.core.lorebook;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure O(N) keyword matcher for lorebooks: primary keys, selective secondary logic, case sensitivity,
 * and regex-free whole-word boundaries. Entries marked {@code regex == true} are intentionally skipped.
 */
public final class LorebookMatcher {
    private LorebookMatcher() {}

    public static List<LorebookEntry> match(Lorebook book, List<String> scanWindow) {
        return matchInternal(book, scanWindow, true);
    }

    /** Matches against every text in {@code texts} without chat-turn {@code scanDepth} slicing (used for recursion). */
    static List<LorebookEntry> matchAll(Lorebook book, List<String> texts) {
        return matchInternal(book, texts, false);
    }

    private static List<LorebookEntry> matchInternal(Lorebook book, List<String> scanWindow, boolean applyScanDepth) {
        if (book == null || book.entries().isEmpty()) {
            return List.of();
        }
        List<String> window = scanWindow == null ? List.of() : scanWindow;
        // Precompute lowercased haystacks once per match call to avoid O(entries * keys * messages) allocations.
        List<String> lowerWindow = new ArrayList<>(window.size());
        for (String text : window) {
            lowerWindow.add(text == null ? null : text.toLowerCase(Locale.ROOT));
        }

        ArrayList<LorebookEntry> matched = new ArrayList<>();
        Set<String> matchedIds = new HashSet<>();
        for (LorebookEntry entry : book.entries()) {
            if (!entry.enabled() || entry.matchOptions().regex()) {
                continue;
            }
            if (!entry.constant()) {
                if (!matchesPrimary(entry, window, lowerWindow, book.defaultScanDepth(), applyScanDepth)) {
                    continue;
                }
                if (entry.selective()
                        && !entry.secondaryKeys().isEmpty()
                        && !matchesSecondary(entry, window, lowerWindow, book.defaultScanDepth(), applyScanDepth)) {
                    continue;
                }
            }
            if (matchedIds.add(entry.id())) {
                matched.add(entry);
            }
        }
        matched.sort(Comparator.comparingInt(LorebookEntry::order)
                .reversed()
                .thenComparingInt(LorebookEntry::sourceOrder));
        return List.copyOf(matched);
    }

    private static boolean matchesPrimary(
            LorebookEntry entry,
            List<String> window,
            List<String> lowerWindow,
            int bookScanDepth,
            boolean applyScanDepth) {
        boolean caseSensitive = entry.matchOptions().caseSensitive();
        List<String> scanned = slice(entry, caseSensitive ? window : lowerWindow, bookScanDepth, applyScanDepth);
        return matchesAny(scanned, entry.primaryKeys(), caseSensitive, entry.matchOptions().wholeWord());
    }

    private static boolean matchesSecondary(
            LorebookEntry entry,
            List<String> window,
            List<String> lowerWindow,
            int bookScanDepth,
            boolean applyScanDepth) {
        boolean caseSensitive = entry.matchOptions().caseSensitive();
        List<String> scanned = slice(entry, caseSensitive ? window : lowerWindow, bookScanDepth, applyScanDepth);
        int matched = 0;
        for (String keyword : entry.secondaryKeys()) {
            if (matchesAny(scanned, List.of(keyword), caseSensitive, entry.matchOptions().wholeWord())) {
                matched++;
            }
        }
        return switch (entry.secondaryKeyLogic()) {
            case AND_ANY -> matched > 0;
            case NOT_ALL -> matched < entry.secondaryKeys().size();
            case NOT_ANY -> matched == 0;
            case AND_ALL -> matched == entry.secondaryKeys().size();
        };
    }

    private static List<String> slice(
            LorebookEntry entry, List<String> source, int bookScanDepth, boolean applyScanDepth) {
        if (source.isEmpty()) {
            return List.of();
        }
        if (!applyScanDepth) {
            return source;
        }
        int effectiveScanDepth = Math.min(bookScanDepth, entry.matchOptions().scanDepth());
        if (effectiveScanDepth <= 0) {
            return List.of();
        }
        return source.subList(Math.max(0, source.size() - effectiveScanDepth), source.size());
    }

    private static boolean matchesAny(
            List<String> preparedHaystacks, List<String> keywords, boolean caseSensitive, boolean wholeWord) {
        for (String keyword : keywords) {
            String needle = caseSensitive ? keyword : keyword.toLowerCase(Locale.ROOT);
            boolean useWholeWord = wholeWord && !hasInternalWhitespace(needle);
            for (String haystack : preparedHaystacks) {
                if (haystack != null && containsPrepared(haystack, needle, useWholeWord)) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean contains(String text, String keyword, boolean caseSensitive, boolean wholeWord) {
        String haystack = caseSensitive ? text : text.toLowerCase(Locale.ROOT);
        String needle = caseSensitive ? keyword : keyword.toLowerCase(Locale.ROOT);
        return containsPrepared(haystack, needle, wholeWord && !hasInternalWhitespace(needle));
    }

    private static boolean containsPrepared(String haystack, String needle, boolean useWholeWord) {
        if (!useWholeWord) {
            return haystack.contains(needle);
        }
        int position = haystack.indexOf(needle);
        while (position >= 0) {
            int after = position + needle.length();
            boolean hasLeftBoundary = position == 0 || !isWordCharacter(haystack.charAt(position - 1));
            boolean hasRightBoundary = after == haystack.length() || !isWordCharacter(haystack.charAt(after));
            if (hasLeftBoundary && hasRightBoundary) {
                return true;
            }
            position = haystack.indexOf(needle, position + 1);
        }
        return false;
    }

    /** O(N) check matching SillyTavern's rule that multi-word phrases use plain substring match. */
    private static boolean hasInternalWhitespace(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && Character.isWhitespace(value.charAt(start))) {
            start++;
        }
        while (end > start && Character.isWhitespace(value.charAt(end - 1))) {
            end--;
        }
        for (int i = start; i < end; i++) {
            if (Character.isWhitespace(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isWordCharacter(char value) {
        return Character.isLetterOrDigit(value) || value == '_';
    }
}
