# ADR Hygiene & Anti-Drift Rule

- Every architectural decision lives in `docs/decisions/NNN-short-title.md` using `docs/decisions/TEMPLATE.md`.
- Every ADR MUST declare three distinct header fields:
  - `Layer`: `Core Architecture` OR `Decision Runtime`.
  - `Decision Status`: `Proposed` | `Accepted` | `Superseded` | `Deprecated`.
  - `Code Status`: `Not Started` | `In Progress` | `Implemented on main` | `Retired`.
- Never mark `Code Status: Implemented on main` until the implementing branch is actually merged onto `main`.
- **Bidirectional amendments**: When ADR B amends or supersedes ADR A, the same commit MUST update ADR A's header AND `docs/decisions/INDEX.md`.
- Never reference an ADR number that does not exist in `docs/decisions/`.
- Run `python3 tools/check-adr-index.py` after any ADR change; it must exit `0`.
