package dev.lohrel.plasticmemories.core.provider;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.lohrel.plasticmemories.core.storage.PrivateJsonFile;
import java.io.IOException;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Reads and writes owner-only provider settings JSON, preserving unknown future fields. */
public final class ProviderSettingsStore {
    private static final int FORMAT_VERSION = 1;
    private static final long MAX_FILE_BYTES = 16_384;
    private static final Set<String> KNOWN_FIELDS = Set.of("version", "endpoint", "model", "apiKey", "sampling");

    private final Path file;
    private final boolean allowLoopbackHttp;

    public ProviderSettingsStore(Path file) {
        this(file, true);
    }

    public ProviderSettingsStore(Path file, boolean allowLoopbackHttp) {
        this.file = Objects.requireNonNull(file, "file");
        this.allowLoopbackHttp = allowLoopbackHttp;
    }

    public synchronized Optional<ProviderSettings> load() {
        return PrivateJsonFile.read(file, MAX_FILE_BYTES, this::parse);
    }

    public synchronized void save(ProviderSettings settings) throws IOException {
        Objects.requireNonNull(settings, "settings");
        JsonObject json = new JsonObject();
        json.addProperty("version", FORMAT_VERSION);
        json.addProperty("endpoint", settings.endpoint().toString());
        json.addProperty("model", settings.model());
        json.addProperty("apiKey", settings.apiKey());
        JsonObject sampling = new JsonObject();
        settings.sampling().forEach((parameter, value) -> sampling.addProperty(parameter.wireName(), value));

        // Preserve fields written by newer builds (both top-level and nested sampling keys) without mutating unknown versions.
        PrivateJsonFile.read(file, MAX_FILE_BYTES, existing -> {
            PrivateJsonFile.requireVersion(existing, FORMAT_VERSION);
            return existing;
        }).ifPresent(existing -> {
            JsonElement existingSampling = existing.get("sampling");
            if (existingSampling != null && existingSampling.isJsonObject()) {
                JsonObject existingSamplingObj = existingSampling.getAsJsonObject();
                for (String key : existingSamplingObj.keySet()) {
                    if (SamplingParameter.fromWireName(key).isEmpty()) {
                        sampling.add(key, existingSamplingObj.get(key).deepCopy());
                    }
                }
            }
            for (String key : existing.keySet()) {
                if (!KNOWN_FIELDS.contains(key)) {
                    json.add(key, existing.get(key).deepCopy());
                }
            }
        });
        json.add("sampling", sampling);
        PrivateJsonFile.write(file, json.toString());
    }

    private ProviderSettings parse(JsonObject json) {
        PrivateJsonFile.requireVersion(json, FORMAT_VERSION);
        EnumMap<SamplingParameter, Double> sampling = new EnumMap<>(SamplingParameter.class);
        JsonElement stored = json.get("sampling");
        if (stored != null && stored.isJsonObject()) {
            JsonObject storedObj = stored.getAsJsonObject();
            for (String key : storedObj.keySet()) {
                SamplingParameter.fromWireName(key).ifPresent(parameter -> {
                    try {
                        sampling.put(parameter, parameter.validate(storedObj.get(key).getAsDouble()));
                    } catch (RuntimeException ignored) {
                        // Drop invalid individual parameters rather than discarding the whole config.
                    }
                });
            }
        }
        return ProviderSettings.create(
                        json.get("endpoint").getAsString(),
                        json.get("model").getAsString(),
                        json.get("apiKey").getAsString(),
                        allowLoopbackHttp)
                .withSampling(sampling);
    }
}
