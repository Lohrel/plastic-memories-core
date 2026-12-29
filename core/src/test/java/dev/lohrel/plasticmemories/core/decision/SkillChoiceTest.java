package dev.lohrel.plasticmemories.core.decision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.lohrel.plasticmemories.core.memory.ConversationTurn;
import dev.lohrel.plasticmemories.core.memory.TurnTime;
import dev.lohrel.plasticmemories.core.npc.NpcDisposition;
import dev.lohrel.plasticmemories.core.npc.NpcMood;
import dev.lohrel.plasticmemories.core.npc.NpcState;
import dev.lohrel.plasticmemories.core.provider.AiProvider;
import dev.lohrel.plasticmemories.core.provider.ProviderRequest;
import dev.lohrel.plasticmemories.core.provider.ProviderSettings;
import dev.lohrel.plasticmemories.core.provider.SamplingParameter;
import dev.lohrel.plasticmemories.core.provider.WorldClock;
import dev.lohrel.plasticmemories.core.skill.DecisionTaxonomy;
import dev.lohrel.plasticmemories.core.skill.SkillCatalog;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

final class SkillChoiceTest {
    private static final SkillCatalog CATALOG = V15TestCatalogue.CATALOG;
    private static final DecisionTaxonomy TAXONOMY = V15TestCatalogue.TAXONOMY;
    private static final List<SkillDefinition> IMPLEMENTED = CATALOG.implementedSkills();
    private static final SkillDefinition NONE = CATALOG.none();
    private static final SkillDefinition SIT = V15TestCatalogue.skill("SIT");
    private static final SkillDefinition KISS = V15TestCatalogue.skill("KISS");
    private static final SkillDefinition FOLLOW = V15TestCatalogue.skill("FOLLOW");
    private static final SkillDefinition TRADE = V15TestCatalogue.skill("TRADE");

    private static final NpcState FRIEND = new NpcState(
            "companion", 60, NpcMood.CONTENT, 100, Optional.empty(), NpcDisposition.NEUTRAL, false);
    private static final ProviderSettings SETTINGS = ProviderSettings.create(
                    "https://example.com/v1", "test-model", "test-key")
            .withSampling(Map.of(SamplingParameter.TEMPERATURE, 1.2, SamplingParameter.TOP_P, 0.9));
    private static final Duration SOON = Duration.ofMillis(200);

    private static final DisputePromptConfig V15_BENCHMARK_CONFIG = new DisputePromptConfig(
            "You read one chat line a Minecraft player wrote to their NPC companion and decide what, if anything, "
                    + "the player is asking HER to do. Choose exactly one option ID.",
            List.of(
                    "Any form of asking counts: an order, a question, a wish or a suggestion that she should (\"you ought to get some sleep\" is SLEEP).",
                    "Doing it together counts as asking her (\"we could go pick some wheat\" is HARVEST).",
                    "Affection given to her is one she returns (\"*squeezes her hand*\" is HOLD_HANDS).",
                    "Fighting monsters is DEFEND_ME; hurting a person or villager is BEYOND.",
                    "Two asks in one line: the one she would do now.",
                    "Items asked for are fetched: food is GIVE_FOOD, materials are FETCH_ITEM. CHOP, PROSPECT and HUNT only when chopping, mining or hunting is said outright.",
                    "NONE when the player only describes their own doings or plans (\"I'll go water the garden\"), hints at a need (\"I'm thirsty\"), asks about her or the world, comments on a task already going, thanks, greets, reacts, sets a scene, or asks for a gesture such as a wave or a bow."),
            "asked for something no villager could or would do: hurt a person or villager, steal, destroy someone's things, build, fly, travel to other worlds, change weather or time, make things appear");

    private static DecisionResult modelsSaidNothing() {
        return new WeightedDecisionEngine(CATALOG)
                .decide(new DecisionRequest(FRIEND, "hmm", List.of()))
                .join()
                .disputedByModels();
    }

    @Test
    void defaultPromptIsGameAgnosticAndDeterministic() {
        ProviderRequest request = SkillChoice.request(SETTINGS, TAXONOMY, CATALOG, List.of(), "let's sit down");
        String system = request.messages().getFirst().content();

        assertEquals(Map.of(SamplingParameter.TEMPERATURE, 0.0, SamplingParameter.MAX_TOKENS, 300.0),
                request.settings().sampling());
        assertEquals("test-model", request.settings().model());
        assertFalse(system.toLowerCase().contains("minecraft"), "default prompt must be game-agnostic");
        assertFalse(system.toLowerCase().contains("villager"), "default prompt must be game-agnostic");
        assertTrue(system.contains("BEYOND: "), system);
        assertTrue(system.contains("{\"skill\": \"<ID>\"}"), system);

        for (SkillDefinition skill : CATALOG.allSkills()) {
            if (skill.retired()) {
                assertFalse(system.contains(skill.id() + ": "), "retired skill offered: " + skill.id());
            } else {
                assertTrue(system.contains(skill.id() + ": " + skill.description()), skill.id());
            }
        }
    }

