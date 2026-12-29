# ADR 001: Standalone Portable Core Architecture

- **Date:** 2026-12-29
- **Layer:** Core Architecture
- **Decision Status:** Accepted
- **Code Status:** Implemented on main
- **Amends:** None
- **Supersedes:** None
- **Amended By:** None
- **Superseded By:** None

## Context

Plastic Memories is an AI companion decision architecture intended to power NPCs across multiple games (Hytale, Minecraft, Skyrim, etc.). Keeping the core brain inside a single game's repository couples core architecture docs, ADRs, and builds to that game's SDK and forces every game repo to carry deep architecture details unrelated to its adapter.

## Decision

Maintain the portable brain in its own standalone repository (`plastic-memories-core`) publishing two pure-Java 21 Gradle modules:

- `:core` (Java 21) contains only game-agnostic companion logic (decision cascade, data-driven skill/gesture catalogs, outcome-first direction, reply parsing, private memory, cards, lorebooks, provider client, privacy guards) and MUST NEVER depend on any game engine library.
- `:decision-runtime` (Java 21) packages ONNX Runtime and Hugging Face tokenizers without platform binaries.

Game adapter repositories (such as `plastic-memories-hytale` or a Minecraft mod) consume `plastic-memories-core` via Gradle composite builds locally (`includeBuild('../core')`) or versioned Maven artifacts for releases. Targeting Java 21 ensures native compatibility across both Java 21 (e.g., Minecraft) and Java 25 (e.g., Hytale) runtimes.

## Boundaries & Privacy

Repository-level and compile-time isolation make it impossible for game SDKs to leak into `:core`. `tools/audit-push.sh` additionally fails if any game-engine import appears under `core/src` or `decision-runtime/src`.

## Consequences

- `plastic-memories-core` builds and runs its full unit suite anywhere with plain Java 21 (no game installation required).
- Game adapter repositories stay thin and focused on their own game's mechanics, linking here for core architecture.

## Verification

- `./gradlew check --no-daemon` compiles and tests `:core` and `:decision-runtime` using only Java 21.
- `bash tools/audit-push.sh` verifies zero game-engine imports across the repository.
