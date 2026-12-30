package dev.lohrel.plasticmemories.core.lorebook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.lohrel.plasticmemories.core.memory.ConversationMemoryKey;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class LorebookLibraryAndInboxTest {

    @Test
    void loadsFrozenCompatV1LibraryDropsLegacyCardsAndPreservesUnknownFields(@TempDir Path tempDir) throws Exception {
        try (InputStream stream = getClass().getResourceAsStream("/compat/lorebook_library_v1.json")) {
            byte[] fixture = stream.readAllBytes();
            Files.write(tempDir.resolve("library.json"), fixture);
        }

        LorebookLibraryStore store = new LorebookLibraryStore(tempDir);
        List<LorebookLibraryStore.ArtifactSummary> summaries = store.listArtifacts();
        // Legacy "warden.json" character card artifact is skipped; "world.json" survives and stays globally active.
        assertEquals(1, summaries.size());
        assertEquals("world.json", summaries.getFirst().sourceFilename());
        assertTrue(summaries.getFirst().globallyActive());

        ConversationMemoryKey key = new ConversationMemoryKey(
                "singleplayer:/worlds/Test",
                UUID.fromString("00000000-0000-0000-0000-00000000000a"),
                UUID.fromString("00000000-0000-0000-0000-000000000001"));
        List<Lorebook> active = store.activeLorebooks(key);
        assertEquals(1, active.size());
        assertEquals("Dragons sleep under the mountain.", active.getFirst().entries().getFirst().content());

        // Inject a legacy profile name + unknown top-level field, reload, save, and verify migration + preservation.
        JsonObject raw = JsonParser.parseString(Files.readString(tempDir.resolve("library.json"))).getAsJsonObject();
        raw.addProperty("futureExtension", "keep-me");
        raw.getAsJsonArray("artifacts").get(0).getAsJsonObject().addProperty("profile", "CHUB");
        raw.getAsJsonArray("artifacts").get(0).getAsJsonObject()
                .getAsJsonObject("lorebook").addProperty("profile", "PLASTIC_MEMORIES");
        Files.writeString(tempDir.resolve("library.json"), raw.toString());

        assertEquals(CompatibilityProfile.SILLY_TAVERN, store.listArtifacts().getFirst().profile());
        UUID extraId = store.store(sampleLorebook("extra.json", "river", "The river runs north."));
        assertTrue(store.remove(extraId));

        JsonObject resaved = JsonParser.parseString(Files.readString(tempDir.resolve("library.json"))).getAsJsonObject();
        assertEquals("keep-me", resaved.get("futureExtension").getAsString());
        assertFalse(resaved.has("bindings"));
    }

    @Test
    void supportsStoreIfAbsentGlobalAndNpcBindingsDeduplicationRemovalAndPlayerIsolation(@TempDir Path tempDir)
            throws Exception {
        LorebookLibraryStore playerA = new LorebookLibraryStore(tempDir.resolve("player-a"));
        LorebookLibraryStore playerB = new LorebookLibraryStore(tempDir.resolve("player-b"));

        UUID npc = UUID.randomUUID();
        ConversationMemoryKey keyA = new ConversationMemoryKey("hytale:world-1", UUID.randomUUID(), npc);
        ConversationMemoryKey keyB = new ConversationMemoryKey("hytale:world-1", UUID.randomUUID(), npc);

        LorebookImportResult globalBook = sampleLorebook("global.json", "kingdom", "Global kingdom lore.");
        LorebookImportResult npcBook = sampleLorebook("npc.json", "guild", "NPC guild lore.");

        UUID globalId = playerA.storeIfAbsent(globalBook).orElseThrow();
        assertTrue(playerA.storeIfAbsent(globalBook).isEmpty());
        UUID npcId = playerA.store(npcBook);

        // Inactive by default.
        assertTrue(playerA.activeLorebooks(keyA).isEmpty());

        playerA.activateGlobal(globalId);
        playerA.bindLorebook(keyA, npcId);
        // Also bind the global book to the NPC -> activeLorebooks must deduplicate and place NPC-bound first.
        playerA.bindLorebook(keyA, globalId);

        List<Lorebook> activeA = playerA.activeLorebooks(keyA);
        assertEquals(2, activeA.size());
        assertEquals("NPC guild lore.", activeA.get(0).entries().getFirst().content());
        assertEquals("Global kingdom lore.", activeA.get(1).entries().getFirst().content());

        // Player B is completely isolated from Player A's global and NPC lorebooks.
        assertTrue(playerB.activeLorebooks(keyB).isEmpty());

        // Removing an artifact cleans up both globalActive and npcLorebooks.
        assertTrue(playerA.remove(globalId));
        assertFalse(playerA.remove(globalId));
        assertEquals(1, playerA.activeLorebooks(keyA).size());

        // Rejects character cards.
        String cardJson = "{\"spec\":\"chara_card_v2\",\"data\":{\"name\":\"Mira\",\"description\":\"Archivist\"}}";
        LorebookImportResult card = LorebookImporter.importBytes("mira.json", cardJson.getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> playerA.store(card));
    }

    @Test
    void autoImporterCountsCardsSkipsSymlinksAndRejectsSymlinkedInboxRoot(@TempDir Path tempDir) throws Exception {
        Path inboxDir = tempDir.resolve("inbox");
        Files.createDirectories(inboxDir);
        Files.writeString(
                inboxDir.resolve("world.json"),
                "{\"entries\":[{\"keys\":[\"sun\"],\"content\":\"The sun rises in the east.\"}]}");
        Files.writeString(
                inboxDir.resolve("card.json"),
                "{\"spec\":\"chara_card_v2\",\"data\":{\"name\":\"Mira\",\"description\":\"Archivist\"}}");
        Files.writeString(inboxDir.resolve("broken.json"), "{not-json");

        Path outside = tempDir.resolve("outside.json");
        Files.writeString(outside, "{\"entries\":[{\"keys\":[\"secret\"],\"content\":\"SECRET_OUTSIDE\"}]}");
        Files.createSymbolicLink(inboxDir.resolve("escape.json"), outside);

        LorebookInbox inbox = new LorebookInbox(inboxDir);
        LorebookLibraryStore library = new LorebookLibraryStore(tempDir.resolve("library"));

        LorebookAutoImporter.ImportReport first = LorebookAutoImporter.scanAndImport(inbox, library);
        assertEquals(1, first.importedCount());
        assertEquals(0, first.alreadyKnownCount());
        assertEquals(1, first.rejectedCount());
        assertEquals(0, first.failedCount());
        assertEquals(1, first.characterCardCount());
        assertEquals(List.of("world.json"), library.listArtifacts().stream()
                .map(LorebookLibraryStore.ArtifactSummary::sourceFilename).toList());

        LorebookAutoImporter.ImportReport second = LorebookAutoImporter.scanAndImport(inbox, library);
        assertEquals(0, second.importedCount());
        assertEquals(1, second.alreadyKnownCount());

        // Symlinked ancestor directory for inbox fails closed with empty file list.
        Path linkedDir = tempDir.resolve("linked-inbox");
        Files.createSymbolicLink(linkedDir, inboxDir);
        assertTrue(new LorebookInbox(linkedDir).files().isEmpty());
    }

    private static LorebookImportResult sampleLorebook(String filename, String key, String content) {
        String json = "{\"entries\":[{\"keys\":[\"" + key + "\"],\"content\":\"" + content + "\"}]}";
        return LorebookImporter.importBytes(filename, json.getBytes(StandardCharsets.UTF_8));
    }
}
