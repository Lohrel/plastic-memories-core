package dev.lohrel.plasticmemories.core.decision;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Unpacks a bundled decision model and current-platform native libraries into a target folder,
 * verifying every file's SHA-256 digest before atomically moving it into place.
 */
public final class BundledDecisionModel {
    static final String MANIFEST = "bundle.properties";
    static final String ROOT = "/bundled/decision-model/";
    private static final String PENDING = MANIFEST + ".pending";
    private static final String NATIVE_PREFIX = DecisionModelFiles.NATIVE_DIRECTORY + "/";
    private static final String LOCK = MANIFEST + ".lock";
    private static final Set<String> RESERVED_NAMES = Set.of(
            MANIFEST, PENDING, LOCK, DecisionModelFiles.NATIVE_DIRECTORY);
    /** Restricts manifest paths to ordinary names under root or {@code native/<platform>/}. */
    private static final Pattern SAFE_NAME = Pattern.compile("(native/[a-z0-9-]+/)?[A-Za-z0-9_+-][A-Za-z0-9._+-]*");

    public enum Result {
        NOT_BUNDLED,
        UP_TO_DATE,
        INSTALLED,
        LEFT_ALONE,
        UNSUPPORTED_PLATFORM,
        BUSY,
        FAILED
    }

    private BundledDecisionModel() {}

    /** Unpacks from classpath resources under {@link #ROOT} into {@code target}. */
    public static Result installFromJar(Path target) {
        return install(
                name -> BundledDecisionModel.class.getResourceAsStream(ROOT + name),
                target,
                platform(System.getProperty("os.name", ""), System.getProperty("os.arch", "")));
    }

    static Result install(Function<String, InputStream> resources, Path target, String platform) {
        Properties manifest;
        String manifestText;
        try (InputStream stream = resources.apply(MANIFEST)) {
            if (stream == null) {
                return Result.NOT_BUNDLED;
            }
            manifestText = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            manifest = parse(manifestText);
        } catch (IOException failure) {
            return Result.FAILED;
        }
        if (platform == null) {
            return Result.UNSUPPORTED_PLATFORM;
        }
        Map<String, String> files = files(manifest);
        if (files == null || files.isEmpty()) {
            return Result.FAILED;
        }
        try {
            if (Files.isSymbolicLink(target)) {
                return Result.FAILED;
            }
            Files.createDirectories(target);
            Path realTarget = target.toRealPath();
            try (FileChannel channel = FileChannel.open(
                    target.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                 FileLock lock = channel.tryLock()) {
                if (lock == null) {
                    return Result.BUSY;
                }
                return installLocked(resources, target, realTarget, platform, manifestText, files);
            }
        } catch (OverlappingFileLockException busy) {
            return Result.BUSY;
        } catch (IOException failure) {
            return Result.FAILED;
        }
    }

    /** True when a previous unpack was interrupted before writing the final receipt. */
    public static boolean unfinished(Path target) {
        return Files.exists(target.resolve(PENDING));
    }

    private static Result installLocked(
            Function<String, InputStream> resources,
            Path target,
            Path realTarget,
            String platform,
            String manifestText,
            Map<String, String> files) throws IOException {
        Path nativeDir = target.resolve(DecisionModelFiles.NATIVE_DIRECTORY);
        if (Files.isSymbolicLink(nativeDir)) {
            return Result.FAILED;
        }
        Path receipt = target.resolve(MANIFEST);
        Path pending = target.resolve(PENDING);
        if (Files.isRegularFile(receipt, LinkOption.NOFOLLOW_LINKS)) {
            if (manifestText.equals(Files.readString(receipt, StandardCharsets.UTF_8))
                    && allPresent(target, files, platform)) {
                return Result.UP_TO_DATE;
            }
        } else if (Files.exists(target.resolve(DecisionModelFiles.MODEL_FILE)) && !Files.exists(pending)) {
            return Result.LEFT_ALONE;
        }
        Files.createDirectories(nativeDir);
        if (!nativeDir.toRealPath().startsWith(realTarget)) {
            return Result.FAILED;
        }
        Files.writeString(pending, "unpacking", StandardCharsets.UTF_8);
        Files.deleteIfExists(receipt);
        for (var file : files.entrySet()) {
            Path destination = destination(target, file.getKey(), platform);
            if (destination != null && !copyChecked(resources, file.getKey(), file.getValue(), destination, realTarget)) {
                return Result.FAILED;
            }
        }
        Files.writeString(receipt, manifestText, StandardCharsets.UTF_8);
        Files.delete(pending);
        return Result.INSTALLED;
    }

    private static boolean allPresent(Path target, Map<String, String> files, String platform) {
        for (String name : files.keySet()) {
            Path destination = destination(target, name, platform);
            if (destination != null && !Files.isRegularFile(destination, LinkOption.NOFOLLOW_LINKS)) {
                return false;
            }
        }
        return true;
    }

    static String platform(String osName, String arch) {
        String os = osName.toLowerCase(Locale.ROOT);
        boolean x64 = arch.equals("amd64") || arch.equals("x86_64");
        if (!x64) {
            return null;
        }
        if (os.startsWith("windows")) {
            return "windows-x64";
        }
        return os.startsWith("linux") ? "linux-x64" : null;
    }

    private static Map<String, String> files(Properties manifest) {
        Map<String, String> files = new TreeMap<>();
        for (String key : manifest.stringPropertyNames()) {
            if (!key.startsWith("file.")) {
                continue;
            }
            String name = key.substring("file.".length());
            if (!SAFE_NAME.matcher(name).matches() || RESERVED_NAMES.contains(name)) {
                return null;
            }
            files.put(name, manifest.getProperty(key).trim().toLowerCase(Locale.ROOT));
        }
        return files;
    }

    private static Path destination(Path target, String name, String platform) {
        if (!name.startsWith(NATIVE_PREFIX)) {
            return target.resolve(name);
        }
        String rest = name.substring(NATIVE_PREFIX.length());
        String folder = rest.substring(0, rest.indexOf('/'));
        return folder.equals(platform)
                ? target.resolve(DecisionModelFiles.NATIVE_DIRECTORY).resolve(rest.substring(folder.length() + 1))
                : null;
    }

    private static boolean copyChecked(
            Function<String, InputStream> resources,
            String name,
            String sha256,
            Path destination,
            Path realTarget) throws IOException {
        Path parent = destination.getParent();
        if (parent == null || Files.isSymbolicLink(parent) || !parent.toRealPath().startsWith(realTarget)) {
            return false;
        }
        if (Files.isSymbolicLink(destination)) {
            return false;
        }
        Path partial = Files.createTempFile(parent, destination.getFileName() + ".", ".partial");
        boolean moved = false;
        try {
            MessageDigest digest;
            try {
                digest = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException impossible) {
                throw new IllegalStateException(impossible);
            }
            try (InputStream source = resources.apply(name)) {
                if (source == null) {
                    return false;
                }
                try (DigestInputStream checked = new DigestInputStream(source, digest);
                     OutputStream out = Files.newOutputStream(partial)) {
                    checked.transferTo(out);
                }
            }
            if (!HexFormat.of().formatHex(digest.digest()).equals(sha256)) {
                return false;
            }
            Files.move(partial, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            moved = true;
            return true;
        } finally {
            if (!moved) {
                Files.deleteIfExists(partial);
            }
        }
    }

    private static Properties parse(String text) throws IOException {
        Properties properties = new Properties();
        properties.load(new StringReader(text));
        return properties;
    }
}
