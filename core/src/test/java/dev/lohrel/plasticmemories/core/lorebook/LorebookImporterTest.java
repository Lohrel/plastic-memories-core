package dev.lohrel.plasticmemories.core.lorebook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class LorebookImporterTest {

    @Test
    void importsClassicWorldInfoObjectAndArrayFormats() {
        String objectJson = """
                {
                  "scan_depth": 5,
                  "recursive_scanning": true,
                  "max_recursion_steps": 4,
                  "entries": {
                    "0": {
                      "key": ["dragon", "wyrm"],
                      "keysecondary": ["mountain"],
                      "content": "Dragons slumber beneath the peaks.",
                      "order": 90,
                      "disable": false,
                      "constant": false,
                      "selective": true,
                      "selectiveLogic": 3,
                      "caseSensitive": true,
                      "matchWholeWords": true,
                      "position": 4,
                      "depth": 2,
                      "role": 0,
                      "probability": 75,
                      "sticky": 2,
                      "cooldown": 3,
                      "delay": 1,
                      "group": "beasts",
                      "groupWeight": 50,
                      "recursive": true
                    }
                  }
                }
                """;
        LorebookImportResult objectResult =
                LorebookImporter.importBytes("world.json", objectJson.getBytes(StandardCharsets.UTF_8));
        assertTrue(objectResult.activationPossible());
        assertFalse(objectResult.characterCardDetected());
        assertEquals(LorebookSourceFormat.CLASSIC_WORLD_INFO, objectResult.format());
        assertEquals(CompatibilityProfile.SILLY_TAVERN, objectResult.profile());
        Lorebook book = objectResult.lorebook().orElseThrow();
        assertEquals(5, book.defaultScanDepth());
        assertTrue(book.recursiveScanning());
        assertEquals(4, book.maxRecursionSteps());
        assertEquals(1, book.entries().size());
        LorebookEntry entry = book.entries().getFirst();
        assertEquals(LorebookEntry.SecondaryKeyLogic.AND_ALL, entry.secondaryKeyLogic());
        assertTrue(entry.matchOptions().caseSensitive());
        assertTrue(entry.matchOptions().wholeWord());
        assertEquals(75, entry.activationState().probabilityPercent());
        assertEquals(2, entry.activationState().stickyTurns());
        assertEquals(3, entry.activationState().cooldownTurns());
        assertEquals(1, entry.activationState().delayTurns());
        assertEquals("beasts", entry.activationState().group());
        assertEquals(50, entry.activationState().groupWeight());

        String arrayJson = """
                {
                  "entries": [
                    {
                      "id": "river",
                      "keys": ["river"],
                      "content": "The river floods every spring.",
                      "enabled": true,
                      "position": 1
                    }
                  ]
                }
                """;
        LorebookImportResult arrayResult =
                LorebookImporter.importBytes("array.json", arrayJson.getBytes(StandardCharsets.UTF_8));
        assertTrue(arrayResult.activationPossible());
        assertEquals("river", arrayResult.lorebook().orElseThrow().entries().getFirst().id());
    }

    @Test
    void importsMarinaraLorebookWithMarinaraProfileAndStringRoles() {
        String json = """
                {
                  "type": "marinara_lorebook",
                  "version": 1,
                  "data": {
                    "entries": [
                      {
                        "id": "tavern",
                        "keys": ["tavern"],
                        "secondaryKeys": ["ale"],
                        "selective": true,
                        "selectiveLogic": "not",
                        "content": "The Oak and Kettle never closes.",
                        "position": 2,
                        "depth": 3,
                        "role": "assistant"
                      }
                    ]
                  }
                }
                """;
        LorebookImportResult result =
                LorebookImporter.importBytes("marinara.json", json.getBytes(StandardCharsets.UTF_8));
        assertTrue(result.activationPossible());
        assertEquals(LorebookSourceFormat.MARINARA_LOREBOOK, result.format());
        assertEquals(CompatibilityProfile.MARINARA, result.profile());
        LorebookEntry entry = result.lorebook().orElseThrow().entries().getFirst();
        assertEquals(LorebookEntry.SecondaryKeyLogic.NOT_ANY, entry.secondaryKeyLogic());
        assertEquals(LorebookEntry.SourceRole.ASSISTANT, entry.insertion().role());
        assertTrue(entry.placementFor(CompatibilityProfile.MARINARA).isPresent());
        assertTrue(entry.placementFor(CompatibilityProfile.SILLY_TAVERN).isEmpty());
    }

    @Test
    void flattensEmbeddedCharacterBookExtensionsAndUseProbabilityFalse() {
        String cardJson = """
                {
                  "spec": "chara_card_v2",
                  "spec_version": "2.0",
                  "data": {
                    "name": "Mira",
                    "description": "Archivist.",
                    "character_book": {
                      "scan_depth": 4,
                      "recursive_scanning": true,
                      "entries": [
                        {
                          "keys": ["archive"],
                          "content": "The archive has three locked wings.",
                          "position": "after_char",
                          "insertion_order": 42,
                          "extensions": {
                            "position": 4,
                            "depth": 2,
                            "role": 1,
                            "useProbability": false,
                            "probability": 5,
                            "selectiveLogic": 2,
                            "match_whole_words": true,
                            "sticky": 3
                          }
                        },
                        {
                          "keys": ["gate"],
                          "content": "Before-char lore.",
                          "position": "before_char"
                        }
                      ]
                    }
                  }
                }
                """;
        JsonObject root = JsonParser.parseString(cardJson).getAsJsonObject();
        Optional<Lorebook> embedded = LorebookImporter.parseEmbeddedLorebook(root);
        assertTrue(embedded.isPresent());
        Lorebook book = embedded.get();
        assertEquals(LorebookSourceFormat.CHARACTER_CARD_V2, book.format());
        assertEquals(2, book.entries().size());

        LorebookEntry first = book.entries().get(0);
        assertEquals(42, first.order());
        assertEquals(4, first.insertion().sourcePosition());
        assertEquals(2, first.insertion().depth());
        assertEquals(LorebookEntry.SourceRole.USER, first.insertion().role());
        assertEquals(100, first.activationState().probabilityPercent());
        assertEquals(LorebookEntry.SecondaryKeyLogic.NOT_ANY, first.secondaryKeyLogic());
        assertTrue(first.matchOptions().wholeWord());
        assertEquals(3, first.activationState().stickyTurns());

        LorebookEntry second = book.entries().get(1);
        assertEquals(0, second.insertion().sourcePosition());

        // Standalone LorebookImporter flags character cards rather than treating them as standalone lorebooks.
        LorebookImportResult cardImport =
                LorebookImporter.importBytes("mira.json", cardJson.getBytes(StandardCharsets.UTF_8));
        assertTrue(cardImport.characterCardDetected());
        assertFalse(cardImport.activationPossible());
        assertTrue(cardImport.lorebook().isPresent());
        assertEquals(2, cardImport.acceptedEntryCount());
    }

    @Test
    void skipsBadRegexAndUnsupportedEntriesWithDiagnosticsWithoutCrashing() {
        String json = """
                {
                  "entries": [
                    {
                      "keys": ["valid"],
                      "content": "Valid entry.",
                      "position": 0
                    },
                    {
                      "keys": ["pattern"],
                      "content": "Regex entry skipped.",
                      "useRegex": true,
                      "position": 0
                    },
                    {
                      "keys": ["outlet"],
                      "content": "Unsupported placement.",
                      "position": 7
                    },
                    {
                      "keys": ["bad-prob"],
                      "content": "Out of range probability.",
                      "probability": 250
                    },
                    "not-an-object"
                  ]
                }
                """;
        LorebookImportResult result =
                LorebookImporter.importBytes("mixed.json", json.getBytes(StandardCharsets.UTF_8));
        assertTrue(result.activationPossible());
        assertEquals(3, result.acceptedEntryCount());
        assertEquals(2, result.rejectedEntryCount());
        // 2 rejected + 1 regex + 1 unsupported placement = 4 skipped.
        assertEquals(4, result.skippedEntryCount());
        assertTrue(result.diagnostics().stream()
                .anyMatch(d -> d.code() == LorebookImportResult.DiagnosticCode.UNSUPPORTED_REGEX));
        assertTrue(result.diagnostics().stream()
                .anyMatch(d -> d.code() == LorebookImportResult.DiagnosticCode.UNSUPPORTED_FEATURE));
        assertTrue(result.diagnostics().stream()
                .anyMatch(d -> d.code() == LorebookImportResult.DiagnosticCode.INVALID_ENTRY));
    }

    @Test
    void rejectsSymlinksAndOversizedInputFailClosed(@TempDir Path tempDir) throws Exception {
        Path secret = tempDir.resolve("secret.json");
        Files.writeString(secret, "{\"entries\":[{\"keys\":[\"k\"],\"content\":\"TOP_SECRET_LORE\"}]}");
        Path link = tempDir.resolve("link.json");
        Files.createSymbolicLink(link, secret);

        LorebookImportResult symlinkResult = LorebookImporter.importArtifact(link);
        assertFalse(symlinkResult.activationPossible());
        assertTrue(symlinkResult.lorebook().isEmpty());
        assertEquals(
                LorebookImportResult.DiagnosticCode.INPUT_READ_FAILED,
                symlinkResult.diagnostics().getFirst().code());

        byte[] oversized = new byte[LorebookLimits.MAX_RAW_INPUT_BYTES + 1];
        LorebookImportResult oversizedResult = LorebookImporter.importBytes("huge.json", oversized);
        assertFalse(oversizedResult.activationPossible());
        assertEquals(
                LorebookImportResult.DiagnosticCode.INPUT_TOO_LARGE,
                oversizedResult.diagnostics().getFirst().code());
    }

    @Test
    void toStringRedactsPrivateEntryContentAndKeywords() {
        String secretContent = "PRIVATE_LORE_SECRET_999";
        String secretKey = "SECRET_KEYWORD_888";
        String json = """
                {
                  "entries": [
                    {
                      "id": "e1",
                      "keys": ["%s"],
                      "content": "%s",
                      "position": 0
                    }
                  ]
                }
                """.formatted(secretKey, secretContent);
        LorebookImportResult result =
                LorebookImporter.importBytes("lore.json", json.getBytes(StandardCharsets.UTF_8));
        Lorebook book = result.lorebook().orElseThrow();
        LorebookEntry entry = book.entries().getFirst();

        assertFalse(entry.toString().contains(secretContent));
        assertFalse(entry.toString().contains(secretKey));
        assertFalse(book.toString().contains(secretContent));
        assertFalse(result.toString().contains(secretContent));
    }

    @Test
    void importsNamedDescribedWorldInfoAsLorebookAndSanitizesFilename() {
        String json = """
                {
                  "name": "Northern Realms",
                  "description": "World Info with top-level metadata.",
                  "scan_depth": 8,
                  "recursive_scanning": true,
                  "entries": [
                    {
                      "id": "a",
                      "keys": ["castle"],
                      "content": "The castle holds the crown."
                    },
                    {
                      "id": "b",
                      "keys": ["crown"],
                      "content": "The crown is silver.",
                      "prevent_recursion": true
                    }
                  ]
                }
                """;
        LorebookImportResult result =
                LorebookImporter.importBytes("evil/\n\rname.json", json.getBytes(StandardCharsets.UTF_8));
        assertTrue(result.activationPossible());
        assertFalse(result.characterCardDetected());
        assertEquals(LorebookSourceFormat.CLASSIC_WORLD_INFO, result.format());
        assertEquals("evilname.json", result.sourceFilename());
        Lorebook book = result.lorebook().orElseThrow();
        assertEquals(8, book.defaultScanDepth());
        assertEquals(8, book.entries().get(0).matchOptions().scanDepth());
        assertTrue(book.entries().get(0).recursionOptions().recursive());
        assertTrue(book.entries().get(1).recursionOptions().preventRecursion());

        // Real ST lorebook with recursive_scanning: true and NO per-entry "recursive" flag triggers recursion!
        List<LorebookEntry> evaluated = LorebookEvaluator.evaluate(book, List.of("castle"));
        assertEquals(2, evaluated.size());
    }

    @Test
    void deduplicatesAndBoundsDiagnosticsOnHostileExcessEntries() {
        StringBuilder json = new StringBuilder("{\"entries\":[");
        for (int i = 0; i < LorebookLimits.MAX_ENTRIES_PER_LOREBOOK + 50; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"keys\":[\"k").append(i).append("\"],\"content\":\"c\"}");
        }
        json.append("]}");

        LorebookImportResult result =
                LorebookImporter.importBytes("huge-entries.json", json.toString().getBytes(StandardCharsets.UTF_8));
        assertTrue(result.activationPossible());
        assertEquals(LorebookLimits.MAX_ENTRIES_PER_LOREBOOK, result.acceptedEntryCount());
        assertEquals(50, result.rejectedEntryCount());
        assertEquals(1, result.diagnostics().size());
        assertEquals(
                LorebookImportResult.DiagnosticCode.ENTRY_LIMIT_EXCEEDED,
                result.diagnostics().getFirst().code());
    }
}
