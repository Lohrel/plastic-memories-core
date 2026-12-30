package dev.lohrel.plasticmemories.core.lorebook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.lohrel.plasticmemories.core.card.CardBindingStore;
import dev.lohrel.plasticmemories.core.card.CardField;
import dev.lohrel.plasticmemories.core.card.CharacterCard;
import dev.lohrel.plasticmemories.core.card.CharacterCardFolder;
import dev.lohrel.plasticmemories.core.card.CharacterCardParser;
import dev.lohrel.plasticmemories.core.card.CharacterCards;
import dev.lohrel.plasticmemories.core.memory.ConversationMemory;
import dev.lohrel.plasticmemories.core.memory.ConversationMemoryKey;
import dev.lohrel.plasticmemories.core.provider.PromptBuilder;
import dev.lohrel.plasticmemories.core.provider.PromptInput;
import dev.lohrel.plasticmemories.core.provider.PromptLoreEntry;
import dev.lohrel.plasticmemories.core.provider.ProviderRequest;
import dev.lohrel.plasticmemories.core.provider.ProviderSettings;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class LorebookEndToEndPromptTest {

    @Test
    void extractsEmbeddedLorebookPreservesAcrossCardEditsAndFeedsPromptBuilder(@TempDir Path tempDir) throws Exception {
        String cardJson = """
                {
                  "spec": "chara_card_v2",
                  "spec_version": "2.0",
                  "data": {
                    "name": "Mira",
                    "description": "Keeper of the northern tower.",
                    "personality": "Dry humor.",
                    "character_book": {
                      "entries": [
                        {
                          "id": "card-lore",
                          "keys": ["tower"],
                          "content": "CARD_LORE: {{char}} guards the bell tower.",
                          "insertion_order": 50,
                          "position": "before_char"
                        }
                      ]
                    }
                  }
                }
                """;
        CharacterCard parsed = CharacterCardParser.parse(cardJson).card();
        assertTrue(parsed.embeddedLorebook().isPresent());
        assertEquals(1, parsed.embeddedLorebook().orElseThrow().entries().size());

        Path cardsDir = tempDir.resolve("cards");
        Files.createDirectories(cardsDir);
        Files.writeString(cardsDir.resolve("mira.json"), cardJson);

        CharacterCards cards = new CharacterCards(
                new CharacterCardFolder(cardsDir),
                new CardBindingStore(tempDir.resolve("bindings")));
        ConversationMemoryKey key = new ConversationMemoryKey("hytale:overworld", UUID.randomUUID(), UUID.randomUUID());
        cards.bind(key, "mira.json");
        cards.saveEdits(key, Map.of(CardField.NOTES, "Prefers tea over coffee."));

        CharacterCard edited = cards.boundCard(key).orElseThrow();
        assertEquals("Prefers tea over coffee.", edited.notes());
        assertTrue(edited.embeddedLorebook().isPresent());

        // Set up NPC-bound and global lorebooks with equal order (50) so priority tie-break is card -> NPC -> global.
        LorebookLibraryStore library = new LorebookLibraryStore(tempDir.resolve("lorebooks"));
        UUID npcId = library.store(LorebookImporter.importBytes(
                "npc.json",
                "{\"entries\":[{\"id\":\"npc-lore\",\"keys\":[\"tower\"],\"content\":\"NPC_LORE: Stone stairs.\",\"order\":50,\"position\":0}]}"
                        .getBytes(StandardCharsets.UTF_8)));
        UUID globalId = library.store(LorebookImporter.importBytes(
                "global.json",
                "{\"entries\":[{\"id\":\"global-lore\",\"keys\":[\"tower\"],\"content\":\"GLOBAL_LORE: Northern winds.\",\"order\":50,\"position\":0}]}"
                        .getBytes(StandardCharsets.UTF_8)));
        library.bindLorebook(key, npcId);
        library.activateGlobal(globalId);

        LorebookRequestContextLoader loader = new LorebookRequestContextLoader(library, cards::boundCard);
        LorebookRequestContextLoader.ResolvedContext context =
                loader.load(key, ConversationMemory.empty(), "Tell me about the tower.");

        assertTrue(context.card().isPresent());
        assertEquals(3, context.lore().size());
        assertEquals("CARD_LORE: {{char}} guards the bell tower.", context.lore().get(0).content());
        assertEquals("NPC_LORE: Stone stairs.", context.lore().get(1).content());
        assertEquals("GLOBAL_LORE: Northern winds.", context.lore().get(2).content());
        assertFalse(context.toString().contains("CARD_LORE"));

        ProviderSettings settings = ProviderSettings.create(
                "https://api.example.com/v1/chat/completions",
                "test-model",
                "sk-test-1234",
                false);
        ProviderRequest request = new PromptBuilder().build(PromptInput.builder(
                        settings, "Mira", ConversationMemory.empty(), "Tell me about the tower.", "Speak warmly.")
                .card(context.card())
                .lore(context.lore())
                .build());

        String systemPrompt = request.messages().getFirst().content();
        assertTrue(systemPrompt.contains("CARD_LORE: Mira guards the bell tower."));
        assertTrue(systemPrompt.contains("NPC_LORE: Stone stairs."));
        assertTrue(systemPrompt.contains("GLOBAL_LORE: Northern winds."));
        // PromptBuilder puts highest priority closest to the conversation (global before NPC before card).
        assertTrue(systemPrompt.indexOf("GLOBAL_LORE") < systemPrompt.indexOf("NPC_LORE"));
        assertTrue(systemPrompt.indexOf("NPC_LORE") < systemPrompt.indexOf("CARD_LORE"));
    }

    @Test
    void cutEntriesOutsidePromptBudgetDoNotEnterCooldown() {
        // Entry 0 (order 100) takes 12,000 chars -> fits (<= 16,384).
        // Entry 1 (order 50) takes 6,000 chars -> cut by character budget (12,000 + 6,000 > 16,384), has cooldown=5.
        LorebookEntry big = new LorebookEntry(
                "big",
                0,
                List.of("alpha"),
                List.of(),
                "A".repeat(8_000),
                100,
                true,
                false,
                false,
                LorebookEntry.SecondaryKeyLogic.AND_ANY,
                new LorebookEntry.MatchOptions(false, false, false, 3),
                new LorebookEntry.Insertion(0, 0, LorebookEntry.SourceRole.SYSTEM, ""),
                new LorebookEntry.ActivationState(100, 0, 0, 0, "", 1),
                new LorebookEntry.RecursionOptions(false, false, false, false));
        LorebookEntry big2 = new LorebookEntry(
                "big2",
                1,
                List.of("alpha"),
                List.of(),
                "B".repeat(8_000),
                90,
                true,
                false,
                false,
                LorebookEntry.SecondaryKeyLogic.AND_ANY,
                new LorebookEntry.MatchOptions(false, false, false, 3),
                new LorebookEntry.Insertion(0, 0, LorebookEntry.SourceRole.SYSTEM, ""),
                new LorebookEntry.ActivationState(100, 0, 0, 0, "", 1),
                new LorebookEntry.RecursionOptions(false, false, false, false));
        LorebookEntry cut = new LorebookEntry(
                "cut",
                2,
                List.of("alpha", "beta"),
                List.of(),
                "C".repeat(1_000),
                50,
                true,
                false,
                false,
                LorebookEntry.SecondaryKeyLogic.AND_ANY,
                new LorebookEntry.MatchOptions(false, false, false, 3),
                new LorebookEntry.Insertion(0, 0, LorebookEntry.SourceRole.SYSTEM, ""),
                new LorebookEntry.ActivationState(100, 0, 5, 0, "", 1),
                new LorebookEntry.RecursionOptions(false, false, false, false));

        Lorebook book = new Lorebook(
                LorebookSourceFormat.CLASSIC_WORLD_INFO,
                CompatibilityProfile.SILLY_TAVERN,
                0,
                3,
                false,
                0,
                List.of(big, big2, cut));

        LorebookEvaluator evaluator = new LorebookEvaluator(new Random(1));
        List<PromptLoreEntry> turn1 = LorebookContextResolver.resolve(List.of(book), List.of("alpha"), evaluator, 1);
        assertEquals(2, turn1.size());

        // Turn 2: only "beta" triggers "cut". Since "cut" was excluded by budget on turn 1, it must NOT be on cooldown.
        List<PromptLoreEntry> turn2 = LorebookContextResolver.resolve(List.of(book), List.of("beta"), evaluator, 2);
        assertEquals(1, turn2.size());
        assertEquals("C".repeat(1_000), turn2.getFirst().content());

        // Turn 3: now "cut" actually entered the prompt on turn 2, so it IS on cooldown.
        List<PromptLoreEntry> turn3 = LorebookContextResolver.resolve(List.of(book), List.of("beta"), evaluator, 3);
        assertTrue(turn3.isEmpty());
    }

    @Test
    void enforcesMaxPromptLoreEntriesCapOf32() {
        ArrayList<LorebookEntry> entries = new ArrayList<>();
        for (int i = 0; i < LorebookLimits.MAX_PROMPT_LORE_ENTRIES + 8; i++) {
            entries.add(new LorebookEntry(
                    "e" + i,
                    i,
                    List.of("key"),
                    List.of(),
                    "Short lore " + i,
                    100 - i,
                    true,
                    false,
                    false,
                    LorebookEntry.SecondaryKeyLogic.AND_ANY,
                    new LorebookEntry.MatchOptions(false, false, false, 3),
                    new LorebookEntry.Insertion(0, 0, LorebookEntry.SourceRole.SYSTEM, ""),
                    new LorebookEntry.ActivationState(100, 0, 0, 0, "", 1),
                    new LorebookEntry.RecursionOptions(false, false, false, false)));
        }
        Lorebook book = new Lorebook(
                LorebookSourceFormat.CLASSIC_WORLD_INFO,
                CompatibilityProfile.SILLY_TAVERN,
                0,
                3,
                false,
                0,
                entries);

        List<PromptLoreEntry> resolved = LorebookContextResolver.resolve(List.of(book), List.of("key"));
        assertEquals(LorebookLimits.MAX_PROMPT_LORE_ENTRIES, resolved.size());
    }
}
