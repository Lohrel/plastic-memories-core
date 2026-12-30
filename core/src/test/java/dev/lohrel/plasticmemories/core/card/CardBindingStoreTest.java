package dev.lohrel.plasticmemories.core.card;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.lohrel.plasticmemories.core.memory.ConversationMemoryKey;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class CardBindingStoreTest {

    private static final ConversationMemoryKey FIXTURE_KEY = new ConversationMemoryKey(
            "singleplayer:/worlds/Test",
            UUID.fromString("00000000-0000-0000-0000-00000000000a"),
            UUID.fromString("00000000-0000-0000-0000-000000000001"));

    @Test
    void loadsFrozenV1CompatFixture() throws Exception {
        Path temp = Files.createTempFile("card-bindings-v1-", ".json");
        try (InputStream in = getClass().getResourceAsStream("/compat/card_bindings_v1.json")) {
            Files.write(temp, in.readAllBytes());
        }
        try {
            CardBindingStore store = new CardBindingStore(temp);
            assertEquals(Optional.of("seraphina.png"), store.boundFile(FIXTURE_KEY));
            assertEquals(Map.of(), store.edits(FIXTURE_KEY));
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    @Test
    void preservesUnknownTopLevelFieldsAndLegacyEditKeysAcrossSave(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("card-bindings.json");
        Files.writeString(
                file,
                """
                {
                  "version": 1,
                  "futureTopLevel": "keep-me",
                  "bindings": [
                    {
                      "worldIdentity": "singleplayer:/worlds/Test",
                      "playerId": "00000000-0000-0000-0000-00000000000a",
                      "npcId": "00000000-0000-0000-0000-000000000001",
                      "file": "seraphina.png",
                      "edits": {
                        "example_dialogue": "Legacy voice note",
                        "first_message": "Legacy dead field preserved",
                        "system_prompt": "Legacy prompt preserved"
                      }
                    }
                  ]
                }
                """);

        CardBindingStore store = new CardBindingStore(file);
        assertEquals("Legacy voice note", store.edits(FIXTURE_KEY).get(CardField.SPEECH_STYLE));

        store.saveEdits(FIXTURE_KEY, Map.of(CardField.NOTES, "New private note"));

        JsonObject saved = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals("keep-me", saved.get("futureTopLevel").getAsString());
        JsonObject edits = saved.getAsJsonArray("bindings").get(0).getAsJsonObject().getAsJsonObject("edits");
        assertEquals("New private note", edits.get("notes").getAsString());
        assertEquals("Legacy dead field preserved", edits.get("first_message").getAsString());
        assertEquals("Legacy prompt preserved", edits.get("system_prompt").getAsString());
    }

    @Test
    void isolatesSeparatePlayersWithDistinctStores(@TempDir Path tempDir) throws Exception {
        CardBindingStore playerA = new CardBindingStore(tempDir.resolve("playerA/card-bindings.json"));
        CardBindingStore playerB = new CardBindingStore(tempDir.resolve("playerB/card-bindings.json"));
        ConversationMemoryKey keyA = new ConversationMemoryKey("server:main", UUID.randomUUID(), UUID.randomUUID());
        ConversationMemoryKey keyB = new ConversationMemoryKey("server:main", UUID.randomUUID(), keyA.npcId());

        playerA.bind(keyA, "seraphina.json");
        playerA.saveEdits(keyA, Map.of(CardField.NOTES, "Player A secret"));

        assertEquals(Optional.of("seraphina.json"), playerA.boundFile(keyA));
        assertTrue(playerB.boundFile(keyB).isEmpty());
        assertTrue(playerB.edits(keyB).isEmpty());
    }

    @Test
    void rejectsUnsafeFilenamesOnBindAndOnTamperedStoredJson(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("card-bindings.json");
        CardBindingStore store = new CardBindingStore(file);
        assertThrows(IllegalArgumentException.class, () -> store.bind(FIXTURE_KEY, "C:evil.json"));
        assertThrows(IllegalArgumentException.class, () -> store.bind(FIXTURE_KEY, "bad\nname.json"));
        assertThrows(IllegalArgumentException.class, () -> store.bind(FIXTURE_KEY, "a".repeat(256)));

        Files.writeString(
                file,
                """
                {
                  "version": 1,
                  "bindings": [
                    {
                      "worldIdentity": "singleplayer:/worlds/Test",
                      "playerId": "00000000-0000-0000-0000-00000000000a",
                      "npcId": "00000000-0000-0000-0000-000000000001",
                      "file": "../outside.json"
                    }
                  ]
                }
                """);
        assertTrue(store.boundFile(FIXTURE_KEY).isEmpty());
        assertTrue(Files.list(tempDir).anyMatch(p -> p.getFileName().toString().contains(".unreadable-")));
    }
}
