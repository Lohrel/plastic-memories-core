package dev.lohrel.plasticmemories.core.lorebook;

import dev.lohrel.plasticmemories.core.memory.ConversationMemory;
import dev.lohrel.plasticmemories.core.provider.PromptLoreEntry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Evaluates active lorebooks in priority order, enforces the prompt entry/character budget, starts
 * timers only for entries that survive the budget, and outputs {@link PromptLoreEntry} directly.
 */
public final class LorebookContextResolver {
    private LorebookContextResolver() {}

    public static List<PromptLoreEntry> resolve(List<Lorebook> lorebooks, List<String> scanWindow) {
        return resolve(lorebooks, scanWindow, new LorebookEvaluator(ThreadLocalRandom.current()), 1);
    }

    public static List<PromptLoreEntry> resolve(
            List<Lorebook> lorebooks,
            ConversationMemory memory,
            String currentMessage,
            LorebookEvaluator evaluator,
            int privateMessageCount) {
        Objects.requireNonNull(currentMessage, "currentMessage");
        ArrayList<String> scanWindow = new ArrayList<>();
        if (memory != null) {
            for (var turn : memory.turns()) {
                scanWindow.add(turn.playerMessage());
                scanWindow.add(turn.npcReply());
            }
        }
        scanWindow.add(currentMessage);
        return resolve(lorebooks, List.copyOf(scanWindow), evaluator, privateMessageCount);
    }

    public static List<PromptLoreEntry> resolve(
            List<Lorebook> lorebooks,
            List<String> scanWindow,
            LorebookEvaluator evaluator,
            int privateMessageCount) {
        Objects.requireNonNull(lorebooks, "lorebooks");
        Objects.requireNonNull(evaluator, "evaluator");

        ArrayList<Candidate> candidates = new ArrayList<>();
        for (Lorebook book : lorebooks) {
            if (book == null) {
                continue;
            }
            Lorebook usable = withoutSkippedEntries(book);
            for (LorebookEntry entry : evaluator.select(usable, scanWindow, privateMessageCount)) {
                entry.toPromptLoreEntry(usable.profile())
                        .ifPresent(promptEntry -> candidates.add(new Candidate(usable, entry, promptEntry)));
            }
        }

        // Global priority order across all active books; stable sort preserves card -> NPC -> global ties.
        candidates.sort(Comparator.comparingInt((Candidate c) -> c.entry().order()).reversed());

        ArrayList<PromptLoreEntry> sent = new ArrayList<>();
        Map<Lorebook, List<LorebookEntry>> sentByBook = new IdentityHashMap<>();
        int characters = 0;
        for (Candidate candidate : candidates) {
            int length = candidate.entry().content().length();
            if (sent.size() >= LorebookLimits.MAX_PROMPT_LORE_ENTRIES
                    || characters + length > LorebookLimits.MAX_PROMPT_LORE_CHARACTERS) {
                continue;
            }
            sent.add(candidate.promptEntry());
            sentByBook.computeIfAbsent(candidate.book(), ignored -> new ArrayList<>()).add(candidate.entry());
            characters += length;
        }

        // Start sticky/cooldown timers only for entries that actually entered the prompt.
        sentByBook.forEach((book, entries) -> evaluator.recordActivations(book, entries, privateMessageCount));
        return List.copyOf(sent);
    }

    /** Strips unsupported placements/regex entries before evaluation so they cannot win groups or recurse. */
    private static Lorebook withoutSkippedEntries(Lorebook book) {
        List<LorebookEntry> usable = book.entries().stream()
                .filter(entry -> entry.placementFor(book.profile()).isPresent())
                .toList();
        if (usable.size() == book.entries().size()) {
            return book;
        }
        return new Lorebook(
                book.format(),
                book.profile(),
                book.sourceVersion(),
                book.defaultScanDepth(),
                book.recursiveScanning(),
                book.maxRecursionSteps(),
                usable);
    }

    private record Candidate(Lorebook book, LorebookEntry entry, PromptLoreEntry promptEntry) {}
}
