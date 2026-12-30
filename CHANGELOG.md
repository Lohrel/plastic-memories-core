# Changelog

All notable changes to `plastic-memories-core` are recorded here.

## Unreleased

### Story 004b (Lorebook Engine & Embedded Card Lorebooks — Core Brain v0.1 Complete)
- Added `core.lorebook` engine (`LorebookImporter`, `LorebookMatcher`, `LorebookEvaluator`, `LorebookContextResolver`, `LorebookLibraryStore`, `LorebookInbox`, `LorebookAutoImporter`, `LorebookRequestContextLoader`) supporting SillyTavern Classic World Info (object/array), embedded V2/V3 `character_book`, and Marinara lorebooks.
- Wired `Optional<Lorebook> embeddedLorebook` into `CharacterCard`, `CardField.apply`, and `CharacterCardParser`, feeding `PromptBuilder` directly via `PromptLoreEntry` with priority ordering (card → NPC-bound → global), `32`-entry / `16,384`-char prompt budget, `AT_DEPTH <= 64` clamping, O(N) pre-lowercased matching, cross-sweep inclusion groups, 64-bit overflow-safe timers, hard-capped recursion (`<= 128`), and frozen v1 library compat migration.
- Completed ADR 002 (`Implemented on main`).

### Story 004a (Reworked Character Cards, Personas & Outcome-First `PromptBuilder`)
- Added reworked 6-field `CharacterCard` (`name`, `description`, `personality`, `speechStyle`, `scenario`, `notes`, `portraitAssetPath`), `CardField`, and `CharacterCardParser` (native JSON, SillyTavern V1/V2/V3 JSON/PNG/`.charx`, and Marinara envelopes; ignores dead/conflicting fields with warnings).
- Added hardened `ArtifactDecoder` (keyword-first cumulative 10 MB PNG budget, in-place CRC32, `.charx` segment validation, symlink-free `decodeFile`).
- Added per-player `CardBindingStore`, `CharacterCardFolder`, `CharacterCards`, `NpcProfile`, `Persona`, `PersonaStore` (frozen v1 compat fixtures + unknown/legacy field preservation), `PromptPersona`, single-pass `PromptMacros`, and budget-enforced outcome-first `PromptBuilder`.

### Story 003 (Private Storage, Memory, Provider & LLM Dispute Escalation)
- Added hardened `PrivateJsonFile` (multi-level symlink rejection, `0600`/`0700` owner-only temp/dirs, collision-safe `.unreadable-<timestamp>` backups).
- Added per-`(world, player, npc)` `ConversationMemory` + `ConversationMemoryStore` (SHA-256 hashed files, unknown-field preservation, frozen v1 compat fixture, redacted `toString()`).
- Added `OpenAiCompatibleProvider` (`AutoCloseable`, `Redirect.NEVER`, SSRF loopback policy, redacted `ProviderSettings`/`ProviderRequest`/`describeFailure`) and game-agnostic `WorldClock`/`Moment`.
- Added taxonomy-driven `SkillChoice` & `DisputePromptConfig` (rejecting retired skills, O(N) parsing, v15 prompt parity), completing ADR 003.

### Initial Core Extraction (Stories 001–002)
- Established standalone game-agnostic Java 21 multi-module repository (`:core` + `:decision-runtime`) with Maven publication support, `AGENTS.md`, BMAD role skills, Push Auditor gate, and automated ADR integrity checks.
- **Story 001**: Data-driven `SkillCatalog`, `DecisionTaxonomy`, `CascadeConfig` (v15 Ettin defaults), pure-Java `NpcState` (`HungerState`), 3-stage Ettin ONNX cascade, deterministic `Willingness`, offline `WeightedDecisionEngine`, and hardened `BundledDecisionModel` (verified `193/200 = 0.965`, 14 disputed on v15 Ettin).
- **Story 002**: Outcome-first `SkillOutcome` & `DecisionDirection`, data-driven `GestureCatalog` (33 standard gestures), linear-time O(N) `ModelReplyParser` (with redacted `Reply.toString()`), and fail-closed `ReplyAction`.
