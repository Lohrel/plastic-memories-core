package dev.lohrel.plasticmemories.core.card;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import dev.lohrel.plasticmemories.core.lorebook.Lorebook;
import dev.lohrel.plasticmemories.core.lorebook.LorebookImporter;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Parses native Plastic Memories cards, SillyTavern V1/V2/V3 cards (JSON, PNG, {@code .charx}),
 * and Marinara character-card envelopes into the lean 6-field {@link CharacterCard}.
 *
 * <p>Dead or conflicting SillyTavern fields ({@code first_mes}, {@code alternate_greetings},
 * {@code system_prompt}, {@code post_history_instructions}, {@code extensions}) are ignored with
 * concise non-sensitive warnings rather than kept in memory or injected into prompts.
 */
public final class CharacterCardParser {
    private static final Pattern NARRATION = Pattern.compile("\\*[^*\\n]++\\*");
    private static final Pattern EMPTY_SPEAKER = Pattern.compile("^(?:\\{\\{(?:char|user)\\}\\}|<(?:BOT|USER)>|[^:\\n]{1,48}):\\s*$");

    /** Parsed card plus concise, private-content-free import warnings. */
    public record CardImportResult(CharacterCard card, List<String> warnings) {
        public CardImportResult {
            Objects.requireNonNull(card, "card");
            warnings = List.copyOf(Objects.requireNonNull(warnings, "warnings"));
        }
    }

    private CharacterCardParser() {}

    public static CardImportResult parseFile(Path file) throws ArtifactDecoder.ArtifactDecodingException {
        return parse(ArtifactDecoder.decodeFile(file).json());
    }

    public static CardImportResult parseBytes(byte[] rawBytes) throws ArtifactDecoder.ArtifactDecodingException {
        return parse(ArtifactDecoder.decode(rawBytes).json());
    }

