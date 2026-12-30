# Story 004b: SillyTavern & Marinara Lorebook Engine (`core.lorebook`)

## Goal
Deliver the hardened SillyTavern World Info, embedded V2/V3 `character_book`, and Marinara lorebook engine inside `:core` (`core.lorebook`), wired directly into `CharacterCard.embeddedLorebook()` and `PromptBuilder` via `PromptLoreEntry`, completing Core Brain v0.1 and ADR `002`.

## Layer
Core Architecture (`:core`, Java 21, zero game-engine imports).

## Privacy & Safety Constraints
- **Per-player isolation (ADR 002)**: `LorebookLibraryStore` and `LorebookInbox` operate on per-player isolated directories supplied by the adapter; NPC bindings and stateful evaluators key on `ConversationMemoryKey(worldIdentity, playerId, npcId)`.
- **Zero private content leakage**: `Lorebook`, `LorebookEntry`, `LorebookImportResult`, `LorebookRequestContextLoader.ResolvedContext`, and `CharacterCard` redact private content and keywords in `toString()` and never log private text.
- **Symlink & hostile-archive defense**: `LorebookImporter` reads disk files via `PrivateJsonFile.readBoundedBytes` and `ArtifactDecoder`; `LorebookInbox` rejects symlinked directories and entries (`PrivateJsonFile.hasSymbolicLinkComponent`, `NOFOLLOW_LINKS`).
- **ReDoS & recursion bounds**: Regex entries (`useRegex: true`) are skipped with `UNSUPPORTED_REGEX`; whole-word keyword matching uses O(N) character scanning with zero regexes; recursive sweeps are hard-capped at `LorebookLimits.MAX_RECURSION_SWEEPS` (`128`) even when `maxRecursionSteps == 0`.
- **Saved-data compatibility**: Versioned `library.json` (`version: 1`), legacy `CHUB`/`PLASTIC_MEMORIES` profile migration, dropping of legacy v1 embedded card entries, unknown top-level field preservation, `.unreadable-<timestamp>` set-aside via `PrivateJsonFile`, and frozen fixture `core/src/test/resources/compat/lorebook_library_v1.json`.

## Acceptance Criteria
1. **Import & Embedded Cards**: `LorebookImporter` parses SillyTavern Classic World Info (object/array), Marinara lorebooks, and V2/V3/Marinara embedded `character_book` (flattening `extensions`, `before_char`/`after_char`, numeric & string roles, `useProbability: false`, `selectiveLogic`); `CharacterCardParser` populates `CharacterCard.embeddedLorebook()` and `CardField.apply` preserves it.
2. **Matching, Stateful Evaluation & Budgeted Resolution**: `LorebookMatcher`, `LorebookEvaluator`, and `LorebookContextResolver` handle primary/secondary logic (`AND_ANY`/`AND_ALL`/`NOT_ANY`/`NOT_ALL`), O(N) whole-word boundaries, sticky/cooldown/delay/probability, weighted inclusion groups, bounded recursive scanning (`<= 128`), global priority order, `32`-entry / `16,384`-char prompt budget (starting timers only on sent entries), and direct `PromptLoreEntry` output (clamping `AT_DEPTH <= 64`).
3. **Per-Player Library, Inbox & Session Loader**: `LorebookLibraryStore`, `LorebookInbox`, `LorebookAutoImporter`, and `LorebookRequestContextLoader` pass frozen v1 compat, multi-player isolation, symlink rejection, and end-to-end `PromptBuilder` tests.
4. **Verification**: `./gradlew check --no-daemon --rerun-tasks` and `python3 tools/check-adr-index.py` pass; ADR `002` transitions to `Implemented on main` upon merge.

## Out of Scope
- Evaluating JS/Java regex lorebook entries (intentionally skipped).
- Long-term companion memory archive, summaries, facts, and BM25/embedding recall (scheduled next under a dedicated Long-Term Companion Memory ADR).

## Related ADRs
- [ADR 001](../decisions/001-portable-core-architecture.md)
- [ADR 002](../decisions/002-privacy-and-server-authority.md)
- [ADR 003](../decisions/003-realtime-decision-architecture.md)
