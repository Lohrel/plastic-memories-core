package dev.lohrel.plasticmemories.core.decision;

import dev.lohrel.plasticmemories.core.memory.ConversationTurn;
import dev.lohrel.plasticmemories.core.memory.TurnTime;
import dev.lohrel.plasticmemories.core.npc.NpcState;
import dev.lohrel.plasticmemories.core.provider.AiProvider;
import dev.lohrel.plasticmemories.core.provider.OpenAiCompatibleProvider;
import dev.lohrel.plasticmemories.core.provider.ProviderRequest;
import dev.lohrel.plasticmemories.core.provider.ProviderSettings;
import dev.lohrel.plasticmemories.core.provider.SamplingParameter;
import dev.lohrel.plasticmemories.core.provider.WorldClock;
import dev.lohrel.plasticmemories.core.skill.DecisionTaxonomy;
import dev.lohrel.plasticmemories.core.skill.SkillCatalog;
import dev.lohrel.plasticmemories.core.skill.SkillDefinition;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bounded reply-LLM dispute escalation (ADR 003): invoked only when the local gate and router
 * models disagree whether anything was asked. Treats LLM output as hostile input, validating
 * strictly against the active {@link SkillCatalog} and failing closed to the local models'
 * {@link DecisionResult}.
 */
public final class SkillChoice {
    /** Maximum accepted raw reply length for a single-ID JSON dispute answer. */
    public static final int MAX_REPLY_LENGTH = 2_000;

    private static final Logger LOGGER = LoggerFactory.getLogger(SkillChoice.class);
    private static final Map<SamplingParameter, Double> SAMPLING =
            Map.of(SamplingParameter.TEMPERATURE, 0.0, SamplingParameter.MAX_TOKENS, 300.0);
    private static final int RECENT_TURNS = 3;
    private static final int MAX_CONTEXT_LINE = 160;
    /** Linear-time bounded matcher aligned with ADR 004 identifier bounds. */
    private static final Pattern ANSWER =
            Pattern.compile("\"skill\"\\s*+:\\s*+\"([A-Z][A-Z0-9_]{1,47})\"");

    /** What the LLM chose: an active skill, {@code NONE}, or {@code (NONE, beyond=true)}. */
    public record Chosen(SkillDefinition skill, boolean beyond) {
        public Chosen {
            Objects.requireNonNull(skill, "skill");
            if (beyond && !skill.isNone()) {
                throw new IllegalArgumentException("beyond choice must pair with NONE skill.");
            }
        }

        /** Label as emitted by the LLM: the skill ID, {@code NONE}, or {@code BEYOND}. */
        public String label() {
            return label(DecisionTaxonomy.DEFAULT_BEYOND_CATEGORY);
        }

        public String label(String beyondLabel) {
            Objects.requireNonNull(beyondLabel, "beyondLabel");
            return beyond ? beyondLabel : skill.id();
        }
    }

    /** The settled turn decision, plus the accepted LLM choice when dispute escalation succeeded. */
    public record Outcome(DecisionResult decision, Optional<Chosen> chosen) {
        public Outcome {
            Objects.requireNonNull(decision, "decision");
            Objects.requireNonNull(chosen, "chosen");
        }
    }

    private SkillChoice() {}

    /** Settles a disputed decision using the game-agnostic default prompt framing and standard clock. */
    public static CompletableFuture<Outcome> settle(
            DecisionResult models,
            AiProvider provider,
            ProviderSettings settings,
            DecisionTaxonomy taxonomy,
            SkillCatalog catalog,
            List<ConversationTurn> recent,
            String playerMessage,
            Optional<TurnTime> said,
            NpcState state,
            List<SkillDefinition> available,
            Duration timeout) {
        return settle(
                models,
                provider,
                settings,
                taxonomy,
                catalog,
                DisputePromptConfig.standard(),
                recent,
                playerMessage,
                said,
                WorldClock.STANDARD_24K,
                state,
                available,
                timeout);
    }

