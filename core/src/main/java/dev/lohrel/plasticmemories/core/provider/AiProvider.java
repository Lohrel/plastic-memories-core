package dev.lohrel.plasticmemories.core.provider;

import java.util.concurrent.CompletableFuture;

/** An LLM backend returning raw reply text; sanitization happens in {@code ModelReplyParser}. */
public interface AiProvider {
    CompletableFuture<String> reply(ProviderRequest request);
}
