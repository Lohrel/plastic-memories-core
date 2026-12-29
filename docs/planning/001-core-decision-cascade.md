# Story 001: Game-Agnostic Core Decision Cascade & Data-Driven Taxonomy

## Goal
Port and decouple the local three-stage decision cascade (gate, router, skill scorer), deterministic willingness checks, offline weighted fallback engine, and pure-Java NPC state into `:core` with zero game-engine imports or hardcoded skill enums, verified against the v15 Ettin ONNX bundle and real play-set parity benchmark.

## Layer
Core Architecture (`:core` / `:decision-runtime`), with minimal `:plugin` catalog alignment.

## Owner-Confirmed Decisions
1. **Data-driven taxonomy & catalog (ADR 004)**:
   - Keep `SkillCatalog` and add companion `DecisionTaxonomy` (categories, ordered groups, routes, stage instructions, talking/beyond labels) and `CascadeConfig` (defaulting to v15 Ettin stage shapes: gate `256/192/5`, route `384/304/16`, skills `320/220/16`) with `catalogue_v15.json`-compatible JSON loading.
   - Extend `SkillDefinition` with game-agnostic fields: `implemented`, `retired`, `neverRefused`, `allowedWhenHungry`, and `Set<String> triggers`.
   - Zero hardcoded `SkillId`, `SkillCategory`, or `SkillGroup` enums in `:core`.
2. **Pure-Java NPC state (`core.npc`)**:
   - Define `NpcState`, `NpcMood`, `NpcDisposition`, `NpcExpression`, and game-agnostic `HungerState { FED, HUNGRY, STARVING }` with zero Minecraft NBT or skin pixel offsets.
3. **Local-only, fail-closed decision engine (`core.decision`)**:
   - Port tokenizer, sequence builder, ONNX stage runner, model/native file locators, SHA-256 verified bundle unpacker, willingness, options, weighted rules engine, coarse engine, hybrid cascade engine, and ONNX decision engine.
   - Enforce `ai.djl.offline=true`, bounded option slots, fail-closed `NONE` fallback, and zero private player dialogue logging (including `DecisionRequest.toString()` redaction and parity test output).

## Privacy & Safety Constraints
- Zero game-engine imports (`com.hypixel.hytale.*`, `net.minecraft.*`, `net.neoforged.*`) in `:core` or `:decision-runtime`.
- Decision inference runs strictly locally on the JVM with zero external network downloads or calls.
- Private player messages are never written to logs, stdout, or exception messages.
- Unclear, unknown, retired, or failing readings fail closed to `NONE`.

## Acceptance Criteria
- `./gradlew check --no-daemon` passes across `:core`, `:decision-runtime`, and `:plugin`.
- `python3 tools/check-adr-index.py` exits `0`.
- Unit tests verify `SkillCatalog`, `DecisionTaxonomy`, `CascadeConfig`, `CatalogueContractTest` (`catalogue_v15.json`), `DecisionSequenceBuilderTest` (`golden.json`), `BundledDecisionModelTest`, `DecisionNativeLibrariesTest`, `DecisionOptionsTest`, `FailClosedTest`, `WillingnessTest`, `WeightedDecisionEngineTest`, `HybridDecisionEngineTest`, `ToneExpressionTest`, and `NpcStateTest`.
- Real v15 Ettin ONNX tests (`OnnxDecisionEngineTest`, `HybridPlayParityTest`, `BundledDecisionModelTest`) pass against the local v15 bundle and `play-eval.jsonl` with parity `>= 0.95` (expected `193/200 = 0.965`, `14` disputed).

## Out of Scope
- Bounded reply-LLM dispute tie-breaking (`SkillChoice`) and reply gesture/action tag parsing (`ReplyAction`) — separate Phase 1 story.
- Memory, character cards, lorebooks, and LLM provider client — separate Phase 1 stories.
- Game-adapter ECS/chat/skill execution (owned by adapter repositories).

## Related ADRs
- [ADR 001](../decisions/001-portable-core-architecture.md)
- [ADR 002](../decisions/002-privacy-and-server-authority.md)
- [ADR 003](../decisions/003-realtime-decision-architecture.md)
- [ADR 004](../decisions/004-data-driven-skill-catalog.md)
