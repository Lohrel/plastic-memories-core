package dev.lohrel.plasticmemories.core.provider;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Single-pass O(N) substitution for SillyTavern-style name macros: {@code {{user}}} / {@code <USER>}
 * become the player's persona name and {@code {{char}}} / {@code <BOT>} become the NPC's name.
 * Replacement text is never re-expanded.
 */
public final class PromptMacros {
    private static final Pattern MACROS = Pattern.compile("\\{\\{(user|char)}}|<(USER|BOT)>", Pattern.CASE_INSENSITIVE);

    private PromptMacros() {}

    public static String apply(String text, String userName, String charName) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(userName, "userName");
        Objects.requireNonNull(charName, "charName");
        return MACROS.matcher(text).replaceAll(match -> {
            String token = (match.group(1) != null ? match.group(1) : match.group(2)).toLowerCase(Locale.ROOT);
            return Matcher.quoteReplacement("user".equals(token) ? userName : charName);
        });
    }
}
