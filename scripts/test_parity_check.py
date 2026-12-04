import tempfile
import unittest
from pathlib import Path

import parity_check


INVENTORY = """\
| ID | Feature | UI trigger | Source |
|---|---|---|---|
| APP-001 | App entry | launch | App.swift |
| RDR-001A | Suffixed reader row | reader | Reader.swift |
"""

CHECKLIST_HEADER = """\
| ID | Feature | iOS state | Android state | Status | Last verified | Evidence | Note |
|---|---|---|---|---|---|---|---|
"""


class ParityCheckTests(unittest.TestCase):
    def write(self, root: Path, name: str, text: str) -> Path:
        path = root / name
        path.write_text(text, encoding="utf-8")
        return path

    def test_missing_inventory_id_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            inventory = parity_check.parse_inventory(
                self.write(root, "inventory.md", INVENTORY)
            )
            checklist = parity_check.parse_checklist(
                self.write(
                    root,
                    "checklist.md",
                    CHECKLIST_HEADER
                    + "| APP-001 | App entry | launch | | VERIFY | | | |\n",
                )
            )

            errors = parity_check.validate(inventory, checklist, release=False)

            self.assertTrue(any("missing inventory ID RDR-001A" in error for error in errors))

    def test_unknown_duplicate_and_invalid_status_fail(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            inventory = parity_check.parse_inventory(
                self.write(root, "inventory.md", INVENTORY)
            )
            checklist = parity_check.parse_checklist(
                self.write(
                    root,
                    "checklist.md",
                    CHECKLIST_HEADER
                    + "| APP-001 | App entry | launch | | MAYBE | | | |\n"
                    + "| APP-001 | App entry | launch | | VERIFY | | | |\n"
                    + "| RDR-001A | Suffixed reader row | reader | | VERIFY | | | |\n"
                    + "| EXTRA-001 | Unknown | | | VERIFY | | | |\n",
                )
            )

            errors = parity_check.validate(inventory, checklist, release=False)

            self.assertTrue(any("duplicate checklist ID APP-001" in error for error in errors))
            self.assertTrue(any("unknown checklist ID EXTRA-001" in error for error in errors))
            self.assertTrue(any("invalid status MAYBE" in error for error in errors))

    def test_status_fields_and_release_gate(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            inventory = parity_check.parse_inventory(
                self.write(root, "inventory.md", INVENTORY)
            )
            checklist = parity_check.parse_checklist(
                self.write(
                    root,
                    "checklist.md",
                    CHECKLIST_HEADER
                    + "| APP-001 | App entry | launch | present | SAME | 2026-12-04 | | |\n"
                    + "| RDR-001A | Suffixed reader row | reader | absent | DIFF | | | |\n",
                )
            )

            errors = parity_check.validate(inventory, checklist, release=False)
            release_errors = parity_check.validate(inventory, checklist, release=True)

            self.assertTrue(any("SAME requires evidence" in error for error in errors))
            self.assertTrue(any("DIFF requires a note" in error for error in errors))
            self.assertTrue(any("release-blocking status DIFF" in error for error in release_errors))

    def test_generate_appends_without_overwriting_existing_rows(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            inventory = parity_check.parse_inventory(
                self.write(root, "inventory.md", INVENTORY)
            )
            checklist_path = self.write(
                root,
                "checklist.md",
                "# Existing header\n\n"
                + CHECKLIST_HEADER
                + "| APP-001 | Custom feature | custom iOS | custom Android | SAME | 2026-12-04 | proof.png | checked |\n",
            )

            parity_check.generate(checklist_path, inventory)
            first = checklist_path.read_text(encoding="utf-8")
            parity_check.generate(checklist_path, inventory)
            second = checklist_path.read_text(encoding="utf-8")

            self.assertIn("| APP-001 | Custom feature | custom iOS | custom Android | SAME |", first)
            self.assertIn("| RDR-001A | Suffixed reader row | reader |  | VERIFY |", first)
            self.assertEqual(first, second)


if __name__ == "__main__":
    unittest.main()
