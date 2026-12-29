# Project Status & Roadmap

Single living board of active stories and branches in `plastic-memories-core`. Updated whenever a story starts or a branch merges to `main`.

## Active Branches
- `core/storage-memory-provider-escalation` — Story 003: `PrivateJsonFile`, `core.memory`, `core.provider` (`WorldClock`/`Moment`/`OpenAiCompatibleProvider`), and `SkillChoice`/`DisputePromptConfig` ([003-core-storage-memory-provider-escalation.md](planning/003-core-storage-memory-provider-escalation.md)).

## Roadmap (Core Brain v0.1)

| Story | Scope | Status | ADRs |
| --- | --- | --- | --- |
| [Story 001](planning/001-core-decision-cascade.md) | Data-driven `SkillCatalog` / `DecisionTaxonomy` / `CascadeConfig`, pure-Java `NpcState`, 3-stage Ettin ONNX cascade, `Willingness`, offline fallback, hardened `BundledDecisionModel` (`193/200` v15 parity) | **Done** | ADRs `001`, `003`, `004` |
| [Story 002](planning/002-core-direction-and-reply-actions.md) | `SkillOutcome`, data-driven `GestureCatalog`, outcome-first `DecisionDirection`, O(N) bounded `ModelReplyParser` (redacted `toString`), fail-closed `ReplyAction` | **Done** | ADRs `002`, `003` |
| [Story 003](planning/003-core-storage-memory-provider-escalation.md) | Private storage (`PrivateJsonFile`), per-`(player, npc)` `ConversationMemory`, `OpenAiCompatibleProvider` + redaction, `SkillChoice` (LLM dispute escalation) | **In Progress** | ADRs `002`, `003` |
| **Story 004** | Private character cards, personas, lorebooks, and outcome-first `PromptBuilder` | Planned | ADR `002`, `003` |
