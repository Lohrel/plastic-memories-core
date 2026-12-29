# Changelog

All notable changes to `plastic-memories-core` are recorded here.

## Unreleased

### Initial Core Extraction (Stories 001–002)
- Established standalone game-agnostic Java 21 multi-module repository (`:core` + `:decision-runtime`) with Maven publication support, `AGENTS.md`, BMAD role skills, Push Auditor gate, and automated ADR integrity checks.
- **Story 001**: Data-driven `SkillCatalog`, `DecisionTaxonomy`, `CascadeConfig` (v15 Ettin defaults), pure-Java `NpcState` (`HungerState`), 3-stage Ettin ONNX cascade, deterministic `Willingness`, offline `WeightedDecisionEngine`, and hardened `BundledDecisionModel` (verified `193/200 = 0.965`, 14 disputed on v15 Ettin).
- **Story 002**: Outcome-first `SkillOutcome` & `DecisionDirection`, data-driven `GestureCatalog` (33 standard gestures), linear-time O(N) `ModelReplyParser` (with redacted `Reply.toString()`), and fail-closed `ReplyAction`.
