#!/usr/bin/env python3
"""Validate the iOS/Android feature-parity checklist."""

import argparse
import re
import sys
from collections import Counter
from dataclasses import dataclass
from datetime import date
from pathlib import Path
from typing import Dict, List, Sequence


ROOT = Path(__file__).resolve().parents[1]
INVENTORY_PATH = ROOT / "apps/ios/docs/modularization/FEATURE_INVENTORY.md"
CHECKLIST_PATH = ROOT / "docs/parity/PARITY_CHECKLIST.md"
VALID_STATUSES = {"VERIFY", "SAME", "DIFF", "OPEN", "N/A"}
ID_RE = re.compile(r"^[A-Z][A-Z0-9]*-[A-Z0-9][A-Z0-9.-]*$")


@dataclass(frozen=True)
class InventoryRow:
    feature_id: str
    feature: str
    ios_state: str

    @property
    def area(self) -> str:
        return self.feature_id.split("-", 1)[0]


@dataclass(frozen=True)
class ChecklistRow:
    feature_id: str
    feature: str
    ios_state: str
    android_state: str
    status: str
    last_verified: str
    evidence: str
    note: str

    @property
    def area(self) -> str:
        return self.feature_id.split("-", 1)[0]


def split_markdown_row(line: str) -> List[str]:
    if not line.lstrip().startswith("|"):
        return []
    cells: List[str] = []
    cell: List[str] = []
    escaped = False
    for character in line.strip()[1:]:
        if escaped:
            cell.append(character)
            escaped = False
        elif character == "\\":
            escaped = True
        elif character == "|":
            cells.append("".join(cell).strip())
            cell = []
        else:
            cell.append(character)
    if escaped:
        cell.append("\\")
    if cell or not line.rstrip().endswith("|"):
        cells.append("".join(cell).strip())
    return cells


def _table_rows(path: Path) -> List[Dict[str, str]]:
    rows: List[Dict[str, str]] = []
    headers: List[str] = []
    for line in path.read_text(encoding="utf-8").splitlines():
        cells = split_markdown_row(line)
        if len(cells) >= 2 and cells[0] == "ID" and cells[1] == "Feature":
            headers = cells
            continue
        if not cells or not ID_RE.fullmatch(cells[0]):
            continue
        if not headers:
            raise ValueError(f"{path}: feature row {cells[0]} has no table header")
        padded = cells + [""] * (len(headers) - len(cells))
        rows.append(dict(zip(headers, padded)))
    return rows


def _ios_state(row: Dict[str, str]) -> str:
    for heading in (
        "UI trigger",
        "Trigger",
        "Where",
        "Persisted state",
        "Persisted/API",
        "State",
        "Source",
        "Owner (file/type)",
    ):
        value = row.get(heading, "").strip()
        if value and value.lower() not in {"none", "n/a"}:
            return value
    return "Implemented on iOS"


def parse_inventory(path: Path) -> List[InventoryRow]:
    return [
        InventoryRow(row["ID"], row["Feature"], _ios_state(row))
        for row in _table_rows(path)
    ]


def parse_checklist(path: Path) -> List[ChecklistRow]:
    if not path.exists():
        return []
    rows = []
    for row in _table_rows(path):
        rows.append(
            ChecklistRow(
                row["ID"],
                row.get("Feature", ""),
                row.get("iOS state", ""),
                row.get("Android state", ""),
                row.get("Status", ""),
                row.get("Last verified", ""),
                row.get("Evidence", ""),
                row.get("Note", ""),
            )
        )
    return rows


def validate(
    inventory: Sequence[InventoryRow],
    checklist: Sequence[ChecklistRow],
    release: bool,
) -> List[str]:
    errors: List[str] = []
    inventory_ids = {row.feature_id for row in inventory}
    checklist_counts = Counter(row.feature_id for row in checklist)

    for feature_id, count in sorted(checklist_counts.items()):
        if count > 1:
            errors.append(f"duplicate checklist ID {feature_id} ({count} rows)")
        if feature_id not in inventory_ids:
            errors.append(f"unknown checklist ID {feature_id}")
    for feature_id in sorted(inventory_ids - set(checklist_counts)):
        errors.append(f"missing inventory ID {feature_id} from checklist")

    for row in checklist:
        label = row.feature_id
        if row.status not in VALID_STATUSES:
            errors.append(f"{label}: invalid status {row.status or '(empty)'}")
            continue
        if row.status == "SAME":
            try:
                if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", row.last_verified):
                    raise ValueError
                date.fromisoformat(row.last_verified)
            except ValueError:
                errors.append(f"{label}: SAME requires a last-verified date (YYYY-MM-DD)")
            if not row.evidence:
                errors.append(f"{label}: SAME requires evidence")
        if row.status in {"DIFF", "N/A"} and not row.note:
            errors.append(f"{label}: {row.status} requires a note")
        if release and row.status in {"DIFF", "OPEN", "VERIFY"}:
            errors.append(f"{label}: release-blocking status {row.status}")
    return errors


def _escape_cell(value: str) -> str:
    return value.replace("\n", " ").replace("|", "\\|").strip()


def _generated_row(row: InventoryRow) -> str:
    values = [
        row.feature_id,
        row.feature,
        row.ios_state,
        "",
        "VERIFY",
        "",
        "",
        "",
    ]
    return "| " + " | ".join(_escape_cell(value) for value in values) + " |\n"


def generate(path: Path, inventory: Sequence[InventoryRow]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    if not path.exists():
        path.write_text(
            "# iOS / Android parity checklist\n\n"
            "SAME means identical layout, colours, text, spacing within 2 dp, and "
            "identical tap/swipe result.\n\n"
            "| ID | Feature | iOS state | Android state | Status | Last verified | Evidence | Note |\n"
            "|---|---|---|---|---|---|---|---|\n",
            encoding="utf-8",
        )
    existing = parse_checklist(path)
    existing_ids = {row.feature_id for row in existing}
    missing = [row for row in inventory if row.feature_id not in existing_ids]
    if not missing:
        return
    with path.open("a", encoding="utf-8") as checklist:
        for row in missing:
            checklist.write(_generated_row(row))


def print_counts(inventory: Sequence[InventoryRow], checklist: Sequence[ChecklistRow]) -> None:
    status_counts = Counter(row.status or "(empty)" for row in checklist)
    area_counts = Counter(row.area for row in checklist)
    print("Status counts:")
    for status in sorted(status_counts):
        print(f"  {status}: {status_counts[status]}")
    print("Area counts:")
    for area in sorted(area_counts):
        print(f"  {area}: {area_counts[area]}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--generate", action="store_true", help="append missing inventory rows")
    parser.add_argument("--release", action="store_true", help="enforce release-ready statuses")
    args = parser.parse_args()

    try:
        inventory = parse_inventory(INVENTORY_PATH)
        if args.generate:
            generate(CHECKLIST_PATH, inventory)
        checklist = parse_checklist(CHECKLIST_PATH)
        errors = validate(inventory, checklist, release=args.release)
    except (OSError, ValueError, KeyError) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        return 1

    print_counts(inventory, checklist)
    if errors:
        for error in errors:
            print(f"ERROR: {error}", file=sys.stderr)
        return 1
    print(f"Parity checklist valid: {len(checklist)} rows")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
