package dev.lohrel.plasticmemories.core.persona;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.lohrel.plasticmemories.core.memory.ConversationMemoryKey;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PersonaStoreTest {

    private static final ConversationMemoryKey FIXTURE_NPC = new ConversationMemoryKey(
            "singleplayer:/worlds/Test",
            UUID.fromString("00000000-0000-0000-0000-00000000000a"),
            UUID.fromString("00000000-0000-0000-0000-000000000001"));

    @Test
    void loadsFrozenV1CompatFixtureAndRedactsPersonaToString() throws Exception {
        Path temp = Files.createTempFile("personas-v1-", ".json");
        try (InputStream in = getClass().getResourceAsStream("/compat/personas_v1.json")) {
            Files.write(temp, in.readAllBytes());
        }
        try {
            PersonaStore store = new PersonaStore(temp);
            assertEquals(2, store.list().size());
            assertEquals("Alex", store.active().orElseThrow().name());
            assertEquals("The Knight", store.personaFor(FIXTURE_NPC).orElseThrow().name());

            String rendered = store.active().orElseThrow().toString();
            assertFalse(rendered.contains("Alex"));
            assertFalse(rendered.contains("farmer"));
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    @Test
    void preservesUnknownFieldsUnreadableEntriesAndIsolatesPerPlayer(@TempDir Path tempDir) throws Exception {
        Path playerAFile = tempDir.resolve("playerA/personas.json");
        Files.createDirectories(playerAFile.getParent());
        Files.writeString(
                playerAFile,
                """
                {
                  "version": 1,
                  "futureField": 42,
                  "personas": [
                    {"id": "11111111-1111-1111-1111-111111111111", "name": "Lohrel", "description": "Traveler", "futurePersonaTag": "keep"},
                    {"id": "not-a-uuid", "name": "FutureEntry", "description": "Keep unchanged"}
                  ],
                  "active": "11111111-1111-1111-1111-111111111111",
                  "npcLocks": []
                }
                """);

        PersonaStore storeA = new PersonaStore(playerAFile);
        PersonaStore storeB = new PersonaStore(tempDir.resolve("playerB/personas.json"));

        Persona second = storeA.create("Ranger", "Quiet tracker");
        assertEquals(2, storeA.list().size());
        assertEquals(Optional.of(second), storeA.cycleActive());
        assertTrue(storeB.list().isEmpty());
        assertTrue(storeB.active().isEmpty());

        JsonObject saved = JsonParser.parseString(Files.readString(playerAFile)).getAsJsonObject();
        assertEquals(42, saved.get("futureField").getAsInt());
        assertEquals(3, saved.getAsJsonArray("personas").size());
        assertEquals("keep", saved.getAsJsonArray("personas").get(0).getAsJsonObject().get("futurePersonaTag").getAsString());
    }
}
