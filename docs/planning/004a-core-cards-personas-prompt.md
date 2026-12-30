# Story 004a: Reworked Character Cards, Personas & Outcome-First `PromptBuilder`

## Goal
Deliver the reworked lean 6-field `CharacterCard` (replacing legacy dead/conflicting SillyTavern fields), hardened PNG/JSON/`.charx` `ArtifactDecoder`, per-player `CardBindingStore` & `PersonaStore`, `NpcProfile`, `PromptMacros`, and outcome-first `PromptBuilder` into `:core` with zero game-engine imports.

## Layer
Core Architecture (`:core`, Java 21, zero game-engine imports).

## Privacy & Safety Constraints
- **Strict per-player isolation (ADR 002)**: `CardBindingStore`, `CharacterCardFolder`, and `PersonaStore` operate on per-player isolated paths supplied by the adapter and key NPC bindings by `ConversationMemoryKey(worldIdentity, playerId, npcId)`.
- **Zero private content leakage**: `NpcProfile`, `CharacterCard`, `Persona`, `PromptPersona`, `PromptLoreEntry`, `PromptInput`, and `ArtifactDecoder.DecodedArtifact` MUST redact private text in `toString()` and exception messages.
- **Hostile archive & symlink defense**: `ArtifactDecoder` and `CharacterCardFolder` reject symlinks (`LinkOption.NOFOLLOW_LINKS` + ancestor checks via `PrivateJsonFile.readBoundedBytes`), enforce `10 MB` raw & cumulative decompression budgets, check PNG chunk keywords (`chara`/`ccv3`) *before* inflating `zTXt`/`iTXt`, verify PNG CRC32, and validate `.charx` paths segment-by-segment (rejecting `.`, `..`, trailing `a/..`, `:`, `\`, and control chars).
- **Protocol integrity**: Legacy ST `first_mes`, `alternate_greetings`, `system_prompt`, `post_history_instructions`, and `extensions` are ignored at import time so untrusted cards cannot override spoken-only or `{gesture}` rules.
- **Saved-data compatibility**: Versioned JSON (`version: 1`), unknown-field and legacy-edit-key preservation on save, unreadable `.unreadable-<timestamp>` set-aside via `PrivateJsonFile`, and frozen compat fixtures under `core/src/test/resources/compat/`.

## Acceptance Criteria
1. **Hardened `ArtifactDecoder`**: Decodes plain JSON, PNG/APNG (`tEXt`/`zTXt`/`iTXt` with keyword-first cumulative decompression budget & CRC32), and `.charx` ZIPs (strict segment validation, archive entry reads) with symlink-free `decodeFile(Path)`.
2. **Reworked Lean 6-Field `CharacterCard` (`core.card`)**:
   - `CharacterCard(name 1..128, description, personality, speechStyle, scenario, notes, portraitAssetPath)` + 5 active `CardField` values (`DESCRIPTION`, `PERSONALITY`, `SPEECH_STYLE`, `SCENARIO`, `NOTES`).
   - `CharacterCardParser` imports native JSON, ST V1/V2/V3 JSON/PNG/`.charx`, and Marinara envelopes (sanitizing `mes_example` into `speechStyle` and warning on ignored dead/harmful fields).
   - `CardBindingStore`, `CharacterCardFolder`, and `CharacterCards` pass frozen `compat/card_bindings_v1.json`, unknown/legacy edit preservation, portrait symlink/traversal rejection, and multi-player isolation tests.
3. **Profiles, Personas & Macros (`core.npc`, `core.persona`, `core.provider`)**:
   - `NpcProfile`, `Persona`, `PersonaStore` (frozen `compat/personas_v1.json`, unknown-field & unreadable-entry preservation, multi-player isolation), `PromptPersona`, and single-pass O(N) `PromptMacros`.
4. **Outcome-First `PromptBuilder`**:
   - Clean `PromptInput` builder integrating `NpcProfile`, reworked `CharacterCard`, `PromptPersona`, `PromptLoreEntry` (`BEFORE_CHARACTER`, `AFTER_CHARACTER`, `AT_DEPTH`), `ConversationMemory` + `WorldClock`/`Moment`, `DecisionDirection.MAX_LENGTH`, `GestureCatalog`, generalized `"any container, room, or inventory"` wording, narration-stripped remembered replies, and post-history user-turn reminder.
5. **Verification**:
   - `./gradlew check --no-daemon --rerun-tasks` passes all new and existing tests.
   - `python3 tools/check-adr-index.py` exits `0` (ADR `002` stays `In Progress` until Story `004b` completes lorebooks).

## Out of Scope
- Full Lorebook Engine (`LorebookImporter`, `LorebookMatcher`, `LorebookEvaluator`, `LorebookLibraryStore`, `LorebookInbox`, embedded `character_book` evaluation) — deferred to Story `004b`.
- Adapter-specific disk folder layouts (`PlayerFolders`) and in-game UI screens.

## Related ADRs
- [ADR 001](../decisions/001-portable-core-architecture.md)
- [ADR 002](../decisions/002-privacy-and-server-authority.md)
- [ADR 003](../decisions/003-realtime-decision-architecture.md)
