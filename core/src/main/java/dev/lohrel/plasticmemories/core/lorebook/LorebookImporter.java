package dev.lohrel.plasticmemories.core.lorebook;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.lohrel.plasticmemories.core.card.ArtifactDecoder;
import dev.lohrel.plasticmemories.core.storage.PrivateJsonFile;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Parses SillyTavern World Info, Marinara lorebooks, and embedded V2/V3/Marinara
 * {@code character_book} sections into {@link Lorebook}.
 *
 * <p>Reuses {@link ArtifactDecoder} for safe container/symlink/size decoding. Standalone character
 * cards are detected cleanly without duplicating card parsing (cards are owned by
 * {@link dev.lohrel.plasticmemories.core.card.CharacterCardParser}).
 */
public final class LorebookImporter {

    private LorebookImporter() {}

    /** Imports a file from disk without throwing on malformed input; symlinks and oversized files fail closed. */
    public static LorebookImportResult importArtifact(Path file) {
        Objects.requireNonNull(file, "file");
        String sourceFilename = sourceFilename(file);
        byte[] input;
        try {
            input = PrivateJsonFile.readBoundedBytes(file, LorebookLimits.MAX_RAW_INPUT_BYTES);
        } catch (IOException exception) {
            LorebookImportResult.DiagnosticCode code = exception.getMessage() != null
                    && exception.getMessage().contains("size")
                    ? LorebookImportResult.DiagnosticCode.INPUT_TOO_LARGE
                    : LorebookImportResult.DiagnosticCode.INPUT_READ_FAILED;
            return unrecognized(sourceFilename, code);
        }
        return importBytes(sourceFilename, input);
    }

    /** Imports raw artifact bytes (JSON, PNG, or {@code .charx}). */
    public static LorebookImportResult importBytes(String sourceFilename, byte[] input) {
        String safeName = sanitizeFilename(sourceFilename);
        if (input == null) {
            return unrecognized(safeName, LorebookImportResult.DiagnosticCode.MALFORMED_CONTAINER);
        }
        if (input.length > LorebookLimits.MAX_RAW_INPUT_BYTES) {
            return unrecognized(safeName, LorebookImportResult.DiagnosticCode.INPUT_TOO_LARGE);
        }
        ArtifactDecoder.DecodedArtifact decoded;
        try {
            decoded = ArtifactDecoder.decode(input);
        } catch (ArtifactDecoder.ArtifactDecodingException exception) {
            return unrecognized(safeName, LorebookImportResult.DiagnosticCode.MALFORMED_CONTAINER);
        }
        return importJson(safeName, decoded.json(), decoded.format());
    }

