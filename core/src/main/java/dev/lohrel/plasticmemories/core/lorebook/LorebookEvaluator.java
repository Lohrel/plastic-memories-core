package dev.lohrel.plasticmemories.core.lorebook;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

/**
 * Stateful per-conversation lorebook evaluator: delay, probability, sticky/cooldown timers,
 * weighted inclusion groups, and bounded recursive scanning (hard-capped at
 * {@link LorebookLimits#MAX_RECURSION_SWEEPS}).
 */
public final class LorebookEvaluator {
    private final RandomGenerator random;
    private final Map<RuntimeEntryKey, TimedEffect> timedEffects = new HashMap<>();
    private final Map<Lorebook, Integer> bookHashes = new IdentityHashMap<>();
    private int lastMessageCount = -1;

    public LorebookEvaluator(RandomGenerator random) {
        this.random = Objects.requireNonNull(random, "random");
    }

    public static List<LorebookEntry> evaluate(Lorebook book, List<String> scanWindow) {
        return new LorebookEvaluator(ThreadLocalRandom.current()).evaluate(book, scanWindow, 1);
    }

    public static List<LorebookEntry> evaluate(Lorebook book, List<String> scanWindow, RandomGenerator random) {
        return new LorebookEvaluator(random).evaluate(book, scanWindow, 1);
    }

    public List<LorebookEntry> evaluate(Lorebook book, List<String> scanWindow, int privateMessageCount) {
        List<LorebookEntry> selected = select(book, scanWindow, privateMessageCount);
        recordActivations(book, selected, privateMessageCount);
        return selected;
    }

    /**
     * Selects matching entries without starting timers; call {@link #recordActivations} with only
     * the entries that survived the prompt budget so cut entries never enter cooldown.
     */
    public List<LorebookEntry> select(Lorebook book, List<String> scanWindow, int privateMessageCount) {
        Objects.requireNonNull(book, "book");
        bookHashes.clear();
        int messageCount = Math.max(0, privateMessageCount);
        if (messageCount < lastMessageCount) {
            timedEffects.clear();
        }
        lastMessageCount = messageCount;

        LinkedHashSet<LorebookEntry> directCandidates = activeStickyEntries(book, messageCount);
        for (LorebookEntry entry : LorebookMatcher.match(book, scanWindow)) {
            if (!entry.recursionOptions().delayUntilRecursion()) {
                directCandidates.add(entry);
            }
        }
        Set<String> claimedGroups = new HashSet<>();
        List<LorebookEntry> direct = activate(book, List.copyOf(directCandidates), messageCount, claimedGroups);
        recordClaimedGroups(direct, claimedGroups);
        if (!book.recursiveScanning()) {
            return order(direct);
        }

        Set<LorebookEntry> selected = new LinkedHashSet<>(direct);
        List<String> recursiveWindow = recursionContent(direct);
        int maxSweeps = book.maxRecursionSteps() == 0
                ? LorebookLimits.MAX_RECURSION_SWEEPS
                : Math.min(LorebookLimits.MAX_RECURSION_SWEEPS, book.maxRecursionSteps() - 1);
        int remainingSweeps = Math.min(book.entries().size(), Math.max(0, maxSweeps));

        while (!recursiveWindow.isEmpty() && remainingSweeps-- > 0) {
            List<LorebookEntry> candidates = LorebookMatcher.matchAll(book, recursiveWindow).stream()
                    .filter(entry -> !entry.recursionOptions().excludeRecursion())
                    .filter(entry -> !selected.contains(entry))
                    .toList();
            List<LorebookEntry> recursivelyMatched = activate(book, candidates, messageCount, claimedGroups);
            if (recursivelyMatched.isEmpty()) {
                break;
            }
            recordClaimedGroups(recursivelyMatched, claimedGroups);
            selected.addAll(recursivelyMatched);
            recursiveWindow = recursionContent(recursivelyMatched);
        }
        return order(selected);
    }

    /** Starts sticky/cooldown timers for entries that reached the prompt; active sticky entries keep theirs. */
    public void recordActivations(Lorebook book, List<LorebookEntry> sent, int privateMessageCount) {
        Objects.requireNonNull(book, "book");
        Objects.requireNonNull(sent, "sent");
        bookHashes.clear();
        int messageCount = Math.max(0, privateMessageCount);
        for (LorebookEntry entry : sent) {
            if (!timing(book, entry, messageCount).sticky()) {
                recordActivation(book, entry, messageCount);
            }
        }
    }

    private LinkedHashSet<LorebookEntry> activeStickyEntries(Lorebook book, int messageCount) {
        LinkedHashSet<LorebookEntry> sticky = new LinkedHashSet<>();
        for (LorebookEntry entry : book.entries()) {
            if (entry.enabled() && !entry.matchOptions().regex() && timing(book, entry, messageCount).sticky()) {
                sticky.add(entry);
            }
        }
        return sticky;
    }

    private List<LorebookEntry> activate(
            Lorebook book, List<LorebookEntry> candidates, int messageCount, Set<String> claimedGroups) {
        ArrayList<LorebookEntry> eligible = new ArrayList<>();
        for (LorebookEntry entry : candidates) {
            String group = entry.activationState().group().trim();
            if (!group.isEmpty() && claimedGroups.contains(group)) {
                continue;
            }
            Timing timing = timing(book, entry, messageCount);
            if (timing.cooldown()) {
                continue;
            }
            if (timing.sticky()) {
                eligible.add(entry);
                continue;
            }
            if (messageCount < entry.activationState().delayTurns()) {
                continue;
            }
            if (passesProbability(entry.activationState().probabilityPercent())) {
                eligible.add(entry);
            }
        }
        return selectGroupWinners(book, eligible, messageCount);
    }

