package dev.lohrel.plasticmemories.core.card;

import dev.lohrel.plasticmemories.core.storage.PrivateJsonFile;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Per-player folder of character cards (JSON, PNG, {@code .charx}), cached by size and mtime.
 * Every file and portrait read rejects symlinks, path traversal, and oversized files.
 */
public final class CharacterCardFolder {
    private static final int MAX_FILES = 512;

    private final Path directory;
    private final Map<String, Cached> cache = new HashMap<>();

    public CharacterCardFolder(Path directory) {
        this.directory = Objects.requireNonNull(directory, "directory");
    }

    public Path directory() {
        return directory;
    }

    /** Readable cards directly in this folder, sorted by character name then filename. */
    public synchronized List<CardFile> list() {
        ArrayList<CardFile> cards = new ArrayList<>();
        Path dir = directory.toAbsolutePath().normalize();
        if (PrivateJsonFile.hasSymbolicLinkComponent(dir) || !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            return cards;
        }
        ArrayList<String> seen = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
            for (Path file : files) {
                if (seen.size() >= MAX_FILES) {
                    break;
                }
                String name = file.getFileName().toString();
                seen.add(name);
                read(name).ifPresent(cards::add);
            }
        } catch (IOException exception) {
            return cards;
        }
        cache.keySet().retainAll(seen);
        cards.sort(Comparator.comparing((CardFile card) -> card.card().name().toLowerCase(Locale.ROOT))
                .thenComparing(CardFile::fileName));
        return cards;
    }

    public synchronized Optional<CardFile> find(String fileName) {
        return safeFile(fileName).isPresent() ? read(fileName) : Optional.empty();
    }

    /** Reads portrait bytes (PNG itself or V3 {@code .charx} icon entry) without following symlinks. */
    public synchronized Optional<byte[]> readPortrait(String fileName) {
        Optional<Path> file = safeFile(fileName);
        Optional<CardFile> card = find(fileName);
        if (file.isEmpty() || card.isEmpty()) {
            return Optional.empty();
        }
        try {
            byte[] bytes = PrivateJsonFile.readBoundedBytes(file.orElseThrow(), ArtifactDecoder.MAX_RAW_INPUT_BYTES);
            if (ArtifactDecoder.isPng(bytes)) {
                return Optional.of(bytes);
            }
            if (ArtifactDecoder.isZip(bytes)) {
                return card.orElseThrow().card().portraitAssetPath()
                        .flatMap(path -> ArtifactDecoder.readArchiveEntry(bytes, path));
            }
            return Optional.empty();
        } catch (IOException exception) {
            return Optional.empty();
        }
    }

    private Optional<CardFile> read(String fileName) {
        Optional<Path> file = safeFile(fileName);
        if (file.isEmpty() || !Files.isRegularFile(file.orElseThrow(), LinkOption.NOFOLLOW_LINKS)) {
            cache.remove(fileName);
            return Optional.empty();
        }
        try {
            long size = Files.size(file.orElseThrow());
            long modified = Files.getLastModifiedTime(file.orElseThrow(), LinkOption.NOFOLLOW_LINKS).toMillis();
            Cached cached = cache.get(fileName);
            if (cached == null || cached.size() != size || cached.modified() != modified) {
                Optional<CharacterCard> card = size > ArtifactDecoder.MAX_RAW_INPUT_BYTES
                        ? Optional.empty()
                        : parse(file.orElseThrow());
                cached = new Cached(size, modified, card);
                cache.put(fileName, cached);
            }
            return cached.card().map(card -> new CardFile(fileName, card));
        } catch (IOException exception) {
            return Optional.empty();
        }
    }

    private static Optional<CharacterCard> parse(Path file) {
        try {
            return Optional.of(CharacterCardParser.parseFile(file).card());
        } catch (ArtifactDecoder.ArtifactDecodingException exception) {
            return Optional.empty();
        }
    }

    /** Rejects paths with separators, traversal segments, colons, control chars, or symlinked ancestors. */
    private Optional<Path> safeFile(String fileName) {
        if (!CardBindingStore.isSafeFileName(fileName)) {
            return Optional.empty();
        }
        Path dir = directory.toAbsolutePath().normalize();
        if (PrivateJsonFile.hasSymbolicLinkComponent(dir)) {
            return Optional.empty();
        }
        Path file = dir.resolve(fileName).normalize();
        if (!dir.equals(file.getParent()) || PrivateJsonFile.hasSymbolicLinkComponent(file)) {
            return Optional.empty();
        }
        return Optional.of(file);
    }

    public record CardFile(String fileName, CharacterCard card) {
        @Override
        public String toString() {
            return "CardFile[fileName=" + fileName + ", card=" + card + "]";
        }
    }

    private record Cached(long size, long modified, Optional<CharacterCard> card) {
    }
}
