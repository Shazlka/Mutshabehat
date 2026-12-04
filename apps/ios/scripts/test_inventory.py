import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

import inventory


SWIFT = r'''
import SwiftUI

enum Shared {
    public static let storageKey = "cross"
}

struct Sample: AppShortcutsProvider {
    static let localKey = "local"
    private static let typedKey: String = "typed"
    @AppStorage("reader.\(profile)") private var enabled = true // @AppStorage("ignored")
    @AppStorage(Self.localKey) private var local = false
    @AppStorage(Shared.storageKey) private var cross = 2
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: ReadIntent(), phrases: ["Open Qiraat", "Read in \(.applicationName)"])
    }

    func inspect() {
        let defaults = UserDefaults.standard
        defaults.set(4, forKey: "page")
        _ = defaults.bool(forKey: "enabled")
        defaults.set(1, forKey: Self.typedKey)
        _ = defaults.string(forKey: missingKey)
        var dictionary = ["not-a-default": 1]
        dictionary.removeValue(forKey: "not-a-default")
        dictionary.updateValue(2, forKey: "also-not-a-default")
        _ = ProcessInfo.processInfo.environment["API_MODE"]
        _ = ProcessInfo.processInfo.arguments.contains("-snapshot")
        let unrelated = "-also-captured"
        NotificationCenter.default.post(name: Notification.Name("readerChanged"), object: nil)
        Text("x").accessibilityIdentifier("reader.\(profile)")
        // defaults.set(true, forKey: "ignored")
    }
}
#if DEBUG
#else
#endif
'''


class InventoryTests(unittest.TestCase):
    def make_tree(self, root):
        ios = Path(root)
        (ios / "Sources" / "Feature").mkdir(parents=True)
        (ios / "MushafCore" / "Sources").mkdir(parents=True)
        (ios / "ReviewEditor" / "Sources").mkdir(parents=True)
        (ios / "UITests").mkdir()
        (ios / "Sources" / "Feature" / "Sample.swift").write_text(SWIFT, encoding="utf-8")
        (ios / "MushafCore" / "Sources" / "Other.swift").write_text(
            '#if DEBUG\n#endif\nlet value = UserDefaults.standard.string(forKey: "name")\n'
            'let found = arguments.firstIndex(of: "-from-alias")\n',
            encoding="utf-8",
        )
        (ios / "UITests" / "ReaderTests.swift").write_text(
            'app.launchArguments =\n[\n    "-ui-testing",\n    "-reset"\n]\n', encoding="utf-8"
        )
        catalog = {
            "sourceLanguage": "en",
            "strings": {
                "fresh": {
                    "localizations": {
                        "ar": {"stringUnit": {"state": "translated", "value": "جديد"}},
                        "fr": {"stringUnit": {"state": "new", "value": "Présent"}},
                    }
                },
                "old": {
                    "extractionState": "stale",
                    "localizations": {"ar": {"stringUnit": {"state": "new", "value": ""}}},
                },
            },
        }
        (ios / "Sources" / "Localizable.xcstrings").write_text(json.dumps(catalog), encoding="utf-8")
        return ios

    def test_exact_inventory(self):
        with tempfile.TemporaryDirectory() as directory:
            root = self.make_tree(directory)
            actual = inventory.inventory(root)
            expected_lists = {
                "keyConstants": [
                    'Sample.localKey = "local"',
                    'Sample.typedKey = "typed"',
                    'Shared.storageKey = "cross"',
                ],
                "userDefaultsKeys": [
                    "?missingKey", "cross = 2", "enabled", "local = false", "name", "page",
                    "reader.\\(profile) = true", "typed",
                ],
                "launchArguments": ["-also-captured", "-from-alias", "-snapshot"],
                "uiTestLaunchArguments": ["-reset", "-ui-testing"],
                "environmentKeys": ["API_MODE"],
                "debugConditionalLines": [
                    "Other.swift#1: #if DEBUG",
                    "Other.swift#2: #endif",
                    "Sample.swift#1: #if DEBUG",
                    "Sample.swift#2: #else",
                    "Sample.swift#3: #endif",
                ],
                "accessibilityIdentifiers": ["reader.\\(profile)"],
                "notificationNames": ["readerChanged"],
                "appShortcutPhrases": ["Open Qiraat", "Read in \\(.applicationName)"],
            }
            locations = {
                section: {item: ["Other.swift" if item in {
                    "name", "-from-alias", "Other.swift#1: #if DEBUG", "Other.swift#2: #endif"
                } else "ReaderTests.swift" if section == "uiTestLaunchArguments" else "Sample.swift"]
                          for item in values}
                for section, values in expected_lists.items()
            }
            expected = dict(expected_lists)
            expected["xcstrings"] = {"Localizable.xcstrings": {
                    "keyCount": 2,
                    "staleKeyCount": 1,
                    "translatedUnitCountByLanguage": {"ar": 1, "fr": 1},
                }}
            expected["counts"] = {section: len(values) for section, values in expected_lists.items()}
            expected["counts"]["xcstrings"] = 1
            expected["locations"] = locations
            self.assertEqual(actual, expected)

    def test_key_resolution_and_dictionary_exclusions(self):
        with tempfile.TemporaryDirectory() as directory:
            actual = inventory.inventory(self.make_tree(directory))
            self.assertIn("local = false", actual["userDefaultsKeys"])
            self.assertIn("typed", actual["userDefaultsKeys"])
            self.assertIn("cross = 2", actual["userDefaultsKeys"])
            self.assertIn("?missingKey", actual["userDefaultsKeys"])
            self.assertNotIn("not-a-default", actual["userDefaultsKeys"])
            self.assertNotIn("also-not-a-default", actual["userDefaultsKeys"])

    def test_moving_swift_file_does_not_change_output(self):
        with tempfile.TemporaryDirectory() as directory:
            root = self.make_tree(directory)
            before = inventory.inventory(root)
            destination = root / "Modules" / "Sources" / "Moved"
            destination.mkdir(parents=True)
            os.rename(root / "Sources" / "Feature" / "Sample.swift", destination / "Sample.swift")
            self.assertEqual(inventory.inventory(root), before)

    def test_diff_exit_codes(self):
        with tempfile.TemporaryDirectory() as directory:
            old = Path(directory) / "old.json"
            same = Path(directory) / "same.json"
            changed = Path(directory) / "changed.json"
            old.write_text('{"items": ["a"]}', encoding="utf-8")
            same.write_text('{"items": ["a"]}', encoding="utf-8")
            changed.write_text('{"items": ["a", "b"]}', encoding="utf-8")
            command = [sys.executable, str(Path(inventory.__file__)), "--diff", str(old)]
            self.assertEqual(subprocess.run(command + [str(same)], check=False).returncode, 0)
            result = subprocess.run(command + [str(changed)], check=False, capture_output=True, text=True)
            self.assertEqual(result.returncode, 1)
            self.assertIn("  + b", result.stdout)


if __name__ == "__main__":
    unittest.main()
