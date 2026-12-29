package dev.lohrel.plasticmemories.core.memory;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.lohrel.plasticmemories.core.storage.PrivateJsonFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Persists each {@code (world, player, npc)} conversation memory as an owner-only hashed JSON file.
 * Unreadable or future-version files are set aside rather than overwritten, and unknown top-level
 * or per-turn fields on version 1 files are preserved across load and save.
 */
public final class ConversationMemoryStore {
    private static final int FORMAT_VERSION = 1;
    private static final long MAX_FILE_BYTES = 262_144;
    private static final Set<String> KNOWN_TOP_FIELDS = Set.of("version", "turns");
    private static final Set<String> KNOWN_TURN_FIELDS =
            Set.of("player", "npc", "world", "dayTime", "ticks", "realTime");

    private final Path directory;

    public ConversationMemoryStore(Path directory) {
        this.directory = Objects.requireNonNull(directory, "directory");
    }

    public synchronized ConversationMemory load(ConversationMemoryKey key) {
        Objects.requireNonNull(key, "key");
        return PrivateJsonFile.read(fileForTesting(key), MAX_FILE_BYTES, ConversationMemoryStore::parse)
                .orElse(ConversationMemory.empty());
    }

    public synchronized void save(ConversationMemoryKey key, ConversationMemory memory) throws IOException {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(memory, "memory");
        Path file = fileForTesting(key);

        Optional<JsonObject> existingOpt = PrivateJsonFile.read(file, MAX_FILE_BYTES, existing -> {
            PrivateJsonFile.requireVersion(existing, FORMAT_VERSION);
            return existing;
        });

        Map<ConversationTurn, Deque<JsonObject>> existingTurnsByContent = indexExistingTurns(existingOpt);

        JsonObject json = new JsonObject();
        json.addProperty("version", FORMAT_VERSION);
        JsonArray turns = new JsonArray();
        for (ConversationTurn turn : memory.turns()) {
            JsonObject storedTurn = new JsonObject();
            storedTurn.addProperty("player", turn.playerMessage());
            storedTurn.addProperty("npc", turn.npcReply());
            if (turn.world()) {
                storedTurn.addProperty("world", true);
            }
            turn.time().ifPresent(time -> {
                storedTurn.addProperty("dayTime", time.dayTime());
                storedTurn.addProperty("ticks", time.ticks());
                storedTurn.addProperty("realTime", time.realMillis());
            });
            Deque<JsonObject> priorMatches = existingTurnsByContent.get(turn);
            if (priorMatches != null && !priorMatches.isEmpty()) {
                copyUnknownFields(priorMatches.removeFirst(), storedTurn, KNOWN_TURN_FIELDS);
            }
            turns.add(storedTurn);
        }
        json.add("turns", turns);
        existingOpt.ifPresent(existing -> copyUnknownFields(existing, json, KNOWN_TOP_FIELDS));

        PrivateJsonFile.createPrivateDirectory(directory);
        PrivateJsonFile.write(file, json.toString());
    }

    public synchronized void clear(ConversationMemoryKey key) throws IOException {
        Objects.requireNonNull(key, "key");
        if (Files.isSymbolicLink(directory.toAbsolutePath().normalize())) {
            throw new IOException("Refusing to clear inside symbolic link directory.");
        }
        Path file = fileForTesting(key).toAbsolutePath().normalize();
        if (Files.isSymbolicLink(file)) {
            throw new IOException("Refusing to delete symbolic link.");
        }
        Files.deleteIfExists(file);
    }

    Path fileForTesting(ConversationMemoryKey key) {
        return directory.resolve(hashKey(key) + ".json");
    }

    private static ConversationMemory parse(JsonObject json) {
        PrivateJsonFile.requireVersion(json, FORMAT_VERSION);
        // Replay through append() so a file saved under larger limits keeps its newest turns.
        ConversationMemory memory = ConversationMemory.empty();
        for (JsonElement element : json.getAsJsonArray("turns")) {
            JsonObject storedTurn = element.getAsJsonObject();
            boolean world = storedTurn.has("world") && storedTurn.get("world").getAsBoolean();
            String player = storedTurn.get("player").getAsString();
            String npc = storedTurn.get("npc").getAsString();
            Optional<TurnTime> when = time(storedTurn);
            memory = world ? memory.appendWorld(player, npc, when) : memory.append(player, npc, when);
        }
        return memory;
    }

    private static Map<ConversationTurn, Deque<JsonObject>> indexExistingTurns(Optional<JsonObject> existingOpt) {
        Map<ConversationTurn, Deque<JsonObject>> indexed = new HashMap<>();
        if (existingOpt.isEmpty()) {
            return indexed;
        }
        JsonElement turnsEl = existingOpt.get().get("turns");
        if (turnsEl == null || !turnsEl.isJsonArray()) {
            return indexed;
        }
        for (JsonElement element : turnsEl.getAsJsonArray()) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject obj = element.getAsJsonObject();
            try {
                boolean world = obj.has("world") && obj.get("world").getAsBoolean();
                ConversationTurn turn = new ConversationTurn(
                        obj.get("player").getAsString(),
                        obj.get("npc").getAsString(),
                        time(obj),
                        world);
                indexed.computeIfAbsent(turn, ignored -> new ArrayDeque<>()).addLast(obj);
            } catch (RuntimeException ignored) {
                // Skip malformed entries when indexing unknown fields.
            }
        }
        return indexed;
    }

    private static void copyUnknownFields(JsonObject source, JsonObject target, Set<String> knownFields) {
        for (String field : source.keySet()) {
            if (!knownFields.contains(field)) {
                target.add(field, source.get(field).deepCopy());
            }
        }
    }

    private static Optional<TurnTime> time(JsonObject storedTurn) {
        try {
            return storedTurn.has("dayTime") && storedTurn.has("ticks") && storedTurn.has("realTime")
                    ? Optional.of(new TurnTime(
                            storedTurn.get("dayTime").getAsLong(),
                            storedTurn.get("ticks").getAsLong(),
                            storedTurn.get("realTime").getAsLong()))
                    : Optional.empty();
        } catch (RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    /** Hashed so file names never reveal world paths, server addresses, or player/NPC UUIDs. */
    private static String hashKey(ConversationMemoryKey key) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String value = key.worldIdentity() + "\u0000" + key.playerId() + "\u0000" + key.npcId();
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.");
        }
    }
}
