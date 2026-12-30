package dev.lohrel.plasticmemories.core.lorebook;

import dev.lohrel.plasticmemories.core.storage.PrivateJsonFile;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Symlink-safe per-player inbox folder for lorebook files. Content type is detected from bytes. */
public final class LorebookInbox {
    private static final int MAX_FILES = 256;
    private static final int MAX_SCANNED_ENTRIES = 1_024;

    private final Path directory;

    public LorebookInbox(Path directory) {
        this.directory = Objects.requireNonNull(directory, "directory");
    }

    public List<Path> files() {
        Path normalized = directory.toAbsolutePath().normalize();
        if (PrivateJsonFile.hasSymbolicLinkComponent(normalized)) {
            return List.of();
        }
        try {
            PrivateJsonFile.createPrivateDirectory(normalized);
            ArrayList<Path> files = new ArrayList<>();
            int inspected = 0;
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(normalized)) {
                for (Path candidate : stream) {
                    if (files.size() >= MAX_FILES || inspected++ >= MAX_SCANNED_ENTRIES) {
                        break;
                    }
                    if (!PrivateJsonFile.hasSymbolicLinkComponent(candidate)
                            && Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)) {
                        files.add(candidate);
                    }
                }
            }
            files.sort(Comparator.comparing(path -> path.getFileName().toString()));
            return List.copyOf(files);
        } catch (IOException | SecurityException exception) {
            return List.of();
        }
    }

    public Path directory() {
        return directory;
    }
}
