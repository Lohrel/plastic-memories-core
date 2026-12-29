# ADR 004: Data-Driven Skill Catalog

- **Date:** 2026-12-29
- **Layer:** Core Architecture
- **Decision Status:** Accepted
- **Code Status:** Implemented on main
- **Amends:** None
- **Supersedes:** None
- **Amended By:** None
- **Superseded By:** None

## Context

The local Ettin decision models score *natural-language option descriptions* dynamically rather than a fixed classification head. Hardcoding game-specific skill, category, or group enums inside `:core` blocks portability across games.

## Decision

Represent skills and cascade structure inside `:core` purely as data-driven value objects:

- **`SkillDefinition`** carries a stable string ID (e.g., `NONE`, `FOLLOW`, `WAIT`), category, group, natural-language description (read by the decision model), effort weight (`0.0..1.0`), minimum relationship threshold (`-100..100`), and generic game-agnostic runtime flags (`implemented`, `retired`, `neverRefused`, `allowedWhenHungry`, `Set<String> triggers`).
- **`SkillCatalog`** is an immutable, fail-closed registry where `NONE` is mandatory and cannot be retired.
- **`DecisionTaxonomy`** is the companion registry describing ordered gate categories, ordered router groups (`DecisionTaxonomy.Group`), ordered routes, stage instructions, talking/beyond category labels, and **`CascadeConfig`** stage input shapes (defaulting to v15 Ettin: gate `256/192/5`, route `384/304/16`, skills `320/220/16`). It loads directly from `catalogue_v15.json`-compatible JSON documents and validates catalog consistency.
- Game adapters supply their own `SkillCatalog`, `DecisionTaxonomy`, and `GestureCatalog` into `:core`.
- `:core` never switches on game-specific skill, category, or group enums.

## Boundaries & Privacy

Skill, category, and group IDs are validated against strict identifier bounds (`[A-Z][A-Z0-9_]{1,47}`) and looked up strictly by registered membership in the active `SkillCatalog` and `DecisionTaxonomy`; unknown or retired IDs fail closed to `NONE`.

## Consequences

- Adding Hytale-, Minecraft-, or Skyrim-specific skills requires zero changes to `:core`.
- Game adapters own their own stable wire/persistence IDs and contract tests against `plastic-memories-models`.

## Verification

- `SkillCatalogTest` and `CatalogueContractTest` in `:core` verify ID bounds, mandatory `NONE` entry, duplicate rejection, fail-closed lookup, `CascadeConfig.V15_ETTIN` defaults, and lossless loading of `catalogue_v15.json`.
