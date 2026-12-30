package dev.lohrel.plasticmemories.core.lorebook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.lohrel.plasticmemories.core.provider.PromptLoreEntry;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

final class LorebookMatcherAndEvaluatorTest {

    @Test
    void matchesPrimarySecondaryLogicCaseWholeWordAndMultiWordPhrases() {
        LorebookEntry andAny = entry("and-any", List.of("sword"), List.of("fire", "ice"), true,
                LorebookEntry.SecondaryKeyLogic.AND_ANY, false, true, false, 3, 100);
        LorebookEntry andAll = entry("and-all", List.of("sword"), List.of("fire", "ice"), true,
                LorebookEntry.SecondaryKeyLogic.AND_ALL, false, true, false, 3, 90);
        LorebookEntry notAny = entry("not-any", List.of("sword"), List.of("rust"), true,
                LorebookEntry.SecondaryKeyLogic.NOT_ANY, false, true, false, 3, 80);
        LorebookEntry notAll = entry("not-all", List.of("sword"), List.of("fire", "ice"), true,
                LorebookEntry.SecondaryKeyLogic.NOT_ALL, false, true, false, 3, 70);
        LorebookEntry caseSensitive = entry("case", List.of("Excalibur"), List.of(), false,
                LorebookEntry.SecondaryKeyLogic.AND_ANY, true, true, false, 3, 60);
        LorebookEntry multiWord = entry("phrase", List.of("silver blade"), List.of(), false,
                LorebookEntry.SecondaryKeyLogic.AND_ANY, false, true, false, 3, 50);
        LorebookEntry regexSkipped = entry("regex", List.of("sword"), List.of(), false,
                LorebookEntry.SecondaryKeyLogic.AND_ANY, false, false, true, 3, 40);

        Lorebook book = new Lorebook(
                LorebookSourceFormat.CLASSIC_WORLD_INFO,
                CompatibilityProfile.SILLY_TAVERN,
                0,
                3,
                false,
                0,
                List.of(andAny, andAll, notAny, notAll, caseSensitive, multiWord, regexSkipped));

        // "swordsman" must not match whole-word "sword"; "silver blades" matches multi-word phrase substring.
        List<LorebookEntry> wholeWordMiss = LorebookMatcher.match(book, List.of("The swordsman carried silver blades."));
        assertEquals(List.of("phrase"), ids(wholeWordMiss));

        // "sword" + "fire" matches and-any, not-any (no rust), not-all (missing ice), misses and-all and case-sensitive "Excalibur".
        List<LorebookEntry> matched = LorebookMatcher.match(book, List.of("A sword forged in fire, not excalibur."));
        assertEquals(List.of("and-any", "not-any", "not-all"), ids(matched));

        // Exact case "Excalibur" + both fire & ice matches and-any, and-all, not-any, case; excludes not-all.
        List<LorebookEntry> allKeys = LorebookMatcher.match(book, List.of("Excalibur is a sword of fire and ice."));
        assertEquals(List.of("and-any", "and-all", "not-any", "case"), ids(allKeys));
    }

    @Test
    void enforcesDelayProbabilityStickyCooldownAndResetOnMessageCountDrop() {
        LorebookEntry delayed = timedEntry("delayed", 0, List.of("bell"), 100, 0, 0, 3, "", 1);
        LorebookEntry stickyCool = timedEntry("sticky-cool", 1, List.of("bell"), 100, 2, 2, 0, "", 1);
        LorebookEntry halfChance = timedEntry("chance", 2, List.of("bell"), 50, 0, 0, 0, "", 1);

        Lorebook book = new Lorebook(
                LorebookSourceFormat.CLASSIC_WORLD_INFO,
                CompatibilityProfile.SILLY_TAVERN,
                0,
                3,
                false,
                0,
                List.of(delayed, stickyCool, halfChance));

        // Deterministic generator returning 25 (passes 50% probability).
        LorebookEvaluator evaluator = new LorebookEvaluator(fixedIntRandom(25));

        // Turn 1: delayed blocked (1 < 3); stickyCool & chance fire. Sticky lasts through turn 3 (1 + 2).
        assertEquals(List.of("sticky-cool", "chance"), ids(evaluator.evaluate(book, List.of("bell"), 1)));

        // Turn 2: no keyword in message, yet sticky-cool stays active!
        assertEquals(List.of("sticky-cool"), ids(evaluator.evaluate(book, List.of("quiet"), 2)));

        // Turn 3: sticky-cool still sticky; delayed now eligible (3 >= 3) on keyword.
        assertEquals(List.of("delayed", "sticky-cool", "chance"), ids(evaluator.evaluate(book, List.of("bell"), 3)));

        // Turn 4: sticky expired at 3 -> enters cooldown for 2 turns (through 3 + 2 = 5).
        assertEquals(List.of("delayed", "chance"), ids(evaluator.evaluate(book, List.of("bell"), 4)));
        assertEquals(List.of("delayed", "chance"), ids(evaluator.evaluate(book, List.of("bell"), 5)));

        // Turn 6: cooldown expired -> sticky-cool can fire again.
        assertEquals(List.of("delayed", "sticky-cool", "chance"), ids(evaluator.evaluate(book, List.of("bell"), 6)));

        // Conversation reset (message count drops from 6 back to 1) clears all timers.
        assertEquals(List.of("sticky-cool", "chance"), ids(evaluator.evaluate(book, List.of("bell"), 1)));
    }

