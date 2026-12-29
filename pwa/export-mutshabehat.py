#!/usr/bin/env python3
"""Export iOS mutshabehat.sqlite into static JSON for the Firebase PWA."""
import json
import os
import re
import sqlite3
import sys


def norm(name: str) -> str:
    s = re.sub(r"[\u064B-\u065F\u0670\u0640]", "", name or "")
    s = re.sub(r"[\u0671\u0623\u0625\u0622]", "\u0627", s)
    s = s.replace("\u0649", "\u064A").replace("\u0629", "\u0647")
    return re.sub(r"\s+", " ", s).strip()


def load_surah_map(repo_root: str) -> dict[str, int]:
    meta_path = os.path.join(repo_root, "packages/quran-data/mushaf1441/fixtures/page-metadata.json")
    with open(meta_path, "r", encoding="utf-8") as fh:
        data = json.load(fh)
    mapping: dict[str, int] = {}
    pages = data.get("pages", data) if isinstance(data, dict) else data
    if isinstance(pages, list):
        for p in pages:
            nums = p.get("surahNumbers", [])
            names = p.get("surahNames", [])
            for num, nm in zip(nums, names):
                mapping[norm(nm)] = int(num)
    if isinstance(data, dict) and isinstance(data.get("surahs"), list):
        for s in data["surahs"]:
            num = s.get("surahNumber") or s.get("number")
            nm = s.get("name") or s.get("nameAr")
            if num and nm:
                mapping[norm(nm)] = int(num)
    return mapping


def main() -> None:
    if len(sys.argv) < 3:
        raise SystemExit("Usage: export-mutshabehat.py <mutshabehat.sqlite> <out.json>")
    db_path, out_path = sys.argv[1], sys.argv[2]
    repo_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    surah_map = load_surah_map(repo_root)

    conn = sqlite3.connect(db_path)
    conn.row_factory = sqlite3.Row
    cur = conn.cursor()

    parts_by_verse: dict[str, list[dict[str, str]]] = {}
    for row in cur.execute("SELECT verse_id, type, text FROM parts ORDER BY sort_order ASC"):
        parts_by_verse.setdefault(row["verse_id"], []).append({
            "type": row["type"] or "text",
            "text": row["text"] or "",
        })

    verses_by_group: dict[str, list[dict]] = {}
    for row in cur.execute("SELECT id, group_id, surah, ayah, label FROM verses ORDER BY sort_order ASC"):
        surah_str = (row["surah"] or "").strip()
        s_num = surah_map.get(norm(surah_str))
        verses_by_group.setdefault(row["group_id"], []).append({
            "id": row["id"],
            "surah": surah_str,
            "surahNumber": s_num,
            "ayah": int(row["ayah"] or 0),
            "label": row["label"] or "",
            "parts": parts_by_verse.get(row["id"], []),
        })

    groups = []
    for row in cur.execute(
        "SELECT id, title, color, status, favorite, completed, note, unote FROM groups ORDER BY created_at DESC"
    ):
        groups.append({
            "id": row["id"],
            "title": row["title"] or "",
            "color": row["color"] or "",
            "status": row["status"] or "",
            "favorite": bool(row["favorite"]),
            "completed": bool(row["completed"]),
            "note": row["note"] or "",
            "unote": row["unote"] or "",
            "verses": verses_by_group.get(row["id"], []),
        })

    with open(out_path, "w", encoding="utf-8") as fh:
        json.dump({"groups": groups}, fh, ensure_ascii=False, separators=(",", ":"))
    print(f"Exported {len(groups)} mutshabehat groups to {out_path}")


if __name__ == "__main__":
    main()
