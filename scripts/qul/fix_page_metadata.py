#!/usr/bin/env python3
"""Deterministic fix of page metadata from the page-word fixtures (source of truth; they agree with QUL V2).
Changes ONLY: page-metadata.json {pages[].firstAyahKey,lastAyahKey,surahNumbers,surahNames; ayahToPage; surahs[].firstPage,lastPage}
and page-ayahs.json (which page's list holds an ayah, and the ayah's pageNumber). juz/hizb/rub values are NOT touched
(page 600 rub stays as the app's header value by design).
Usage: python3 -I fix_page_metadata.py --check | --apply   (idempotent; --check exits 1 if changes are needed)"""
import argparse, collections, glob, json, os, sys
HERE = os.path.dirname(os.path.abspath(__file__)); REPO = os.path.dirname(os.path.dirname(HERE))
FIX = os.path.join(REPO, "packages", "quran-data", "mushaf1441", "fixtures")
META, AYAHS = os.path.join(FIX, "page-metadata.json"), os.path.join(FIX, "page-ayahs.json")

def vk(k): s, a = k.split(":"); return int(s), int(a)

def word_pages():
    """ayah (s,a) -> set of pages holding its words (word or end tokens)."""
    res = collections.defaultdict(set)
    for f in glob.glob(os.path.join(FIX, "page-words", "page-*.json")):
        d = json.load(open(f, encoding="utf-8"))
        for l in d["lines"]:
            for w in l["words"]:
                res[(w["surahNumber"], w["ayahNumber"])].add(d["pageNumber"])
    return res

def compute(meta, ayahs):
    wp = word_pages()
    multi = {k: v for k, v in wp.items() if len(v) > 1}
    if multi: sys.exit("ayah spans pages in word fixtures: %r" % list(multi.items())[:3])
    page_of = {k: next(iter(v)) for k, v in wp.items()}
    if set(page_of) != {vk(k) for k in meta["ayahToPage"]}: sys.exit("ayah set mismatch")
    # ---- page-metadata
    names = {s["surahNumber"]: s["name"] for s in meta["surahs"]}
    by_page = collections.defaultdict(list)
    for k, p in page_of.items(): by_page[p].append(k)
    new = json.loads(json.dumps(meta))
    for pg in new["pages"]:
        ks = sorted(by_page[pg["pageNumber"]])
        pg["firstAyahKey"] = "%d:%d" % ks[0]; pg["lastAyahKey"] = "%d:%d" % ks[-1]
        sn = sorted({s for s, _ in ks}); pg["surahNumbers"] = sn; pg["surahNames"] = [names[s] for s in sn]
    new["ayahToPage"] = {k: page_of[vk(k)] for k in meta["ayahToPage"]}
    sp = collections.defaultdict(list)
    for (s, a), p in page_of.items(): sp[s].append(p)
    for s in new["surahs"]:
        s["firstPage"] = min(sp[s["surahNumber"]]); s["lastPage"] = max(sp[s["surahNumber"]])
    # ---- page-ayahs: move ayah objects, keep order by global id
    objs = {}
    for pg in ayahs["pages"]:
        for o in pg["ayahs"]: objs[o["ayahKey"]] = o
    nay = json.loads(json.dumps(ayahs))
    pages = {pg["pageNumber"]: pg for pg in nay["pages"]}
    for pg in nay["pages"]: pg["ayahs"] = []
    for key, o in objs.items():
        o = dict(o); o["pageNumber"] = page_of[vk(key)]; pages[o["pageNumber"]]["ayahs"].append(o)
    for pg in nay["pages"]: pg["ayahs"].sort(key=lambda o: o["id"])
    return new, nay

def dump(path, obj):
    with open(path, "w", encoding="utf-8") as f: json.dump(obj, f, ensure_ascii=False, indent=2); f.write("\n")

def main():
    ap = argparse.ArgumentParser(); g = ap.add_mutually_exclusive_group(required=True)
    g.add_argument("--check", action="store_true"); g.add_argument("--apply", action="store_true"); a = ap.parse_args()
    meta = json.load(open(META, encoding="utf-8")); ayahs = json.load(open(AYAHS, encoding="utf-8"))
    nm, na = compute(meta, ayahs)
    moved = sum(1 for k in meta["ayahToPage"] if meta["ayahToPage"][k] != nm["ayahToPage"][k])
    fl = sum(1 for o, n in zip(meta["pages"], nm["pages"]) if o != n)
    sl = sum(1 for o, n in zip(meta["surahs"], nm["surahs"]) if o != n)
    print("ayahs moved: %d; page records changed: %d; surah records changed: %d" % (moved, fl, sl))
    changed = nm != meta or na != ayahs
    if a.check: sys.exit(1 if changed else 0)
    if changed: dump(META, nm); dump(AYAHS, na)
main()
