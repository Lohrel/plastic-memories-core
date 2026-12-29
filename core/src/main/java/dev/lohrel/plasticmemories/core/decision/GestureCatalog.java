package dev.lohrel.plasticmemories.core.decision;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/** Data-driven, immutable registry of bounded reply gesture tags supplied to the parser and reply rules. */
public final class GestureCatalog {

    private static final GestureCatalog STANDARD = of(List.of(
            // Greeting and respect (wave and bow are pure emotes, keeping retired skills out of actions).
            GestureDefinition.emote("wave"),
            GestureDefinition.emote("bow"),
            GestureDefinition.emote("salute"),
            GestureDefinition.emote("kneel"),
            GestureDefinition.emote("beckon"),
            GestureDefinition.emote("point"),
            // Yes, no, unsure.
            GestureDefinition.emote("nod"),
            GestureDefinition.emote("shake-head"),
            GestureDefinition.emote("shrug"),
            GestureDefinition.emote("think"),
            GestureDefinition.emote("scratch-head"),
            // Joy and play.
            GestureDefinition.emote("laugh"),
            GestureDefinition.emote("clap"),
            GestureDefinition.emote("jump"),
            GestureDefinition.emote("cheer"),
            GestureDefinition.emote("twirl"),
            GestureDefinition.emote("thumbs-up"),
            GestureDefinition.emote("high-five"),
            GestureDefinition.emote("wink"),
            // Sad, tired, cross.
            GestureDefinition.emote("sigh"),
            GestureDefinition.emote("yawn"),
            GestureDefinition.emote("cry"),
            GestureDefinition.emote("hide-face"),
            GestureDefinition.emote("cross-arms"),
            GestureDefinition.emote("hands-on-hips"),
            GestureDefinition.emote("stomp"),
            GestureDefinition.emote("facepalm"),
            // Affection.
            GestureDefinition.action("hug", "HUG"),
            GestureDefinition.action("kiss", "KISS"),
            GestureDefinition.action("hold-hands", "HOLD_HANDS"),
            GestureDefinition.emote("pat-head"),
            // Activities.
            GestureDefinition.action("dance", "DANCE"),
            GestureDefinition.action("sing", "SING")));

    private final Map<String, GestureDefinition> byTag;

    private GestureCatalog(Map<String, GestureDefinition> byTag) {
        this.byTag = Collections.unmodifiableMap(byTag);
    }

    public static GestureCatalog of(Collection<GestureDefinition> definitions) {
        Objects.requireNonNull(definitions, "definitions");
        Map<String, GestureDefinition> map = new LinkedHashMap<>();
        for (GestureDefinition def : definitions) {
            Objects.requireNonNull(def, "gesture definition");
            if (map.putIfAbsent(def.tag(), def) != null) {
                throw new IllegalArgumentException("Duplicate gesture tag: " + def.tag());
            }
        }
        return new GestureCatalog(map);
    }

    /** Standard 33-gesture catalog: 5 action-linked gestures and 28 pure animation emotes. */
    public static GestureCatalog standard() {
        return STANDARD;
    }

    /** Looks up a gesture tag after normalizing trim, lowercase, and spaces/underscores to hyphens. */
    public Optional<GestureDefinition> findByTag(String rawTag) {
        if (rawTag == null || rawTag.isBlank()) {
            return Optional.empty();
        }
        String stripped = rawTag.strip();
        if (stripped.length() > GestureDefinition.MAX_TAG_LENGTH) {
            return Optional.empty();
        }
        String normalized = stripped.toLowerCase(Locale.ROOT).replace(' ', '-').replace('_', '-');
        return Optional.ofNullable(byTag.get(normalized));
    }

    public boolean containsTag(String rawTag) {
        return findByTag(rawTag).isPresent();
    }

    public List<GestureDefinition> all() {
        return List.copyOf(byTag.values());
    }

    /** Pure animation emotes without linked skills. */
    public List<GestureDefinition> emotesOnly() {
        return byTag.values().stream().filter(g -> !g.isAction()).toList();
    }

    public int size() {
        return byTag.size();
    }

    /** All registered tags formatted as space-separated braced tokens for reply prompts. */
    public String promptList() {
        return promptList(byTag.values());
    }

    /** Formats the given gestures as space-separated braced tokens (e.g. {@code {nod} {shake-head}}). */
    public static String promptList(Collection<GestureDefinition> gestures) {
        Objects.requireNonNull(gestures, "gestures");
        return gestures.stream().map(GestureDefinition::token).collect(Collectors.joining(" "));
    }
}
