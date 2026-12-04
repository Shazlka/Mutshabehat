#!/usr/bin/env python3
"""Snapshot path-independent Swift contract strings before source refactors.

Usage: python3 scripts/inventory.py [--out FILE] [--root apps/ios-dir]
       python3 scripts/inventory.py --diff OLD.json NEW.json
"""

import argparse, collections, json, re, sys
from pathlib import Path

LIST_SECTIONS = (
    "keyConstants", "userDefaultsKeys", "launchArguments", "uiTestLaunchArguments",
    "environmentKeys", "debugConditionalLines", "accessibilityIdentifiers",
    "notificationNames", "appShortcutPhrases",
)
STRING = r'"((?:\\.|[^"\\])*)"'
TYPE = re.compile(r"\b(?:struct|enum|class|extension|actor)\s+([A-Za-z_]\w*(?:\.[A-Za-z_]\w*)*)")
KEY_CONSTANT = re.compile(r"\bstatic\s+(?:(?:nonisolated|public|private|fileprivate|internal|package)\s+)*"
                          r"let\s+([A-Za-z_]\w*)\s*(?::\s*String\s*)?=\s*" + STRING)

def without_line_comment(line):
    """Remove a // comment while leaving // inside ordinary Swift strings."""
    quoted = escaped = False
    for index, char in enumerate(line):
        if quoted:
            if escaped: escaped = False
            elif char == "\\": escaped = True
            elif char == '"': quoted = False
        elif char == '"':
            quoted = True
        elif char == "/" and index + 1 < len(line) and line[index + 1] == "/":
            return line[:index]
    return line

def literals(text):
    return [match.group(1) for match in re.finditer(STRING, text)]

def add(found, section, item, basename):
    found[section][item].add(basename)

def type_contexts(lines):
    """Track the enclosing type by declaration indentation and closing braces."""
    stack = []
    result = []
    for line in lines:
        indent = len(line) - len(line.lstrip())
        stripped = line.strip()
        if stripped and not stripped.startswith("}"):
            while stack and stack[-1][0] >= indent:
                stack.pop()
        result.append(stack[-1][1] if stack else "")
        match = TYPE.search(line)
        if match: stack.append((indent, match.group(1)))
        if stripped.startswith("}"):
            while stack and stack[-1][0] >= indent:
                stack.pop()
    return result

def resolve_key(expression, enclosing_type, constants):
    expression = expression.strip()
    literal = re.fullmatch(STRING, expression)
    if literal: return literal.group(1)
    if re.fullmatch(r"[A-Za-z_]\w*", expression):
        qualified = f"{enclosing_type}.{expression}" if enclosing_type else expression
    elif expression.startswith("Self."):
        qualified = f"{enclosing_type}.{expression[5:]}" if enclosing_type else expression[5:]
    else:
        qualified = expression
    values = constants.get(qualified, set())
    return next(iter(values)) if len(values) == 1 else "?" + expression

def matching_bracket(text, start, opening="[", closing="]"):
    depth = 0
    quoted = escaped = False
    for index in range(start, len(text)):
        char = text[index]
        if quoted:
            if escaped: escaped = False
            elif char == "\\": escaped = True
            elif char == '"': quoted = False
            continue
        if char == '"': quoted = True
        elif char == opening: depth += 1
        elif char == closing:
            depth -= 1
            if depth == 0: return index
    return -1

def scan_shortcut_phrases(text):
    if "AppShortcutsProvider" not in text or "appShortcuts" not in text: return []
    result = []
    for provider in re.finditer(r"\b(?:static\s+)?var\s+appShortcuts\b", text):
        body_start = text.find("{", provider.end())
        body_end = matching_bracket(text, body_start, "{", "}") if body_start >= 0 else -1
        body = text[body_start:body_end] if body_end >= 0 else ""
        for match in re.finditer(r"\bphrases\s*:\s*\[", body):
            end = matching_bracket(body, match.end() - 1)
            if end >= 0: result.extend(literals(body[match.end():end]))
    return result

def swift_files(root):
    roots = (root / "Sources", root / "Modules" / "Sources",
             root / "MushafCore" / "Sources", root / "ReviewEditor" / "Sources")
    return sorted(path for base in roots if base.is_dir() for path in base.rglob("*.swift"))

