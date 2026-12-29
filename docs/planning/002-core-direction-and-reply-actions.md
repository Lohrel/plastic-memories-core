# Story 002: Outcome-First Reply Direction, Gesture Catalog & Bounded Reply Actions

## Goal
Port and decouple the outcome-first reply grounding layer and bounded reply-tag parsing/validation into `:core` (`dev.lohrel.plasticmemories.core.decision`) using data-driven `SkillCatalog` and `GestureCatalog`, with strict bounds, privacy redaction, and fail-closed server-authoritative gating.

## Layer
Core Architecture (`:core`, Java 21, zero game-engine imports).

## Owner-Confirmed Decisions
1. **`SkillOutcome`**:
   - Immutable `record SkillOutcome(Kind kind, String detail)` (`STARTED`, `DONE`, `FAILED`, `NO_ANSWER`), null-safe `detail` bounded to `MAX_DETAIL_LENGTH = 512` chars (surrogate-safe), with static factories `started()`, `started(note)`, `done()`, `done(note)`, `failed(reason)`, `noAnswer()`.
2. **`GestureDefinition` & `GestureCatalog`**:
   - `GestureDefinition(String tag, Optional<String> skillId)` validates `tag` against `[a-z][a-z0-9-]{0,23}` and non-empty `skillId` against `[A-Z][A-Z0-9_]{1,47}` (cannot be `NONE`).
   - Immutable `GestureCatalog` rejects duplicates, normalizes tag lookups (`trim`, lowercase, spaces/underscores to hyphens), formats `{tag}` prompt lists, and ships `GestureCatalog.standard()` with all 33 gestures:
     - 5 action-linked gestures (`hug -> HUG`, `kiss -> KISS`, `hold-hands -> HOLD_HANDS`, `dance -> DANCE`, `sing -> SING`).
     - 28 pure animation emotes (`skillId = Optional.empty()`), including `wave` and `bow` so ADR 004's retired-skill rule is never violated.
3. **`DecisionDirection`**:
   - Uses `SkillDefinition`, `SkillOutcome`, and `NpcState` (`HungerState`), reading `implemented()` and `!retired()` directly from `SkillDefinition`.
   - Enforces `MAX_LENGTH = 1_024` and `MAX_SCENE_LENGTH = 256` (null-safe, surrogate-safe).
   - Supports optional refusal gesture tag (defaulting to `"shake-head"`, omitted when blank/invalid, or validated against `GestureCatalog`).
   - Implements `describe(...)` and `since(SkillDefinition, SkillOutcome)` and never leaks raw `SkillDefinition.id()` into direction text.
4. **`ModelReplyParser`**:
   - Accepts `GestureCatalog` (defaulting to `GestureCatalog.standard()`).
   - Enforces hostile-input bounds: `MAX_RAW_LENGTH = 8_192` pre-parse cap, `MAX_TAGS = 16`, `MAX_DIALOGUE_LENGTH = 2_048` (surrogate-safe), strict tag syntax `[A-Za-z _-]{1,24}`.
   - Strips `[Day N, HH:MM...]` notes, balanced/unbalanced `[Now reply as ...]` reminders, `SKILL:` lines, `REPLY:`/`DIALOGUE:`/`RESPONSE:` labels, whole-line self-quotes, and leading/trailing `{tag}` tokens.
   - Prefers first recognized action-linked gesture over plain emotes; falls back to `"..."` on blank/tag-only output.
   - `Reply.toString()` redacts private spoken dialogue.
5. **`ReplyAction`**:
   - `toStart(GestureDefinition, NpcState, Optional<SkillOutcome>, SkillCatalog)` and `offered(GestureCatalog, NpcState, Optional<SkillOutcome>, SkillCatalog)`.
   - Fails closed unless `gesture != null`, `gesture.isAction()`, `!state.busy()`, `thisTurn.isEmpty()`, catalog contains an active implemented non-NONE skill, and `Willingness.of(state, skill).choice() == Compliance.OBEY`.

## Privacy & Safety Constraints
- Zero game-engine imports in `:core` or `:decision-runtime`.
- `ModelReplyParser.Reply.toString()` never prints spoken dialogue or raw untrusted tag strings.
- Raw `SkillDefinition.id()` strings never leak into prompt direction text.
- Retired, unimplemented, unknown, busy, or same-turn reply actions fail closed to `Optional.empty()`.

## Acceptance Criteria
- `./gradlew check --no-daemon --rerun-tasks` passes 100% across `:core`, `:decision-runtime`, and `:plugin`.
- `python3 tools/check-adr-index.py` exits `0` (ADR `003` remains `Code Status: In Progress` until Story 003 completes `SkillChoice`).
- Unit tests (`SkillOutcomeTest`, `GestureCatalogTest`, `DecisionDirectionTest`, `ModelReplyParserTest`, `ReplyActionTest`) cover all functional paths, hostile bounds, surrogate truncation, redaction, retired/unimplemented fail-closed, `{wave}`/`{bow}` pure emotes, and zero skill-ID leakage.

## Out of Scope
- Bounded reply-LLM dispute tie-breaker (`SkillChoice`) — Story 003.
- Memory, character cards, lorebooks, provider client — later Phase 1 stories.
- Game-adapter ECS/chat/skill execution (owned by adapter repositories).

## Related ADRs
- [ADR 001](../decisions/001-portable-core-architecture.md)
- [ADR 002](../decisions/002-privacy-and-server-authority.md)
- [ADR 003](../decisions/003-realtime-decision-architecture.md)
- [ADR 004](../decisions/004-data-driven-skill-catalog.md)
