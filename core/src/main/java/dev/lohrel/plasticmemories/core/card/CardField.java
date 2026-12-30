package dev.lohrel.plasticmemories.core.card;

import java.util.Map;
import java.util.Objects;

/** Editable fields on a {@link CharacterCard}; every field directly shapes NPC replies. */
public enum CardField {
    DESCRIPTION("description", CharacterCard.MAX_DESCRIPTION_LENGTH),
    PERSONALITY("personality", CharacterCard.MAX_PERSONALITY_LENGTH),
    SPEECH_STYLE("speech_style", CharacterCard.MAX_SPEECH_STYLE_LENGTH),
    SCENARIO("scenario", CharacterCard.MAX_SCENARIO_LENGTH),
    NOTES("notes", CharacterCard.MAX_NOTES_LENGTH);

    private final String storedName;
    private final int maxLength;

    CardField(String storedName, int maxLength) {
        this.storedName = storedName;
        this.maxLength = maxLength;
    }

    public String storedName() {
        return storedName;
    }

    public int maxLength() {
        return maxLength;
    }

    public String get(CharacterCard card) {
        Objects.requireNonNull(card, "card");
        return switch (this) {
            case DESCRIPTION -> card.description();
            case PERSONALITY -> card.personality();
            case SPEECH_STYLE -> card.speechStyle();
            case SCENARIO -> card.scenario();
            case NOTES -> card.notes();
        };
    }

    /** Resolves stored JSON field keys, including legacy {@code example_dialogue} -> {@link #SPEECH_STYLE}. */
    public static CardField fromStoredName(String name) {
        if (name == null) {
            return null;
        }
        if ("example_dialogue".equals(name)) {
            return SPEECH_STYLE;
        }
        for (CardField field : values()) {
            if (field.storedName.equals(name)) {
                return field;
            }
        }
        return null;
    }

    /** Returns a copy of {@code card} with the supplied non-destructive per-field edits applied. */
    public static CharacterCard apply(CharacterCard card, Map<CardField, String> edits) {
        Objects.requireNonNull(card, "card");
        Objects.requireNonNull(edits, "edits");
        if (edits.isEmpty()) {
            return card;
        }
        return new CharacterCard(
                card.name(),
                edits.getOrDefault(DESCRIPTION, card.description()),
                edits.getOrDefault(PERSONALITY, card.personality()),
                edits.getOrDefault(SPEECH_STYLE, card.speechStyle()),
                edits.getOrDefault(SCENARIO, card.scenario()),
                edits.getOrDefault(NOTES, card.notes()),
                card.portraitAssetPath(),
                card.embeddedLorebook());
    }
}