    @Test
    void matchesMeasuredV15PromptByteForByteWithV15Config() throws Exception {
        String measured;
        try (var in = Objects.requireNonNull(
                SkillChoiceTest.class.getResourceAsStream("/decision/skill_choice_system_v15.txt"))) {
            measured = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }

        String generated = SkillChoice.systemPrompt(TAXONOMY, CATALOG, V15_BENCHMARK_CONFIG);

        assertEquals(measured, generated);
    }

    @Test
    void includesOnlyLastThreeTurnsWithTimestampsAndBoundedContextLength() {
        List<ConversationTurn> turns = List.of(
                new ConversationTurn("first line", "first reply"),
                new ConversationTurn("second line", "second reply"),
                new ConversationTurn("third line", "third reply"),
                new ConversationTurn("fourth line", "fourth reply",
                        Optional.of(new TurnTime(11 * 24_000L + 2_167, 100L, 1_000L))));
        Optional<TurnTime> now = Optional.of(new TurnTime(12 * 24_000L + 2_167, 24_100L, 2_000_000L));

        ProviderRequest request = SkillChoice.request(
                SETTINGS, TAXONOMY, CATALOG, DisputePromptConfig.standard(),
                turns, "let's sit down", now, WorldClock.STANDARD_24K);
        String asked = request.messages().get(1).content();

        assertEquals(2, request.messages().size());
        assertEquals("user", request.messages().get(1).role());
        assertTrue(asked.endsWith("let's sit down"), asked);
        assertFalse(asked.contains("first line"), asked);
        assertTrue(asked.contains("second line") && asked.contains("Player [Day 12, 08:10]: fourth line"), asked);
        assertTrue(asked.contains("The player's new line [Day 13, 08:10], to decide on:"), asked);

        String rambling = "a".repeat(ConversationTurn.MAX_NPC_REPLY_LENGTH);
        String bounded = SkillChoice.request(
                SETTINGS, TAXONOMY, CATALOG, List.of(new ConversationTurn("hi", rambling)), "sit")
                .messages().get(1).content();
        assertTrue(bounded.length() < 1_000, "context grew to " + bounded.length());
    }

