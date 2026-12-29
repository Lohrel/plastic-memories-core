package dev.lohrel.plasticmemories.core.decision;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Locates the optional local ONNX decision model files inside an adapter-supplied directory.
 * Missing files degrade cleanly to the built-in offline rules engine.
 */
public final class DecisionModelFiles {
    public static final String MODEL_FILE = "model.onnx";
    public static final String TOKENIZER_FILE = "tokenizer.json";
    public static final String NATIVE_DIRECTORY = "native";
    /** Optional first stage (gate): talk / beyond / category. */
    public static final String COARSE_FILE = "coarse.onnx";
    /** Optional second stage (router): skill groups + talk/beyond second opinion. */
    public static final String ROUTE_FILE = "route.onnx";

    private final Path directory;

    public DecisionModelFiles(Path directory) {
        this.directory = Objects.requireNonNull(directory, "directory");
    }

    public Path directory() {
        return directory;
    }

    public Path model() {
        return directory.resolve(MODEL_FILE);
    }

    public Path tokenizer() {
        return directory.resolve(TOKENIZER_FILE);
    }

    public Path coarse() {
        return directory.resolve(COARSE_FILE);
    }

    public Path route() {
        return directory.resolve(ROUTE_FILE);
    }

    public boolean hasRoute() {
        return isReadable(route());
    }

    public boolean hasCoarse() {
        return isReadable(coarse());
    }

    /** The platform native directory expected beside an unpacked model installation. */
    public DecisionNativeLibraries natives() {
        return new DecisionNativeLibraries(directory.resolve(NATIVE_DIRECTORY));
    }

    /**
     * Resolves platform natives from {@code native/} first, falling back to
     * {@code native/<platform>/} when pointing directly at an unpacked multi-platform bundle tree.
     */
    DecisionNativeLibraries resolvedNatives() {
        DecisionNativeLibraries direct = natives();
        if (direct.installed()) {
            return direct;
        }
        String platform = BundledDecisionModel.platform(
                System.getProperty("os.name", ""), System.getProperty("os.arch", ""));
        if (platform != null) {
            DecisionNativeLibraries perPlatform = new DecisionNativeLibraries(
                    directory.resolve(NATIVE_DIRECTORY).resolve(platform));
            if (perPlatform.installed()) {
                return perPlatform;
            }
        }
        return direct;
    }

    /** Both core model and tokenizer files are present and non-empty. */
    public boolean installed() {
        return isReadable(model()) && isReadable(tokenizer());
    }

    /** Whether ONNX Runtime and DJL tokenizer classes are on the classpath. */
    public static boolean runtimeAvailable() {
        return classPresent("ai.onnxruntime.OrtEnvironment")
                && classPresent("ai.djl.huggingface.tokenizers.HuggingFaceTokenizer");
    }

    private static boolean classPresent(String name) {
        try {
            Class.forName(name, false, DecisionModelFiles.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError absent) {
            return false;
        }
    }

    private static boolean isReadable(Path file) {
        try {
            return Files.isRegularFile(file) && Files.size(file) > 0;
        } catch (Exception exception) {
            return false;
        }
    }
}
