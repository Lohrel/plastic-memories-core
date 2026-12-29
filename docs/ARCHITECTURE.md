# System Architecture

## Modules (Pure Java 21)

`plastic-memories-core` publishes two game-agnostic Java 21 artifacts consumed by game adapters (via Gradle composite build locally or Maven coordinates for releases):

- **`:core`**: Portable companion brain (`dev.lohrel.plasticmemories.core.*`):
  - `core.skill`: Data-driven `SkillDefinition`, `SkillCatalog`, `DecisionTaxonomy`, `CascadeConfig`.
  - `core.npc`: Game-agnostic `NpcState`, `NpcMood`, `NpcDisposition`, `NpcExpression`, `HungerState`.
  - `core.decision`: 3-stage Ettin ONNX cascade (`HybridDecisionEngine`, `CoarseDecisionEngine`, `OnnxDecisionEngine`, `OptionModel`, `DecisionSequenceBuilder`, `BundledDecisionModel`), offline fallback (`WeightedDecisionEngine`), deterministic `Willingness`, `SkillOutcome`, `DecisionDirection`, data-driven `GestureCatalog`, O(N) `ModelReplyParser`, `ReplyAction`, and upcoming `SkillChoice` (dispute tie-breaker).
  - `core.storage`, `core.memory`, `core.provider`, `core.card`, `core.lorebook` *(Stories 003–004)*.
- **`:decision-runtime`**: Repackaged ONNX Runtime + DJL Hugging Face tokenizers without platform binaries (unpacked and SHA-256 verified per platform at runtime).

## Real-Time Action & Reaction Loop (Outcome-First)

```text
Game Adapter (Hytale / Minecraft / Skyrim / ...)
    |  player message + public NpcSnapshot + adapter's SkillCatalog & GestureCatalog
    v
[:core] 3-stage Ettin ONNX cascade (gate -> router -> skills)
    |-- model disagreement -> bounded LLM dispute escalation (fail closed -> NONE)
    |-- deterministic Willingness / real-reason refusal check
    v
Game Adapter validates distance, permissions, world state & executes bounded skill
    |  returns real SkillOutcome (STARTED / DONE / FAILED / NO_ANSWER + detail)
    v
[:core] DecisionDirection + PromptBuilder (public snapshot + SkillOutcome + player-private memory/card/lorebook)
    |-- LLM writes in-character reply
    |-- ModelReplyParser cleans & extracts bounded {action}/{gesture} tags (O(N), redacted Reply.toString)
    |-- ReplyAction gates self-initiated actions against SkillCatalog + Willingness
    v
Game Adapter delivers reply exclusively to requesting player & executes any validated gesture/action
```

## Adapter Contract & Trust Boundary

See [PRIVACY-AND-SECURITY.md](PRIVACY-AND-SECURITY.md) and [ADR 002](decisions/002-privacy-and-server-authority.md).

Game adapters integrate `:core` by providing:
1. Their game's `SkillCatalog`, `DecisionTaxonomy`, and `GestureCatalog`.
2. Pure snapshots (`NpcState`) and deterministic server-authoritative skill execution returning `SkillOutcome`.
3. Per-`(playerUuid, npcUuid)` private delivery and an explicit declaration of their host trust boundary (client-side in client-moddable games like Minecraft; per-player server-isolated in server-modded games like Hytale).
