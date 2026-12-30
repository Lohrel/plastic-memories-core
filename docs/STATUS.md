# Project Status & Roadmap

Single living board of active stories and branches in `plastic-memories-core`. Updated whenever a story starts or a branch merges to `main`.

## Active Branches
- `core/cards-personas-prompt` — Story 004a: Reworked 6-field `CharacterCard`, hardened `ArtifactDecoder`, `NpcProfile`, per-player `PersonaStore` & `CardBindingStore`, `PromptMacros`, and `PromptBuilder` ([004a-core-cards-personas-prompt.md](planning/004a-core-cards-personas-prompt.md)).

## Roadmap (Core Brain v0.1)

| Story | Scope | Status | ADRs |
| --- | --- | --- | --- |
| [Story 001](planning/001-core-decision-cascade.md) | Data-driven `SkillCatalog` / `DecisionTaxonomy` / `CascadeConfig`, pure-Java `NpcState`, 3-stage Ettin ONNX cascade, `Willingness`, offline fallback, hardened `BundledDecisionModel` (`193/200` v15 parity) | **Done** | ADRs `001`, `003`, `004` |
| [Story 002](planning/002-core-direction-and-reply-actions.md) | `SkillOutcome`, data-driven `GestureCatalog`, outcome-first `DecisionDirection`, O(N) bounded `ModelReplyParser` (redacted `toString`), fail-closed `ReplyAction` | **Done** | ADRs `002`, `003` |
| [Story 003](planning/003-core-storage-memory-provider-escalation.md) | Private storage (`PrivateJsonFile`), per-`(player, npc)` `ConversationMemory`, `OpenAiCompatibleProvider` + redaction, `SkillChoice` (LLM dispute escalation) | **Done** | ADRs `002`, `003` |
| [Story 004a](planning/004a-core-cards-personas-prompt.md) | Reworked 6-field `CharacterCard`, hardened `ArtifactDecoder`, `NpcProfile`, per-player `PersonaStore` & `CardBindingStore`, `PromptMacros`, and outcome-first `PromptBuilder` | **In Progress** | ADR `002`, `003` |
| **Story 004b** | Full SillyTavern/Marinara Lorebook Engine (`core.lorebook`) wired into `CharacterCard` and `PromptBuilder`, completing Core Brain v0.1 and ADR `002` | Planned | ADR `002` |
