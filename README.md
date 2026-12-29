# Plastic Memories Core

**A game-agnostic, real-time AI companion decision architecture (pure Java 21).**

Plastic Memories Core is the portable brain behind AI companions across games (such as [plastic-memories-hytale](https://github.com/Lohrel/plastic-memories-hytale) and Minecraft). It separates **deciding what an NPC does** from **writing what an NPC says**:

1. **Fast local decision cascade**: A 3-stage Ettin ONNX cascade (trained in `plastic-memories-models`, verified at `193/200 = 0.965` on real play lines) reads player input in tens of milliseconds on CPU and selects a bounded, catalog-registered skill—or `NONE`.
2. **Data-driven skills & gestures**: Game adapters register their own `SkillCatalog`, `DecisionTaxonomy`, and `GestureCatalog`—zero game-specific enums exist in `:core`.
3. **Outcome-first action & reaction**: Deterministic game code validates permissions and executes world changes first; `:core` grounds the LLM's in-character reply in the real `SkillOutcome` and safely parses bounded `{action}`/`{gesture}` reply tags.
4. **Privacy & hostile-input safety**: Strict per-`(player, npc)` isolation, redacted `toString()` surfaces, zero private logging, bounded inputs, and fail-closed defaults everywhere.

## Modules

| Module | Java | Purpose |
| --- | --- | --- |
| `:core` | Java 21 | Portable brain: 3-stage Ettin ONNX cascade, `SkillCatalog` & `DecisionTaxonomy`, `Willingness`, offline fallback, `SkillOutcome`, `DecisionDirection`, `GestureCatalog`, O(N) `ModelReplyParser`, `ReplyAction`, and upcoming private memory/provider/cards/lorebooks. |
| `:decision-runtime` | Java 21 | Repackaged ONNX Runtime + DJL Hugging Face tokenizers without platform binaries (unpacked and SHA-256 verified per platform at runtime). |

## Quick Start

Requires only **Java 21** (zero game SDKs needed):

```bash
./gradlew check --no-daemon
python3 tools/check-adr-index.py
bash tools/audit-push.sh
```

To run the live v15 Ettin ONNX parity test against a local bundle:

```bash
./gradlew :core:test --no-daemon \
  --tests "dev.lohrel.plasticmemories.core.decision.OnnxDecisionEngineTest" \
  --tests "dev.lohrel.plasticmemories.core.decision.HybridPlayParityTest" \
  -Dplasticmemories.decisionModel=/path/to/v15/bundle \
  -Dplasticmemories.playSet=/path/to/play-eval.jsonl
```

## Documentation

- [Product Definition](docs/PRODUCT.md)
- [System Architecture](docs/ARCHITECTURE.md)
- [Privacy and Security Model](docs/PRIVACY-AND-SECURITY.md)
- [Architecture Decisions Index](docs/decisions/INDEX.md)
- [Project Status & Roadmap](docs/STATUS.md)
- [Agent Instructions & BMAD Workflow](AGENTS.md)
