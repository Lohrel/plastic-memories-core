# Product Definition

## North Star

Plastic Memories Core is a **game-agnostic, real-time AI companion decision architecture**—the portable brain behind AI companions across games (such as Hytale, Minecraft, Skyrim, and future engines).

## Core Principles

1. **Architecture first, zero game coupling**: The decision engine, data-driven skill & gesture catalogs, outcome-first direction builder, private memory, character cards, lorebooks, provider client, and privacy guards live in pure Java 21 with zero dependency on any game SDK.
2. **Real-time action and reaction**: Fast local decision models (Ettin ONNX cascade) interpret player input in tens of milliseconds on CPU into bounded, catalog-registered intentions. Deterministic game code validates and executes world mutations; the LLM writes the in-character reply grounded in the real outcome.
3. **Privacy and safety above all else**: Every player's dialogue, memories, character cards, lorebooks, and provider credentials are isolated per `(playerUuid, npcUuid)`. Private text and credentials are never written to logs, exceptions, telemetry, or `toString()`, and all untrusted inputs fail closed.
4. **Adapter-owned game mechanics**: Each game repository (e.g., `plastic-memories-hytale`, Minecraft mod) stays thin and focused on that game's entities, skills, chat/UI, and trust boundary—consuming `plastic-memories-core` as a versioned library.

## Out of Scope for `plastic-memories-core`

- Game-specific entities, world pathing, inventories, cosmetics, or UI screens (owned by each game adapter repo)
- Decision model training scripts, play logs, or ONNX weights (owned by `plastic-memories-models`)
- Multi-language decision catalogues (target is English-only)
- Arbitrary LLM-generated coordinates, commands, or raw world mutations
