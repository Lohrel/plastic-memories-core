package dev.lohrel.plasticmemories.core.provider;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Validated LLM provider endpoint, model identifier, API key, and optional sampling overrides.
 *
 * <p>{@link #toString()} completely redacts the API key and strips endpoint credentials, query
 * parameters, and fragments.
 */
public record ProviderSettings(URI endpoint, String model, String apiKey, Map<SamplingParameter, Double> sampling) {
    public static final int MAX_ENDPOINT_LENGTH = 2_048;
    public static final int MAX_MODEL_LENGTH = 128;
    public static final int MAX_API_KEY_LENGTH = 4_096;
    private static final Pattern IPV4_LITERAL = Pattern.compile("\\d{1,3}(?:\\.\\d{1,3}){3}");

    public ProviderSettings {
        Objects.requireNonNull(endpoint, "endpoint");
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(apiKey, "apiKey");
        validateEndpoint(endpoint, true);
        if (model.isBlank() || model.length() > MAX_MODEL_LENGTH) {
            throw new IllegalArgumentException("Model is required and must be at most 128 characters.");
        }
        if (apiKey.length() > MAX_API_KEY_LENGTH || !isHeaderSafe(apiKey)) {
            throw new IllegalArgumentException(
                    "API key must be printable ASCII without whitespace and at most 4096 characters.");
        }
        EnumMap<SamplingParameter, Double> validated = new EnumMap<>(SamplingParameter.class);
        Objects.requireNonNull(sampling, "sampling").forEach((parameter, value) -> {
            Objects.requireNonNull(parameter, "sampling parameter");
            Objects.requireNonNull(value, "sampling value");
            validated.put(parameter, parameter.validate(value));
        });
        sampling = Collections.unmodifiableMap(validated);
    }

    /** Returns a copy with these sampling values; parameters omitted from the map are unset. */
    public ProviderSettings withSampling(Map<SamplingParameter, Double> sampling) {
        return new ProviderSettings(endpoint, model, apiKey, sampling);
    }

    /** Creates validated settings allowing loopback endpoints (for local LLM servers such as llama.cpp/Ollama). */
    public static ProviderSettings create(String endpointText, String modelText, String apiKey) {
        return create(endpointText, modelText, apiKey, true);
    }

    /**
     * Creates validated settings with an explicit loopback SSRF policy.
     *
     * <p>Unspecified addresses ({@code 0.0.0.0}, {@code ::}) are always rejected. Remote hosts
     * always require HTTPS. Passing {@code allowLoopback = false} rejects loopback endpoints
     * ({@code localhost}, {@code 127.0.0.0/8}, {@code ::1}, {@code ::ffff:127.0.0.0/104}) on both
     * HTTP and HTTPS so remote multiplayer servers cannot be steered to internal services.
     */
    public static ProviderSettings create(
            String endpointText, String modelText, String apiKey, boolean allowLoopback) {
        Objects.requireNonNull(endpointText, "endpointText");
        Objects.requireNonNull(modelText, "modelText");
        Objects.requireNonNull(apiKey, "apiKey");

        String endpointValue = endpointText.trim();
        String model = modelText.trim();
        if (endpointValue.isEmpty() || endpointValue.length() > MAX_ENDPOINT_LENGTH) {
            throw new IllegalArgumentException("Endpoint is required and must be at most 2048 characters.");
        }
        if (model.isEmpty() || model.length() > MAX_MODEL_LENGTH) {
            throw new IllegalArgumentException("Model is required and must be at most 128 characters.");
        }
        if (apiKey.length() > MAX_API_KEY_LENGTH || !isHeaderSafe(apiKey)) {
            throw new IllegalArgumentException("API key contains invalid characters or exceeds 4096 characters.");
        }

        URI endpoint;
        try {
            endpoint = URI.create(endpointValue);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Endpoint is not a valid URL.");
        }
        validateEndpoint(endpoint, allowLoopback);
        return new ProviderSettings(endpoint, model, apiKey, Map.of());
    }

    /** Accepts either a base URL (".../v1") or the full ".../chat/completions" URL. */
    public URI chatCompletionsEndpoint() {
        String value = endpoint.toString();
        int queryIndex = value.indexOf('?');
        String query = queryIndex >= 0 ? value.substring(queryIndex) : "";
        String base = queryIndex >= 0 ? value.substring(0, queryIndex) : value;
        if (base.endsWith("/chat/completions")) {
            return endpoint;
        }
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return URI.create(base + "/chat/completions" + query);
    }

    private static void validateEndpoint(URI endpoint, boolean allowLoopback) {
        String raw = endpoint.toString();
        if (raw.isEmpty() || raw.length() > MAX_ENDPOINT_LENGTH) {
            throw new IllegalArgumentException("Endpoint is required and must be at most 2048 characters.");
        }
        String scheme = endpoint.getScheme() == null ? "" : endpoint.getScheme().toLowerCase(Locale.ROOT);
        String host = endpoint.getHost();
        if (host == null || host.isBlank() || endpoint.getUserInfo() != null || endpoint.getFragment() != null) {
            throw new IllegalArgumentException("Endpoint must be an absolute URL without credentials or a fragment.");
        }
        if (isUnspecifiedHost(host)) {
            throw new IllegalArgumentException("Unspecified bind addresses are not valid provider endpoints.");
        }
        boolean loopback = isLoopbackHost(host);
        if (!allowLoopback && loopback) {
            throw new IllegalArgumentException("Loopback endpoints are disabled by server policy.");
        }
        boolean https = "https".equals(scheme);
        boolean allowedLoopbackHttp = allowLoopback && "http".equals(scheme) && loopback;
        if (!https && !allowedLoopbackHttp) {
            throw new IllegalArgumentException(
                    allowLoopback
                            ? "Remote endpoints must use HTTPS; HTTP is allowed only for loopback hosts."
                            : "Endpoints must use HTTPS.");
        }
    }

    /** Printable non-whitespace ASCII only so HTTP headers never reject and echo the key in logs. */
    static boolean isHeaderSafe(String apiKey) {
        return apiKey.chars().allMatch(character -> character >= 0x21 && character <= 0x7E);
    }

    private static String stripBrackets(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        return lower.startsWith("[") && lower.endsWith("]") ? lower.substring(1, lower.length() - 1) : lower;
    }

    private static boolean isLoopbackHost(String host) {
        String bare = stripBrackets(host);
        if ("localhost".equals(bare) || bare.endsWith(".localhost")) {
            return true;
        }
        InetAddress literal = parseIpLiteralOrNull(bare);
        return literal != null && literal.isLoopbackAddress();
    }

    private static boolean isUnspecifiedHost(String host) {
        InetAddress literal = parseIpLiteralOrNull(stripBrackets(host));
        return literal != null && literal.isAnyLocalAddress();
    }

    /** Parses IPv4/IPv6 numeric literals purely in-memory with zero DNS lookups; returns null for hostnames. */
    private static InetAddress parseIpLiteralOrNull(String bareHost) {
        if (!bareHost.contains(":") && !IPV4_LITERAL.matcher(bareHost).matches()) {
            return null;
        }
        try {
            return InetAddress.getByName(bareHost);
        } catch (UnknownHostException invalidLiteral) {
            return null;
        }
    }

    private static String safeEndpoint(URI uri) {
        StringBuilder safe = new StringBuilder();
        if (uri.getScheme() != null) {
            safe.append(uri.getScheme()).append("://");
        }
        if (uri.getHost() != null) {
            safe.append(uri.getHost());
        }
        if (uri.getPort() >= 0) {
            safe.append(':').append(uri.getPort());
        }
        if (uri.getRawPath() != null) {
            safe.append(uri.getRawPath());
        }
        return safe.toString();
    }

    /** Redacts API key and strips endpoint credentials, query string, and fragment. */
    @Override
    public String toString() {
        return "ProviderSettings[endpoint=" + safeEndpoint(endpoint)
                + ", model=" + model
                + ", apiKey=<redacted>"
                + ", sampling=" + sampling.size() + "]";
    }
}
