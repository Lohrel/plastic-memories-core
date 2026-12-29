package dev.lohrel.plasticmemories.core.provider;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Calls any OpenAI-compatible {@code /chat/completions} endpoint (OpenAI, OpenRouter, llama.cpp,
 * Ollama, LM Studio) with strict bounds, disabled redirects, and zero private error logging.
 */
public final class OpenAiCompatibleProvider implements AiProvider, AutoCloseable {
    public static final Duration MIN_TIMEOUT = Duration.ofSeconds(1);
    public static final Duration MAX_TIMEOUT = Duration.ofSeconds(120);
    private static final int MAX_RESPONSE_BYTES = 65_536;
    private static final int MAX_REPLY_LENGTH = 4_096;
    private static final int DEFAULT_MAX_TOKENS = 512;
    private static final Pattern URL_TOKEN = Pattern.compile("https?://[^\\s\"'<>]++");

    private final HttpClient client;
    private final Duration requestTimeout;

    public OpenAiCompatibleProvider(Duration requestTimeout) {
        Objects.requireNonNull(requestTimeout, "requestTimeout");
        if (requestTimeout.compareTo(MIN_TIMEOUT) < 0 || requestTimeout.compareTo(MAX_TIMEOUT) > 0) {
            throw new IllegalArgumentException(
                    "requestTimeout must be between " + MIN_TIMEOUT.toSeconds() + "s and " + MAX_TIMEOUT.toSeconds() + "s.");
        }
        this.requestTimeout = requestTimeout;
        this.client = HttpClient.newBuilder()
                .connectTimeout(requestTimeout)
                // Redirects could forward the Authorization header to another host.
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public CompletableFuture<String> reply(ProviderRequest request) {
        Objects.requireNonNull(request, "request");
        JsonObject requestJson = requestJson(request);

        HttpRequest.Builder httpRequest = HttpRequest.newBuilder(request.settings().chatCompletionsEndpoint())
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestJson.toString(), StandardCharsets.UTF_8));
        if (!request.settings().apiKey().isEmpty()) {
            if (!ProviderSettings.isHeaderSafe(request.settings().apiKey())) {
                return CompletableFuture.failedFuture(new ProviderException("INVALID_KEY"));
            }
            httpRequest.header("Authorization", "Bearer " + request.settings().apiKey());
        }

