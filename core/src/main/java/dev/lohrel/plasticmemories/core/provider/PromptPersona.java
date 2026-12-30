package dev.lohrel.plasticmemories.core.provider;

import dev.lohrel.plasticmemories.core.persona.Persona;
import java.util.Objects;

/** The player persona injected into prompts (defaults to SillyTavern's {@code "User"} with no description). */
public record PromptPersona(String name, String description) {
    public static final PromptPersona DEFAULT = new PromptPersona("User", "");
    public static final int MAX_NAME_LENGTH = Persona.MAX_NAME_LENGTH;
    public static final int MAX_DESCRIPTION_LENGTH = Persona.MAX_DESCRIPTION_LENGTH;

    public PromptPersona {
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

    public static PromptPersona from(Persona persona) {
        Objects.requireNonNull(persona, "persona");
        return new PromptPersona(persona.name(), persona.description());
    }

    @Override
    public String toString() {
        return "PromptPersona[name=<redacted length=" + name.length()
                + ">, description=<redacted length=" + description.length() + ">]";
    }
}
