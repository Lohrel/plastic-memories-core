package dev.lohrel.plasticmemories.core.lorebook;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Structured outcome of importing a lorebook file (never throws on untrusted user input). */
public record LorebookImportResult(
        LorebookSourceFormat format,
        CompatibilityProfile profile,
        String sourceFilename,
        Optional<Lorebook> lorebook,
        boolean characterCardDetected,
        int acceptedEntryCount,
        int rejectedEntryCount,
        List<Diagnostic> diagnostics,
        boolean activationPossible) {

    public enum Severity {
        WARNING,
        ERROR
    }

    public enum DiagnosticCode {
        INPUT_READ_FAILED,
        INPUT_TOO_LARGE,
        MALFORMED_CONTAINER,
        MALFORMED_JSON,
        INVALID_ROOT,
        UNSUPPORTED_FORMAT,
        INVALID_ENTRY,
        ENTRY_LIMIT_EXCEEDED,
        UNSUPPORTED_REGEX,
        UNSUPPORTED_FEATURE,
        UNKNOWN_SOURCE_EXTENSION
    }

    public record Diagnostic(DiagnosticCode code, Severity severity) {
        public Diagnostic {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(severity, "severity");
        }
    }

    public LorebookImportResult {
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(sourceFilename, "sourceFilename");
        Objects.requireNonNull(lorebook, "lorebook");
        diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        if (acceptedEntryCount < 0 || rejectedEntryCount < 0) {
            throw new IllegalArgumentException("Entry counts must be >= 0");
        }
    }

    public static LorebookImportResult accepted(
            LorebookSourceFormat format,
            CompatibilityProfile profile,
            String sourceFilename,
            Lorebook lorebook,
            int rejectedEntryCount,
            List<Diagnostic> diagnostics) {
        return new LorebookImportResult(
                format,
                profile,
                sourceFilename,
                Optional.of(lorebook),
                false,
                lorebook.entries().size(),
                rejectedEntryCount,
                diagnostics,
                true);
    }

    public static LorebookImportResult characterCard(
            LorebookSourceFormat format,
            CompatibilityProfile profile,
            String sourceFilename,
            Optional<Lorebook> embeddedLorebook,
            int rejectedEntryCount,
            List<Diagnostic> diagnostics) {
        return new LorebookImportResult(
                format,
                profile,
                sourceFilename,
                embeddedLorebook,
                true,
                embeddedLorebook.map(b -> b.entries().size()).orElse(0),
                rejectedEntryCount,
                diagnostics,
                false);
    }

    public static LorebookImportResult rejected(
            LorebookSourceFormat format,
            CompatibilityProfile profile,
            String sourceFilename,
            DiagnosticCode code) {
        return new LorebookImportResult(
                format,
                profile,
                sourceFilename,
                Optional.empty(),
                false,
                0,
                0,
                List.of(new Diagnostic(code, Severity.ERROR)),
                false);
    }

    /** Count of entries rejected at parse time plus entries skipped for unsupported placement or regex. */
    public int skippedEntryCount() {
        int unsupported = lorebook
                .map(book -> (int) book.entries().stream()
                        .filter(entry -> entry.placementFor(book.profile()).isEmpty())
                        .count())
                .orElse(0);
        return rejectedEntryCount + unsupported;
    }

    @Override
    public String toString() {
        return "LorebookImportResult[format=" + format
                + ", profile=" + profile
                + ", sourceFilename=" + sourceFilename
                + ", characterCard=" + characterCardDetected
                + ", accepted=" + acceptedEntryCount
                + ", skipped=" + skippedEntryCount()
                + ", activationPossible=" + activationPossible + "]";
    }
}