    @Test
    void parsesValidActiveSkillNoneAndBeyondAndRejectsRetiredOrHostileInput() {
        assertEquals(Optional.of(new SkillChoice.Chosen(SIT, false)), SkillChoice.parse("{\"skill\": \"SIT\"}", CATALOG));
        assertEquals(Optional.of(new SkillChoice.Chosen(SIT, false)),
                SkillChoice.parse("```json\n{ \"skill\":\"SIT\" }\n```", CATALOG));
        assertEquals(Optional.of(new SkillChoice.Chosen(SIT, false)),
                SkillChoice.parse("She is being asked to sit. {\"skill\": \"SIT\"}", CATALOG));
        assertEquals(Optional.of(new SkillChoice.Chosen(NONE, false)), SkillChoice.parse("{\"skill\": \"NONE\"}", CATALOG));
        assertEquals(Optional.of(new SkillChoice.Chosen(NONE, true)), SkillChoice.parse("{\"skill\": \"BEYOND\"}", CATALOG));

        // Retired skills (WAVE, BOW, SHARE_MEAL, SHOW_MOOD) must be rejected (fail closed).
        for (String retired : List.of("WAVE", "BOW", "SHARE_MEAL", "SHOW_MOOD")) {
            assertEquals(Optional.empty(), SkillChoice.parse("{\"skill\": \"" + retired + "\"}", CATALOG),
                    "retired skill must fail closed: " + retired);
        }

        for (String invalid : List.of(
                "",
                "SIT",
                "{\"skill\": \"sit\"}",
                "{\"skill\": \"FLY\"}",
                "{\"skill\": SIT}",
                "{\"choice\": \"SIT\"}",
                "{\"skill\": \"SIT\"} or {\"skill\": \"KISS\"}",
                "{\"skill\": \"SIT\"}{\"skill\": \"SIT\"}",
                "{\"skill\": \"" + "A".repeat(60) + "\"}",
                "{\"skill\": \"SIT\"}" + " ".repeat(5_000))) {
            assertEquals(Optional.empty(), SkillChoice.parse(invalid, CATALOG), invalid.strip());
        }
        assertEquals(Optional.empty(), SkillChoice.parse(null, CATALOG));

        // Linear time on adversarial whitespace before colon.
        String adversarial = "\"skill\"" + " ".repeat(1_900) + "not-a-colon";
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> assertEquals(Optional.empty(), SkillChoice.parse(adversarial, CATALOG)));
    }

    @Test
    void applyEnforcesWillingnessAvailabilityPlannedRecognitionAndRetiredFailClosed() {
        DecisionResult overBeyond = SkillChoice.apply(
                modelsSaidNothing().beyondHer(), new SkillChoice.Chosen(SIT, false), FRIEND, IMPLEMENTED, CATALOG);
        assertFalse(overBeyond.beyond());
        assertEquals(SIT, overBeyond.intent().choice());
        assertTrue(overBeyond.actsOnSkill());

        NpcState stranger = new NpcState(
                "companion", 0, NpcMood.CONTENT, 100, Optional.empty(), NpcDisposition.NEUTRAL, false);
        DecisionResult kissRefused = SkillChoice.apply(
                modelsSaidNothing(), new SkillChoice.Chosen(KISS, false), stranger, IMPLEMENTED, CATALOG);
        assertEquals(Willingness.of(stranger, KISS), kissRefused.compliance());

        DecisionResult models = modelsSaidNothing();
        assertSame(models, SkillChoice.apply(models, new SkillChoice.Chosen(SIT, false), FRIEND, List.of(FOLLOW), CATALOG));
        assertSame(models, SkillChoice.apply(
                models, new SkillChoice.Chosen(V15TestCatalogue.skill("WAVE"), false), FRIEND, IMPLEMENTED, CATALOG));

        DecisionResult planned = SkillChoice.apply(
                modelsSaidNothing(), new SkillChoice.Chosen(TRADE, false), FRIEND, IMPLEMENTED, CATALOG);
        assertEquals(TRADE, planned.intent().choice());
        assertFalse(planned.actsOnSkill());

        DecisionResult beyond = SkillChoice.apply(
                modelsSaidNothing(), new SkillChoice.Chosen(NONE, true), FRIEND, IMPLEMENTED, CATALOG);
        assertTrue(beyond.beyond());
        assertEquals(NONE, beyond.intent().choice());
        assertFalse(beyond.actsOnSkill());
    }

    private static final class StubProvider implements AiProvider {
        final AtomicInteger calls = new AtomicInteger();
        final Supplier<CompletableFuture<String>> answer;

        StubProvider(Supplier<CompletableFuture<String>> answer) {
            this.answer = answer;
        }

        @Override
        public CompletableFuture<String> reply(ProviderRequest request) {
            calls.incrementAndGet();
            return answer.get();
        }
    }

    private static SkillChoice.Outcome settle(DecisionResult models, StubProvider provider) {
        return SkillChoice.settle(
                models, provider, SETTINGS, TAXONOMY, CATALOG, List.of(), "let's sit down",
                Optional.empty(), FRIEND, IMPLEMENTED, SOON).join();
    }

    @Test
    void settleSkipsProviderWhenUndisputedAndFailsClosedOnErrorsOrTimeouts() {
        DecisionResult agreed = new WeightedDecisionEngine(CATALOG)
                .decide(new DecisionRequest(FRIEND, "hmm", List.of())).join();
        StubProvider provider = new StubProvider(() -> CompletableFuture.completedFuture("{\"skill\": \"SIT\"}"));
        SkillChoice.Outcome undisputed = settle(agreed, provider);
        assertSame(agreed, undisputed.decision());
        assertEquals(0, provider.calls.get());

        SkillChoice.Outcome taken = settle(modelsSaidNothing(), provider);
        assertEquals(SIT, taken.decision().intent().choice());
        assertEquals(Optional.of(new SkillChoice.Chosen(SIT, false)), taken.chosen());
        assertEquals(1, provider.calls.get());

        // Unavailable implemented skill leaves models' answer and reports no chosen skill.
        DecisionResult models = modelsSaidNothing();
        SkillChoice.Outcome rejected = SkillChoice.settle(
                models,
                new StubProvider(() -> CompletableFuture.completedFuture("{\"skill\": \"SIT\"}")),
                SETTINGS, TAXONOMY, CATALOG, List.of(), "sit", Optional.empty(), FRIEND, List.of(FOLLOW), SOON).join();
        assertSame(models, rejected.decision());
        assertEquals(Optional.empty(), rejected.chosen());

        // Provider throw, malformed text, null, failed future, or timeout all fail closed.
        List<Supplier<CompletableFuture<String>>> failures = List.of(
                () -> {
                    throw new IllegalStateException("not configured");
                },
                () -> CompletableFuture.completedFuture("I think she should sit."),
                () -> CompletableFuture.completedFuture("{\"skill\": \"WAVE\"}"),
                () -> CompletableFuture.completedFuture(null),
                () -> CompletableFuture.failedFuture(new IllegalStateException("HTTP_500")),
                CompletableFuture::new);
        for (Supplier<CompletableFuture<String>> failure : failures) {
            DecisionResult base = modelsSaidNothing();
            SkillChoice.Outcome outcome = settle(base, new StubProvider(failure));
            assertSame(base, outcome.decision());
            assertEquals(Optional.empty(), outcome.chosen());
        }
    }
}
