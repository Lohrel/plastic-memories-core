package dev.lohrel.plasticmemories.core.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

final class PromptMacrosTest {

    @Test
    void expandsMacrosInOnePassWithoutRecursiveReExpansion() {
        assertEquals(
                "Alex greets Seraphina; Seraphina waves at Alex.",
                PromptMacros.apply("{{user}} greets {{char}}; <BOT> waves at <USER>.", "Alex", "Seraphina"));

        // A user named "{{char}}" must not be expanded a second time into the NPC's name.
        assertEquals(
                "Hello {{char}}, I am Seraphina.",
                PromptMacros.apply("Hello {{user}}, I am {{char}}.", "{{char}}", "Seraphina"));

        assertEquals(
                "Keep {{unknown}} and $1 intact for Al$x.",
                PromptMacros.apply("Keep {{unknown}} and $1 intact for {{user}}.", "Al$x", "Sera"));
    }
}