    @Test
    void selectsWeightedInclusionGroupWinnerAndKeepsStickyGroupMember() {
        LorebookEntry heavy = timedEntry("heavy", 0, List.of("weather"), 100, 1, 0, 0, "sky", 80);
        LorebookEntry light = timedEntry("light", 1, List.of("weather"), 100, 0, 0, 0, "sky", 20);
        Lorebook book = new Lorebook(
                LorebookSourceFormat.CLASSIC_WORLD_INFO,
                CompatibilityProfile.SILLY_TAVERN,
                0,
                3,
                false,
                0,
                List.of(heavy, light));

        // Roll 10 < 80 picks "heavy" (which is sticky for 1 turn).
        LorebookEvaluator evaluator = new LorebookEvaluator(fixedIntRandom(10));
        assertEquals(List.of("heavy"), ids(evaluator.evaluate(book, List.of("weather"), 1)));

        // Even with a fresh evaluator rolling 90 (>= 80), "light" wins when nothing is sticky.
        LorebookEvaluator lightEvaluator = new LorebookEvaluator(fixedIntRandom(90));
        assertEquals(List.of("light"), ids(lightEvaluator.evaluate(book, List.of("weather"), 1)));
    }

    @Test
    void hardCapsRecursiveSweepsAtMaxRecursionSweepsEvenWhenMaxStepsIsZero() {
        int chainLength = LorebookLimits.MAX_RECURSION_SWEEPS + 20;
        ArrayList<LorebookEntry> entries = new ArrayList<>();
        for (int i = 0; i < chainLength; i++) {
            String key = "token_" + i;
            String next = "Mentions token_" + (i + 1) + ".";
            entries.add(new LorebookEntry(
                    "e" + i,
                    i,
                    List.of(key),
                    List.of(),
                    next,
                    100,
                    true,
                    false,
                    false,
                    LorebookEntry.SecondaryKeyLogic.AND_ANY,
                    new LorebookEntry.MatchOptions(false, true, false, 3),
                    new LorebookEntry.Insertion(0, 0, LorebookEntry.SourceRole.SYSTEM, ""),
                    new LorebookEntry.ActivationState(100, 0, 0, 0, "", 1),
                    new LorebookEntry.RecursionOptions(true, false, false, false)));
        }
        Lorebook book = new Lorebook(
                LorebookSourceFormat.CLASSIC_WORLD_INFO,
                CompatibilityProfile.SILLY_TAVERN,
                0,
                3,
                true,
                0,
                entries);

        List<LorebookEntry> selected = new LorebookEvaluator(new Random(7))
                .evaluate(book, List.of("token_0"), 1);
        // 1 direct match + MAX_RECURSION_SWEEPS recursive sweeps.
        assertEquals(1 + LorebookLimits.MAX_RECURSION_SWEEPS, selected.size());
    }

    @Test
    void mapsMarinaraVsSillyTavernAtDepthAndClampsHighDepthToPromptLimit() {
        LorebookEntry marinaraDepth = new LorebookEntry(
                "m1",
                0,
                List.of("tower"),
                List.of(),
                "The tower leans north.",
                100,
                true,
                false,
                false,
                LorebookEntry.SecondaryKeyLogic.AND_ANY,
                new LorebookEntry.MatchOptions(false, false, false, 3),
                new LorebookEntry.Insertion(2, 200, LorebookEntry.SourceRole.USER, ""),
                new LorebookEntry.ActivationState(100, 0, 0, 0, "", 1),
                new LorebookEntry.RecursionOptions(false, false, false, false));

        assertTrue(marinaraDepth.placementFor(CompatibilityProfile.SILLY_TAVERN).isEmpty());
        PromptLoreEntry marinaraPrompt = marinaraDepth.toPromptLoreEntry(CompatibilityProfile.MARINARA).orElseThrow();
        assertEquals(PromptLoreEntry.Placement.AT_DEPTH, marinaraPrompt.placement());
        assertEquals(PromptLoreEntry.MAX_DEPTH, marinaraPrompt.depth());
        assertEquals(PromptLoreEntry.Role.USER, marinaraPrompt.role());

        LorebookEntry stDepth = new LorebookEntry(
                "s1",
                0,
                List.of("tower"),
                List.of(),
                "ST depth lore.",
                100,
                true,
                false,
                false,
                LorebookEntry.SecondaryKeyLogic.AND_ANY,
                new LorebookEntry.MatchOptions(false, false, false, 3),
                new LorebookEntry.Insertion(4, 200, LorebookEntry.SourceRole.SYSTEM, ""),
                new LorebookEntry.ActivationState(100, 0, 0, 0, "", 1),
                new LorebookEntry.RecursionOptions(false, false, false, false));
        assertTrue(stDepth.placementFor(CompatibilityProfile.MARINARA).isEmpty());
        PromptLoreEntry stPrompt = stDepth.toPromptLoreEntry(CompatibilityProfile.SILLY_TAVERN).orElseThrow();
        assertEquals(PromptLoreEntry.MAX_DEPTH, stPrompt.depth());
        assertFalse(stPrompt.toString().contains("ST depth lore."));
    }

