package dev.lohrel.plasticmemories.core.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

final class ProviderSettingsTest {
    @Test
    void expandsAnOpenAiCompatibleBaseUrlToChatCompletions() {
        ProviderSettings settings = ProviderSettings.create(
                "https://nano-gpt.com/api/v1", "example-model", "secret");

        assertEquals(
                "https://nano-gpt.com/api/v1/chat/completions",
                settings.chatCompletionsEndpoint().toString());
    }

    @Test
    void acceptsAnHttpsOpenAiCompatibleEndpoint() {
        ProviderSettings settings = ProviderSettings.create(
                "https://example.com/v1/chat/completions", "example-model", "secret");

        assertEquals("https://example.com/v1/chat/completions", settings.endpoint().toString());
        assertEquals("example-model", settings.model());
        assertEquals("secret", settings.apiKey());
    }

    @Test
    void rejectsPlainHttpForRemoteHostsAndHonorsLoopbackPolicy() {
        assertThrows(IllegalArgumentException.class, () -> ProviderSettings.create(
                "http://example.com/v1/chat/completions", "example-model", "secret"));

        // Default allows loopback HTTP for local LLMs.
        ProviderSettings local = ProviderSettings.create("http://127.0.0.1:8080/v1", "local", "");
        assertEquals("http://127.0.0.1:8080/v1/chat/completions", local.chatCompletionsEndpoint().toString());

        // Remote servers can disable loopback altogether (both HTTP and HTTPS) to prevent SSRF.
        for (String loopback : List.of(
                "http://localhost:8080/v1",
                "http://LOCALHOST:8080/v1",
                "http://127.0.0.1:8080/v1",
                "http://127.42.0.1:8080/v1",
                "http://[::1]:8080/v1",
                "http://[::ffff:127.0.0.1]:8080/v1",
                "https://127.0.0.1/v1",
                "https://LOCALHOST/v1",
                "https://[::ffff:127.0.0.1]/v1",
                "http://0.0.0.0:8080/v1",
                "https://0.0.0.0/v1",
                "https://[::]/v1")) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> ProviderSettings.create(loopback, "local", "key", false),
                    "loopback/unspecified endpoint must be rejected when allowLoopback=false: " + loopback);
        }
        // Unspecified addresses are never valid client destinations even when loopback is enabled.
        assertThrows(IllegalArgumentException.class,
                () -> ProviderSettings.create("http://0.0.0.0:8080/v1", "local", "key", true));
        assertThrows(IllegalArgumentException.class,
                () -> ProviderSettings.create("https://0.0.0.0/v1", "local", "key", true));
        assertTrue(ProviderSettings.create("https://example.com/v1", "m", "k", false).endpoint().toString().startsWith("https://"));
    }

    @Test
    void compactConstructorRejectsUnsafeEndpointsDirectly() {
        for (String bad : List.of(
                "http://example.com/v1",
                "file:///etc/passwd",
                "https://user:pass@example.com/v1",
                "https://example.com/v1#frag",
                "https://0.0.0.0/v1")) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new ProviderSettings(java.net.URI.create(bad), "model", "key", java.util.Map.of()),
                    "direct constructor must reject: " + bad);
        }
    }

    @Test
    void rejectsNonHeaderSafeApiKeysAndCredentialsOrFragmentsInEndpoint() {
        assertThrows(IllegalArgumentException.class, () -> ProviderSettings.create(
                "https://example.com/v1", "model", "bad\r\nkey"));
        assertThrows(IllegalArgumentException.class, () -> ProviderSettings.create(
                "https://example.com/v1", "model", "bad key with spaces"));
        assertThrows(IllegalArgumentException.class, () -> ProviderSettings.create(
                "https://user:pass@example.com/v1", "model", "key"));
        assertThrows(IllegalArgumentException.class, () -> ProviderSettings.create(
                "https://example.com/v1#frag", "model", "key"));
    }

    @Test
    void toStringRedactsApiKeyAndQueryParametersAndRequestMessageContent() {
        String secretKey = "sk-very-secret-test-value-99999";
        String querySecret = "token=topsecret123";
        ProviderSettings settings = ProviderSettings.create(
                "https://example.com/v1?" + querySecret, "example-model", secretKey);
        String promptSecret = "private user diary entry";
        ProviderRequest.Message message = new ProviderRequest.Message("user", promptSecret);
        ProviderRequest request = new ProviderRequest(settings, List.of(message));

        assertFalse(settings.toString().contains(secretKey), settings.toString());
        assertFalse(settings.toString().contains(querySecret), settings.toString());
        assertFalse(message.toString().contains(promptSecret), message.toString());
        assertFalse(request.toString().contains(secretKey), request.toString());
        assertFalse(request.toString().contains(promptSecret), request.toString());
    }

    @Test
    void providerRequestValidatesMessageCountAndRoles() {
        ProviderSettings settings = ProviderSettings.create("https://example.com/v1", "model", "key");

        assertThrows(IllegalArgumentException.class, () -> new ProviderRequest(settings, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new ProviderRequest.Message("tool", "hi"));
        assertThrows(IllegalArgumentException.class, () -> new ProviderRequest(
                settings,
                java.util.Collections.nCopies(ProviderRequest.MAX_MESSAGES + 1, new ProviderRequest.Message("user", "hi"))));
    }
}