def scan_swift(root):
    found = {section: collections.defaultdict(set) for section in LIST_SECTIONS}
    directive_counts = collections.Counter()
    files = []
    constants = collections.defaultdict(set)
    for path in swift_files(root):
        lines = [without_line_comment(line) for line in path.read_text(encoding="utf-8").splitlines()]
        contexts = type_contexts(lines)
        files.append((path, lines, contexts))
        for line, enclosing in zip(lines, contexts):
            match = KEY_CONSTANT.search(line)
            if match and "key" in match.group(1).lower():
                qualified = f"{enclosing + '.' if enclosing else ''}{match.group(1)}"
                constants[qualified].add(match.group(2))
                add(found, "keyConstants", f'{qualified} = "{match.group(2)}"', path.name)
    argument = STRING + r"|[A-Za-z_]\w*\([^)]*\)|[A-Za-z_]\w*(?:\.[A-Za-z_]\w*)*"
    app_storage = re.compile(r"@AppStorage\s*\(\s*(" + argument + r")\s*\)")
    key_calls = re.compile(
        r"\.(?:set|bool|integer|string|stringArray|object|double|array|dictionary|data|url|value|removeObject)"
        r"\s*\([^\n]*?\bforKey\s*:\s*(" + argument + r")"
    )
    environment = re.compile(r"ProcessInfo\.processInfo\.environment\s*\[\s*" + STRING + r"\s*\]")
    accessibility = re.compile(r"\.accessibilityIdentifier\s*\(\s*" + STRING + r"\s*\)")
    notification = re.compile(r"Notification\.Name\s*\(\s*" + STRING + r"\s*\)")
    for path, clean_lines, contexts in files:
        basename = path.name
        text = "\n".join(clean_lines)
        for line, enclosing in zip(clean_lines, contexts):
            stripped = line.strip()
            if stripped.startswith(("#if", "#elseif", "#else", "#endif")):
                directive_counts[basename] += 1
                item = f"{path.name}#{directive_counts[basename]}: {stripped}"
                add(found, "debugConditionalLines", item, basename)
            for match in app_storage.finditer(line):
                item = resolve_key(match.group(1), enclosing, constants)
                equals = line.find("=", match.end())
                if equals >= 0:
                    item += " = " + line[equals + 1:].strip()
                add(found, "userDefaultsKeys", item, basename)
            for match in key_calls.finditer(line):
                add(found, "userDefaultsKeys", resolve_key(match.group(1), enclosing, constants), basename)
        for match in environment.finditer(text):
            add(found, "environmentKeys", match.group(1), basename)
        for match in accessibility.finditer(text):
            add(found, "accessibilityIdentifiers", match.group(1), basename)
        for match in notification.finditer(text):
            add(found, "notificationNames", match.group(1), basename)
        if "ProcessInfo.processInfo.arguments" in text:
            for value in literals(text):
                if value.startswith("-"):
                    add(found, "launchArguments", value, basename)
        else:
            checks = re.finditer(r"\barguments\.(?:contains\s*\(|firstIndex\s*\(\s*of\s*:)[^\n]*", text)
            for check in checks:
                for value in literals(check.group(0)):
                    if value.startswith("-"):
                        add(found, "launchArguments", value, basename)
        for phrase in scan_shortcut_phrases(text):
            add(found, "appShortcutPhrases", phrase, basename)
    ui_root = root / "UITests"
    if ui_root.is_dir():
        for path in sorted(ui_root.rglob("*.swift")):
            lines = [without_line_comment(line) for line in path.read_text(encoding="utf-8").splitlines()]
            ui_text = "\n".join(lines)
            for match in re.finditer(r"\blaunchArguments\b", ui_text):
                line_end = ui_text.find("\n", match.end())
                line_end = len(ui_text) if line_end < 0 else line_end
                line = ui_text[match.end():line_end]
                block = line
                array = re.match(r"\s*(?:\+?=)\s*\[", ui_text[match.end():])
                if array:
                    bracket = match.end() + array.end() - 1
                    end = matching_bracket(ui_text, bracket)
                    block = ui_text[bracket:end + 1] if end >= 0 else line
                for value in literals(block):
                    if value.startswith("-"):
                        add(found, "uiTestLaunchArguments", value, path.name)
    return found

def scan_xcstrings(root):
    result = {}
    for name in ("Localizable.xcstrings", "AppShortcuts.xcstrings", "InfoPlist.xcstrings"):
        path = root / "Sources" / name
        if not path.is_file(): continue
        strings = json.loads(path.read_text(encoding="utf-8")).get("strings", {})
        languages = collections.Counter()
        stale = 0
        for entry in strings.values():
            stale += entry.get("extractionState") == "stale"
            for language, localization in entry.get("localizations", {}).items():
                unit = localization.get("stringUnit", {})
                if unit.get("state") == "translated" or unit.get("value") not in (None, ""):
                    languages[language] += 1
        result[name] = {"keyCount": len(strings), "staleKeyCount": stale,
                        "translatedUnitCountByLanguage": dict(sorted(languages.items()))}
    return result

def inventory(root):
    root = Path(root).resolve()
    found = scan_swift(root)
    document = {section: sorted(found[section]) for section in LIST_SECTIONS}
    document["xcstrings"] = scan_xcstrings(root)
    document["counts"] = {section: len(document[section]) for section in LIST_SECTIONS}
    document["counts"]["xcstrings"] = len(document["xcstrings"])
    document["locations"] = {
        section: {item: sorted(found[section][item]) for item in sorted(found[section])}
        for section in LIST_SECTIONS
    }
    return document

def flattened(value, prefix=""):
    if isinstance(value, dict):
        return {f"{prefix}{key}={item}" for key, child in value.items() for item in flattened(child, "")}
    if isinstance(value, list):
        return {f"{prefix}{item}" for item in value}
    return {f"{prefix}{value}"}

def diff(old_path, new_path):
    old = json.loads(Path(old_path).read_text(encoding="utf-8"))
    new = json.loads(Path(new_path).read_text(encoding="utf-8"))
    different = False
    for section in sorted(set(old) | set(new)):
        removed = sorted(flattened(old.get(section, {})) - flattened(new.get(section, {})))
        added = sorted(flattened(new.get(section, {})) - flattened(old.get(section, {})))
        if removed or added:
            different = True
            print(f"{section}:")
            for item in removed: print(f"  - {item}")
            for item in added: print(f"  + {item}")
    return int(different)

def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", default=Path(__file__).resolve().parent.parent)
    parser.add_argument("--out")
    parser.add_argument("--diff", nargs=2, metavar=("OLD.json", "NEW.json"))
    args = parser.parse_args(argv)
    if args.diff: return diff(*args.diff)
    rendered = json.dumps(inventory(args.root), indent=2, sort_keys=True, ensure_ascii=False) + "\n"
    if args.out: Path(args.out).write_text(rendered, encoding="utf-8")
    else: sys.stdout.write(rendered)
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