    @Test
    void respectsBookScanDepthAbove3AndFullRecursiveWindowAndConstantEntries() {
        // Book scan_depth=6 must match keyword 5 messages back; constant entry ignores selective keys.
        LorebookEntry deepEntry = entry("deep", List.of("relic"), List.of(), false,
                LorebookEntry.SecondaryKeyLogic.AND_ANY, false, true, false, 6, 100);
        LorebookEntry constantEntry = new LorebookEntry(
                "const",
                1,
                List.of(),
                List.of("never-present"),
                "Always active.",
                90,
                true,
                true,
                true,
                LorebookEntry.SecondaryKeyLogic.AND_ANY,
                new LorebookEntry.MatchOptions(false, false, false, 6),
                new LorebookEntry.Insertion(0, 0, LorebookEntry.SourceRole.SYSTEM, ""),
                new LorebookEntry.ActivationState(100, 0, 0, 0, "", 1),
                new LorebookEntry.RecursionOptions(true, false, false, false));
        Lorebook deepBook = new Lorebook(
                LorebookSourceFormat.CLASSIC_WORLD_INFO,
                CompatibilityProfile.SILLY_TAVERN,
                0,
                6,
                false,
                0,
                List.of(deepEntry, constantEntry));
        List<String> sixMessages = List.of("old relic", "m2", "m3", "m4", "m5", "m6");
        assertEquals(List.of("deep", "const"), ids(LorebookMatcher.match(deepBook, sixMessages)));

        // Recursive sweep scans ALL directly activated entries even when count (5) > defaultScanDepth (2).
        ArrayList<LorebookEntry> entries = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            entries.add(new LorebookEntry(
                    "d" + i,
                    i,
                    List.of("trigger"),
                    List.of(),
                    i == 0 ? "Mentions hidden_chain_key." : "Filler " + i,
                    100 - i,
                    true,
                    false,
                    false,
                    LorebookEntry.SecondaryKeyLogic.AND_ANY,
                    new LorebookEntry.MatchOptions(false, false, false, 2),
                    new LorebookEntry.Insertion(0, 0, LorebookEntry.SourceRole.SYSTEM, ""),
                    new LorebookEntry.ActivationState(100, 0, 0, 0, "", 1),
                    new LorebookEntry.RecursionOptions(true, false, false, false)));
        }
        entries.add(new LorebookEntry(
                "chained",
                5,
                List.of("hidden_chain_key"),
                List.of(),
                "Chained lore.",
                50,
                true,
                false,
                false,
                LorebookEntry.SecondaryKeyLogic.AND_ANY,
                new LorebookEntry.MatchOptions(false, false, false, 2),
                new LorebookEntry.Insertion(0, 0, LorebookEntry.SourceRole.SYSTEM, ""),
                new LorebookEntry.ActivationState(100, 0, 0, 0, "", 1),
                new LorebookEntry.RecursionOptions(true, false, false, false)));
        Lorebook recursiveBook = new Lorebook(
                LorebookSourceFormat.CLASSIC_WORLD_INFO,
                CompatibilityProfile.SILLY_TAVERN,
                0,
                2,
                true,
                0,
                entries);
        List<LorebookEntry> result = new LorebookEvaluator(new Random(1))
                .evaluate(recursiveBook, List.of("trigger"), 1);
        assertTrue(ids(result).contains("chained"));
    }

    @Test
    void enforcesSingleInclusionGroupWinnerAcrossRecursiveSweepsAndHandlesMaxIntWeightsAndTimers() {
        LorebookEntry directWinner = new LorebookEntry(
                "direct",
                0,
                List.of("start"),
                List.of(),
                "Mentions rival_key.",
                100,
                true,
                false,
                false,
                LorebookEntry.SecondaryKeyLogic.AND_ANY,
                new LorebookEntry.MatchOptions(false, false, false, 3),
                new LorebookEntry.Insertion(0, 0, LorebookEntry.SourceRole.SYSTEM, ""),
                new LorebookEntry.ActivationState(100, Integer.MAX_VALUE, Integer.MAX_VALUE, 0, "faction", Integer.MAX_VALUE),
                new LorebookEntry.RecursionOptions(true, false, false, false));
        LorebookEntry recursiveRival = new LorebookEntry(
                "rival",
                1,
                List.of("rival_key"),
                List.of(),
                "Should be suppressed because group faction already won.",
                90,
                true,
                false,
                false,
                LorebookEntry.SecondaryKeyLogic.AND_ANY,
                new LorebookEntry.MatchOptions(false, false, false, 3),
                new LorebookEntry.Insertion(0, 0, LorebookEntry.SourceRole.SYSTEM, ""),
                new LorebookEntry.ActivationState(100, 0, 0, 0, "faction", Integer.MAX_VALUE),
                new LorebookEntry.RecursionOptions(true, false, false, false));
        Lorebook book = new Lorebook(
                LorebookSourceFormat.CLASSIC_WORLD_INFO,
                CompatibilityProfile.SILLY_TAVERN,
                0,
                3,
                true,
                0,
                List.of(directWinner, recursiveRival));

        LorebookEvaluator evaluator = new LorebookEvaluator(new Random(42));
        // Direct winner claims "faction"; recursive rival in the same group is suppressed; max-int sticky does not overflow.
        assertEquals(List.of("direct"), ids(evaluator.evaluate(book, List.of("start"), 1)));
        assertEquals(List.of("direct"), ids(evaluator.evaluate(book, List.of("unrelated"), 2)));

        // Two MAX_VALUE weights in the same group must not overflow int sum when selecting weighted winner.
        LorebookEntry maxA = timedEntry("maxA", 0, List.of("big"), 100, 0, 0, 0, "heavy", Integer.MAX_VALUE);
        LorebookEntry maxB = timedEntry("maxB", 1, List.of("big"), 100, 0, 0, 0, "heavy", Integer.MAX_VALUE);
        Lorebook maxBook = new Lorebook(
                LorebookSourceFormat.CLASSIC_WORLD_INFO,
                CompatibilityProfile.SILLY_TAVERN,
                0,
                3,
                false,
                0,
                List.of(maxA, maxB));
        assertEquals(1, new LorebookEvaluator(new Random(9)).evaluate(maxBook, List.of("big"), 1).size());
    }

    private static LorebookEntry entry(
            String id,
            List<String> primary,
            List<String> secondary,
            boolean selective,
            LorebookEntry.SecondaryKeyLogic logic,
            boolean caseSensitive,
            boolean wholeWord,
            boolean regex,
            int scanDepth,
            int order) {
        return new LorebookEntry(
                id,
                0,
                primary,
                secondary,
                "Lore for " + id,
                order,
                true,
                false,
                selective,
                logic,
                new LorebookEntry.MatchOptions(caseSensitive, wholeWord, regex, scanDepth),
                new LorebookEntry.Insertion(0, 0, LorebookEntry.SourceRole.SYSTEM, ""),
                new LorebookEntry.ActivationState(100, 0, 0, 0, "", 1),
                new LorebookEntry.RecursionOptions(false, false, false, false));
    }

    private static LorebookEntry timedEntry(
            String id,
            int sourceOrder,
            List<String> primary,
            int probability,
            int sticky,
            int cooldown,
            int delay,
            String group,
            int groupWeight) {
        return new LorebookEntry(
                id,
                sourceOrder,
                primary,
                List.of(),
                "Lore for " + id,
                100,
                true,
                false,
                false,
                LorebookEntry.SecondaryKeyLogic.AND_ANY,
                new LorebookEntry.MatchOptions(false, false, false, 3),
                new LorebookEntry.Insertion(0, 0, LorebookEntry.SourceRole.SYSTEM, ""),
                new LorebookEntry.ActivationState(probability, sticky, cooldown, delay, group, groupWeight),
                new LorebookEntry.RecursionOptions(false, false, false, false));
    }

    private static List<String> ids(List<LorebookEntry> entries) {
        return entries.stream().map(LorebookEntry::id).toList();
    }

    private static RandomGenerator fixedIntRandom(int value) {
        return new RandomGenerator() {
            @Override
            public long nextLong() {
                return value;
            }

            @Override
            public int nextInt(int bound) {
                return Math.floorMod(value, bound);
            }

            @Override
            public long nextLong(long bound) {
                return Math.floorMod((long) value, bound);
            }
        };
    }
}
