package dev.lohrel.plasticmemories.core.persona;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.lohrel.plasticmemories.core.memory.ConversationMemoryKey;
import dev.lohrel.plasticmemories.core.storage.PrivateJsonFile;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Per-player versioned store for saved personas, the active persona, and per-NPC persona locks
 * (a lock wins over the active persona). Adapters must pass a distinct file per player.
 */
public final class PersonaStore {
    private static final int FORMAT_VERSION = 1;
    private static final long MAX_FILE_BYTES = 4_194_304;
    private static final int MAX_PERSONAS = 256;
    private static final Set<String> KNOWN_FIELDS = Set.of("version", "personas", "active", "npcLocks");
    private static final Set<String> KNOWN_PERSONA_FIELDS = Set.of("id", "name", "description");

    private final Path file;

    public PersonaStore(Path file) {
        this.file = Objects.requireNonNull(file, "file");
    }

    public synchronized List<Persona> list() {
        return load().personas().values().stream().map(StoredPersona::persona).toList();
    }

    public synchronized Persona create(String name, String description) throws IOException {
        State state = load();
        if (state.personas().size() >= MAX_PERSONAS) {
            throw new IllegalArgumentException("Too many personas.");
        }
        Persona persona = new Persona(UUID.randomUUID(), name, description);
        state.personas().put(persona.id(), new StoredPersona(persona, new JsonObject()));
        save(state);
        return persona;
    }

    public synchronized void update(Persona persona) throws IOException {
        Objects.requireNonNull(persona, "persona");
        State state = load();
        StoredPersona existing = state.personas().get(persona.id());
        if (existing == null) {
            throw new IllegalArgumentException("Unknown persona.");
        }
        state.personas().put(persona.id(), new StoredPersona(persona, existing.extras()));
        save(state);
    }

    /** Deletes a persona, clearing it as active and removing any NPC locks pointing to it. */
    public synchronized void delete(UUID id) throws IOException {
        Objects.requireNonNull(id, "id");
        State state = load();
        state.personas().remove(id);
        state.npcLocks().values().removeIf(id::equals);
        save(new State(state.personas(), id.equals(state.active()) ? null : state.active(), state.npcLocks(),
                state.extras(), state.unreadable()));
    }

    public synchronized Optional<Persona> active() {
        State state = load();
        return Optional.ofNullable(state.active()).map(state.personas()::get).map(StoredPersona::persona);
    }

    public synchronized void setActive(UUID id) throws IOException {
        State state = load();
        if (id != null && !state.personas().containsKey(id)) {
            throw new IllegalArgumentException("Unknown persona.");
        }
        save(new State(state.personas(), id, state.npcLocks(), state.extras(), state.unreadable()));
    }

    /** Cycles to the next saved persona (wrapping around); returns empty if none exist. */
    public synchronized Optional<Persona> cycleActive() throws IOException {
        State state = load();
        List<UUID> ids = new ArrayList<>(state.personas().keySet());
        if (ids.isEmpty()) {
            return Optional.empty();
        }
        int next = (ids.indexOf(state.active()) + 1) % ids.size();
        save(new State(state.personas(), ids.get(next), state.npcLocks(), state.extras(), state.unreadable()));
        return Optional.of(state.personas().get(ids.get(next)).persona());
    }

    public synchronized Optional<Persona> lockedFor(ConversationMemoryKey npc) {
        Objects.requireNonNull(npc, "npc");
        State state = load();
        return Optional.ofNullable(state.npcLocks().get(npc)).map(state.personas()::get).map(StoredPersona::persona);
    }

    public synchronized void lock(ConversationMemoryKey npc, UUID id) throws IOException {
        Objects.requireNonNull(npc, "npc");
        Objects.requireNonNull(id, "id");
        State state = load();
        if (!state.personas().containsKey(id)) {
            throw new IllegalArgumentException("Unknown persona.");
        }
        state.npcLocks().put(npc, id);
        save(state);
    }

    public synchronized void unlock(ConversationMemoryKey npc) throws IOException {
        Objects.requireNonNull(npc, "npc");
        State state = load();
        if (state.npcLocks().remove(npc) != null) {
            save(state);
        }
    }

