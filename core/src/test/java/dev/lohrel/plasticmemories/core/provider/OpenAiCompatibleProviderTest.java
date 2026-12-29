package dev.lohrel.plasticmemories.core.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class OpenAiCompatibleProviderTest {
    @Test
    void exposesOnlyASafeAuthenticationFailureMessage() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] response = "sensitive provider body".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(401, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try (OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(Duration.ofSeconds(5))) {
            ProviderSettings settings = ProviderSettings.create(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/chat/completions",
                    "test-model",
                    "test-key");
            ProviderRequest request = new ProviderRequest(settings, List.of(
                    new ProviderRequest.Message("system", "You are a companion."),
                    new ProviderRequest.Message("user", "Hello")));

            Exception failure = assertThrows(Exception.class, () -> provider.reply(request).get(5, TimeUnit.SECONDS));

            assertEquals("Provider authentication failed.", OpenAiCompatibleProvider.safeFailureMessage(failure));
            assertFalse(OpenAiCompatibleProvider.describeFailure(failure).contains("sensitive provider body"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void sendsPrivateMessagesDirectlyToConfiguredProviderAndReturnsReply() throws Exception {
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = "{\"choices\":[{\"message\":{\"content\":\"Hello, friend.\"}}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try (OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(Duration.ofSeconds(5))) {
            ProviderSettings settings = ProviderSettings.create(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/chat/completions",
                    "test-model",
                    "test-key");
            ProviderRequest request = new ProviderRequest(settings, List.of(
                    new ProviderRequest.Message("system", "Stay in character."),
                    new ProviderRequest.Message("user", "Do you remember me?"),
                    new ProviderRequest.Message("assistant", "Of course I remember you."),
                    new ProviderRequest.Message("user", "This is private")));

            String reply = provider.reply(request).get(5, TimeUnit.SECONDS);

            assertEquals("Hello, friend.", reply);
            assertEquals("Bearer test-key", authorization.get());
            var json = JsonParser.parseString(requestBody.get()).getAsJsonObject();
            assertEquals("test-model", json.get("model").getAsString());
            assertEquals(4, json.getAsJsonArray("messages").size());
            assertEquals(
                    "Of course I remember you.",
                    json.getAsJsonArray("messages").get(2).getAsJsonObject().get("content").getAsString());
            assertTrue(requestBody.get().contains("This is private"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsOversizedResponsesAndRedirectsAndOutOfRangeTimeouts() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new OpenAiCompatibleProvider(Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new OpenAiCompatibleProvider(Duration.ofMillis(500)));
        assertThrows(IllegalArgumentException.class, () -> new OpenAiCompatibleProvider(Duration.ofSeconds(121)));

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] huge = ("{\"choices\":[{\"message\":{\"content\":\"" + "x".repeat(70_000) + "\"}}]}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, huge.length);
            exchange.getResponseBody().write(huge);
            exchange.close();
        });
        server.start();
        try (OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(Duration.ofSeconds(5))) {
            ProviderSettings settings = ProviderSettings.create(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                    "test-model",
                    "test-key");
            ProviderRequest request = new ProviderRequest(settings, List.of(
                    new ProviderRequest.Message("user", "Hi")));

            Exception failure = assertThrows(Exception.class, () -> provider.reply(request).get(5, TimeUnit.SECONDS));
            assertEquals("Provider response was too large.", OpenAiCompatibleProvider.safeFailureMessage(failure));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void neverFollowsRedirectsOrForwardsAuthorizationHeader() throws Exception {
        java.util.concurrent.atomic.AtomicInteger redirectHits = new java.util.concurrent.atomic.AtomicInteger();
        AtomicReference<String> leakedAuth = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            String target = "http://127.0.0.1:" + server.getAddress().getPort() + "/redirect-target";
            exchange.getResponseHeaders().add("Location", target);
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/redirect-target", exchange -> {
            redirectHits.incrementAndGet();
            leakedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] response = "{\"choices\":[{\"message\":{\"content\":\"should never run\"}}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try (OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(Duration.ofSeconds(5))) {
            ProviderSettings settings = ProviderSettings.create(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                    "test-model",
                    "secret-key-must-not-redirect");
            ProviderRequest request = new ProviderRequest(settings, List.of(
                    new ProviderRequest.Message("user", "Hi")));

            Exception failure = assertThrows(Exception.class, () -> provider.reply(request).get(5, TimeUnit.SECONDS));

            assertEquals("Provider request failed.", OpenAiCompatibleProvider.safeFailureMessage(failure));
            assertEquals(0, redirectHits.get(), "redirect target must never be contacted");
            assertEquals(null, leakedAuth.get(), "Authorization header must never be forwarded");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void describeFailureStripsQueryParametersCredentialsAndFragmentsFromIoExceptions() {
        IOException io = new IOException(
                "Connect failed to https://alice:s3cr3t@api.example.com/v1/chat?api_key=leak123#frag timeout");

        String described = OpenAiCompatibleProvider.describeFailure(io);

        assertFalse(described.contains("s3cr3t"), described);
        assertFalse(described.contains("leak123"), described);
        assertFalse(described.contains("#frag"), described);
        assertTrue(described.contains("api.example.com/v1/chat"), described);

        IOException longSurrogate = new IOException("a".repeat(199) + "\uD83D\uDE00tail");
        String truncated = OpenAiCompatibleProvider.describeFailure(longSurrogate);
        assertFalse(Character.isHighSurrogate(truncated.charAt(truncated.length() - 1)));
    }
}