    public static CardImportResult parse(String json) throws ArtifactDecoder.ArtifactDecodingException {
        if (json == null || json.isBlank()) {
            throw new ArtifactDecoder.ArtifactDecodingException("Card JSON is empty.");
        }
        JsonObject root;
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) {
                throw new ArtifactDecoder.ArtifactDecodingException("Card JSON must be an object.");
            }
            root = parsed.getAsJsonObject();
        } catch (JsonSyntaxException exception) {
            throw new ArtifactDecoder.ArtifactDecodingException("Card JSON is malformed.");
        }

        JsonObject payload = unwrapEnvelope(root);
        List<String> warnings = new ArrayList<>();

        String name = readString(payload, "name").strip();
        if (name.isEmpty()) {
            throw new ArtifactDecoder.ArtifactDecodingException("Card is missing a name.");
        }

        String description = bound(readString(payload, "description"), CharacterCard.MAX_DESCRIPTION_LENGTH, "description", warnings);
        String personality = bound(readString(payload, "personality"), CharacterCard.MAX_PERSONALITY_LENGTH, "personality", warnings);
        String scenario = bound(readString(payload, "scenario"), CharacterCard.MAX_SCENARIO_LENGTH, "scenario", warnings);
        String notes = bound(readString(payload, "notes"), CharacterCard.MAX_NOTES_LENGTH, "notes", warnings);

        String rawSpeech = hasNonBlankString(payload, "speech_style")
                ? readString(payload, "speech_style")
                : hasNonBlankString(payload, "speechStyle")
                        ? readString(payload, "speechStyle")
                        : sanitizeExampleDialogue(readString(payload, "mes_example"));
        String speechStyle = bound(rawSpeech, CharacterCard.MAX_SPEECH_STYLE_LENGTH, "speechStyle", warnings);

        Optional<String> portraitPath = extractPortraitPath(payload);
        Optional<Lorebook> embeddedLorebook = LorebookImporter.parseEmbeddedLorebook(root);

        warnIfPresent(payload, "first_mes", "Ignored SillyTavern first_mes (openings are not injected).", warnings);
        warnIfPresent(payload, "alternate_greetings", "Ignored alternate_greetings.", warnings);
        warnIfPresent(payload, "system_prompt", "Ignored card system_prompt (cannot override protocol rules).", warnings);
        warnIfPresent(payload, "post_history_instructions", "Ignored card post_history_instructions.", warnings);
        warnIfPresent(payload, "extensions", "Ignored card extensions metadata.", warnings);

        try {
            CharacterCard card = new CharacterCard(
                    bound(name, CharacterCard.MAX_NAME_LENGTH, "name", warnings),
                    description,
                    personality,
                    speechStyle,
                    scenario,
                    notes,
                    portraitPath,
                    embeddedLorebook);
            return new CardImportResult(card, warnings);
        } catch (IllegalArgumentException exception) {
            throw new ArtifactDecoder.ArtifactDecodingException("Card fields failed validation.");
        }
    }

    /** Strips {@code *narration*}, {@code <START>} markers, and pure-narration speaker stubs from ST examples. */
    public static String sanitizeExampleDialogue(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String withoutStars = NARRATION.matcher(raw.replace("**", "")).replaceAll("");
        StringBuilder out = new StringBuilder();
        for (String line : withoutStars.lines().toList()) {
            String cleaned = line.replaceAll("[ \\t]{2,}", " ").strip();
            if (cleaned.isEmpty() || "<START>".equalsIgnoreCase(cleaned) || EMPTY_SPEAKER.matcher(cleaned).matches()) {
                continue;
            }
            if (!out.isEmpty()) {
                out.append('\n');
            }
            out.append(cleaned);
        }
        return out.toString();
    }

    private static JsonObject unwrapEnvelope(JsonObject root) {
        // Marinara envelope: { "character": { "data": { ... } } } or { "character": { ... } }
        JsonObject candidate = root;
        if (hasObject(candidate, "character")) {
            candidate = candidate.getAsJsonObject("character");
        } else if (hasObject(candidate, "card")) {
            candidate = candidate.getAsJsonObject("card");
        }
        // SillyTavern V2 / V3 wrapper: { "spec": "chara_card_v2/v3", "data": { ... } }
        if (hasObject(candidate, "data")) {
            return candidate.getAsJsonObject("data");
        }
        return candidate;
    }

    private static Optional<String> extractPortraitPath(JsonObject payload) {
        if (hasNonBlankString(payload, "portraitAssetPath")) {
            String explicit = readString(payload, "portraitAssetPath").strip();
            if (explicit.length() <= CharacterCard.MAX_PORTRAIT_PATH_LENGTH
                    && !ArtifactDecoder.isUnsafeArchivePath(explicit)) {
                return Optional.of(explicit);
            }
        }
        if (!payload.has("assets") || !payload.get("assets").isJsonArray()) {
            return Optional.empty();
        }
        JsonArray assets = payload.getAsJsonArray("assets");
        String fallback = null;
        for (JsonElement element : assets) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject asset = element.getAsJsonObject();
            String type = readString(asset, "type");
            if (!"icon".equals(type)) {
                continue;
            }
            String uri = readString(asset, "uri").strip();
            // V3 spec spells it "embeded://"; accept "embedded://" as well.
            String path = uri.startsWith("embeded://") ? uri.substring("embeded://".length())
                    : uri.startsWith("embedded://") ? uri.substring("embedded://".length()) : null;
            if (path == null || path.length() > CharacterCard.MAX_PORTRAIT_PATH_LENGTH
                    || ArtifactDecoder.isUnsafeArchivePath(path)) {
                continue;
            }
            if ("main".equals(readString(asset, "name"))) {
                return Optional.of(path);
            }
            if (fallback == null) {
                fallback = path;
            }
        }
        return Optional.ofNullable(fallback);
    }

    private static void warnIfPresent(JsonObject obj, String key, String message, List<String> warnings) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return;
        }
        JsonElement el = obj.get(key);
        boolean nonEmpty = (el.isJsonPrimitive() && !el.getAsString().isBlank())
                || (el.isJsonArray() && !el.getAsJsonArray().isEmpty())
                || (el.isJsonObject() && !el.getAsJsonObject().isEmpty());
        if (nonEmpty) {
            warnings.add(message);
        }
    }

    private static String bound(String value, int maxLength, String fieldName, List<String> warnings) {
        if (value.length() <= maxLength) {
            return value;
        }
        warnings.add("Truncated " + fieldName + " to " + maxLength + " characters.");
        int end = maxLength;
        if (end > 0 && Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end);
    }

    private static boolean hasObject(JsonObject obj, String key) {
        return obj.has(key) && obj.get(key).isJsonObject();
    }

    private static boolean hasNonBlankString(JsonObject obj, String key) {
        return obj.has(key) && obj.get(key).isJsonPrimitive() && obj.get(key).getAsJsonPrimitive().isString()
                && !obj.get(key).getAsString().isBlank();
    }

    private static String readString(JsonObject obj, String key) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive() || !obj.get(key).getAsJsonPrimitive().isString()) {
            return "";
        }
        return obj.get(key).getAsString();
    }
}
