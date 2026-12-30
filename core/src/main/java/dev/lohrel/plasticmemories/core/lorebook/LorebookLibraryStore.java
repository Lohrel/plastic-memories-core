package dev.lohrel.plasticmemories.core.lorebook;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.lohrel.plasticmemories.core.memory.ConversationMemoryKey;
import dev.lohrel.plasticmemories.core.storage.PrivateJsonFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Per-player versioned lorebook library ({@code library.json}) storing imported lorebooks,
 * per-player global activations, and per-{@link ConversationMemoryKey} NPC bindings.
 *
 * <p>Adapters must pass a distinct directory per player so one player's global or NPC lorebooks
 * never affect another player. Unknown top-level JSON fields are carried through load and save.
 */
public final class LorebookLibraryStore {
    private static final int FORMAT_VERSION = 1;
    private static final String STATE_FILE = "library.json";
    private static final Set<String> KNOWN_TOP_LEVEL_FIELDS =
            Set.of("version", "artifacts", "globalActive", "bindings", "npcLorebooks");

    private final Path directory;

    public LorebookLibraryStore(Path directory) {
        this.directory = Objects.requireNonNull(directory, "directory");
    }

    /** Stores a standalone lorebook import, switched off by default. */
    public synchronized UUID store(LorebookImportResult result) throws IOException {
        requireLorebook(result);
        return add(loadState(), result);
    }

    /** Like {@link #store}, skipping files whose {@code sourceFilename} is already stored. */
    public synchronized Optional<UUID> storeIfAbsent(LorebookImportResult result) throws IOException {
        requireLorebook(result);
        LibraryState state = loadState();
        if (state.artifacts().stream()
                .anyMatch(artifact -> artifact.result().sourceFilename().equals(result.sourceFilename()))) {
            return Optional.empty();
        }
        return Optional.of(add(state, result));
    }

    public synchronized List<ArtifactSummary> listArtifacts() {
        return listArtifacts(Optional.empty());
    }

    public synchronized List<ArtifactSummary> listArtifacts(Optional<ConversationMemoryKey> currentNpc) {
        Objects.requireNonNull(currentNpc, "currentNpc");
        LibraryState state = loadState();
        ArrayList<ArtifactSummary> summaries = new ArrayList<>();
        for (StoredArtifact artifact : state.artifacts()) {
            LorebookImportResult result = artifact.result();
            summaries.add(new ArtifactSummary(
                    artifact.id(),
                    result.sourceFilename(),
                    result.format(),
                    result.profile(),
                    result.activationPossible(),
                    state.globalActive().contains(artifact.id()),
                    currentNpc.map(key -> state.npcLorebooks().contains(new NpcBinding(key, artifact.id())))
                            .orElse(false),
                    result.skippedEntryCount()));
        }
        return List.copyOf(summaries);
    }

    public synchronized boolean remove(UUID id) throws IOException {
        Objects.requireNonNull(id, "id");
        LibraryState state = loadState();
        List<StoredArtifact> artifacts = state.artifacts().stream()
                .filter(artifact -> !artifact.id().equals(id))
                .toList();
        if (artifacts.size() == state.artifacts().size()) {
            return false;
        }
        LinkedHashSet<UUID> active = new LinkedHashSet<>(state.globalActive());
        active.remove(id);
        List<NpcBinding> npcLorebooks = state.npcLorebooks().stream()
                .filter(binding -> !binding.artifactId().equals(id))
                .toList();
        saveState(new LibraryState(artifacts, active, npcLorebooks, state.extras()));
        return true;
    }

    public synchronized void activateGlobal(UUID id) throws IOException {
        Objects.requireNonNull(id, "id");
        LibraryState state = loadState();
        requireActivatable(state, id);
        LinkedHashSet<UUID> active = new LinkedHashSet<>(state.globalActive());
        active.add(id);
        saveState(state.withGlobalActive(active));
    }

    public synchronized void deactivateGlobal(UUID id) throws IOException {
        Objects.requireNonNull(id, "id");
        LibraryState state = loadState();
        LinkedHashSet<UUID> active = new LinkedHashSet<>(state.globalActive());
        active.remove(id);
        saveState(state.withGlobalActive(active));
    }

