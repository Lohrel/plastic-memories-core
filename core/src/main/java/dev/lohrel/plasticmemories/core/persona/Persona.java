package dev.lohrel.plasticmemories.core.persona;

import java.util.Objects;
import java.util.UUID;

/** One player-private persona describing who the player is in character. */
public record Persona(UUID id, String name, String description) {
    public static final int MAX_NAME_LENGTH = 64;
    public static final int MAX_DESCRIPTION_LENGTH = 8_192;

    public Persona {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        name = name.strip();
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("Persona name must be 1.." + MAX_NAME_LENGTH + " characters");
        }
        if (description.length() > MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("Persona description exceeds " + MAX_DESCRIPTION_LENGTH + " characters");
        }
    }

    @Override
    public String toString() {
        return "Persona[id=" + id
                + ", name=<redacted length=" + name.length()
                + ">, description=<redacted length=" + description.length() + ">]";
    }
}
