package dev.lohrel.plasticmemories.core.card;

import dev.lohrel.plasticmemories.core.memory.ConversationMemoryKey;
import java.io.IOException;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Combines a player's {@link CharacterCardFolder} with per-NPC bindings and non-destructive edits. */
public final class CharacterCards {
    private final CharacterCardFolder folder;
    private final CardBindingStore bindings;

    public CharacterCards(CharacterCardFolder folder, CardBindingStore bindings) {
        this.folder = Objects.requireNonNull(folder, "folder");
        this.bindings = Objects.requireNonNull(bindings, "bindings");
    }

    public CharacterCardFolder folder() {
        return folder;
    }

    public Optional<String> boundFile(ConversationMemoryKey key) {
        return bindings.boundFile(key);
    }

    /** The NPC's card with this player's non-destructive edits applied. */
    public Optional<CharacterCard> boundCard(ConversationMemoryKey key) {
        return editableCard(key).map(EditableCard::card);
    }

    public Optional<EditableCard> editableCard(ConversationMemoryKey key) {
        Optional<CharacterCardFolder.CardFile> file = bindings.boundFile(key).flatMap(folder::find);
        if (file.isEmpty()) {
            return Optional.empty();
        }
        Map<CardField, String> edits = bindings.edits(key);
        CharacterCard edited;
        try {
            edited = CardField.apply(file.orElseThrow().card(), edits);
        } catch (IllegalArgumentException exception) {
            edited = file.orElseThrow().card();
            edits = Map.of();
        }
        return Optional.of(new EditableCard(
                file.orElseThrow().fileName(),
                edited,
                file.orElseThrow().card(),
                edits.keySet().isEmpty() ? Set.of() : EnumSet.copyOf(edits.keySet())));
    }

    /** Stores only fields that differ from the source card file so unedited fields keep tracking it. */
    public void saveEdits(ConversationMemoryKey key, Map<CardField, String> values) throws IOException {
        Objects.requireNonNull(values, "values");
        Optional<CharacterCardFolder.CardFile> file = bindings.boundFile(key).flatMap(folder::find);
        if (file.isEmpty()) {
            return;
        }
        EnumMap<CardField, String> edits = new EnumMap<>(CardField.class);
        edits.putAll(bindings.edits(key));
        CharacterCard fromFile = file.orElseThrow().card();
        values.forEach((field, value) -> {
            Objects.requireNonNull(field, "field");
            Objects.requireNonNull(value, "value");
            if (value.equals(field.get(fromFile))) {
                edits.remove(field);
            } else {
                edits.put(field, value);
            }
        });
        CardField.apply(fromFile, edits);
        bindings.saveEdits(key, edits);
    }

    public void resetEdits(ConversationMemoryKey key) throws IOException {
        bindings.saveEdits(key, Map.of());
    }

    public void bind(ConversationMemoryKey key, String fileName) throws IOException {
        bindings.bind(key, fileName);
    }

    public void unbind(ConversationMemoryKey key) throws IOException {
        bindings.unbind(key);
    }

    public record EditableCard(
            String fileName, CharacterCard card, CharacterCard fromFile, Set<CardField> edited) {
        @Override
        public String toString() {
            return "EditableCard[fileName=" + fileName + ", edited=" + edited + ", card=" + card + "]";
        }
    }
}