    /** Persona for this NPC: its explicit lock if present, otherwise this player's active persona. */
    public synchronized Optional<Persona> personaFor(ConversationMemoryKey npc) {
        return lockedFor(npc).or(this::active);
    }

    private State load() {
        return PrivateJsonFile.read(file, MAX_FILE_BYTES, PersonaStore::parse)
                .orElseGet(() -> new State(
                        new LinkedHashMap<>(), null, new LinkedHashMap<>(), new JsonObject(), List.of()));
    }

    private static State parse(JsonObject json) {
        PrivateJsonFile.requireVersion(json, FORMAT_VERSION);
        LinkedHashMap<UUID, StoredPersona> personas = new LinkedHashMap<>();
        List<JsonObject> unreadable = new ArrayList<>();
        for (JsonElement element : json.getAsJsonArray("personas")) {
            JsonObject stored = element.getAsJsonObject();
            try {
                Persona persona = new Persona(
                        UUID.fromString(stored.get("id").getAsString()),
                        stored.get("name").getAsString(),
                        stored.get("description").getAsString());
                JsonObject personaExtras = new JsonObject();
                stored.keySet().stream()
                        .filter(key -> !KNOWN_PERSONA_FIELDS.contains(key))
                        .forEach(key -> personaExtras.add(key, stored.get(key).deepCopy()));
                personas.put(persona.id(), new StoredPersona(persona, personaExtras));
            } catch (RuntimeException exception) {
                unreadable.add(stored.deepCopy());
            }
        }
        UUID active = json.has("active") && !json.get("active").isJsonNull()
                ? UUID.fromString(json.get("active").getAsString())
                : null;
        LinkedHashMap<ConversationMemoryKey, UUID> locks = new LinkedHashMap<>();
        for (JsonElement element : json.getAsJsonArray("npcLocks")) {
            JsonObject lock = element.getAsJsonObject();
            locks.put(new ConversationMemoryKey(
                            lock.get("worldIdentity").getAsString(),
                            UUID.fromString(lock.get("playerId").getAsString()),
                            UUID.fromString(lock.get("npcId").getAsString())),
                    UUID.fromString(lock.get("persona").getAsString()));
        }
        JsonObject extras = new JsonObject();
        json.keySet().stream()
                .filter(key -> !KNOWN_FIELDS.contains(key))
                .forEach(key -> extras.add(key, json.get(key).deepCopy()));
        return new State(personas, active, locks, extras, unreadable);
    }

    private void save(State state) throws IOException {
        JsonObject json = new JsonObject();
        json.addProperty("version", FORMAT_VERSION);
        JsonArray personas = new JsonArray();
        for (StoredPersona entry : state.personas().values()) {
            JsonObject stored = new JsonObject();
            stored.addProperty("id", entry.persona().id().toString());
            stored.addProperty("name", entry.persona().name());
            stored.addProperty("description", entry.persona().description());
            entry.extras().entrySet().forEach(extra -> stored.add(extra.getKey(), extra.getValue()));
            personas.add(stored);
        }
        state.unreadable().forEach(personas::add);
        json.add("personas", personas);
        if (state.active() != null) {
            json.addProperty("active", state.active().toString());
        }
        JsonArray locks = new JsonArray();
        state.npcLocks().forEach((npc, persona) -> {
            JsonObject lock = new JsonObject();
            lock.addProperty("worldIdentity", npc.worldIdentity());
            lock.addProperty("playerId", npc.playerId().toString());
            lock.addProperty("npcId", npc.npcId().toString());
            lock.addProperty("persona", persona.toString());
            locks.add(lock);
        });
        json.add("npcLocks", locks);
        state.extras().entrySet().forEach(extra -> json.add(extra.getKey(), extra.getValue()));
        PrivateJsonFile.write(file, json.toString());
    }

    private record StoredPersona(Persona persona, JsonObject extras) {
    }

    private record State(
            Map<UUID, StoredPersona> personas,
            UUID active,
            Map<ConversationMemoryKey, UUID> npcLocks,
            JsonObject extras,
            List<JsonObject> unreadable) {
    }
}
