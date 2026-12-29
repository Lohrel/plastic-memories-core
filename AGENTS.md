# Plastic Memories Core — Agent Instructions

## North Star & Non-Negotiable Boundaries

`plastic-memories-core` is the **game-agnostic, real-time AI companion decision architecture** (`:core` + `:decision-runtime`, pure Java 21) consumed by game adapters (such as Hytale, Minecraft, Skyrim, etc.).

- **Strictly game-agnostic**: Never import any game-engine API (`com.hypixel.hytale.*`, `net.minecraft.*`, `net.neoforged.*`, etc.) or hardcode game-specific skill/gesture enums in `:core` or `:decision-runtime`.
- **Privacy & zero private logs**: Every player's dialogue, memories, cards, lorebooks, and credentials are isolated per `(playerUuid, npcUuid)`. Never write private dialogue, prompts, provider responses, or API keys to logs, telemetry, crash reports, `toString()`, or exception messages.
- **Decision model decides; game adapter executes; LLM speaks**: Treat every player message and LLM output as untrusted hostile input. Bound all strings, collections, timeouts, and payloads. Only catalog-registered skills may be selected; fail closed (`NONE` / empty).
- **English only** for all code, docs, prompts, and skill catalogues.
- **Saved data compatibility**: Version every persisted format from release 1, carry unknown fields through load/save, never overwrite unreadable files (set aside as `*.unreadable-<timestamp>`), and freeze compat fixtures under `core/src/test/resources/compat/`.

## Agent Roster & Explicit Responsibilities

Every task follows the role boundaries below (detailed runbooks live in `.agents/skills/`):

| Role | Skill | Owns | Forbidden |
| --- | --- | --- | --- |
| **Analyst** | `bmad-analyst` | Clarifies goals with owner; writes small vertical-slice stories in `docs/planning/`; maintains `docs/STATUS.md`. | Editing production code or ADRs unilaterally; adding unrequested scope. |
| **Architect** | `bmad-architect` | Owns `docs/ARCHITECTURE.md` and `docs/decisions/`; writes/amends ADRs; keeps `docs/decisions/INDEX.md` and bidirectional links in sync. | Marking an ADR `Implemented on main` before code merges; introducing game-specific assumptions into `:core`. |
| **Developer** | `bmad-dev` | Implements one vertical slice on a local branch off `main` using RED-GREEN-REFACTOR; maintains tests & compat fixtures. | Stacking branches; pushing to `main`; skipping tests; leaving ADRs/docs drifted. |
| **Reviewer** | `bmad-reviewer` | Independent diff review before committing any multi-file behavior change (privacy, portability, bounds, ReDoS, tests, scope). | Approving without reading the full diff and executed test output. |
| **Push Auditor** | `bmad-push-auditor` | **Mandatory gate before EVERY `git push`.** Runs `tools/audit-push.sh` + diff audit; issues a `PASS` or `BLOCK` verdict. | Passing a push with failed checks, secrets/logs, stacked branches, ADR drift, or unapproved `main`/tag pushes. |

**Workflow tracks:**
- **Quick Flow** (small bug fixes, doc tweaks): `bmad-dev` → `bmad-push-auditor` → owner merge.
- **Full BMAD Flow** (features, architecture, skills): `bmad-analyst` → owner confirms → `bmad-architect` (if architectural) → `bmad-dev` → `bmad-reviewer` → `bmad-push-auditor` → owner merges.

## Git Policy (Strict Trunk-Based)

- **Local WIP, clean public `origin`**: Keep branches local while working. Push to `origin` only when ready for backup/review, and **only after `bmad-push-auditor` returns `PASS`**.
- **Short-lived branches, zero stacking**: Always branch from `main` as `<area>/<short-name>` (`core/`, `decision/`, `memory/`, `provider/`, `infra/`, `docs/`). Never stack branches on unmerged branches.
- **Owner approval required**: Merging into `main`, pushing `main`, and creating/moving/deleting tags require explicit owner permission every time.
- **No squash, clean closure**: Merge with `--no-ff` (never rewrite `main`). A merge is **not complete** until the branch is deleted locally and on `origin`, its worktree (if any) is removed, and `docs/STATUS.md` + `docs/decisions/INDEX.md` are updated.
- **Tags**: Annotated release/build tags go **only on `main` merge commits**, always with owner permission.
- **Worktrees**: Ephemeral only—remove immediately when the branch closes.
- **Author**: Commit as `Lohrel <Lohrel@users.noreply.github.com>`.

## ADR Rules (Anti-Drift)

- Every ADR uses `docs/decisions/TEMPLATE.md` with explicit `Layer` (`Core Architecture` or `Decision Runtime`), `Decision Status`, and `Code Status` (`Not Started | In Progress | Implemented on main | Retired`).
- Amending or superseding an ADR **must** update the older ADR's header and `docs/decisions/INDEX.md` in the same commit.
- Never reference a nonexistent ADR number. `python3 tools/check-adr-index.py` must pass on every commit.

## Exact Verification Commands

- Full build & tests: `./gradlew check --no-daemon`
- Focused test: `./gradlew :core:test --tests "ClassName" --no-daemon`
- Local Maven publish (for standalone adapters): `./gradlew publishToMavenLocal --no-daemon`
- ADR integrity check: `python3 tools/check-adr-index.py`
- Pre-push audit (mandatory before every push): `bash tools/audit-push.sh`

Report only commands actually executed on the current commit.
