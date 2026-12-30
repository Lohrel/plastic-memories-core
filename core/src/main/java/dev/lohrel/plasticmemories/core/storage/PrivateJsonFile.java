package dev.lohrel.plasticmemories.core.storage;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Versioned owner-only JSON storage for private companion data (memory, provider credentials,
 * cards, lorebooks).
 *
 * <p>Files that cannot be parsed, exceed their size bound, or carry an unsupported format version
 * are moved to a collision-safe {@code <name>.unreadable-<timestamp>} backup rather than silently
 * overwritten on the next save. Symbolic links (both targets and ancestor directories) are rejected
 * on every operation.
 */
public final class PrivateJsonFile {
    private static final int MAX_SET_ASIDE_ATTEMPTS = 1_000;
    private static final Set<PosixFilePermission> OWNER_DIRECTORY = Set.of(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE,
            PosixFilePermission.OWNER_EXECUTE);
    private static final Set<PosixFilePermission> OWNER_FILE = Set.of(
            PosixFilePermission.OWNER_READ,
            PosixFilePermission.OWNER_WRITE);

    private PrivateJsonFile() {}

    /**
     * Reads and parses a regular, non-symlink JSON file within {@code maxBytes}. Returns empty if
     * missing or if the path (or any non-root ancestor) is a symlink. If reading, size checking, or
     * parsing fails, the file is set aside without overwriting previous backups and empty is returned.
     */
    public static <T> Optional<T> read(Path file, long maxBytes, Function<JsonObject, T> parser) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(parser, "parser");
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        Path absolute = file.toAbsolutePath().normalize();
        if (hasSymbolicLinkComponent(absolute) || !Files.isRegularFile(absolute, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        try {
            if (Files.size(absolute) > maxBytes) {
                throw new IOException("File exceeds its size limit.");
            }
            int readLimit = (int) Math.min(maxBytes, Integer.MAX_VALUE - 1);
            byte[] bytes;
            try (InputStream in = Files.newInputStream(absolute, LinkOption.NOFOLLOW_LINKS)) {
                bytes = in.readNBytes(readLimit + 1);
            }
            if (bytes.length > maxBytes) {
                throw new IOException("File exceeds its size limit.");
            }
            JsonElement parsed = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            return Optional.of(parser.apply(parsed.getAsJsonObject()));
        } catch (IOException | RuntimeException exception) {
            setAside(absolute);
            return Optional.empty();
        }
    }

    /**
     * Reads raw bytes from a regular, non-symlink file within {@code maxBytes}, rejecting symbolic
     * links on both the target file and any non-root ancestor directory.
     */
    public static byte[] readBoundedBytes(Path file, long maxBytes) throws IOException {
        Objects.requireNonNull(file, "file");
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        Path absolute = file.toAbsolutePath().normalize();
        rejectSymbolicLinks(absolute);
        if (!Files.isRegularFile(absolute, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Target path is not a regular file.");
        }
        if (Files.size(absolute) > maxBytes) {
            throw new IOException("File exceeds its size limit.");
        }
        int readLimit = (int) Math.min(maxBytes, Integer.MAX_VALUE - 1);
        byte[] bytes;
        try (InputStream in = Files.newInputStream(absolute, LinkOption.NOFOLLOW_LINKS)) {
            bytes = in.readNBytes(readLimit + 1);
        }
        if (bytes.length > maxBytes) {
            throw new IOException("File exceeds its size limit.");
        }
        return bytes;
    }

    /** Throws unless {@code json} declares an exact integer {@code version == expected}. */
    public static void requireVersion(JsonObject json, int expected) {
        Objects.requireNonNull(json, "json");
        JsonElement version = json.get("version");
        if (version == null || !version.isJsonPrimitive()) {
            throw new IllegalStateException("Unsupported file version.");
        }
        JsonPrimitive primitive = version.getAsJsonPrimitive();
        if (!primitive.isNumber()) {
            throw new IllegalStateException("Unsupported file version.");
        }
        double numeric = primitive.getAsDouble();
        if (numeric != Math.rint(numeric) || (long) numeric != expected) {
            throw new IllegalStateException("Unsupported file version.");
        }
    }

    /** Writes UTF-8 JSON via a unique owner-only temporary file and an atomic rename. */
    public static void write(Path file, String json) throws IOException {
        Objects.requireNonNull(json, "json");
        write(file, json.getBytes(StandardCharsets.UTF_8));
    }

    /** Writes raw bytes via a unique owner-only temporary file and an atomic rename. */
    public static void write(Path file, byte[] content) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(content, "content");
        Path absolute = file.toAbsolutePath().normalize();
        rejectSymbolicLinks(absolute);
        Path parent = absolute.getParent();
        if (parent == null) {
            throw new IOException("Target file has no parent directory.");
        }
        createPrivateDirectory(parent);
        Path temporary = createOwnerOnlyTempFile(parent, absolute.getFileName() + ".");
        boolean moved = false;
        try {
            Files.write(
                    temporary,
                    content,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE);
            restrict(temporary, OWNER_FILE);
            rejectSymbolicLinks(absolute);
            try {
                Files.move(temporary, absolute, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException fallback) {
                Files.move(temporary, absolute, StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
            restrict(absolute, OWNER_FILE);
        } finally {
            if (!moved) {
                Files.deleteIfExists(temporary);
            }
        }
    }

    /** Appends one line to an owner-only file without following symlinks, creating it owner-only first if absent. */
    public static void appendLine(Path file, String line) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(line, "line");
        Path absolute = file.toAbsolutePath().normalize();
        rejectSymbolicLinks(absolute);
        Path parent = absolute.getParent();
        if (parent == null) {
            throw new IOException("Target file has no parent directory.");
        }
        createPrivateDirectory(parent);
        if (Files.notExists(absolute, LinkOption.NOFOLLOW_LINKS)) {
            createOwnerOnly(absolute);
        } else if (!Files.isRegularFile(absolute, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Target path is not a regular file.");
        }
        try (OutputStream out = Files.newOutputStream(absolute, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS)) {
            out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Creates an empty owner-only regular file without following symlinks. */
    public static void createOwnerOnly(Path file) throws IOException {
        Objects.requireNonNull(file, "file");
        Path absolute = file.toAbsolutePath().normalize();
        rejectSymbolicLinks(absolute);
        Path parent = absolute.getParent();
        if (parent != null && Files.getFileStore(parent).supportsFileAttributeView("posix")) {
            Files.createFile(absolute, PosixFilePermissions.asFileAttribute(OWNER_FILE));
        } else {
            Files.createFile(absolute);
        }
        restrict(absolute, OWNER_FILE);
    }

    /**
     * Creates {@code directory} (and any missing intermediate directories) step by step as
     * owner-only ({@code 0700}), rejecting any symbolic link target or non-root symlink ancestor.
     */
    public static void createPrivateDirectory(Path directory) throws IOException {
        Objects.requireNonNull(directory, "directory");
        Path absolute = directory.toAbsolutePath().normalize();
        rejectSymbolicLinks(absolute);

        Deque<Path> toCreate = new ArrayDeque<>();
        Path cursor = absolute;
        while (cursor != null && Files.notExists(cursor, LinkOption.NOFOLLOW_LINKS)) {
            toCreate.addFirst(cursor);
            cursor = cursor.getParent();
        }
        if (cursor == null) {
            throw new IOException("No existing ancestor directory for target path.");
        }
        if (Files.isSymbolicLink(cursor) || !Files.isDirectory(cursor, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Existing ancestor is not a real directory.");
        }

        boolean posix = Files.getFileStore(cursor).supportsFileAttributeView("posix");
        for (Path next : toCreate) {
            if (Files.isSymbolicLink(next)) {
                throw new IOException("Refusing to traverse symbolic link directory.");
            }
            try {
                if (posix) {
                    Files.createDirectory(next, PosixFilePermissions.asFileAttribute(OWNER_DIRECTORY));
                } else {
                    Files.createDirectory(next);
                }
            } catch (FileAlreadyExistsException race) {
                if (!Files.isDirectory(next, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Target path exists and is not a real directory.");
                }
            }
            restrict(next, OWNER_DIRECTORY);
        }
        if (!Files.isDirectory(absolute, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Target path is not a real directory.");
        }
        restrict(absolute, OWNER_DIRECTORY);
    }

    /**
     * Moves an unreadable regular file to a collision-safe {@code <name>.unreadable-<timestamp>}
     * sibling so later writes never destroy the player's data.
     */
    public static Optional<Path> setAside(Path file) {
        return setAside(file, System.currentTimeMillis());
    }

    static Optional<Path> setAside(Path file, long timestampMillis) {
        Objects.requireNonNull(file, "file");
        Path absolute = file.toAbsolutePath().normalize();
        if (hasSymbolicLinkComponent(absolute) || !Files.isRegularFile(absolute, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        String baseName = absolute.getFileName() + ".unreadable-" + timestampMillis;
        for (int attempt = 0; attempt < MAX_SET_ASIDE_ATTEMPTS; attempt++) {
            String candidateName = attempt == 0 ? baseName : baseName + "-" + attempt;
            Path target = absolute.resolveSibling(candidateName);
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            try {
                Files.move(absolute, target);
                return Optional.of(target);
            } catch (FileAlreadyExistsException collision) {
                // Retry with next numeric suffix.
            } catch (IOException ignored) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    /**
     * Returns true if {@code path} itself or any existing ancestor below root-level OS mounts
     * ({@code nameCount > 1}) is a symbolic link.
     */
    public static boolean hasSymbolicLinkComponent(Path path) {
        Objects.requireNonNull(path, "path");
        Path absolute = path.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(absolute)) {
            return true;
        }
        for (Path p = absolute.getParent(); p != null && p.getNameCount() > 1; p = p.getParent()) {
            if (Files.isSymbolicLink(p)) {
                return true;
            }
        }
        return false;
    }

    private static void rejectSymbolicLinks(Path absolute) throws IOException {
        if (hasSymbolicLinkComponent(absolute)) {
            throw new IOException("Refusing to follow symbolic link path.");
        }
    }

    private static Path createOwnerOnlyTempFile(Path parent, String prefix) throws IOException {
        if (Files.getFileStore(parent).supportsFileAttributeView("posix")) {
            return Files.createTempFile(parent, prefix, ".tmp", PosixFilePermissions.asFileAttribute(OWNER_FILE));
        }
        return Files.createTempFile(parent, prefix, ".tmp");
    }

    private static void restrict(Path path, Set<PosixFilePermission> permissions) throws IOException {
        if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(path, permissions);
        }
    }
}
