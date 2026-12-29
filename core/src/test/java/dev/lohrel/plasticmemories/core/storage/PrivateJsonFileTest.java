package dev.lohrel.plasticmemories.core.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PrivateJsonFileTest {
    @TempDir
    Path directory;

    @Test
    void missingFileReadsAsEmptyWithoutCreatingAnything() throws Exception {
        Path file = directory.resolve("data.json");

        assertTrue(PrivateJsonFile.read(file, 1_024, json -> "parsed").isEmpty());
        assertEquals(List.of(), listFiles());
    }

    @Test
    void writeThenReadRoundTripsInAnOwnerOnlyFileAndDirectory() throws Exception {
        Path nested = directory.resolve("nested");
        Path file = nested.resolve("data.json");

        PrivateJsonFile.write(file, "{\"version\":1,\"value\":\"hello\"}");

        assertEquals(Optional.of("hello"), PrivateJsonFile.read(file, 1_024, json -> json.get("value").getAsString()));
        if (Files.getFileStore(file).supportsFileAttributeView("posix")) {
            assertEquals(
                    Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                    Files.getPosixFilePermissions(file));
            assertEquals(
                    Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE),
                    Files.getPosixFilePermissions(nested));
        }
        try (Stream<Path> remaining = Files.list(nested)) {
            assertTrue(remaining.noneMatch(p -> p.getFileName().toString().endsWith(".tmp")));
        }
    }

    @Test
    void appendLineCreatesOwnerOnlyFileAndAppends() throws Exception {
        Path file = directory.resolve("lines.jsonl");

        PrivateJsonFile.appendLine(file, "{\"a\":1}");
        PrivateJsonFile.appendLine(file, "{\"a\":2}");

        assertEquals(List.of("{\"a\":1}", "{\"a\":2}"), Files.readAllLines(file, StandardCharsets.UTF_8));
        if (Files.getFileStore(file).supportsFileAttributeView("posix")) {
            assertEquals(
                    Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                    Files.getPosixFilePermissions(file));
        }
    }

    @Test
    void corruptFutureAndOversizedFilesAreSetAsideWithoutOverwriting() throws Exception {
        Path file = directory.resolve("data.json");
        Files.writeString(file, "not json");
        assertTrue(PrivateJsonFile.read(file, 1_024, json -> "parsed").isEmpty());
        assertTrue(Files.notExists(file));

        Files.writeString(file, "{\"version\":99}");
        assertTrue(PrivateJsonFile.read(file, 1_024, json -> {
            PrivateJsonFile.requireVersion(json, 1);
            return "parsed";
        }).isEmpty());

        Files.writeString(file, "{\"version\":1,\"padding\":\"" + "x".repeat(2_000) + "\"}");
        assertTrue(PrivateJsonFile.read(file, 1_024, json -> "parsed").isEmpty());

        List<Path> backups = listFiles().stream()
                .filter(p -> p.getFileName().toString().startsWith("data.json.unreadable-"))
                .toList();
        assertEquals(3, backups.size(), "each unreadable file must get its own backup without overwriting earlier ones");
    }

    @Test
    void setAsideNeverOverwritesAnExistingBackupAtTheSameTimestamp() throws Exception {
        Path file = directory.resolve("data.json");
        Files.writeString(file, "first");
        Path firstBackup = PrivateJsonFile.setAside(file, 123456L).orElseThrow();

        Files.writeString(file, "second");
        Path secondBackup = PrivateJsonFile.setAside(file, 123456L).orElseThrow();

        assertEquals("data.json.unreadable-123456", firstBackup.getFileName().toString());
        assertEquals("data.json.unreadable-123456-1", secondBackup.getFileName().toString());
        assertEquals("first", Files.readString(firstBackup, StandardCharsets.UTF_8));
        assertEquals("second", Files.readString(secondBackup, StandardCharsets.UTF_8));
    }

    @Test
    void rejectsSymlinksOnReadWriteAppendAndDirectoryCreation(@TempDir Path outside) throws Exception {
        Path externalFile = outside.resolve("secret.json");
        Files.writeString(externalFile, "{\"version\":1,\"value\":\"secret\"}");
        Path symlinkFile = directory.resolve("link.json");
        Files.createSymbolicLink(symlinkFile, externalFile);

        assertTrue(PrivateJsonFile.read(symlinkFile, 1_024, json -> json.get("value").getAsString()).isEmpty());
        assertTrue(Files.exists(externalFile), "symlink target must not be touched");
        assertThrows(IOException.class, () -> PrivateJsonFile.write(symlinkFile, "{\"version\":1}"));
        assertThrows(IOException.class, () -> PrivateJsonFile.appendLine(symlinkFile, "line"));

        Path symlinkDir = directory.resolve("linked-dir");
        Files.createSymbolicLink(symlinkDir, outside);
        assertThrows(IOException.class, () -> PrivateJsonFile.createPrivateDirectory(symlinkDir));
        assertThrows(IOException.class, () -> PrivateJsonFile.write(symlinkDir.resolve("out.json"), "{}"));
        assertFalse(Files.exists(outside.resolve("out.json")));

        // Multi-level nested escape through symlinked ancestor (non-existent and pre-existing subdirs).
        assertThrows(IOException.class, () -> PrivateJsonFile.write(symlinkDir.resolve("sub/out.json"), "{}"));
        assertFalse(Files.exists(outside.resolve("sub")));

        Path existingOutsideSub = outside.resolve("existing-sub");
        Files.createDirectories(existingOutsideSub);
        assertThrows(IOException.class, () -> PrivateJsonFile.write(symlinkDir.resolve("existing-sub/out.json"), "{}"));
        assertFalse(Files.exists(existingOutsideSub.resolve("out.json")));
    }

    @Test
    void requireVersionRejectsOtherVersionsNonIntegersAndMissingVersion() {
        var valid = JsonParser.parseString("{\"version\":1}").getAsJsonObject();
        var future = JsonParser.parseString("{\"version\":2}").getAsJsonObject();
        var decimal = JsonParser.parseString("{\"version\":1.5}").getAsJsonObject();
        var stringVer = JsonParser.parseString("{\"version\":\"1\"}").getAsJsonObject();
        var missing = JsonParser.parseString("{}").getAsJsonObject();

        PrivateJsonFile.requireVersion(valid, 1);
        assertThrows(RuntimeException.class, () -> PrivateJsonFile.requireVersion(future, 1));
        assertThrows(RuntimeException.class, () -> PrivateJsonFile.requireVersion(decimal, 1));
        assertThrows(RuntimeException.class, () -> PrivateJsonFile.requireVersion(stringVer, 1));
        assertThrows(RuntimeException.class, () -> PrivateJsonFile.requireVersion(missing, 1));
    }

    private List<Path> listFiles() throws Exception {
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(Files::isRegularFile).toList();
        }
    }
}
