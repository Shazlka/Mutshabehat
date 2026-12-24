#!/usr/bin/env python3
"""Build the compact Quran text bundled into the Apple Watch app (Quran only, no Qiraat).

Source: packages/quran-data/mushaf1441/fixtures/page-words (the same fixtures the iPhone app's
mushaf.sqlite is built from), field textQpcHafs (the KFGQPC Hafs font text), end-of-ayah markers
dropped (the watch draws its own number). Output: the app bundle (generated at build time, not committed)
  {"surahs":[{"n":1,"name":"الفاتحة","page":1,"ayahs":["...",...]}]}
Usage: python3 apps/ios/scripts/build_watch_quran.py <repo_root> <output.json>
"""
import json
import os
import sys

PAGES = 604


def build(repo_root):
    fx = os.path.join(repo_root, "packages/quran-data/mushaf1441/fixtures")
    names = dict(json.load(open(os.path.join(repo_root, "public/quran/surah-names.json"))))
    ayahs = {}   # (surah, ayah) -> list of words
    first_page = {}
    for page in range(1, PAGES + 1):
        data = json.load(open(os.path.join(fx, "page-words", "page-%03d.json" % page)))
        for line in data["lines"]:
            for w in line["words"]:
                if w.get("charTypeName") != "word":
                    continue
                key = (w["surahNumber"], w["ayahNumber"])
                ayahs.setdefault(key, []).append((w["wordIndexInAyah"], w["textQpcHafs"]))
                first_page.setdefault(w["surahNumber"], page)
    surahs = []
    for n in range(1, 115):
        keys = sorted(k for k in ayahs if k[0] == n)
        if [k[1] for k in keys] != list(range(1, len(keys) + 1)):
            raise SystemExit("surah %d has gaps in ayah numbers" % n)
        texts = [" ".join(t for _, t in sorted(set(ayahs[k]))) for k in keys]
        surahs.append({"n": n, "name": names[str(n)], "page": first_page[n], "ayahs": texts})
    return {"surahs": surahs}


if __name__ == "__main__":
    out = build(sys.argv[1])
    os.makedirs(os.path.dirname(os.path.abspath(sys.argv[2])), exist_ok=True)
    with open(sys.argv[2], "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    print("surahs=%d ayahs=%d" % (len(out["surahs"]), sum(len(s["ayahs"]) for s in out["surahs"])))
