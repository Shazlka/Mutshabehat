#!/usr/bin/env python3
"""Read-only: for the V2 line-diff words, show both sources' lines and QCF glyph widths per line.
Usage: python3 -I analyze_line_diffs.py --v2-words DB --v2-layout DB --fonts DIR(p<N>.ttf) --fixtures DIR
Requires fontTools. Width unit = font units / unitsPerEm (1.0 = one em)."""
import argparse, json, os, re, sqlite3
from fontTools.ttLib import TTFont

def ro(p): return sqlite3.connect("file:%s?mode=ro&immutable=1" % p, uri=True)
WS = re.compile(r"\s+")
CASES = {27: ["2:181:5"], 177: ["8:6:10"], 254: ["13:37:8", "13:37:9"], 400: ["29:33:11"], 443: ["36:52:10"]}

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--v2-words"); ap.add_argument("--v2-layout"); ap.add_argument("--fonts"); ap.add_argument("--fixtures")
    a = ap.parse_args()
    words = ro(a.v2_words).execute("select id,surah,ayah,word,text from words order by id").fetchall()
    byid = {r[0]: r for r in words}
    lay = ro(a.v2_layout)
    for page, keys in CASES.items():
        font = TTFont(os.path.join(a.fonts, "p%d.ttf" % page))
        cmap, hmtx, upm = font.getBestCmap(), font["hmtx"], font["head"].unitsPerEm
        def width(g):
            return sum(hmtx[cmap[ord(ch)]][0] for ch in WS.sub("", g) if ord(ch) in cmap) / upm
        qlines = {}
        for ln, lt, f, l in lay.execute("select line_number,line_type,first_word_id,last_word_id from pages where page_number=?", (page,)):
            if lt == "ayah": qlines[ln] = [byid[i] for i in range(int(f), int(l) + 1)]
        d = json.load(open(os.path.join(a.fixtures, "page-%03d.json" % page)))
        alines = {ln["lineNumber"]: ln["words"] for ln in d["lines"]}
        print("=== page", page, keys, "upm", upm)
        for ln in sorted(set(qlines) | set(alines)):
            qw = qlines.get(ln, []); aw = alines.get(ln, [])
            qk = ["%d:%d:%d" % r[1:4] for r in qw]; ak = ["%d:%d:%d" % (w["surahNumber"], w["ayahNumber"], w["wordIndexInAyah"]) for w in aw]
            qg = "".join(r[4] for r in qw); ag = "".join(WS.sub("", w["glyph"]) for w in aw)
            if qg != ag or any(k in qk or k in ak for k in keys):
                print("line", ln, "QUL w=%.3f n=%d [%s..%s]" % (width(qg), len(qw), qk[:1], qk[-1:]),
                      "| APP w=%.3f n=%d [%s..%s]" % (width(ag), len(aw), ak[:1], ak[-1:]), "SAME" if qg == ag else "DIFF")
        print("page line widths (QUL):", {ln: round(width("".join(r[4] for r in qlines[ln])), 2) for ln in sorted(qlines)})
        print("page line widths (APP):", {ln: round(width("".join(WS.sub('', w['glyph']) for w in alines[ln])), 2) for ln in sorted(alines)})
main()
