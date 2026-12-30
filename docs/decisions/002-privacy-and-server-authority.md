# ADR 002: Privacy, Player Isolation, and Server-Authoritative Skills

- **Date:** 2026-12-29
- **Layer:** Core Architecture
- **Decision Status:** Accepted
- **Code Status:** Implemented on main
- **Amends:** None
- **Supersedes:** None
- **Amended By:** None
- **Superseded By:** None

## Context

Plastic Memories brings LLM-powered companion conversations into multiplayer games while letting NPCs act in the shared world. Two hazards must be prevented by construction: leaking one player's private conversation or credentials to other players/logs, and letting untrusted LLM output mutate world state directly.

## Decision

1. **Strict player-to-player isolation**: Every conversation session, memory store, personal card override, and reply stream is keyed by `(playerUuid, npcUuid)`.
2. **Zero private logging & redacted representations**: Private dialogue, prompts, provider responses, memories, and API keys are never written to logs, telemetry, crash dumps, exception messages, or `toString()`.
3. **Server-authoritative bounded skills**: Neither players nor LLMs can issue arbitrary coordinates, commands, or inventory mutations. `:core` selects only a registered skill ID with bounded arguments; deterministic game-adapter code validates distance, ownership, permissions, cooldowns, and live world state before mutating anything.
4. **Fail closed & hostile-input bounds**: Malformed, unknown, oversized, or ambiguous inputs and model outputs are bounded (surrogate-safe, ReDoS-safe) and fail closed to `NONE` / empty with zero world mutation.
5. **Adapter-declared trust boundary**: Each game adapter documents where `:core` runs (client-side in client-moddable games; per-player server-isolated in server-modded games).

## Boundaries & Privacy

This ADR defines the non-negotiable privacy and safety invariant for every Core and Adapter decision.

## Consequences

- Core privacy guarantees (redaction, isolation, bounds, fail-closed parsing) hold identically across every game adapter.
- Adapters with server-only modding explicitly document server-host trust while still enforcing zero-log and player-to-player isolation.

## Verification

- `FailClosedTest`, `ModelReplyParserTest`, `BundledDecisionModelTest`, and `ReplyActionTest` verify input bounds, ReDoS safety, `toString()` redaction, symlink/checksum safety, and fail-closed gating.
- `PrivateJsonFileTest`, `ConversationMemoryTest`, `OpenAiCompatibleProviderTest`, `ArtifactDecoderTest`, `CharacterCardParserTest`, `PersonaStoreTest`, `CardBindingStoreTest`, `PromptBuilderTest`, `LorebookImporterTest`, `LorebookMatcherAndEvaluatorTest`, `LorebookLibraryAndInboxTest`, and `LorebookEndToEndPromptTest` verify owner-only storage, SSRF/redirect defense, archive/symlink safety, `toString()` redaction, prompt budget enforcement, and multi-player isolation across `:core`.