        return client.sendAsync(httpRequest.build(), HttpResponse.BodyHandlers.ofInputStream())
                .thenApply(this::readReply);
    }

    static JsonObject requestJson(ProviderRequest request) {
        JsonObject requestJson = new JsonObject();
        requestJson.addProperty("model", request.settings().model());
        requestJson.addProperty("max_tokens", DEFAULT_MAX_TOKENS);
        request.settings().sampling().forEach((parameter, value) -> {
            if (parameter.integer()) {
                requestJson.addProperty(parameter.wireName(), (long) value.doubleValue());
            } else {
                requestJson.addProperty(parameter.wireName(), value);
            }
        });
        JsonArray messages = new JsonArray();
        for (ProviderRequest.Message message : request.messages()) {
            JsonObject msg = new JsonObject();
            msg.addProperty("role", message.role());
            msg.addProperty("content", message.content());
            messages.add(msg);
        }
        requestJson.add("messages", messages);
        return requestJson;
    }

    private String readReply(HttpResponse<InputStream> response) {
        try (InputStream body = response.body()) {
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new ProviderException(switch (response.statusCode()) {
                    case 401, 403 -> "AUTHENTICATION_FAILED";
                    case 404 -> "ENDPOINT_NOT_FOUND";
                    case 429 -> "RATE_LIMITED";
                    default -> response.statusCode() >= 500 ? "PROVIDER_UNAVAILABLE" : "HTTP_ERROR";
                });
            }
            byte[] bytes = body.readNBytes(MAX_RESPONSE_BYTES + 1);
            if (bytes.length > MAX_RESPONSE_BYTES) {
                throw new ProviderException("RESPONSE_TOO_LARGE");
            }
            JsonObject json = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            String content = json.getAsJsonArray("choices")
                    .get(0)
                    .getAsJsonObject()
                    .getAsJsonObject("message")
                    .get("content")
                    .getAsString()
                    .strip();
            if (content.isBlank() || content.length() > MAX_REPLY_LENGTH) {
                throw new ProviderException("INVALID_RESPONSE");
            }
            return content;
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof ProviderException providerException) {
                throw providerException;
            }
            throw new ProviderException("INVALID_RESPONSE");
        }
    }

    /** Turns any failure into a fixed user-safe message without echoing provider response bodies. */
    public static String safeFailureMessage(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof ProviderException providerFailure) {
                return switch (providerFailure.getMessage()) {
                    case "AUTHENTICATION_FAILED" -> "Provider authentication failed.";
                    case "ENDPOINT_NOT_FOUND" -> "Provider endpoint was not found.";
                    case "RATE_LIMITED" -> "Provider rate limit reached.";
                    case "PROVIDER_UNAVAILABLE" -> "Provider is temporarily unavailable.";
                    case "RESPONSE_TOO_LARGE" -> "Provider response was too large.";
                    case "INVALID_RESPONSE" -> "Provider returned an unsupported response.";
                    case "INVALID_REQUEST" -> "Private message could not be sent.";
                    case "INVALID_KEY" -> "Provider key contains characters that cannot be sent.";
                    default -> "Provider request failed.";
                };
            }
            current = current.getCause();
        }
        return "Provider network request failed.";
    }

    /**
     * Produces a log-safe summary of a failure chain: class names plus sanitized messages from
     * {@link ProviderException} and {@link IOException} only (stripping URL credentials, query
     * strings, and fragments). Never logs arbitrary exception text that might contain prompts.
     */
    public static String describeFailure(Throwable failure) {
        StringBuilder described = new StringBuilder();
        Throwable current = failure;
        for (int depth = 0; current != null && depth < 8; depth++) {
            if (!described.isEmpty()) {
                described.append(" <- ");
            }
            described.append(current.getClass().getName());
            String message = current.getMessage();
            if (message != null && (current instanceof ProviderException || current instanceof IOException)) {
                String sanitized = current instanceof IOException ? sanitizeUrls(message) : message;
                described.append(": ").append(truncate(sanitized, 200));
            }
            current = current.getCause();
        }
        return described.toString();
    }

    private static String truncate(String text, int maxLength) {
        if (text.length() <= maxLength) {
            return text;
        }
        int end = maxLength;
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end);
    }

    private static String sanitizeUrls(String text) {
        if (!text.contains("://")) {
            return text;
        }
        Matcher matcher = URL_TOKEN.matcher(text);
        StringBuilder out = new StringBuilder(text.length());
        while (matcher.find()) {
            matcher.appendReplacement(out, Matcher.quoteReplacement(stripUrlSecrets(matcher.group())));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static String stripUrlSecrets(String rawUrl) {
        String clean = rawUrl;
        int hash = clean.indexOf('#');
        if (hash >= 0) {
            clean = clean.substring(0, hash);
        }
        int query = clean.indexOf('?');
        if (query >= 0) {
            clean = clean.substring(0, query);
        }
        int schemeEnd = clean.indexOf("://");
        if (schemeEnd >= 0) {
            int authorityStart = schemeEnd + 3;
            int pathStart = clean.indexOf('/', authorityStart);
            int authorityEnd = pathStart >= 0 ? pathStart : clean.length();
            int at = clean.lastIndexOf('@', authorityEnd - 1);
            if (at >= authorityStart) {
                clean = clean.substring(0, authorityStart) + clean.substring(at + 1);
            }
        }
        return clean;
    }

    @Override
    public void close() {
        client.close();
    }

    public static final class ProviderException extends RuntimeException {
        public ProviderException(String safeCode) {
            super(safeCode);
        }
    }
}
