#!/usr/bin/env python3
"""Read-only: distribution of QCF V2 natural line widths (em) over all non-centered ayah lines of the QUL V2 layout.
Usage: python3 -I line_width_stats.py --v2-words DB --v2-layout DB --font-zip 'QPC V2 Font.ttf.bz2'  (needs fontTools)"""
import argparse, io, re, sqlite3, statistics, zipfile
from fontTools.ttLib import TTFont
WS = re.compile(r"\s+")
def ro(p): return sqlite3.connect("file:%s?mode=ro&immutable=1" % p, uri=True)
ap = argparse.ArgumentParser(); ap.add_argument("--v2-words"); ap.add_argument("--v2-layout"); ap.add_argument("--font-zip")
a = ap.parse_args()
words = {r[0]: r[1] for r in ro(a.v2_words).execute("select id,text from words")}
z = zipfile.ZipFile(a.font_zip)
widths = []
for page in range(1, 605):
    f = TTFont(io.BytesIO(z.read("p%d.ttf" % page))); cm = f.getBestCmap(); hm = f["hmtx"]; upm = f["head"].unitsPerEm
    for ln, first, last, cen in ro(a.v2_layout).execute(
            "select line_number,first_word_id,last_word_id,is_centered from pages where page_number=? and line_type='ayah'", (page,)):
        if cen: continue
        g = WS.sub("", "".join(words[i] for i in range(int(first), int(last) + 1)))
        widths.append((page, ln, sum(hm[cm[ord(c)]][0] for c in g if ord(c) in cm) / upm))
v = [w[2] for w in widths]
m, s = statistics.mean(v), statistics.pstdev(v)
print("lines", len(v), "mean %.3f sd %.3f min %.3f max %.3f" % (m, s, min(v), max(v)))
qs = statistics.quantiles(v, n=100); print("p1 %.2f p5 %.2f p50 %.2f p95 %.2f p99 %.2f" % (qs[0], qs[4], qs[49], qs[94], qs[98]))
for t in (13.5, 14.5, 17.0):
    print("lines < %.1f: %d ; > %.1f: %d" % (t, sum(x < t for x in v), t, sum(x > t for x in v)))
