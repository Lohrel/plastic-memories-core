# ADR 003: Real-Time Decision Model Architecture

- **Date:** 2026-12-29
- **Layer:** Core Architecture
- **Decision Status:** Accepted
- **Code Status:** Implemented on main
- **Amends:** None
- **Supersedes:** None
- **Amended By:** None
- **Superseded By:** None

## Context

Asking a general-purpose reply LLM to directly pick game actions is slow, expensive, and unreliable in roleplay dialogue. Proven benchmarks in `plastic-memories-models` (v15 Ettin 17M/32M/68M, scoring 193/200 on real play lines) demonstrate that a fast local encoder cascade selects bounded skills reliably in tens of milliseconds on CPU.

## Decision

Adopt the outcome-first real-time decision architecture in `:core`:

1. **Three-stage local ONNX cascade**: A gate model (talk / beyond / category), a router model (skill groups + second-opinion check), and a skill model (described options within the chosen group(s) + `NONE`) run locally via `:decision-runtime`.
2. **Bounded LLM dispute escalation**: Only when the gate and router disagree does `:core` ask the reply LLM to pick among the bounded candidate skills with strict JSON validation and fail-closed timeout (`NONE`).
3. **Deterministic willingness & real reasons**: Refusals come from deterministic state (relationship, mood, hunger, effort) rather than random draws.
4. **Outcome-first reply grounding**: The game adapter validates/executes the skill first and supplies the real `SkillOutcome` plus `NpcState` to `DecisionDirection` so the reply matches world reality.
5. **Bounded reply tags**: The reply LLM may emit bounded `{action}`/`{gesture}` tags parsed in O(N) by `ModelReplyParser` against `GestureCatalog` and gated by `ReplyAction` before the adapter re-validates and executes anything.

## Boundaries & Privacy

Decision inference runs strictly locally on the JVM (`ai.djl.offline=true`) with zero external network calls for skill routing; only the final in-character reply (and bounded dispute tie-break, when triggered) calls the configured LLM provider.

## Consequences

- Fast, predictable real-time actions and reactions that work across any LLM provider and any game adapter.
- Requires keeping skill descriptions synchronized with the trained model catalogue in `plastic-memories-models` via automated contract tests.

## Verification

- `HybridPlayParityTest` and `OnnxDecisionEngineTest` verify v15 Ettin parity (`193/200 = 0.965`, 14 disputed) in `:core`.
- `DecisionDirectionTest`, `ModelReplyParserTest`, `GestureCatalogTest`, and `ReplyActionTest` verify outcome-first grounding, O(N) tag parsing, and fail-closed self-initiated actions.
- `SkillChoiceTest` verifies bounded LLM dispute escalation, retired-skill rejection, timeout fail-closed behavior, and v15 prompt parity.
