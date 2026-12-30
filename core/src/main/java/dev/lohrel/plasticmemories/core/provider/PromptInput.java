package dev.lohrel.plasticmemories.core.provider;

import dev.lohrel.plasticmemories.core.card.CharacterCard;
import dev.lohrel.plasticmemories.core.decision.GestureCatalog;
import dev.lohrel.plasticmemories.core.decision.GestureDefinition;
import dev.lohrel.plasticmemories.core.memory.ConversationMemory;
import dev.lohrel.plasticmemories.core.npc.NpcProfile;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Immutable input bundle for {@link PromptBuilder#build(PromptInput)}, redacting private text in {@code toString()}. */
public record PromptInput(
        ProviderSettings settings,
        String npcName,
        ConversationMemory memory,
        String playerMessage,
        String direction,
        NpcProfile profile,
        Optional<CharacterCard> card,
        List<PromptLoreEntry> lore,
        PromptPersona persona,
        boolean spoken,
        String facts,
        Optional<Moment> moment,
        WorldClock clock,
        List<GestureDefinition> offeredGestures) {

    public PromptInput {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(npcName, "npcName");
        Objects.requireNonNull(memory, "memory");
        Objects.requireNonNull(playerMessage, "playerMessage");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(card, "card");
        lore = List.copyOf(Objects.requireNonNull(lore, "lore"));
        Objects.requireNonNull(persona, "persona");
        Objects.requireNonNull(facts, "facts");
        Objects.requireNonNull(moment, "moment");
        Objects.requireNonNull(clock, "clock");
        offeredGestures = List.copyOf(Objects.requireNonNull(offeredGestures, "offeredGestures"));
    }

    public static Builder builder(
            ProviderSettings settings,
            String npcName,
            ConversationMemory memory,
            String playerMessage,
            String direction) {
        return new Builder(settings, npcName, memory, playerMessage, direction);
    }

    @Override
    public String toString() {
        return "PromptInput[npcName=" + npcName
                + ", memory=" + memory
                + ", playerMessage=<redacted length=" + playerMessage.length()
                + ">, spoken=" + spoken
                + ", hasCard=" + card.isPresent()
                + ", lore=" + lore.size()
                + ", offeredGestures=" + offeredGestures.size() + "]";
    }

    public static final class Builder {
        private final ProviderSettings settings;
        private final String npcName;
        private final ConversationMemory memory;
        private final String playerMessage;
        private final String direction;
        private NpcProfile profile = NpcProfile.empty();
        private Optional<CharacterCard> card = Optional.empty();
        private List<PromptLoreEntry> lore = List.of();
        private PromptPersona persona = PromptPersona.DEFAULT;
        private boolean spoken = true;
        private String facts = "";
        private Optional<Moment> moment = Optional.empty();
        private WorldClock clock = WorldClock.STANDARD_24K;
        private List<GestureDefinition> offeredGestures = GestureCatalog.standard().emotesOnly();

        private Builder(
                ProviderSettings settings,
                String npcName,
                ConversationMemory memory,
                String playerMessage,
                String direction) {
            this.settings = Objects.requireNonNull(settings, "settings");
            this.npcName = Objects.requireNonNull(npcName, "npcName");
            this.memory = Objects.requireNonNull(memory, "memory");
            this.playerMessage = Objects.requireNonNull(playerMessage, "playerMessage");
            this.direction = Objects.requireNonNull(direction, "direction");
        }

        public Builder profile(NpcProfile profile) {
            this.profile = Objects.requireNonNull(profile, "profile");
            return this;
        }

        public Builder card(CharacterCard card) {
            this.card = Optional.ofNullable(card);
            return this;
        }

        public Builder card(Optional<CharacterCard> card) {
            this.card = Objects.requireNonNull(card, "card");
            return this;
        }

        public Builder lore(List<PromptLoreEntry> lore) {
            this.lore = Objects.requireNonNull(lore, "lore");
            return this;
        }

        public Builder persona(PromptPersona persona) {
            this.persona = Objects.requireNonNull(persona, "persona");
            return this;
        }

        /** {@code false} when the companion speaks up proactively from a world event with no player line. */
        public Builder spoken(boolean spoken) {
            this.spoken = spoken;
            return this;
        }

        public Builder facts(String facts) {
            this.facts = Objects.requireNonNull(facts, "facts");
            return this;
        }

        public Builder moment(Moment moment) {
            this.moment = Optional.ofNullable(moment);
            if (moment != null) {
                this.clock = moment.clock();
            }
            return this;
        }

        public Builder moment(Optional<Moment> moment) {
            this.moment = Objects.requireNonNull(moment, "moment");
            moment.ifPresent(m -> this.clock = m.clock());
            return this;
        }

        public Builder clock(WorldClock clock) {
            this.clock = Objects.requireNonNull(clock, "clock");
            return this;
        }

        public Builder offeredGestures(List<GestureDefinition> offeredGestures) {
            this.offeredGestures = Objects.requireNonNull(offeredGestures, "offeredGestures");
            return this;
        }

        public PromptInput build() {
            return new PromptInput(
                    settings,
                    npcName,
                    memory,
                    playerMessage,
                    direction,
                    profile,
                    card,
                    lore,
                    persona,
                    spoken,
                    facts,
                    moment,
                    clock,
                    offeredGestures);
        }
    }
}
