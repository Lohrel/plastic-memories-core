package dev.lohrel.plasticmemories.core.card;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.lohrel.plasticmemories.core.memory.ConversationMemoryKey;
import dev.lohrel.plasticmemories.core.storage.PrivateJsonFile;
import java.io.IOException;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Per-player versioned store mapping each {@link ConversationMemoryKey} to a card filename and
 * non-destructive field edits. Adapters must supply an isolated file per player.
 *
 * <p>Unknown top-level JSON fields and unknown/legacy edit keys (such as {@code first_message} or
 * {@code system_prompt} from older versions) are carried through load and save without loss.
 */
public final class CardBindingStore {
    private static final int FORMAT_VERSION = 1;
    private static final long MAX_FILE_BYTES = 1_048_576;
    private static final int MAX_FILENAME_LENGTH = 255;
    private static final Set<String> KNOWN_FIELDS = Set.of("version", "bindings");

    private final Path file;

    public CardBindingStore(Path file) {
        this.file = Objects.requireNonNull(file, "file");
    }

    public synchronized Optional<String> boundFile(ConversationMemoryKey key) {
        Objects.requireNonNull(key, "key");
        return Optional.ofNullable(load().bindings().get(key)).map(Binding::file);
    }

    public synchronized Map<CardField, String> edits(ConversationMemoryKey key) {
        Objects.requireNonNull(key, "key");
        Binding binding = load().bindings().get(key);
        return binding == null ? Map.of() : Map.copyOf(binding.edits());
    }

    /** Switching to a different card drops old edits; binding the same file preserves existing edits. */
    public synchronized void bind(ConversationMemoryKey key, String fileName) throws IOException {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(fileName, "fileName");
        if (!isSafeFileName(fileName)) {
            throw new IllegalArgumentException("Invalid card filename.");
        }
        State state = load();
        Binding current = state.bindings().get(key);
        if (current != null && current.file().equals(fileName)) {
            return;
        }
        state.bindings().put(key, new Binding(fileName, new EnumMap<>(CardField.class), new JsonObject()));
        save(state);
    }

    /** Validates a single plain filename (no separators, traversal, colons, control chars, or overflow). */
    public static boolean isSafeFileName(String fileName) {
        if (fileName == null || fileName.isBlank() || fileName.length() > MAX_FILENAME_LENGTH
                || fileName.contains("/") || fileName.contains("\\") || fileName.contains(":")
                || ".".equals(fileName) || "..".equals(fileName)) {
            return false;
        }
        for (int i = 0; i < fileName.length(); i++) {
            char ch = fileName.charAt(i);
            if (ch < 0x20 || ch == 0x7F) {
                return false;
            }
        }
        return true;
    }

    /** Replaces known edits for a bound NPC while preserving any unknown/legacy edit keys. */
    public synchronized void saveEdits(ConversationMemoryKey key, Map<CardField, String> edits) throws IOException {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(edits, "edits");
        State state = load();
        Binding current = state.bindings().get(key);
        if (current == null) {
            return;
        }
        EnumMap<CardField, String> copy = new EnumMap<>(CardField.class);
        edits.forEach((field, text) -> {
            Objects.requireNonNull(field, "field");
            Objects.requireNonNull(text, "text");
            if (text.length() > field.maxLength()) {
                throw new IllegalArgumentException(field.storedName() + " exceeds " + field.maxLength() + " chars");
            }
            copy.put(field, text);
        });
        state.bindings().put(key, new Binding(current.file(), copy, current.unknownEdits()));
        save(state);
    }

    public synchronized void unbind(ConversationMemoryKey key) throws IOException {
        Objects.requireNonNull(key, "key");
        State state = load();
        if (state.bindings().remove(key) != null) {
            save(state);
        }
    }

    private State load() {
        return PrivateJsonFile.read(file, MAX_FILE_BYTES, CardBindingStore::parse)
                .orElseGet(() -> new State(new LinkedHashMap<>(), new JsonObject()));
    }

    private static State parse(JsonObject json) {
        PrivateJsonFile.requireVersion(json, FORMAT_VERSION);
        LinkedHashMap<ConversationMemoryKey, Binding> bindings = new LinkedHashMap<>();
        for (JsonElement element : json.getAsJsonArray("bindings")) {
            JsonObject binding = element.getAsJsonObject();
            EnumMap<CardField, String> edits = new EnumMap<>(CardField.class);
            JsonObject unknownEdits = new JsonObject();
            if (binding.has("edits") && binding.get("edits").isJsonObject()) {
                JsonObject stored = binding.getAsJsonObject("edits");
                for (String name : stored.keySet()) {
                    JsonElement rawVal = stored.get(name);
                    CardField field = CardField.fromStoredName(name);
                    if (field != null && rawVal.isJsonPrimitive() && rawVal.getAsJsonPrimitive().isString()) {
                        String text = rawVal.getAsString();
                        if (text.length() <= field.maxLength()) {
                            edits.put(field, text);
                        } else {
                            unknownEdits.add(name, rawVal.deepCopy());
                        }
                    } else {
                        unknownEdits.add(name, rawVal.deepCopy());
                    }
                }
            }
            String storedFile = binding.get("file").getAsString();
            if (!isSafeFileName(storedFile)) {
                throw new IllegalArgumentException("Unsafe stored card filename.");
            }
            bindings.put(
                    new ConversationMemoryKey(
                            binding.get("worldIdentity").getAsString(),
                            UUID.fromString(binding.get("playerId").getAsString()),
                            UUID.fromString(binding.get("npcId").getAsString())),
                    new Binding(storedFile, edits, unknownEdits));
        }
        JsonObject extras = new JsonObject();
        json.keySet().stream()
                .filter(key -> !KNOWN_FIELDS.contains(key))
                .forEach(key -> extras.add(key, json.get(key).deepCopy()));
        return new State(bindings, extras);
    }

    private void save(State state) throws IOException {
        JsonObject json = new JsonObject();
        json.addProperty("version", FORMAT_VERSION);
        JsonArray bindings = new JsonArray();
        state.bindings().forEach((key, value) -> {
            JsonObject binding = new JsonObject();
            binding.addProperty("worldIdentity", key.worldIdentity());
            binding.addProperty("playerId", key.playerId().toString());
            binding.addProperty("npcId", key.npcId().toString());
            binding.addProperty("file", value.file());
            JsonObject edits = new JsonObject();
            value.unknownEdits().entrySet().forEach(entry -> edits.add(entry.getKey(), entry.getValue()));
            value.edits().forEach((field, text) -> edits.addProperty(field.storedName(), text));
            binding.add("edits", edits);
            bindings.add(binding);
        });
        json.add("bindings", bindings);
        state.extras().entrySet().forEach(extra -> json.add(extra.getKey(), extra.getValue()));
        PrivateJsonFile.write(file, json.toString());
    }

    private record State(Map<ConversationMemoryKey, Binding> bindings, JsonObject extras) {
    }

    private record Binding(String file, Map<CardField, String> edits, JsonObject unknownEdits) {
    }
}
