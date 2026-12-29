package dev.lohrel.plasticmemories.core.decision;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cleans untrusted reply LLM output: bounds raw input before regex work, strips leaked prompt
 * reminders/labels and whole-line self-quotes, extracts leading/trailing bounded {@code {tag}}
 * markers against a {@link GestureCatalog}, and enforces dialogue and tag limits.
 */
public final class ModelReplyParser {
    /** Hard pre-parse character cap applied before any regex or line-splitting work. */
    public static final int MAX_RAW_LENGTH = 8_192;
    /** Hard character cap for cleaned spoken dialogue. */
    public static final int MAX_DIALOGUE_LENGTH = 2_048;
    /** Maximum number of extracted raw tag names retained on {@link Reply#tags()}. */
    public static final int MAX_TAGS = 16;

    private static final Pattern TRAILING_TAG = Pattern.compile("^\\{([A-Za-z _-]{1,24})\\}[.!?]*+\\s*+$");
    private static final Pattern TAG_AT_START = Pattern.compile("^\\s*+\\{([A-Za-z _-]{1,24})\\}\\s*+");
    private static final Pattern MOMENT = Pattern.compile("^\\[Day \\d+, \\d{2}:\\d{2}[^\\]]*\\]\\s*");

    /**
     * Cleaned reply dialogue, bounded raw tag names as written, and the chosen recognized gesture
     * (preferring the first action-linked gesture over plain emotes).
     */
    public record Reply(String dialogue, List<String> tags, Optional<GestureDefinition> gesture) {
        public Reply {
            dialogue = SkillOutcome.truncate(Objects.requireNonNull(dialogue, "dialogue"), MAX_DIALOGUE_LENGTH);
            List<String> incoming = Objects.requireNonNull(tags, "tags");
            tags = incoming.size() > MAX_TAGS
                    ? List.copyOf(incoming.subList(0, MAX_TAGS))
                    : List.copyOf(incoming);
            Objects.requireNonNull(gesture, "gesture");
        }

        /** Redacts private spoken dialogue so accidental logging or exception formatting cannot leak it. */
        @Override
        public String toString() {
            return "Reply[dialogue=<redacted length=" + dialogue.length()
                    + ">, gesture=" + gesture.map(GestureDefinition::tag).orElse("none")
                    + ", tags=" + tags.size() + "]";
        }
    }

    private ModelReplyParser() {}

    public static String dialogue(String modelOutput) {
        return parse(modelOutput).dialogue();
    }

    public static String dialogue(String modelOutput, GestureCatalog gestures) {
        return parse(modelOutput, gestures).dialogue();
    }

    public static Reply parse(String modelOutput) {
        return parse(modelOutput, GestureCatalog.standard());
    }

    public static Reply parse(String modelOutput, GestureCatalog gestures) {
        Objects.requireNonNull(gestures, "gestures");
        if (modelOutput == null || modelOutput.isBlank()) {
            return new Reply("...", List.of(), Optional.empty());
        }
        String boundedRaw = SkillOutcome.truncate(modelOutput, MAX_RAW_LENGTH);
        String cleaned = clean(boundedRaw);

        List<String> leading = new ArrayList<>();
        List<String> trailingReversed = new ArrayList<>();
        boolean strippedAnyTag = false;
        if (cleaned.indexOf('{') >= 0 && cleaned.indexOf('}') >= 0) {
            Matcher start;
            while ((start = TAG_AT_START.matcher(cleaned)).find()) {
                strippedAnyTag = true;
                String tag = start.group(1).strip();
                if (!tag.isEmpty() && leading.size() < MAX_TAGS) {
                    leading.add(tag);
                }
                cleaned = cleaned.substring(start.end());
            }

            // Scan from the last '{' so trailing tags run in O(N) with zero whitespace backtracking.
            int open;
            while ((open = cleaned.lastIndexOf('{')) >= 0) {
                Matcher end = TRAILING_TAG.matcher(cleaned.substring(open));
                if (!end.matches()) {
                    break;
                }
                strippedAnyTag = true;
                String tag = end.group(1).strip();
                if (!tag.isEmpty()) {
                    trailingReversed.add(tag);
                }
                cleaned = cleaned.substring(0, open).stripTrailing();
            }
            Collections.reverse(trailingReversed);
        }

        List<String> tags = new ArrayList<>(Math.min(MAX_TAGS, leading.size() + trailingReversed.size()));
        tags.addAll(leading);
        for (String tag : trailingReversed) {
            if (tags.size() >= MAX_TAGS) {
                break;
            }
            tags.add(tag);
        }

        // An action-linked gesture wins over a plain emote written beside it.
        List<GestureDefinition> recognized = tags.stream()
                .map(gestures::findByTag)
                .flatMap(Optional::stream)
                .toList();
        Optional<GestureDefinition> gesture = recognized.stream()
                .filter(GestureDefinition::isAction)
                .findFirst()
                .or(() -> recognized.stream().findFirst());

        // Removing a trailing tag can expose quotes that wrapped the spoken line.
        cleaned = strippedAnyTag ? unquote(cleaned.strip()) : cleaned;
        if (cleaned.isBlank()) {
            return new Reply("...", tags, gesture);
        }
        return new Reply(SkillOutcome.truncate(cleaned, MAX_DIALOGUE_LENGTH), tags, gesture);
    }

    private static String clean(String raw) {
        StringBuilder dialogue = new StringBuilder();
        for (String line : raw.strip().lines().toList()) {
            String cleaned = unquote(stripLabel(line.strip()));
            if (cleaned.isBlank()) {
                continue;
            }
            if (!dialogue.isEmpty()) {
                dialogue.append('\n');
            }
            dialogue.append(cleaned);
        }
        return dialogue.toString().strip();
    }

    private static String stripReminder(String line) {
        if (!line.startsWith("[Now reply as ")) {
            return line;
        }
        int depth = 0;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '[') {
                depth++;
            } else if (ch == ']' && --depth == 0) {
                return line.substring(i + 1).strip();
            }
        }
        int last = line.lastIndexOf(']');
        return last < 0 ? line : line.substring(last + 1).strip();
    }

    private static String stripLabel(String line) {
        line = stripReminder(MOMENT.matcher(line).replaceFirst(""));
        String lower = line.toLowerCase(Locale.ROOT);
        if (lower.startsWith("skill:")) {
            return "";
        }
        for (String label : new String[] {"reply:", "dialogue:", "response:"}) {
            if (lower.startsWith(label)) {
                return line.substring(label.length()).strip();
            }
        }
        return line;
    }

    private static String unquote(String line) {
        boolean wrapped = line.length() > 1 && line.startsWith("\"") && line.endsWith("\"")
                && line.indexOf('"', 1) == line.length() - 1;
        return wrapped ? line.substring(1, line.length() - 1).strip() : line;
    }
}
