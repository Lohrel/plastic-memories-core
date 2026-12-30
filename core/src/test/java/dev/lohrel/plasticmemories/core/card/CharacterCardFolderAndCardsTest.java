package dev.lohrel.plasticmemories.core.card;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.lohrel.plasticmemories.core.memory.ConversationMemoryKey;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class CharacterCardFolderAndCardsTest {

    @Test
    void listsCardsReadsCharxPortraitRejectsSymlinksAndAppliesNonDestructiveEdits(@TempDir Path tempDir)
            throws Exception {
        Path cardsDir = Files.createDirectory(tempDir.resolve("cards"));
        Files.writeString(
                cardsDir.resolve("aria.json"),
                "{\"name\":\"Aria\",\"description\":\"Alchemist\",\"personality\":\"Kind\",\"speech_style\":\"Warm\"}");

        byte[] iconBytes = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47};
        ByteArrayOutputStream zipOut = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(zipOut, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry("card.json"));
            zip.write("""
                    {
                      "spec": "chara_card_v3",
                      "data": {
                        "name": "Bram",
                        "assets": [{"type":"icon","name":"main","uri":"embedded://icons/main.png"}]
                      }
                    }
                    """.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("icons/main.png"));
            zip.write(iconBytes);
            zip.closeEntry();
        }
        Files.write(cardsDir.resolve("bram.charx"), zipOut.toByteArray());

        Path outside = Files.writeString(tempDir.resolve("outside.json"), "{\"name\":\"Sneaky\"}");
        Files.createSymbolicLink(cardsDir.resolve("link.json"), outside);

        CharacterCardFolder folder = new CharacterCardFolder(cardsDir);
        List<CharacterCardFolder.CardFile> listed = folder.list();
        assertEquals(List.of("aria.json", "bram.charx"), listed.stream().map(CharacterCardFolder.CardFile::fileName).toList());
        assertEquals(Optional.empty(), folder.find("link.json"));
        assertEquals(Optional.empty(), folder.find("../outside.json"));
        assertEquals(Optional.empty(), folder.readPortrait("link.json"));
        assertEquals(Optional.empty(), folder.readPortrait("../outside.json"));
        assertArrayEquals(iconBytes, folder.readPortrait("bram.charx").orElseThrow());

        CardBindingStore bindings = new CardBindingStore(tempDir.resolve("card-bindings.json"));
        CharacterCards cards = new CharacterCards(folder, bindings);
        ConversationMemoryKey key = new ConversationMemoryKey("world:1", UUID.randomUUID(), UUID.randomUUID());

        cards.bind(key, "aria.json");
        cards.saveEdits(key, Map.of(CardField.NOTES, "Loves tea", CardField.PERSONALITY, "Kind"));
        CharacterCards.EditableCard editable = cards.editableCard(key).orElseThrow();
        assertEquals("Loves tea", editable.card().notes());
        assertEquals("", editable.fromFile().notes());
        assertEquals(Set.of(CardField.NOTES), editable.edited());

        cards.resetEdits(key);
        assertEquals(Set.of(), cards.editableCard(key).orElseThrow().edited());
        assertTrue(cards.boundCard(key).orElseThrow().notes().isEmpty());
    }

    @Test
    void rejectsSymlinkedAncestorDirectoryOnListAndFind(@TempDir Path tempDir) throws Exception {
        Path realParent = Files.createDirectory(tempDir.resolve("realParent"));
        Path realCards = Files.createDirectory(realParent.resolve("cards"));
        Files.writeString(realCards.resolve("aria.json"), "{\"name\":\"Aria\"}");

        Path symlinkedParent = Files.createSymbolicLink(tempDir.resolve("linkedParent"), realParent);
        CharacterCardFolder folder = new CharacterCardFolder(symlinkedParent.resolve("cards"));

        assertTrue(folder.list().isEmpty());
        assertEquals(Optional.empty(), folder.find("aria.json"));
        assertEquals(Optional.empty(), folder.readPortrait("aria.json"));
    }
}
