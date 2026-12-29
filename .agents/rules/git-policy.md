# Git Policy Rule (1-A, 2-A, 3-A, 4-A + Push Auditor)

- **1-A (Clean public `origin`)**: Keep WIP branches local. Only push to `origin` when ready for backup/review, and ONLY after running `bmad-push-auditor` (`bash tools/audit-push.sh` + diff review) with a `PASS` verdict.
- **2-A (Strict trunk-based)**: Always create short-lived branches from `main` named `<area>/<short-name>` (`core/`, `decision/`, `memory/`, `provider/`, `infra/`, `docs/`). Zero stacking—never branch off an unmerged feature branch.
- **3-A (Clean tags)**: Place annotated tags ONLY on `main` merge commits, and only with explicit owner approval.
- **4-A (Ephemeral worktrees)**: Only create worktrees in `../worktrees/` for genuine parallel work, and remove them immediately when the branch merges or closes.
- **Owner approval required**: NEVER merge to `main`, push `main`, or create/move/delete tags without explicit owner approval in the current turn.
- **Merge completion**: Use `--no-ff` (never squash, never rewrite `main`). Delete the branch locally and on `origin`, remove its worktree (if any), and update `docs/STATUS.md` + `docs/decisions/INDEX.md` before reporting the merge complete.
