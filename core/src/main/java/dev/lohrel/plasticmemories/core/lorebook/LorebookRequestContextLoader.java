package dev.lohrel.plasticmemories.core.lorebook;

import dev.lohrel.plasticmemories.core.card.CharacterCard;
import dev.lohrel.plasticmemories.core.memory.ConversationMemory;
import dev.lohrel.plasticmemories.core.memory.ConversationMemoryKey;
import dev.lohrel.plasticmemories.core.provider.PromptLoreEntry;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.random.RandomGenerator;

/**
 * Per-player session loader combining a companion's bound {@link CharacterCard} (embedded lorebook
 * first), NPC-bound lorebooks, and global lorebooks with a bounded LRU of per-conversation
 * {@link LorebookEvaluator} instances so sticky/cooldown timers persist cleanly.
 */
public final class LorebookRequestContextLoader {
    private static final int MAX_SCOPED_EVALUATORS = 128;

    private final LorebookLibraryStore library;
    private final Function<ConversationMemoryKey, Optional<CharacterCard>> boundCard;
    private final Supplier<RandomGenerator> randomFactory;
    private final Map<ConversationMemoryKey, ScopedEvaluator> evaluators =
            new LinkedHashMap<>(MAX_SCOPED_EVALUATORS, 1.0F, true);

    public LorebookRequestContextLoader(LorebookLibraryStore library) {
        this(library, key -> Optional.empty(), ThreadLocalRandom::current);
    }

    public LorebookRequestContextLoader(
            LorebookLibraryStore library,
            Function<ConversationMemoryKey, Optional<CharacterCard>> boundCard) {
        this(library, boundCard, ThreadLocalRandom::current);
    }

    LorebookRequestContextLoader(
            LorebookLibraryStore library,
            Function<ConversationMemoryKey, Optional<CharacterCard>> boundCard,
            Supplier<RandomGenerator> randomFactory) {
        this.library = Objects.requireNonNull(library, "library");
        this.boundCard = Objects.requireNonNull(boundCard, "boundCard");
        this.randomFactory = Objects.requireNonNull(randomFactory, "randomFactory");
    }

    public synchronized ResolvedContext load(
            ConversationMemoryKey key, ConversationMemory memory, String currentMessage) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(currentMessage, "currentMessage");
        int rememberedTurns = memory == null ? 0 : memory.turns().size();
        ScopedEvaluator scoped = evaluatorFor(key, rememberedTurns);
        Optional<CharacterCard> card = boundCard.apply(key);

        // Card's embedded lorebook comes first (SillyTavern priority), then NPC-bound and global books.
        ArrayList<Lorebook> lorebooks = new ArrayList<>();
        card.flatMap(CharacterCard::embeddedLorebook).ifPresent(lorebooks::add);
        lorebooks.addAll(library.activeLorebooks(key));

        List<PromptLoreEntry> resolved = LorebookContextResolver.resolve(
                lorebooks, memory, currentMessage, scoped.evaluator(), scoped.nextMessageCount());
        return new ResolvedContext(card, resolved);
    }

    public synchronized void clear(ConversationMemoryKey key) {
        evaluators.remove(Objects.requireNonNull(key, "key"));
    }

    public synchronized void clear() {
        evaluators.clear();
    }

    private ScopedEvaluator evaluatorFor(ConversationMemoryKey key, int rememberedTurns) {
        ScopedEvaluator scoped = evaluators.get(key);
        // Reset timers only when conversation memory was explicitly cleared (non-empty -> empty), not on budget trimming.
        if (scoped == null || (rememberedTurns == 0 && scoped.lastRememberedTurns() > 0)) {
            if (scoped == null && evaluators.size() >= MAX_SCOPED_EVALUATORS) {
                Iterator<ConversationMemoryKey> keys = evaluators.keySet().iterator();
                if (keys.hasNext()) {
                    keys.next();
                    keys.remove();
                }
            }
            scoped = new ScopedEvaluator(new LorebookEvaluator(randomFactory.get()), rememberedTurns);
            evaluators.put(key, scoped);
        }
        scoped.observeRememberedTurns(rememberedTurns);
        return scoped;
    }

    /** Redacted prompt context ready to plug directly into {@link dev.lohrel.plasticmemories.core.provider.PromptInput}. */
    public record ResolvedContext(Optional<CharacterCard> card, List<PromptLoreEntry> lore) {
        public ResolvedContext {
            Objects.requireNonNull(card, "card");
            lore = List.copyOf(Objects.requireNonNull(lore, "lore"));
        }

        @Override
        public String toString() {
            return "ResolvedContext[hasCard=" + card.isPresent() + ", lore=" + lore.size() + "]";
        }
    }

    private static final class ScopedEvaluator {
        private final LorebookEvaluator evaluator;
        private int lastRememberedTurns;
        private int privateMessageCount;

        private ScopedEvaluator(LorebookEvaluator evaluator, int rememberedTurns) {
            this.evaluator = evaluator;
            this.lastRememberedTurns = rememberedTurns;
            this.privateMessageCount = rememberedTurns;
        }

        private LorebookEvaluator evaluator() {
            return evaluator;
        }

        private int lastRememberedTurns() {
            return lastRememberedTurns;
        }

        private void observeRememberedTurns(int rememberedTurns) {
            lastRememberedTurns = rememberedTurns;
        }

        private int nextMessageCount() {
            return ++privateMessageCount;
        }
    }
}