    public synchronized void bindLorebook(ConversationMemoryKey key, UUID id) throws IOException {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(id, "id");
        LibraryState state = loadState();
        requireActivatable(state, id);
        NpcBinding binding = new NpcBinding(key, id);
        if (state.npcLorebooks().contains(binding)) {
            return;
        }
        ArrayList<NpcBinding> npcLorebooks = new ArrayList<>(state.npcLorebooks());
        npcLorebooks.add(binding);
        saveState(state.withNpcLorebooks(npcLorebooks));
    }

    public synchronized void unbindLorebook(ConversationMemoryKey key, UUID id) throws IOException {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(id, "id");
        LibraryState state = loadState();
        saveState(state.withNpcLorebooks(state.npcLorebooks().stream()
                .filter(binding -> !binding.equals(new NpcBinding(key, id)))
                .toList()));
    }

    /** Active lorebooks for this conversation: NPC-bound books first, then this player's global books (deduplicated). */
    public synchronized List<Lorebook> activeLorebooks(ConversationMemoryKey key) {
        Objects.requireNonNull(key, "key");
        LibraryState state = loadState();
        LinkedHashSet<UUID> lorebookIds = new LinkedHashSet<>();
        state.npcLorebooks().stream()
                .filter(binding -> binding.key().equals(key))
                .forEach(binding -> lorebookIds.add(binding.artifactId()));
        lorebookIds.addAll(state.globalActive());
        ArrayList<Lorebook> lorebooks = new ArrayList<>();
        for (UUID id : lorebookIds) {
            state.find(id)
                    .map(StoredArtifact::result)
                    .filter(LorebookImportResult::activationPossible)
                    .flatMap(LorebookImportResult::lorebook)
                    .ifPresent(lorebooks::add);
        }
        return List.copyOf(lorebooks);
    }

    private static void requireLorebook(LorebookImportResult result) {
        Objects.requireNonNull(result, "result");
        if (result.characterCardDetected()) {
            throw new IllegalArgumentException("Character cards belong in the character-cards folder.");
        }
        if (result.lorebook().isEmpty()) {
            throw new IllegalArgumentException("An import without a lorebook cannot be stored.");
        }
    }

    private UUID add(LibraryState state, LorebookImportResult result) throws IOException {
        UUID id;
        do {
            id = UUID.randomUUID();
        } while (state.find(id).isPresent());
        ArrayList<StoredArtifact> artifacts = new ArrayList<>(state.artifacts());
        artifacts.add(new StoredArtifact(id, result));
        saveState(state.withArtifacts(artifacts));
        return id;
    }

