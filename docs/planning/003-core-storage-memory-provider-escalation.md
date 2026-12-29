# Story 003: Private Storage, Conversation Memory, Provider Client & Dispute Escalation

## Goal
Port and harden owner-only versioned JSON storage (`core.storage`), isolated per-`(world, player, npc)` rolling conversation memory (`core.memory`), OpenAI-compatible HTTP provider & game-agnostic world clock/moments (`core.provider`), and taxonomy-driven LLM dispute escalation (`core.decision.SkillChoice`) into standalone `:core` with zero game-engine imports.

## Layer
Core Architecture (`:core`, Java 21, zero game-engine imports).

## Owner-Confirmed Decisions
1. **`core.storage.PrivateJsonFile`**:
   - Versioned owner-only JSON storage (`read`, `requireVersion`, `write`, `createPrivateDirectory`, `createOwnerOnly`, `appendLine`, `setAside`).
   - Hardened with unique owner-only temp files (`Files.createTempFile` with POSIX `0600` where supported) + atomic move, symlink rejection across all operations (`LinkOption.NOFOLLOW_LINKS`), bounded reads, and collision-safe `.unreadable-<timestamp>` backups (never overwriting earlier backups).
   - `PlayerFolders` intentionally omitted (adapter responsibility).
2. **`core.memory.*`**:
   - `TurnTime`, `ConversationTurn`, `ConversationMemory`, `ConversationMemoryKey`, `ConversationMemoryStore`.
   - `toString()` redacted on both `ConversationTurn` and `ConversationMemory`.
   - Preserves unknown top-level and per-turn JSON fields across load and save; isolates files by SHA-256 of `(worldIdentity, playerId, npcId)`; sets aside unreadable/future-version files; verified against frozen `compat/conversation_memory_v1.json`.
   - `SessionRecording` intentionally omitted.
3. **`core.provider.*`**:
   - `SamplingParameter`, `ProviderSettings`, `ProviderSettingsStore`, `ProviderRequest`, `AiProvider`, `OpenAiCompatibleProvider`, `WorldClock`, `Moment`.
   - `WorldClock(ticksPerDay, millisPerTick, dayStartHour)` with `STANDARD_24K = (24_000, 50, 6)` and bounds checks; `Moment` accepts `WorldClock` and adapter-formatted `Optional<String> doing` plus `Moment.OTHERS_ACTIVITY` (zero hardcoded skill IDs or tick constants).
   - Redacted `toString()` on `ProviderSettings`, `ProviderRequest`, and `ProviderRequest.Message`; bounded message count & role validation; configurable `allowLoopbackHttp` SSRF policy flag (default `true`); HTTPS required for remote hosts; header-safe API key validation.
   - `OpenAiCompatibleProvider` implements `AutoCloseable`, enforces `1s..120s` timeout bounds, `Redirect.NEVER`, `MAX_RESPONSE_BYTES = 65_536`, `MAX_REPLY_LENGTH = 4_096`, fixed user-safe failure messages, and URL credential/query/fragment stripping in `describeFailure(...)`.
   - `ProviderSettingsStore` preserves unknown JSON fields; verified against frozen `compat/provider_v1.json`.
   - `PromptBuilder`, `PromptMacros`, and `PromptPersona` deferred to Story 004.
4. **`core.decision.SkillChoice` & `DisputePromptConfig`**:
   - Strictly driven by `(DecisionTaxonomy, SkillCatalog, DisputePromptConfig)` with a clean game-agnostic `DisputePromptConfig.standard()` (zero `"Minecraft"`, `"villager"`, or hardcoded skill IDs).
   - `SkillChoice.parse(...)` uses pre-parse cap (`MAX_REPLY_LENGTH = 2_000`) and linear-time O(N) ADR 004 ID matcher, rejecting unknown, duplicate, malformed, and retired skill IDs.
   - `apply(...)` enforces canonical catalog lookup, `Willingness`, and `availableSkills` membership for implemented skills while recognizing planned (`!implemented && !retired`) skills; `settle(...)` fails closed to local models' `DecisionResult` on timeout, failure, or invalid output.
   - Verified both for game-agnostic default and byte-for-byte v15 parity against `decision/skill_choice_system_v15.txt`.

## Privacy & Safety Constraints
- Zero game-engine imports in `:core` or `:decision-runtime`.
- Never log or format private dialogue, prompts, provider responses, API keys, or endpoint query tokens.
- Reject symlinks on private files/directories; never overwrite unreadable persisted files.
- Treat all LLM outputs and HTTP error bodies as untrusted hostile input.

## Acceptance Criteria
- `./gradlew check --no-daemon --rerun-tasks` passes 100%.
- `python3 tools/check-adr-index.py` exits `0` (ADRs `002` and `003` remain `Code Status: In Progress` until merged to `main`).
- Unit tests cover `PrivateJsonFileTest`, `ConversationMemoryTest`, `ConversationMemoryStoreTest`, `ProviderSettingsTest`, `ProviderSettingsStoreTest`, `SamplingSettingsTest`, `OpenAiCompatibleProviderTest`, `MomentTest`, and `SkillChoiceTest`.

## Related ADRs
- [ADR 001](../decisions/001-portable-core-architecture.md)
- [ADR 002](../decisions/002-privacy-and-server-authority.md)
- [ADR 003](../decisions/003-realtime-decision-architecture.md)
- [ADR 004](../decisions/004-data-driven-skill-catalog.md)