    /** Parses an embedded {@code character_book} from a decoded card root object, if present. */
    public static Optional<Lorebook> parseEmbeddedLorebook(JsonObject cardRoot) {
        if (cardRoot == null) {
            return Optional.empty();
        }
        LorebookSourceFormat detected = detectFormat(cardRoot);
        CompatibilityProfile profile = CompatibilityProfile.forFormat(detected);
        JsonElement embeddedEntries = findEmbeddedEntries(cardRoot);
        if (embeddedEntries == null) {
            return Optional.empty();
        }
        try {
            int defaultScanDepth = parseDefaultScanDepth(cardRoot);
            ParsedEntries parsed = parseEntries(embeddedEntries, profile, defaultScanDepth);
            LorebookSourceFormat format = detected == LorebookSourceFormat.UNSUPPORTED
                    ? LorebookSourceFormat.CHARACTER_CARD_V2
                    : detected;
            return Optional.of(createLorebook(cardRoot, format, profile, parsed.entries()));
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    private static LorebookImportResult importJson(
            String sourceFilename, String json, ArtifactDecoder.ContainerFormat containerFormat) {
        JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (RuntimeException exception) {
            return unrecognized(sourceFilename, LorebookImportResult.DiagnosticCode.MALFORMED_JSON);
        }
        if (!root.isJsonObject()) {
            return unrecognized(sourceFilename, LorebookImportResult.DiagnosticCode.INVALID_ROOT);
        }

        JsonObject object = root.getAsJsonObject();
        LorebookSourceFormat detectedFormat = detectFormat(object);
        LorebookSourceFormat format = switch (containerFormat) {
            case PNG -> LorebookSourceFormat.PNG_CHARACTER_CARD;
            case CHARX -> LorebookSourceFormat.CHARX_CHARACTER_CARD;
            case JSON -> detectedFormat;
        };
        boolean cardArtifact = isCharacterCard(detectedFormat)
                || detectedFormat == LorebookSourceFormat.MARINARA_CHARACTER;

        if (detectedFormat == LorebookSourceFormat.UNSUPPORTED
                || (containerFormat != ArtifactDecoder.ContainerFormat.JSON && !cardArtifact)) {
            return LorebookImportResult.rejected(
                    format,
                    CompatibilityProfile.forFormat(detectedFormat),
                    sourceFilename,
                    LorebookImportResult.DiagnosticCode.UNSUPPORTED_FORMAT);
        }

        CompatibilityProfile profile = CompatibilityProfile.forFormat(detectedFormat);
        int defaultScanDepth = parseDefaultScanDepth(object);
        try {
            if (cardArtifact) {
                JsonElement embeddedEntries = findEmbeddedEntries(object);
                ParsedEntries parsed =
                        analyzeUnsupportedFeatures(parseEntries(embeddedEntries, profile, defaultScanDepth), profile);
                Optional<Lorebook> embedded = embeddedEntries == null
                        ? Optional.empty()
                        : Optional.of(createLorebook(object, format, profile, parsed.entries()));
                return LorebookImportResult.characterCard(
                        format, profile, sourceFilename, embedded, parsed.rejectedEntryCount(), parsed.diagnostics());
            }

            JsonElement entries = locateEntries(object);
            if (!entries.isJsonObject() && !entries.isJsonArray()) {
                return LorebookImportResult.rejected(
                        format, profile, sourceFilename, LorebookImportResult.DiagnosticCode.INVALID_ROOT);
            }
            ParsedEntries parsed =
                    analyzeUnsupportedFeatures(parseEntries(entries, profile, defaultScanDepth), profile);
            Lorebook lorebook = createLorebook(object, format, profile, parsed.entries());
            return LorebookImportResult.accepted(
                    format, profile, sourceFilename, lorebook, parsed.rejectedEntryCount(), parsed.diagnostics());
        } catch (IllegalArgumentException exception) {
            return LorebookImportResult.rejected(
                    format, profile, sourceFilename, LorebookImportResult.DiagnosticCode.INVALID_ENTRY);
        }
    }

    private static LorebookImportResult unrecognized(String sourceFilename, LorebookImportResult.DiagnosticCode code) {
        return LorebookImportResult.rejected(
                LorebookSourceFormat.UNSUPPORTED, CompatibilityProfile.SILLY_TAVERN, sourceFilename, code);
    }

    private static boolean isCharacterCard(LorebookSourceFormat format) {
        return format == LorebookSourceFormat.CHARACTER_CARD_V1
                || format == LorebookSourceFormat.CHARACTER_CARD_V2
                || format == LorebookSourceFormat.CHARACTER_CARD_V3;
    }

    private static JsonElement findEmbeddedEntries(JsonObject root) {
        JsonObject candidate = root;
        if (objectValue(candidate, "character") != null) {
            candidate = objectValue(candidate, "character");
        } else if (objectValue(candidate, "card") != null) {
            candidate = objectValue(candidate, "card");
        }
        JsonObject rootBook = objectValue(candidate, "character_book");
        if (rootBook != null && rootBook.has("entries")) {
            return rootBook.get("entries");
        }
        JsonObject data = objectValue(candidate, "data");
        if (data != null) {
            JsonObject embeddedBook = objectValue(data, "character_book");
            if (embeddedBook != null && embeddedBook.has("entries")) {
                return embeddedBook.get("entries");
            }
            JsonObject marinaraBook = objectValue(data, "lorebook");
            if (marinaraBook != null && marinaraBook.has("entries")) {
                return marinaraBook.get("entries");
            }
        }
        return null;
    }

    private static int parseDefaultScanDepth(JsonObject root) {
        JsonObject settings = bookSettings(root);
        return clamp(
                integerValue(settings, LorebookEntry.MatchOptions.DEFAULT_SCAN_DEPTH, "scanDepth", "scan_depth"),
                0,
                LorebookLimits.MAX_SCAN_DEPTH);
    }

    private static Lorebook createLorebook(
            JsonObject root, LorebookSourceFormat format, CompatibilityProfile profile, List<LorebookEntry> entries) {
        JsonObject settings = bookSettings(root);
        int sourceVersion = Math.max(0, majorVersion(root));
        int defaultScanDepth = parseDefaultScanDepth(root);
        boolean recursiveScanning = booleanValue(settings, false, "recursiveScanning", "recursive_scanning", "recursive");
        int maxRecursionSteps = clamp(
                integerValue(settings, 0, "maxRecursionSteps", "max_recursion_steps"),
                0,
                LorebookLimits.MAX_RECURSION_SWEEPS);
        return new Lorebook(format, profile, sourceVersion, defaultScanDepth, recursiveScanning, maxRecursionSteps, entries);
    }

    private static ParsedEntries analyzeUnsupportedFeatures(ParsedEntries parsed, CompatibilityProfile profile) {
        LinkedHashSet<LorebookImportResult.Diagnostic> diagnostics = new LinkedHashSet<>(parsed.diagnostics());
        boolean hasRegex = parsed.entries().stream().anyMatch(entry -> entry.matchOptions().regex());
        boolean hasUnsupportedPlacement = parsed.entries().stream()
                .anyMatch(entry -> !entry.matchOptions().regex() && entry.placementFor(profile).isEmpty());
        if (hasRegex) {
            diagnostics.add(warning(LorebookImportResult.DiagnosticCode.UNSUPPORTED_REGEX));
        }
        if (hasUnsupportedPlacement) {
            diagnostics.add(warning(LorebookImportResult.DiagnosticCode.UNSUPPORTED_FEATURE));
        }
        return new ParsedEntries(parsed.entries(), parsed.rejectedEntryCount(), List.copyOf(diagnostics));
    }

    private static ParsedEntries parseEntries(
            JsonElement entries, CompatibilityProfile profile, int bookDefaultScanDepth) {
        if (entries == null) {
            return new ParsedEntries(List.of(), 0, List.of());
        }
        if (entries.isJsonObject()) {
            return parseObjectEntries(entries.getAsJsonObject(), profile, bookDefaultScanDepth);
        }
        if (entries.isJsonArray()) {
            return parseArrayEntries(entries.getAsJsonArray(), profile, bookDefaultScanDepth);
        }
        return new ParsedEntries(List.of(), 1, List.of(error(LorebookImportResult.DiagnosticCode.INVALID_ENTRY)));
    }

    private static ParsedEntries parseObjectEntries(
            JsonObject entries, CompatibilityProfile profile, int bookDefaultScanDepth) {
        ArrayList<LorebookEntry> accepted = new ArrayList<>();
        LinkedHashSet<LorebookImportResult.Diagnostic> diagnostics = new LinkedHashSet<>();
        int rejected = 0;
        int sourceOrder = 0;
        int totalEntries = entries.size();
        for (String key : entries.keySet()) {
            if (accepted.size() >= LorebookLimits.MAX_ENTRIES_PER_LOREBOOK) {
                diagnostics.add(error(LorebookImportResult.DiagnosticCode.ENTRY_LIMIT_EXCEEDED));
                rejected += totalEntries - sourceOrder;
                break;
            }
            JsonElement element = entries.get(key);
            if (element == null || !element.isJsonObject()) {
                rejected++;
                diagnostics.add(error(LorebookImportResult.DiagnosticCode.INVALID_ENTRY));
            } else if (!tryAddEntry(
                    accepted, diagnostics, element.getAsJsonObject(), key, sourceOrder, profile, bookDefaultScanDepth)) {
                rejected++;
            }
            sourceOrder++;
        }
        return new ParsedEntries(List.copyOf(accepted), rejected, List.copyOf(diagnostics));
    }

    private static ParsedEntries parseArrayEntries(
            JsonArray entries, CompatibilityProfile profile, int bookDefaultScanDepth) {
        ArrayList<LorebookEntry> accepted = new ArrayList<>();
        LinkedHashSet<LorebookImportResult.Diagnostic> diagnostics = new LinkedHashSet<>();
        int rejected = 0;
        int totalEntries = entries.size();
        for (int index = 0; index < totalEntries; index++) {
            if (accepted.size() >= LorebookLimits.MAX_ENTRIES_PER_LOREBOOK) {
                diagnostics.add(error(LorebookImportResult.DiagnosticCode.ENTRY_LIMIT_EXCEEDED));
                rejected += totalEntries - index;
                break;
            }
            JsonElement element = entries.get(index);
            if (element == null || !element.isJsonObject()) {
                rejected++;
                diagnostics.add(error(LorebookImportResult.DiagnosticCode.INVALID_ENTRY));
            } else if (!tryAddEntry(
                    accepted,
                    diagnostics,
                    element.getAsJsonObject(),
                    Integer.toString(index),
                    index,
                    profile,
                    bookDefaultScanDepth)) {
                rejected++;
            }
        }
        return new ParsedEntries(List.copyOf(accepted), rejected, List.copyOf(diagnostics));
    }

    private static boolean tryAddEntry(
            List<LorebookEntry> accepted,
            LinkedHashSet<LorebookImportResult.Diagnostic> diagnostics,
            JsonObject entryObj,
            String fallbackId,
            int sourceOrder,
            CompatibilityProfile profile,
            int bookDefaultScanDepth) {
        if (accepted.size() >= LorebookLimits.MAX_ENTRIES_PER_LOREBOOK) {
            diagnostics.add(error(LorebookImportResult.DiagnosticCode.ENTRY_LIMIT_EXCEEDED));
            return false;
        }
        try {
            entryObj = withCardBookExtensions(entryObj);
            boolean constant = booleanValue(entryObj, false, "constant");
            boolean enabled = entryObj.has("disable")
                    ? !booleanValue(entryObj, false, "disable")
                    : booleanValue(entryObj, true, "enabled");
            boolean selective = booleanValue(entryObj, false, "selective");
            boolean caseSensitive = booleanValue(
                    entryObj, profile.defaultCaseSensitive(), "caseSensitive", "case_sensitive");
            boolean wholeWord = booleanValue(
                    entryObj, profile.defaultWholeWord(), "matchWholeWords", "match_whole_words");
            boolean regex = booleanValue(entryObj, false, "useRegex", "use_regex");
            int scanDepth = integerValue(entryObj, bookDefaultScanDepth, "scanDepth", "scan_depth");
            List<String> primaryKeys = extractKeywords(arrayValue(entryObj, "key", "keys"));
            List<String> secondaryKeys = extractKeywords(
                    arrayValue(entryObj, "keysecondary", "secondary_keys", "secondaryKeys"));
            String content = stringValue(entryObj, "content");
            String id = stringValue(entryObj, "id");
            if (id.isBlank()) {
                id = fallbackId;
            }
            LorebookEntry.Insertion insertion = new LorebookEntry.Insertion(
                    integerValue(entryObj, 0, "position"),
                    integerValue(entryObj, 0, "depth"),
                    promptRole(entryObj),
                    stringValue(entryObj, "outletName", "outlet_name"));
            LorebookEntry.ActivationState activationState = new LorebookEntry.ActivationState(
                    booleanValue(entryObj, true, "useProbability")
                            ? integerValue(entryObj, 100, "probability")
                            : 100,
                    integerValue(entryObj, 0, "sticky", "stickyTurns"),
                    integerValue(entryObj, 0, "cooldown", "cooldownTurns"),
                    integerValue(entryObj, 0, "delay", "delayTurns"),
                    stringValue(entryObj, "group"),
                    integerValue(entryObj, 1, "groupWeight", "group_weight"));
            // SillyTavern entries opt OUT of recursion via preventRecursion rather than opting in per entry.
            LorebookEntry.RecursionOptions recursionOptions = new LorebookEntry.RecursionOptions(
                    booleanValue(entryObj, true, "recursive"),
                    booleanValue(entryObj, false, "preventRecursion", "prevent_recursion"),
                    booleanValue(entryObj, false, "excludeRecursion", "exclude_recursion"),
                    booleanValue(entryObj, false, "delayUntilRecursion", "delay_until_recursion"));
            accepted.add(new LorebookEntry(
                    id,
                    sourceOrder,
                    primaryKeys,
                    secondaryKeys,
                    content,
                    integerValue(entryObj, 100, "order", "insertion_order"),
                    enabled,
                    constant,
                    selective,
                    secondaryKeyLogic(entryObj),
                    new LorebookEntry.MatchOptions(caseSensitive, wholeWord, regex, scanDepth),
                    insertion,
                    activationState,
                    recursionOptions));
            return true;
        } catch (RuntimeException exception) {
            diagnostics.add(error(LorebookImportResult.DiagnosticCode.INVALID_ENTRY));
            return false;
        }
    }

    /** Flattens V2/V3 {@code character_book} {@code extensions} and string positions into World Info fields. */
    private static JsonObject withCardBookExtensions(JsonObject entry) {
        JsonElement position = entry.get("position");
        boolean stringPosition = position != null && position.isJsonPrimitive() && position.getAsJsonPrimitive().isString();
        JsonObject extensions = objectValue(entry, "extensions");
        if (!stringPosition && extensions == null) {
            return entry;
        }
        JsonObject flat = entry.deepCopy();
        if (stringPosition) {
            flat.addProperty("position", "before_char".equals(position.getAsString()) ? 0 : 1);
        }
        if (extensions != null) {
            String[][] renames = {
                {"position", "position"}, {"depth", "depth"}, {"role", "role"},
                {"probability", "probability"}, {"useProbability", "useProbability"},
                {"selectiveLogic", "selectiveLogic"}, {"group", "group"}, {"group_weight", "groupWeight"},
                {"sticky", "sticky"}, {"cooldown", "cooldown"}, {"delay", "delay"},
                {"scan_depth", "scanDepth"}, {"case_sensitive", "caseSensitive"},
                {"match_whole_words", "matchWholeWords"}, {"exclude_recursion", "excludeRecursion"},
                {"prevent_recursion", "preventRecursion"}, {"delay_until_recursion", "delayUntilRecursion"},
                {"outlet_name", "outletName"},
            };
            for (String[] rename : renames) {
                JsonElement value = extensions.get(rename[0]);
                if (value != null && !value.isJsonNull()) {
                    flat.add(rename[1], value);
                }
            }
        }
        return flat;
    }

    private static JsonObject bookSettings(JsonObject root) {
        JsonObject candidate = root;
        if (objectValue(candidate, "character") != null) {
            candidate = objectValue(candidate, "character");
        }
        JsonObject data = objectValue(candidate, "data");
        if (data != null) {
            JsonObject book = objectValue(data, "character_book");
            if (book != null) {
                return book;
            }
            JsonObject lorebook = objectValue(data, "lorebook");
            if (lorebook != null) {
                return lorebook;
            }
        }
        JsonObject rootBook = objectValue(candidate, "character_book");
        if (rootBook != null) {
            return rootBook;
        }
        JsonObject lorebook = objectValue(candidate, "lorebook");
        return lorebook == null ? candidate : lorebook;
    }

    private static LorebookSourceFormat detectFormat(JsonObject root) {
        JsonElement type = root.get("type");
        if (type != null && type.isJsonPrimitive() && type.getAsJsonPrimitive().isString() && root.has("version")) {
            return switch (type.getAsString()) {
                case "marinara_lorebook" -> LorebookSourceFormat.MARINARA_LOREBOOK;
                case "marinara_character" -> LorebookSourceFormat.MARINARA_CHARACTER;
                default -> LorebookSourceFormat.UNSUPPORTED;
            };
        }
        if (objectValue(root, "character") != null) {
            return LorebookSourceFormat.MARINARA_CHARACTER;
        }
        JsonElement spec = root.get("spec");
        if (spec != null && spec.isJsonPrimitive() && spec.getAsJsonPrimitive().isString()) {
            return switch (spec.getAsString()) {
                case "chara_card_v2" -> LorebookSourceFormat.CHARACTER_CARD_V2;
                case "chara_card_v3" -> LorebookSourceFormat.CHARACTER_CARD_V3;
                default -> LorebookSourceFormat.UNSUPPORTED;
            };
        }
        // Check standalone World Info ("entries") before V1 card heuristic so named/described lorebooks aren't misclassified.
        if (root.has("entries")) {
            return LorebookSourceFormat.CLASSIC_WORLD_INFO;
        }
        if (root.has("name") && (root.has("description") || root.has("personality") || root.has("first_mes"))) {
            return LorebookSourceFormat.CHARACTER_CARD_V1;
        }
        if (objectValue(root, "character_book") != null
                || (objectValue(root, "data") != null && objectValue(objectValue(root, "data"), "character_book") != null)) {
            return LorebookSourceFormat.CLASSIC_WORLD_INFO;
        }
        return LorebookSourceFormat.UNSUPPORTED;
    }

    private static JsonElement locateEntries(JsonObject root) {
        if (root.has("type") && root.has("version")) {
            JsonElement type = root.get("type");
            if (type != null && type.isJsonPrimitive() && type.getAsJsonPrimitive().isString()) {
                if ("marinara_lorebook".equals(type.getAsString())) {
                    JsonObject data = objectValue(root, "data");
                    if (data != null && data.has("entries")) {
                        return data.get("entries");
                    }
                    throw new IllegalArgumentException("Marinara lorebook has no entries.");
                }
                if (type.getAsString().startsWith("marinara_") && !"marinara_character".equals(type.getAsString())) {
                    throw new IllegalArgumentException("Marinara export is not a lorebook.");
                }
            }
        }
        if (root.has("entries")) {
            return root.get("entries");
        }
        JsonElement embedded = findEmbeddedEntries(root);
        if (embedded != null) {
            return embedded;
        }
        throw new IllegalArgumentException("JSON has no World Info or character-book entries.");
    }

    private static int majorVersion(JsonObject root) {
        for (String key : new String[] {"version", "spec_version"}) {
            JsonElement value = root.get(key);
            if (value == null || !value.isJsonPrimitive()) {
                continue;
            }
            try {
                return (int) Double.parseDouble(value.getAsString());
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    private static LorebookEntry.SourceRole promptRole(JsonObject entry) {
        JsonElement value = entry.get("role");
        if (value == null || value.isJsonNull()) {
            return LorebookEntry.SourceRole.SYSTEM;
        }
        if (!value.isJsonPrimitive()) {
            throw new IllegalArgumentException("Lorebook role must be a number or name.");
        }
        if (value.getAsJsonPrimitive().isNumber()) {
            return LorebookEntry.SourceRole.fromSourceValue(value.getAsInt());
        }
        if (!value.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("Lorebook role must be a number or name.");
        }
        return switch (value.getAsString().trim().toLowerCase(Locale.ROOT)) {
            case "system" -> LorebookEntry.SourceRole.SYSTEM;
            case "user" -> LorebookEntry.SourceRole.USER;
            case "assistant" -> LorebookEntry.SourceRole.ASSISTANT;
            default -> LorebookEntry.SourceRole.UNKNOWN;
        };
    }

    private static LorebookEntry.SecondaryKeyLogic secondaryKeyLogic(JsonObject entry) {
        JsonElement value = entry.get("selectiveLogic");
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) {
            return LorebookEntry.SecondaryKeyLogic.AND_ANY;
        }
        if (value.getAsJsonPrimitive().isNumber()) {
            return LorebookEntry.SecondaryKeyLogic.fromSillyTavernValue(value.getAsInt());
        }
        if (!value.getAsJsonPrimitive().isString()) {
            return LorebookEntry.SecondaryKeyLogic.AND_ANY;
        }
        return switch (value.getAsString()) {
            case "and", "or" -> LorebookEntry.SecondaryKeyLogic.AND_ANY;
            case "and_all" -> LorebookEntry.SecondaryKeyLogic.AND_ALL;
            case "not" -> LorebookEntry.SecondaryKeyLogic.NOT_ANY;
            case "not_all" -> LorebookEntry.SecondaryKeyLogic.NOT_ALL;
            default -> LorebookEntry.SecondaryKeyLogic.AND_ANY;
        };
    }

    private static JsonObject objectValue(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }

    private static JsonArray arrayValue(JsonObject object, String... keys) {
        for (String key : keys) {
            JsonElement value = object.get(key);
            if (value == null || value.isJsonNull()) {
                continue;
            }
            if (value.isJsonArray()) {
                return value.getAsJsonArray();
            }
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                JsonArray singleton = new JsonArray();
                singleton.add(value.getAsString());
                return singleton;
            }
        }
        return new JsonArray();
    }

    private static boolean booleanValue(JsonObject object, boolean fallback, String... keys) {
        for (String key : keys) {
            JsonElement value = object.get(key);
            if (value != null && !value.isJsonNull()) {
                return value.getAsBoolean();
            }
        }
        return fallback;
    }

    private static int integerValue(JsonObject object, int fallback, String... keys) {
        for (String key : keys) {
            JsonElement value = object.get(key);
            if (value != null && !value.isJsonNull()) {
                return value.getAsInt();
            }
        }
        return fallback;
    }

    private static String stringValue(JsonObject object, String... keys) {
        for (String key : keys) {
            JsonElement value = object.get(key);
            if (value != null && !value.isJsonNull()) {
                return value.getAsString();
            }
        }
        return "";
    }

    private static List<String> extractKeywords(JsonArray values) {
        LinkedHashSet<String> keywords = new LinkedHashSet<>();
        for (JsonElement keywordEl : values) {
            if (!keywordEl.isJsonPrimitive() || !keywordEl.getAsJsonPrimitive().isString()) {
                continue;
            }
            String keyword = keywordEl.getAsString();
            if (!keyword.isBlank()) {
                keywords.add(keyword);
            }
        }
        return List.copyOf(keywords);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static LorebookImportResult.Diagnostic error(LorebookImportResult.DiagnosticCode code) {
        return new LorebookImportResult.Diagnostic(code, LorebookImportResult.Severity.ERROR);
    }

    private static LorebookImportResult.Diagnostic warning(LorebookImportResult.DiagnosticCode code) {
        return new LorebookImportResult.Diagnostic(code, LorebookImportResult.Severity.WARNING);
    }

    private static String sourceFilename(Path file) {
        Path fileName = file.getFileName();
        return sanitizeFilename(fileName == null ? null : fileName.toString());
    }

    private static String sanitizeFilename(String raw) {
        if (raw == null || raw.isBlank()) {
            return "input";
        }
        StringBuilder cleaned = new StringBuilder(Math.min(raw.length(), 255));
        for (int i = 0; i < raw.length() && cleaned.length() < 255; i++) {
            char c = raw.charAt(i);
            if (c >= 0x20 && c != 0x7F && c != '/' && c != '\\') {
                cleaned.append(c);
            }
        }
        String result = cleaned.toString().strip();
        return result.isEmpty() ? "input" : result;
    }

    private record ParsedEntries(
            List<LorebookEntry> entries,
            int rejectedEntryCount,
            List<LorebookImportResult.Diagnostic> diagnostics) {}
}
