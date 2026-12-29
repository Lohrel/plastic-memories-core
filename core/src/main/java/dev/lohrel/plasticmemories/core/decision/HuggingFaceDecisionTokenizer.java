package dev.lohrel.plasticmemories.core.decision;

import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import java.io.IOException;
import java.nio.file.Path;

/** The trained tokenizer, read locally from {@code tokenizer.json}. */
public final class HuggingFaceDecisionTokenizer implements DecisionTokenizer, AutoCloseable {
    private final HuggingFaceTokenizer tokenizer;
    private final int cls;
    private final int sep;
    private final int mask;
    private final int pad;

    public HuggingFaceDecisionTokenizer(Path tokenizerJson) throws IOException {
        DecisionNativeLibraries.ensureOffline();
        HuggingFaceTokenizer loaded = load(tokenizerJson);
        try {
            // Looked up dynamically so retrained models with different vocabularies work unchanged.
            this.cls = special(loaded, "start", "<bos>", "<s>", "[CLS]", "<cls>");
            this.sep = special(loaded, "separator", "<eos>", "</s>", "[SEP]", "<sep>");
            this.mask = special(loaded, "mask", "<mask>", "[MASK]");
            this.pad = special(loaded, "padding", "<pad>", "[PAD]");
        } catch (RuntimeException | Error failure) {
            loaded.close();
            throw failure;
        }
        this.tokenizer = loaded;
    }

    /**
     * DJL resolves its native descriptor via the thread context classloader; background threads in
     * game servers may not see plugin/core libraries unless switched to the tokenizer's loader.
     */
    private static HuggingFaceTokenizer load(Path tokenizerJson) throws IOException {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        thread.setContextClassLoader(HuggingFaceTokenizer.class.getClassLoader());
        try {
            return HuggingFaceTokenizer.newInstance(tokenizerJson);
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    private static int special(HuggingFaceTokenizer tokenizer, String role, String... candidates) {
        for (String candidate : candidates) {
            long[] ids = tokenizer.encode(candidate, false, false).getIds();
            if (ids.length == 1) {
                return (int) ids[0];
            }
        }
        throw new IllegalStateException("This tokenizer has no " + role + " token: tried "
                + String.join(", ", candidates));
    }

    @Override
    public int[] encode(String text) {
        long[] ids = tokenizer.encode(text, false, false).getIds();
        int[] result = new int[ids.length];
        for (int index = 0; index < ids.length; index++) {
            result[index] = (int) ids[index];
        }
        return result;
    }

    @Override
    public int clsToken() {
        return cls;
    }

    @Override
    public int sepToken() {
        return sep;
    }

    @Override
    public int maskToken() {
        return mask;
    }

    @Override
    public int padToken() {
        return pad;
    }

    @Override
    public void close() {
        tokenizer.close();
    }
}
