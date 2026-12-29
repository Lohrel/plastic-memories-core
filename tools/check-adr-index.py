#!/usr/bin/env python3
"""Verify ADR integrity across docs/decisions/.

Checks:
1. Every NNN-*.md ADR file is listed in docs/decisions/INDEX.md (and vice versa).
2. Every ADR declares valid Layer, Decision Status, and Code Status headers.
3. No ADR contains broken markdown links to missing ADR files or unindexed ADR numbers.
4. Any 'Supersedes:' or 'Amends:' target exists and contains a back-pointer.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DECISIONS_DIR = ROOT / "docs" / "decisions"
INDEX_FILE = DECISIONS_DIR / "INDEX.md"

ADR_FILE_RE = re.compile(r"^(\d{3})-[a-z0-9-]+\.md$")
VALID_LAYERS = {"Core Architecture", "Decision Runtime"}
VALID_DECISION_STATUSES = {"Proposed", "Accepted", "Superseded", "Deprecated"}
VALID_CODE_STATUSES = {"Not Started", "In Progress", "Implemented on main", "Retired"}


def extract_field(text: str, field: str) -> str | None:
    pattern = re.compile(rf"^\s*-\s*\*\*{re.escape(field)}:\*\*\s*(.+?)\s*$", re.MULTILINE)
    match = pattern.search(text)
    if match:
        return match.group(1).strip()
    plain = re.compile(rf"^\s*-\s*{re.escape(field)}:\s*(.+?)\s*$", re.MULTILINE)
    match = plain.search(text)
    return match.group(1).strip() if match else None


def main() -> int:
    errors: list[str] = []

    if not DECISIONS_DIR.is_dir():
        print(f"ERROR: Missing directory {DECISIONS_DIR}", file=sys.stderr)
        return 1
    if not INDEX_FILE.is_file():
        print(f"ERROR: Missing {INDEX_FILE}", file=sys.stderr)
        return 1

    adr_files: dict[str, Path] = {}
    for path in sorted(DECISIONS_DIR.glob("*.md")):
        if path.name in {"INDEX.md", "TEMPLATE.md"}:
            continue
        m = ADR_FILE_RE.match(path.name)
        if not m:
            errors.append(f"Invalid ADR filename (expected NNN-short-title.md): {path.name}")
            continue
        num = m.group(1)
        if num in adr_files:
            errors.append(f"Duplicate ADR number {num}: {adr_files[num].name} and {path.name}")
        adr_files[num] = path

    index_text = INDEX_FILE.read_text(encoding="utf-8")
    indexed_links = set(re.findall(r"\((\d{3}-[a-z0-9-]+\.md)\)", index_text))

    for num, path in sorted(adr_files.items()):
        if path.name not in indexed_links:
            errors.append(f"ADR not listed in docs/decisions/INDEX.md: {path.name}")

    for linked in sorted(indexed_links):
        if not (DECISIONS_DIR / linked).is_file():
            errors.append(f"docs/decisions/INDEX.md links to missing file: {linked}")

    texts: dict[str, str] = {num: path.read_text(encoding="utf-8") for num, path in adr_files.items()}
    for num, path in sorted(adr_files.items()):
        text = texts[num]
        header = "\n".join(text.splitlines()[:25])

        layer = extract_field(header, "Layer")
        if layer not in VALID_LAYERS:
            errors.append(
                f"{path.name}: invalid or missing Layer ({layer!r}); expected one of {sorted(VALID_LAYERS)}"
            )

        decision_status = extract_field(header, "Decision Status")
        if decision_status not in VALID_DECISION_STATUSES:
            errors.append(
                f"{path.name}: invalid or missing Decision Status ({decision_status!r}); "
                f"expected one of {sorted(VALID_DECISION_STATUSES)}"
            )

        code_status = extract_field(header, "Code Status")
        if code_status not in VALID_CODE_STATUSES:
            errors.append(
                f"{path.name}: invalid or missing Code Status ({code_status!r}); "
                f"expected one of {sorted(VALID_CODE_STATUSES)}"
            )

        for target in re.findall(r"\[[^\]]+\]\((\d{3}-[a-z0-9-]+\.md)(?:#[^)]+)?\)", text):
            if not (DECISIONS_DIR / target).is_file():
                errors.append(f"{path.name}: broken ADR link -> {target}")

        for ref_num in set(re.findall(r"\bADR\s+(\d{3})\b", text)):
            if ref_num not in adr_files:
                errors.append(f"{path.name}: references nonexistent ADR {ref_num}")

        for rel in ("Amends", "Supersedes"):
            rel_val = extract_field(header, rel)
            if not rel_val or rel_val.lower() in {"none", "n/a", "-"}:
                continue
            for ref_num in re.findall(r"\b(\d{3})\b", rel_val):
                if ref_num not in adr_files:
                    errors.append(f"{path.name}: {rel} nonexistent ADR {ref_num}")
                elif f"ADR {num}" not in "\n".join(texts[ref_num].splitlines()[:25]) and path.name not in "\n".join(
                    texts[ref_num].splitlines()[:25]
                ):
                    errors.append(
                        f"{path.name}: {rel} ADR {ref_num}, but {adr_files[ref_num].name} header "
                        f"has no back-pointer to ADR {num}"
                    )

    if errors:
        print("ADR integrity check FAILED:", file=sys.stderr)
        for err in errors:
            print(f"  - {err}", file=sys.stderr)
        return 1

    print(f"ADR integrity check PASSED ({len(adr_files)} ADRs verified against INDEX.md).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
