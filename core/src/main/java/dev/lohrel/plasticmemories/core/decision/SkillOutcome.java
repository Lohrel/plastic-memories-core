package dev.lohrel.plasticmemories.core.decision;

import java.util.Objects;

/**
 * Ground-truth outcome reported by deterministic server skill execution so reply generation stays
 * anchored to world reality (ADR 003).
 *
 * @param kind   whether the skill started, finished immediately, failed, or timed out
 * @param detail short explanation or note (e.g. why it failed, or partial counts), bounded to
 *               {@value #MAX_DETAIL_LENGTH} characters; empty when not needed
 */
public record SkillOutcome(Kind kind, String detail) {
    /** Maximum detail length accepted from adapters before surrogate-safe truncation. */
    public static final int MAX_DETAIL_LENGTH = 512;

    public enum Kind {
        /** The task is underway. */
        STARTED,
        /** Finished immediately or already completed. */
        DONE,
        /** Could not run; {@link #detail()} says why. */
        FAILED,
        /** The server did not answer in time: nothing may be claimed either way. */
        NO_ANSWER
    }

    public SkillOutcome {
        Objects.requireNonNull(kind, "kind");
        detail = detail == null ? "" : truncate(detail, MAX_DETAIL_LENGTH);
    }

    public static SkillOutcome started() {
        return started("");
    }

    public static SkillOutcome started(String note) {
        return new SkillOutcome(Kind.STARTED, note);
    }

    public static SkillOutcome done() {
        return done("");
    }

    public static SkillOutcome done(String note) {
        return new SkillOutcome(Kind.DONE, note);
    }

    public static SkillOutcome failed(String reason) {
        return new SkillOutcome(Kind.FAILED, reason);
    }

    public static SkillOutcome noAnswer() {
        return new SkillOutcome(Kind.NO_ANSWER, "");
    }

    /** Truncates {@code text} to at most {@code maxLength} UTF-16 chars without splitting a surrogate pair. */
    static String truncate(String text, int maxLength) {
        if (text.length() <= maxLength) {
            return text;
        }
        int end = maxLength;
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end);
    }
}