    private static void recordClaimedGroups(List<LorebookEntry> entries, Set<String> claimedGroups) {
        for (LorebookEntry entry : entries) {
            String group = entry.activationState().group().trim();
            if (!group.isEmpty()) {
                claimedGroups.add(group);
            }
        }
    }

    private List<LorebookEntry> selectGroupWinners(Lorebook book, List<LorebookEntry> eligible, int messageCount) {
        Map<String, List<LorebookEntry>> groups = new LinkedHashMap<>();
        for (LorebookEntry entry : eligible) {
            String group = entry.activationState().group().trim();
            if (!group.isEmpty()) {
                groups.computeIfAbsent(group, ignored -> new ArrayList<>()).add(entry);
            }
        }
        if (groups.isEmpty()) {
            return List.copyOf(eligible);
        }
        Set<LorebookEntry> winners = new HashSet<>();
        for (List<LorebookEntry> group : groups.values()) {
            winners.add(selectWeighted(book, group, messageCount));
        }
        return eligible.stream()
                .filter(entry -> entry.activationState().group().isBlank() || winners.contains(entry))
                .toList();
    }

    private LorebookEntry selectWeighted(Lorebook book, List<LorebookEntry> candidates, int messageCount) {
        for (LorebookEntry candidate : candidates) {
            if (timing(book, candidate, messageCount).sticky()) {
                return candidate;
            }
        }
        long totalWeight = candidates.stream().mapToLong(entry -> entry.activationState().groupWeight()).sum();
        if (totalWeight <= 0) {
            return candidates.getFirst();
        }
        long roll = random.nextLong(totalWeight);
        long cumulativeWeight = 0;
        for (LorebookEntry candidate : candidates) {
            cumulativeWeight += candidate.activationState().groupWeight();
            if (roll < cumulativeWeight) {
                return candidate;
            }
        }
        return candidates.getLast();
    }

    private boolean passesProbability(int probabilityPercent) {
        return probabilityPercent >= 100 || (probabilityPercent > 0 && random.nextInt(100) < probabilityPercent);
    }

    private Timing timing(Lorebook book, LorebookEntry entry, int messageCount) {
        RuntimeEntryKey key = key(book, entry);
        TimedEffect effect = timedEffects.get(key);
        if (effect == null) {
            return Timing.NONE;
        }
        if (effect.stickyUntilMessage() >= messageCount) {
            return Timing.STICKY;
        }
        long cooldownUntil = effect.cooldownUntilMessage();
        if (cooldownUntil < 0 && entry.activationState().cooldownTurns() > 0) {
            cooldownUntil = saturatingAdd(effect.stickyUntilMessage(), entry.activationState().cooldownTurns());
            effect = new TimedEffect(-1L, cooldownUntil);
            timedEffects.put(key, effect);
        }
        if (cooldownUntil >= messageCount) {
            return Timing.COOLDOWN;
        }
        timedEffects.remove(key);
        return Timing.NONE;
    }

    private void recordActivation(Lorebook book, LorebookEntry entry, int messageCount) {
        LorebookEntry.ActivationState activation = entry.activationState();
        if (activation.stickyTurns() > 0) {
            timedEffects.put(key(book, entry), new TimedEffect(saturatingAdd(messageCount, activation.stickyTurns()), -1L));
        } else if (activation.cooldownTurns() > 0) {
            timedEffects.put(
                    key(book, entry), new TimedEffect(-1L, saturatingAdd(messageCount, activation.cooldownTurns())));
        }
    }

    private static long saturatingAdd(long a, long b) {
        long sum = a + b;
        return sum < a ? Long.MAX_VALUE : sum;
    }

    private static List<LorebookEntry> order(Iterable<LorebookEntry> entries) {
        ArrayList<LorebookEntry> ordered = new ArrayList<>();
        entries.forEach(ordered::add);
        ordered.sort(Comparator.comparingInt(LorebookEntry::order)
                .reversed()
                .thenComparingInt(LorebookEntry::sourceOrder));
        return List.copyOf(ordered);
    }

    private static List<String> recursionContent(List<LorebookEntry> entries) {
        ArrayList<String> content = new ArrayList<>();
        for (LorebookEntry entry : entries) {
            if (entry.recursionOptions().recursive() && !entry.recursionOptions().preventRecursion()) {
                content.add(entry.content());
            }
        }
        return List.copyOf(content);
    }

    private RuntimeEntryKey key(Lorebook book, LorebookEntry entry) {
        return new RuntimeEntryKey(bookHashes.computeIfAbsent(book, Lorebook::hashCode), entry.id());
    }

    private record RuntimeEntryKey(int bookHash, String entryId) {}

    private record TimedEffect(long stickyUntilMessage, long cooldownUntilMessage) {}

    private enum Timing {
        NONE,
        STICKY,
        COOLDOWN;

        boolean sticky() {
            return this == STICKY;
        }

        boolean cooldown() {
            return this == COOLDOWN;
        }
    }
}
