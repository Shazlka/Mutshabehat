#!/usr/bin/env python3
"""Read-only: list every Qiraat anchor in the three QUL-split ayahs and what aligning to QUL indexes would change.
App word k (the merged glyph-word) = QUL words k and k+1; app words > k = QUL words +1.
Usage: python3 -I qiraat_anchor_audit.py [--fixtures packages/qiraat-core/fixtures]"""
import argparse, glob, json, os
SPLIT = {(2, 181): 3, (8, 6): 4, (13, 37): 8}   # ayah -> app word index that is two words in QUL
def classify(ay, s, e):
    k = SPLIT[ay]
    if e < k: return "unchanged"
    if s > k: return "shift +1 (start and end)"
    if s == k == e: return "one app word -> two QUL words (%d,%d): needs a decision" % (k, k + 1)
    if s < k <= e: return "start unchanged, end +1 (span now covers the extra word)"
    return "start %d -> %d (starts on merged word), end +1" % (s, s) if s == k else "?"
def main():
    ap = argparse.ArgumentParser(); ap.add_argument("--fixtures", default="packages/qiraat-core/fixtures"); a = ap.parse_args()
    out = []
    for folder in ("pages", "rulings", "rules", "synthetic"):
        for f in sorted(glob.glob(os.path.join(a.fixtures, folder, "*.json"))):
            try: d = json.load(open(f, encoding="utf-8"))
            except Exception: continue
            for it in (d if isinstance(d, list) else [x for v in d.values() if isinstance(v, list) for x in v]):
                if not isinstance(it, dict) or "surah" not in it or "ayah" not in it: continue
                s0, a0 = it["surah"], it["ayah"]; e_a = it.get("endAyah", a0)
                st, en = it.get("startToken"), it.get("endToken")
                if st is None: continue
                for ay in SPLIT:
                    if ay[0] != s0 or not (a0 <= ay[1] <= e_a): continue
                    # restrict token range to this ayah
                    s = st if a0 == ay[1] else 1
                    e = en if e_a == ay[1] else 10**6
                    out.append((ay, os.path.relpath(f, a.fixtures), it.get("id"), a0, e_a, st, en, it.get("hafsText") or it.get("baseText"), classify(ay, s, e), it.get("category", "variant")))
    for r in sorted(out, key=lambda r: (r[0], r[5] if r[3] == r[0][1] else 0, r[1])): print(json.dumps(r, ensure_ascii=False))
    print("TOTAL", len(out))
main()