    private static void requireActivatable(LibraryState state, UUID id) {
        StoredArtifact artifact = state.find(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown imported lorebook artifact."));
        if (!artifact.result().activationPossible()) {
            throw new IllegalArgumentException("Artifact cannot be activated.");
        }
    }

    private LibraryState loadState() {
        return PrivateJsonFile.read(
                        stateFile(), LorebookLimits.MAX_NORMALIZED_DOCUMENT_BYTES, LorebookLibraryStore::parseState)
                .orElse(LibraryState.empty());
    }

    private static LibraryState parseState(JsonObject root) {
        PrivateJsonFile.requireVersion(root, FORMAT_VERSION);
        ArrayList<StoredArtifact> artifacts = new ArrayList<>();
        for (JsonElement artifact : array(root, "artifacts")) {
            JsonObject obj = artifact.getAsJsonObject();
            // Early v1 libraries also stored character cards; those live in CharacterCardFolder.
            if (!obj.has("card")) {
                artifacts.add(readArtifact(obj));
            }
        }
        LinkedHashSet<UUID> active = new LinkedHashSet<>();
        for (JsonElement id : array(root, "globalActive")) {
            active.add(UUID.fromString(id.getAsString()));
        }
        ArrayList<NpcBinding> npcLorebooks = new ArrayList<>();
        if (root.has("npcLorebooks")) {
            for (JsonElement binding : array(root, "npcLorebooks")) {
                npcLorebooks.add(readBinding(binding.getAsJsonObject()));
            }
        }
        JsonObject extras = new JsonObject();
        for (String key : root.keySet()) {
            if (!KNOWN_TOP_LEVEL_FIELDS.contains(key)) {
                extras.add(key, root.get(key).deepCopy());
            }
        }
        return new LibraryState(artifacts, active, npcLorebooks, extras);
    }

    private void saveState(LibraryState state) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("version", FORMAT_VERSION);
        JsonArray artifacts = new JsonArray();
        for (StoredArtifact artifact : state.artifacts()) {
            artifacts.add(writeArtifact(artifact));
        }
        root.add("artifacts", artifacts);
        JsonArray active = new JsonArray();
        for (UUID id : state.globalActive()) {
            active.add(id.toString());
        }
        root.add("globalActive", active);
        JsonArray npcLorebooks = new JsonArray();
        for (NpcBinding binding : state.npcLorebooks()) {
            npcLorebooks.add(writeBinding(binding));
        }
        root.add("npcLorebooks", npcLorebooks);
        state.extras().entrySet().forEach(extra -> root.add(extra.getKey(), extra.getValue()));
        byte[] bytes = root.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > LorebookLimits.MAX_NORMALIZED_DOCUMENT_BYTES) {
            throw new IOException("Lorebook library exceeds its bounded storage budget.");
        }
        PrivateJsonFile.createPrivateDirectory(directory);
        PrivateJsonFile.write(stateFile(), bytes);
    }

    private static JsonObject writeArtifact(StoredArtifact artifact) {
        JsonObject json = new JsonObject();
        json.addProperty("id", artifact.id().toString());
        writeResult(json, artifact.result());
        return json;
    }

    private static StoredArtifact readArtifact(JsonObject json) {
        return new StoredArtifact(UUID.fromString(string(json, "id")), readResult(json));
    }

    private static void writeResult(JsonObject target, LorebookImportResult result) {
        target.addProperty("format", result.format().name());
        target.addProperty("profile", result.profile().name());
        target.addProperty("sourceFilename", result.sourceFilename());
        target.addProperty("acceptedEntryCount", result.acceptedEntryCount());
        target.addProperty("rejectedEntryCount", result.rejectedEntryCount());
        target.addProperty("activationPossible", result.activationPossible());
        JsonArray diagnostics = new JsonArray();
        for (LorebookImportResult.Diagnostic diagnostic : result.diagnostics()) {
            JsonObject value = new JsonObject();
            value.addProperty("code", diagnostic.code().name());
            value.addProperty("severity", diagnostic.severity().name());
            diagnostics.add(value);
        }
        target.add("diagnostics", diagnostics);
        result.lorebook().ifPresent(lorebook -> target.add("lorebook", writeLorebook(lorebook)));
    }

    private static LorebookImportResult readResult(JsonObject json) {
        ArrayList<LorebookImportResult.Diagnostic> diagnostics = new ArrayList<>();
        for (JsonElement value : array(json, "diagnostics")) {
            JsonObject diagnostic = value.getAsJsonObject();
            diagnostics.add(new LorebookImportResult.Diagnostic(
                    LorebookImportResult.DiagnosticCode.valueOf(string(diagnostic, "code")),
                    LorebookImportResult.Severity.valueOf(string(diagnostic, "severity"))));
        }
        Optional<Lorebook> lorebook = json.has("lorebook")
                ? Optional.of(readLorebook(object(json, "lorebook")))
                : Optional.empty();
        return new LorebookImportResult(
                LorebookSourceFormat.valueOf(string(json, "format")),
                CompatibilityProfile.fromPersistedName(string(json, "profile")),
                string(json, "sourceFilename"),
                lorebook,
                false,
                integer(json, "acceptedEntryCount"),
                integer(json, "rejectedEntryCount"),
                diagnostics,
                lorebook.isPresent());
    }

    private static JsonObject writeLorebook(Lorebook lorebook) {
        JsonObject json = new JsonObject();
        json.addProperty("format", lorebook.format().name());
        json.addProperty("profile", lorebook.profile().name());
        json.addProperty("sourceVersion", lorebook.sourceVersion());
        json.addProperty("defaultScanDepth", lorebook.defaultScanDepth());
        json.addProperty("recursiveScanning", lorebook.recursiveScanning());
        json.addProperty("maxRecursionSteps", lorebook.maxRecursionSteps());
        JsonArray entries = new JsonArray();
        for (LorebookEntry entry : lorebook.entries()) {
            entries.add(writeEntry(entry));
        }
        json.add("entries", entries);
        return json;
    }

    private static Lorebook readLorebook(JsonObject json) {
        ArrayList<LorebookEntry> entries = new ArrayList<>();
        for (JsonElement entry : array(json, "entries")) {
            entries.add(readEntry(entry.getAsJsonObject()));
        }
        return new Lorebook(
                LorebookSourceFormat.valueOf(string(json, "format")),
                CompatibilityProfile.fromPersistedName(string(json, "profile")),
                integer(json, "sourceVersion"),
                integer(json, "defaultScanDepth"),
                bool(json, "recursiveScanning"),
                integer(json, "maxRecursionSteps", 0),
                entries);
    }

    private static JsonObject writeEntry(LorebookEntry entry) {
        JsonObject json = new JsonObject();
        json.addProperty("id", entry.id());
        json.addProperty("sourceOrder", entry.sourceOrder());
        json.add("primaryKeys", strings(entry.primaryKeys()));
        json.add("secondaryKeys", strings(entry.secondaryKeys()));
        json.addProperty("content", entry.content());
        json.addProperty("order", entry.order());
        json.addProperty("enabled", entry.enabled());
        json.addProperty("constant", entry.constant());
        json.addProperty("selective", entry.selective());
        json.addProperty("secondaryKeyLogic", entry.secondaryKeyLogic().name());
        JsonObject match = new JsonObject();
        match.addProperty("caseSensitive", entry.matchOptions().caseSensitive());
        match.addProperty("wholeWord", entry.matchOptions().wholeWord());
        match.addProperty("regex", entry.matchOptions().regex());
        match.addProperty("scanDepth", entry.matchOptions().scanDepth());
        json.add("matchOptions", match);
        JsonObject insertion = new JsonObject();
        insertion.addProperty("sourcePosition", entry.insertion().sourcePosition());
        insertion.addProperty("depth", entry.insertion().depth());
        insertion.addProperty("role", entry.insertion().role().name());
        insertion.addProperty("outletName", entry.insertion().outletName());
        json.add("insertion", insertion);
        JsonObject activation = new JsonObject();
        activation.addProperty("probabilityPercent", entry.activationState().probabilityPercent());
        activation.addProperty("stickyTurns", entry.activationState().stickyTurns());
        activation.addProperty("cooldownTurns", entry.activationState().cooldownTurns());
        activation.addProperty("delayTurns", entry.activationState().delayTurns());
        activation.addProperty("group", entry.activationState().group());
        activation.addProperty("groupWeight", entry.activationState().groupWeight());
        json.add("activationState", activation);
        JsonObject recursion = new JsonObject();
        recursion.addProperty("recursive", entry.recursionOptions().recursive());
        recursion.addProperty("preventRecursion", entry.recursionOptions().preventRecursion());
        recursion.addProperty("excludeRecursion", entry.recursionOptions().excludeRecursion());
        recursion.addProperty("delayUntilRecursion", entry.recursionOptions().delayUntilRecursion());
        json.add("recursionOptions", recursion);
        return json;
    }

    private static LorebookEntry readEntry(JsonObject json) {
        JsonObject match = object(json, "matchOptions");
        JsonObject insertion = object(json, "insertion");
        JsonObject activation = object(json, "activationState");
        JsonObject recursion = object(json, "recursionOptions");
        return new LorebookEntry(
                string(json, "id"),
                integer(json, "sourceOrder"),
                strings(array(json, "primaryKeys")),
                strings(array(json, "secondaryKeys")),
                string(json, "content"),
                integer(json, "order"),
                bool(json, "enabled"),
                bool(json, "constant"),
                bool(json, "selective"),
                LorebookEntry.SecondaryKeyLogic.valueOf(string(json, "secondaryKeyLogic")),
                new LorebookEntry.MatchOptions(
                        bool(match, "caseSensitive"),
                        bool(match, "wholeWord"),
                        bool(match, "regex"),
                        integer(match, "scanDepth")),
                new LorebookEntry.Insertion(
                        integer(insertion, "sourcePosition"),
                        integer(insertion, "depth"),
                        LorebookEntry.SourceRole.valueOf(string(insertion, "role")),
                        string(insertion, "outletName")),
                new LorebookEntry.ActivationState(
                        integer(activation, "probabilityPercent"),
                        integer(activation, "stickyTurns"),
                        integer(activation, "cooldownTurns"),
                        integer(activation, "delayTurns"),
                        string(activation, "group"),
                        integer(activation, "groupWeight")),
                new LorebookEntry.RecursionOptions(
                        bool(recursion, "recursive"),
                        bool(recursion, "preventRecursion"),
                        bool(recursion, "excludeRecursion"),
                        bool(recursion, "delayUntilRecursion")));
    }

    private static JsonObject writeBinding(NpcBinding binding) {
        JsonObject json = new JsonObject();
        json.addProperty("worldIdentity", binding.key().worldIdentity());
        json.addProperty("playerId", binding.key().playerId().toString());
        json.addProperty("npcId", binding.key().npcId().toString());
        json.addProperty("artifactId", binding.artifactId().toString());
        return json;
    }

    private static NpcBinding readBinding(JsonObject json) {
        return new NpcBinding(
                new ConversationMemoryKey(
                        string(json, "worldIdentity"),
                        UUID.fromString(string(json, "playerId")),
                        UUID.fromString(string(json, "npcId"))),
                UUID.fromString(string(json, "artifactId")));
    }

    private static JsonArray strings(List<String> values) {
        JsonArray array = new JsonArray();
        for (String value : values) {
            array.add(value);
        }
        return array;
    }

    private static List<String> strings(JsonArray values) {
        ArrayList<String> result = new ArrayList<>(values.size());
        for (JsonElement value : values) {
            result.add(value.getAsString());
        }
        return List.copyOf(result);
    }

    private static JsonArray array(JsonObject json, String name) {
        JsonElement value = json.get(name);
        if (value == null || !value.isJsonArray()) {
            throw new IllegalArgumentException("Invalid lorebook library shape.");
        }
        return value.getAsJsonArray();
    }

    private static JsonObject object(JsonObject json, String name) {
        JsonElement value = json.get(name);
        if (value == null || !value.isJsonObject()) {
            throw new IllegalArgumentException("Invalid lorebook library shape.");
        }
        return value.getAsJsonObject();
    }

    private static String string(JsonObject json, String name) {
        JsonElement value = json.get(name);
        if (value == null || !value.isJsonPrimitive()) {
            throw new IllegalArgumentException("Invalid lorebook library shape.");
        }
        return value.getAsString();
    }

    private static int integer(JsonObject json, String name) {
        JsonElement value = json.get(name);
        if (value == null || !value.isJsonPrimitive()) {
            throw new IllegalArgumentException("Invalid lorebook library shape.");
        }
        return value.getAsInt();
    }

    private static int integer(JsonObject json, String name, int fallback) {
        JsonElement value = json.get(name);
        if (value == null) {
            return fallback;
        }
        if (!value.isJsonPrimitive()) {
            throw new IllegalArgumentException("Invalid lorebook library shape.");
        }
        return value.getAsInt();
    }

    private static boolean bool(JsonObject json, String name) {
        JsonElement value = json.get(name);
        if (value == null || !value.isJsonPrimitive()) {
            throw new IllegalArgumentException("Invalid lorebook library shape.");
        }
        return value.getAsBoolean();
    }

    private Path stateFile() {
        return directory.resolve(STATE_FILE);
    }

    public record ArtifactSummary(
            UUID id,
            String sourceFilename,
            LorebookSourceFormat format,
            CompatibilityProfile profile,
            boolean activationPossible,
            boolean globallyActive,
            boolean boundToCurrentNpc,
            int skippedEntryCount) {
        public ArtifactSummary {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(sourceFilename, "sourceFilename");
            Objects.requireNonNull(format, "format");
            Objects.requireNonNull(profile, "profile");
        }
    }

    private record StoredArtifact(UUID id, LorebookImportResult result) {}

    private record NpcBinding(ConversationMemoryKey key, UUID artifactId) {}

    private record LibraryState(
            List<StoredArtifact> artifacts,
            LinkedHashSet<UUID> globalActive,
            List<NpcBinding> npcLorebooks,
            JsonObject extras) {
        private LibraryState(
                List<StoredArtifact> artifacts, Set<UUID> globalActive, List<NpcBinding> npcLorebooks, JsonObject extras) {
            this(List.copyOf(artifacts), new LinkedHashSet<>(globalActive), List.copyOf(npcLorebooks), extras.deepCopy());
        }

        static LibraryState empty() {
            return new LibraryState(List.of(), Set.of(), List.of(), new JsonObject());
        }

        LibraryState withArtifacts(List<StoredArtifact> artifacts) {
            return new LibraryState(artifacts, globalActive, npcLorebooks, extras);
        }

        LibraryState withGlobalActive(Set<UUID> active) {
            return new LibraryState(artifacts, active, npcLorebooks, extras);
        }

        LibraryState withNpcLorebooks(List<NpcBinding> bindings) {
            return new LibraryState(artifacts, globalActive, bindings, extras);
        }

        Optional<StoredArtifact> find(UUID id) {
            return artifacts.stream().filter(artifact -> artifact.id().equals(id)).findFirst();
        }
    }
}
