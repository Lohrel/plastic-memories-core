package dev.lohrel.plasticmemories.core.provider;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Bounded, redacted chat-completion request sent to an {@link AiProvider}.
 *
 * <p>{@link #toString()} and {@link Message#toString()} redact message contents and credentials.
 */
public final class ProviderRequest {
    public static final int MAX_MESSAGES = 64;
    public static final int MAX_MESSAGE_CONTENT_LENGTH = 65_536;
    private static final Set<String> ALLOWED_ROLES = Set.of("system", "user", "assistant");

    private final ProviderSettings settings;
    private final List<Message> messages;

    public ProviderRequest(ProviderSettings settings, List<Message> messages) {
        this.settings = Objects.requireNonNull(settings, "settings");
        List<Message> copy = List.copyOf(Objects.requireNonNull(messages, "messages"));
        if (copy.isEmpty() || copy.size() > MAX_MESSAGES) {
            throw new IllegalArgumentException("ProviderRequest requires 1.." + MAX_MESSAGES + " messages.");
        }
        this.messages = copy;
    }

    public ProviderSettings settings() {
        return settings;
    }

    public List<Message> messages() {
        return messages;
    }

    @Override
    public String toString() {
        return "ProviderRequest[settings=" + settings + ", messages=" + messages.size() + "]";
    }

    public static final class Message {
        private final String role;
        private final String content;

        public Message(String role, String content) {
            Objects.requireNonNull(role, "role");
            Objects.requireNonNull(content, "content");
            if (!ALLOWED_ROLES.contains(role)) {
                throw new IllegalArgumentException("Unsupported message role: " + role);
            }
            if (content.length() > MAX_MESSAGE_CONTENT_LENGTH) {
                throw new IllegalArgumentException(
                        "Message content exceeds " + MAX_MESSAGE_CONTENT_LENGTH + " characters.");
            }
            this.role = role;
            this.content = content;
        }

        public String role() {
            return role;
        }

        public String content() {
            return content;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Message other)) return false;
            return role.equals(other.role) && content.equals(other.content);
        }

        @Override
        public int hashCode() {
            return 31 * role.hashCode() + content.hashCode();
        }

        /** Redacts private message content from logs and exception messages. */
        @Override
        public String toString() {
            return "Message[role=" + role + ", content=<redacted length=" + content.length() + ">]";
        }
    }
}