    /**
     * Returns {@code models} unchanged when undisputed; otherwise queries {@code provider} with a
     * strict timeout and fail-closed validation. Any timeout, provider error, malformed reply,
     * retired/unknown skill, or unavailable implemented skill leaves {@code models} untouched.
     */
    public static CompletableFuture<Outcome> settle(
            DecisionResult models,
            AiProvider provider,
            ProviderSettings settings,
            DecisionTaxonomy taxonomy,
            SkillCatalog catalog,
            DisputePromptConfig config,
            List<ConversationTurn> recent,
            String playerMessage,
            Optional<TurnTime> said,
            WorldClock clock,
            NpcState state,
            List<SkillDefinition> available,
            Duration timeout) {
        Objects.requireNonNull(models, "models");
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(taxonomy, "taxonomy");
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(recent, "recent");
        Objects.requireNonNull(playerMessage, "playerMessage");
        Objects.requireNonNull(said, "said");
        Objects.requireNonNull(clock, "clock");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("timeout must be positive.");
        }

        Outcome unchanged = new Outcome(models, Optional.empty());
        if (!models.disputed()) {
            return CompletableFuture.completedFuture(unchanged);
        }

        CompletableFuture<String> reply;
        try {
            reply = provider.reply(request(settings, taxonomy, catalog, config, recent, playerMessage, said, clock));
        } catch (RuntimeException failure) {
            LOGGER.debug("Plastic Memories: skill choice failed: {}", OpenAiCompatibleProvider.describeFailure(failure));
            return CompletableFuture.completedFuture(unchanged);
        }

