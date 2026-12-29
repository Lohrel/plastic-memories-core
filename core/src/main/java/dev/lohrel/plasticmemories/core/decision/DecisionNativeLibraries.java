package dev.lohrel.plasticmemories.core.decision;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Points ONNX Runtime and DJL Hugging Face tokenizers at locally unpacked native binaries and
 * enforces strict offline operation ({@code ai.djl.offline=true}).
 */
public final class DecisionNativeLibraries {
    static final String ONNX_PROPERTY = "onnxruntime.native.path";
    static final String TOKENIZER_PROPERTY = "RUST_LIBRARY_PATH";
    static final String OFFLINE_PROPERTY = "ai.djl.offline";

    private final Path directory;

    public DecisionNativeLibraries(Path directory) {
        this.directory = Objects.requireNonNull(directory, "directory");
    }

    public Path directory() {
        return directory;
    }

    /** The native library filenames required on this platform. */
    public static List<String> requiredNames() {
        return requiredNames(System.getProperty("os.name", ""));
    }

    static List<String> requiredNames(String osName) {
        List<String> names = new ArrayList<>(List.of(
                System.mapLibraryName("onnxruntime"),
                System.mapLibraryName("onnxruntime4j_jni")));
        if (osName.toLowerCase(Locale.ROOT).startsWith("windows")) {
            // The tokenizer DLL is built with MinGW and requires its three runtime DLLs alongside it.
            names.add("libwinpthread-1.dll");
            names.add("libgcc_s_seh-1.dll");
            names.add("libstdc++-6.dll");
        }
        names.add(System.mapLibraryName("tokenizers"));
        return List.copyOf(names);
    }

    public List<String> missing() {
        List<String> missing = new ArrayList<>();
        for (String name : requiredNames()) {
            Path file = directory.resolve(name);
            if (!isNonEmptyFile(file)) {
                missing.add(name);
            }
        }
        return List.copyOf(missing);
    }

    private static boolean isNonEmptyFile(Path file) {
        try {
            return Files.isRegularFile(file) && Files.size(file) > 0;
        } catch (Exception exception) {
            return false;
        }
    }

    public boolean installed() {
        return missing().isEmpty();
    }

    /** Ensures DJL never attempts any network download, preserving explicit launcher overrides. */
    static void ensureOffline() {
        if (System.getProperty(OFFLINE_PROPERTY) == null && System.getenv(OFFLINE_PROPERTY) == null) {
            System.setProperty(OFFLINE_PROPERTY, "true");
        }
    }

    /**
     * Configures JVM properties for ONNX Runtime and DJL before either static initializer runs.
     * Existing system properties or environment variables set by the host take precedence.
     */
    public void apply() {
        properties().forEach((key, value) -> {
            if (System.getProperty(key) == null && System.getenv(key) == null) {
                System.setProperty(key, value);
            }
        });
    }

    Map<String, String> properties() {
        Map<String, String> properties = new LinkedHashMap<>();
        properties.put(ONNX_PROPERTY, directory.toAbsolutePath().toString());
        properties.put(TOKENIZER_PROPERTY,
                directory.resolve(System.mapLibraryName("tokenizers")).toAbsolutePath().toString());
        properties.put(OFFLINE_PROPERTY, "true");
        return properties;
    }
}
