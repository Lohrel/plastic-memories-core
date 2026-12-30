package dev.lohrel.plasticmemories.core.card;

import dev.lohrel.plasticmemories.core.lorebook.Lorebook;
import java.util.Objects;
import java.util.Optional;

/**
 * Companion-first private character card containing only the 6 active fields that shape NPC
 * dialogue, plus an optional validated archive portrait path and optional embedded lorebook.
 *
 * <p>Unused SillyTavern metadata, opening messages, and conflicting system/post-history overrides
 * are intentionally omitted at import time.
 */
public record CharacterCard(
        String name,
        String description,
        String personality,
        String speechStyle,
        String scenario,
        String notes,
        Optional<String> portraitAssetPath,
        Optional<Lorebook> embeddedLorebook) {

    public static final int MAX_NAME_LENGTH = 128;
    public static final int MAX_DESCRIPTION_LENGTH = 16_384;
    public static final int MAX_PERSONALITY_LENGTH = 8_192;
    public static final int MAX_SPEECH_STYLE_LENGTH = 8_192;
    public static final int MAX_SCENARIO_LENGTH = 8_192;
    public static final int MAX_NOTES_LENGTH = 4_096;
    public static final int MAX_PORTRAIT_PATH_LENGTH = 256;

    public CharacterCard {
        Objects.requireNonNull(name, "name");
        name = name.strip();
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("Card name must be 1.." + MAX_NAME_LENGTH + " characters");
        }
        description = validate(description, MAX_DESCRIPTION_LENGTH, "description");
        personality = validate(personality, MAX_PERSONALITY_LENGTH, "personality");
        speechStyle = validate(speechStyle, MAX_SPEECH_STYLE_LENGTH, "speechStyle");
        scenario = validate(scenario, MAX_SCENARIO_LENGTH, "scenario");
        notes = validate(notes, MAX_NOTES_LENGTH, "notes");
        Objects.requireNonNull(portraitAssetPath, "portraitAssetPath");
        Objects.requireNonNull(embeddedLorebook, "embeddedLorebook");
        if (portraitAssetPath.isPresent()) {
            String path = portraitAssetPath.get();
            if (path.length() > MAX_PORTRAIT_PATH_LENGTH || ArtifactDecoder.isUnsafeArchivePath(path)) {
                throw new IllegalArgumentException("Unsafe or oversized portraitAssetPath");
            }
        }
    }

    public CharacterCard(
            String name,
            String description,
            String personality,
            String speechStyle,
            String scenario,
            String notes,
            Optional<String> portraitAssetPath) {
        this(name, description, personality, speechStyle, scenario, notes, portraitAssetPath, Optional.empty());
    }

    public static CharacterCard of(
            String name,
            String description,
            String personality,
            String speechStyle,
            String scenario,
            String notes) {
        return new CharacterCard(name, description, personality, speechStyle, scenario, notes, Optional.empty());
    }

    @Override
    public String toString() {
        return "CharacterCard[name=<redacted length=" + name.length()
                + ">, description=<redacted length=" + description.length()
                + ">, personality=<redacted length=" + personality.length()
                + ">, speechStyle=<redacted length=" + speechStyle.length()
                + ">, scenario=<redacted length=" + scenario.length()
                + ">, notes=<redacted length=" + notes.length()
                + ">, hasPortrait=" + portraitAssetPath.isPresent()
                + ", hasEmbeddedLorebook=" + embeddedLorebook.isPresent() + "]";
    }

    private static String validate(String value, int maximumLength, String fieldName) {
        Objects.requireNonNull(value, fieldName);
        if (value.length() > maximumLength) {
            throw new IllegalArgumentException(fieldName + " exceeds " + maximumLength + " characters");
        }
        return value;
    }
}