        return reply.orTimeout(timeout.toNanos(), TimeUnit.NANOSECONDS)
                .handle((text, failure) -> {
                    if (failure != null) {
                        LOGGER.debug("Plastic Memories: skill choice failed: {}",
                                OpenAiCompatibleProvider.describeFailure(failure));
                        return Optional.<Chosen>empty();
                    }
                    Optional<Chosen> chosen = parse(text, catalog, taxonomy.beyondCategory());
                    if (chosen.isEmpty()) {
                        LOGGER.debug("Plastic Memories: skill choice reply was not a valid catalog answer");
                    }
                    return chosen;
                })
                .thenApply(chosen -> chosen.map(choice -> taken(models, choice, state, available, catalog))
                        .orElse(unchanged));
    }

    private static Outcome taken(
            DecisionResult models,
            Chosen choice,
            NpcState state,
            List<SkillDefinition> available,
            SkillCatalog catalog) {
        DecisionResult decided = apply(models, choice, state, available, catalog);
        return decided == models ? new Outcome(models, Optional.empty()) : new Outcome(decided, Optional.of(choice));
    }

    /** Builds the deterministic dispute-escalation prompt using default framing and standard clock. */
    public static ProviderRequest request(
            ProviderSettings settings,
            DecisionTaxonomy taxonomy,
            SkillCatalog catalog,
            List<ConversationTurn> recent,
            String playerMessage) {
        return request(
                settings,
                taxonomy,
                catalog,
                DisputePromptConfig.standard(),
                recent,
                playerMessage,
                Optional.empty(),
                WorldClock.STANDARD_24K);
    }

    /** Builds the deterministic dispute-escalation prompt with explicit framing, timestamp, and clock. */
    public static ProviderRequest request(
            ProviderSettings settings,
            DecisionTaxonomy taxonomy,
            SkillCatalog catalog,
            DisputePromptConfig config,
            List<ConversationTurn> recent,
            String playerMessage,
            Optional<TurnTime> said,
            WorldClock clock) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(taxonomy, "taxonomy");
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(recent, "recent");
        Objects.requireNonNull(playerMessage, "playerMessage");
        Objects.requireNonNull(said, "said");
        Objects.requireNonNull(clock, "clock");

        String boundedMessage = SkillOutcome.truncate(playerMessage, DecisionRequest.MAX_MESSAGE_LENGTH);
        StringBuilder asked = new StringBuilder();
        List<ConversationTurn> last = recent.subList(Math.max(0, recent.size() - RECENT_TURNS), recent.size());
        if (!last.isEmpty()) {
            asked.append("Recent conversation, for context only:\n");
            for (ConversationTurn turn : last) {
                String when = turn.time().map(time -> " [" + clock.stamp(time.dayTime()) + "]").orElse("");
                asked.append(turn.world() ? "Happened" : "Player").append(when).append(": ")
                        .append(cut(turn.playerMessage())).append('\n')
                        .append("Her: ").append(cut(turn.npcReply())).append('\n');
            }
            asked.append("\nThe player's new line")
                    .append(said.map(time -> " [" + clock.stamp(time.dayTime()) + "]").orElse(""))
                    .append(", to decide on:\n");
        }
        asked.append(boundedMessage);

        return new ProviderRequest(settings.withSampling(SAMPLING), List.of(
                new ProviderRequest.Message("system", systemPrompt(taxonomy, catalog, config)),
                new ProviderRequest.Message("user", asked.toString())));
    }

    /** Builds the taxonomy- and catalog-driven system prompt listing every active skill in group order. */
    public static String systemPrompt(
            DecisionTaxonomy taxonomy, SkillCatalog catalog, DisputePromptConfig config) {
        Objects.requireNonNull(taxonomy, "taxonomy");
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(config, "config");

        StringBuilder options = new StringBuilder();
        for (String groupId : taxonomy.groups().keySet()) {
            for (SkillDefinition skill : catalog.skillsInGroup(groupId)) {
                options.append(skill.id()).append(": ").append(skill.description()).append('\n');
            }
        }
        SkillDefinition none = catalog.none();
        options.append(none.id()).append(": ").append(none.description()).append('\n')
                .append(taxonomy.beyondCategory()).append(": ").append(config.beyondDescription()).append('\n');
        return config.preamble()
                + "\n\nRules:\n- " + String.join("\n- ", config.rules())
                + "\n\nOptions:\n" + options
                + "\nAnswer with only JSON: {\"skill\": \"<ID>\"}";
    }

    /** Parses a single active catalog ID or {@code BEYOND} in JSON shape; fails closed on anything else. */
    public static Optional<Chosen> parse(String rawReply, SkillCatalog catalog) {
        return parse(rawReply, catalog, DecisionTaxonomy.DEFAULT_BEYOND_CATEGORY);
    }

    /** Parses a single active catalog ID or {@code beyondLabel} in JSON shape; rejects retired/unknown/duplicate IDs. */
    public static Optional<Chosen> parse(String rawReply, SkillCatalog catalog, String beyondLabel) {
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(beyondLabel, "beyondLabel");
        if (rawReply == null || rawReply.length() > MAX_REPLY_LENGTH) {
            return Optional.empty();
        }
        Matcher answer = ANSWER.matcher(rawReply);
        if (!answer.find()) {
            return Optional.empty();
        }
        String id = answer.group(1);
        if (answer.find()) {
            // Multiple skill objects in one reply are ambiguous: fail closed.
            return Optional.empty();
        }
        if (id.equals(beyondLabel)) {
            return Optional.of(new Chosen(catalog.none(), true));
        }
        return catalog.find(id)
                .filter(skill -> !skill.retired())
                .map(skill -> new Chosen(skill, false));
    }

    /**
     * Applies a parsed choice to the local models' {@link DecisionResult}, enforcing canonical
     * catalog membership, active status, {@code available} membership for implemented skills, and
     * deterministic {@link Willingness}. Planned ({@code !implemented && !retired}) skills are
     * recognized so the reply explains they are beyond the companion.
     */
    public static DecisionResult apply(
            DecisionResult models,
            Chosen chosen,
            NpcState state,
            List<SkillDefinition> available,
            SkillCatalog catalog) {
        Objects.requireNonNull(models, "models");
        Objects.requireNonNull(chosen, "chosen");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(catalog, "catalog");

        SkillDefinition skill;
        if (chosen.beyond()) {
            skill = catalog.none();
        } else {
            Optional<SkillDefinition> canonical = catalog.find(chosen.skill().id()).filter(s -> !s.retired());
            if (canonical.isEmpty()) {
                return models;
            }
            skill = canonical.get();
        }

        if (!skill.isNone() && skill.implemented()) {
            boolean offered = available.stream().anyMatch(candidate -> candidate != null && skill.id().equals(candidate.id()));
            if (!offered) {
                return models;
            }
        }
        DecisionAnswer<SkillDefinition> intent = new DecisionAnswer<>(skill, Map.of(skill, 1.0), 1.0);
        return new DecisionResult(
                Willingness.of(state, skill),
                intent,
                models.tone(),
                skill.isNone() && chosen.beyond(),
                true);
    }

    private static String cut(String line) {
        String flat = line.replace('\r', ' ').replace('\n', ' ').strip();
        return flat.length() <= MAX_CONTEXT_LINE
                ? flat
                : SkillOutcome.truncate(flat, MAX_CONTEXT_LINE) + "...";
    }
}
