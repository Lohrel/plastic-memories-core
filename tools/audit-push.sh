#!/usr/bin/env bash
# Mandatory pre-push audit script (used by bmad-push-auditor and .git/hooks/pre-push).
# Exits non-zero if any structural, privacy, ADR, branch, or boundary rule is violated.
set -euo pipefail

REPO_ROOT="$(git rev-parse --show-toplevel)"
cd "$REPO_ROOT"

FAIL=0
note_pass() { printf "  [PASS] %s\n" "$1"; }
note_fail() { printf "  [FAIL] %s\n" "$1" >&2; FAIL=1; }
note_warn() { printf "  [WARN] %s\n" "$1"; }

echo "== Plastic Memories Core Push Audit =="

# 1. Working tree cleanliness
if [[ -n "$(git status --porcelain)" ]]; then
    note_fail "Working tree has uncommitted or untracked changes. Commit or remove them before pushing."
else
    note_pass "Working tree is clean"
fi

# 2. Branch naming & main protection
BRANCH="$(git symbolic-ref --short HEAD 2>/dev/null || echo DETACHED)"
if [[ "$BRANCH" == "DETACHED" ]]; then
    note_fail "Detached HEAD cannot be pushed."
elif [[ "$BRANCH" == "main" ]]; then
    if [[ "${ALLOW_MAIN_PUSH:-0}" == "1" ]]; then
        note_pass "On main (explicit ALLOW_MAIN_PUSH=1 set with owner approval)"
    else
        note_warn "Currently on 'main'. Pushing 'main' requires explicit owner permission (set ALLOW_MAIN_PUSH=1 only after owner approves)."
        if [[ "${IS_PRE_PUSH_HOOK:-0}" == "1" ]]; then
            note_fail "Blocked direct push to 'main' (owner approval required: ALLOW_MAIN_PUSH=1)."
        fi
    fi
elif [[ "$BRANCH" =~ ^(core|decision|memory|provider|infra|docs)/[a-z0-9][a-z0-9-]*$ ]]; then
    note_pass "Branch name '$BRANCH' matches <area>/<short-name>"
else
    note_fail "Branch name '$BRANCH' violates <area>/<short-name> (allowed areas: core, decision, memory, provider, infra, docs)"
fi

# 3. Leftover merged branches
if git rev-parse --verify main >/dev/null 2>&1; then
    MERGED_STALE="$(git branch --merged main --format='%(refname:short)' | grep -v -E '^(main|'"$BRANCH"')$' || true)"
    if [[ -n "$MERGED_STALE" ]]; then
        note_fail "Already-merged local branches must be deleted first: $(echo "$MERGED_STALE" | tr '\n' ' ')"
    else
        note_pass "No stale merged local branches"
    fi
fi

# 4. Zero game-engine import check across the entire repository
GAME_IMPORT_HITS="$(grep -rnE '^\s*import\s+(com\.hypixel\.hytale|net\.minecraft|net\.neoforged|org\.bukkit|net\.fabricmc)\.' core/src decision-runtime/src 2>/dev/null || true)"
if [[ -n "$GAME_IMPORT_HITS" ]]; then
    note_fail "Game-engine imports found inside plastic-memories-core:"
    echo "$GAME_IMPORT_HITS" >&2
else
    note_pass ":core and :decision-runtime have zero game-engine imports"
fi

# 5. Forbidden tracked files
BAD_FILES="$(git ls-files | grep -iE '(^|/)\.env(\.|$)|\.onnx$|\.ort$|\.pt$|\.safetensors$|\.gguf$|\.log$|local\.properties$|\.key$|\.pem$' || true)"
if [[ -n "$BAD_FILES" ]]; then
    note_fail "Forbidden tracked files detected:"
    echo "$BAD_FILES" >&2
else
    note_pass "No forbidden secret, log, or binary files tracked"
fi

# 6. Basic secret / credential pattern scan
SECRET_HITS="$(git grep -nI -E '(sk-[A-Za-z0-9]{20,}|ghp_[A-Za-z0-9]{20,}|AIza[0-9A-Za-z_-]{35}|-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----)' -- ':!tools/audit-push.sh' 2>/dev/null || true)"
if [[ -n "$SECRET_HITS" ]]; then
    note_fail "Potential credential/secret pattern detected in tracked files:"
    echo "$SECRET_HITS" >&2
else
    note_pass "No credential patterns detected in tracked files"
fi

# 7. Commit author email check
if git rev-parse --verify origin/main >/dev/null 2>&1; then
    RANGE="origin/main..HEAD"
elif git rev-parse --verify HEAD >/dev/null 2>&1; then
    RANGE="HEAD"
else
    RANGE=""
fi
if [[ -n "$RANGE" ]]; then
    BAD_AUTHORS="$(git log "$RANGE" --format='%h %ae' | grep -v 'Lohrel@users.noreply.github.com' || true)"
    if [[ -n "$BAD_AUTHORS" ]]; then
        note_fail "Commits with non-standard author email (expected Lohrel@users.noreply.github.com):"
        echo "$BAD_AUTHORS" >&2
    else
        note_pass "Commit author identity matches Lohrel@users.noreply.github.com"
    fi
fi

# 8. ADR integrity check
if python3 tools/check-adr-index.py >/dev/null; then
    note_pass "ADR integrity check passed (tools/check-adr-index.py)"
else
    note_fail "ADR integrity check failed (run: python3 tools/check-adr-index.py)"
fi

# 9. Large file check (>5 MB tracked)
LARGE_FILES=""
while IFS= read -r f; do
    [[ -f "$f" ]] || continue
    size=$(stat -c%s "$f")
    if (( size > 5242880 )); then
        LARGE_FILES+="$f (${size} bytes)"$'\n'
    fi
done < <(git ls-files)
if [[ -n "$LARGE_FILES" ]]; then
    note_fail "Tracked files larger than 5 MB detected:"
    echo "$LARGE_FILES" >&2
else
    note_pass "No oversized (>5 MB) tracked files"
fi

if [[ "$FAIL" -ne 0 ]]; then
    echo "== PUSH AUDIT RESULT: BLOCK ==" >&2
    exit 1
fi

echo "== PUSH AUDIT RESULT: PASS =="
