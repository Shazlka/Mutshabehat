#!/usr/bin/env python3
"""Read-only verifier: the app's core Quran word layer vs QUL (qul.tarteel.ai).

Compares, for all words (including ayah-end markers):
  * presence of each word key  S:A:W  (app wordIndexInAyah)  vs the QUL word list,
  * page membership and line number against the QUL V2 layout DB (reference) and,
    separately, against the QUL V4 tajweed layout,
  * split / merged words (one app word <-> several QUL words or the reverse),
    found by aligning each ayah's V2 glyph stream, which shifts later indexes.

Exit status 1 when any difference is not listed in allowlist.json.
Nothing is written to the inputs; SQLite files are opened read-only.
Run:  python3 -I scripts/qul/verify_core.py --v2-layout F --v2-words F|--bundle ZIP ...
See docs/reference/QUL.md.
"""
import argparse, collections, glob, hashlib, json, os, re, shutil, sqlite3, sys, tempfile, zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(os.path.dirname(HERE))
DEFAULT_FIXTURES = os.path.join(REPO, "packages", "quran-data", "mushaf1441", "fixtures", "page-words")
BUNDLE_MEMBERS = {  # member path inside the QUL bundle zip -> (inner db name)
    "v2_words": ("qul-bundle/quran-script/qpc-v2-glyph-word-by-word/qpc-v2.db.zip", "qpc-v2.db"),
    "v4_words": ("qul-bundle/quran-script/v4-glyphs-with-tajweed-word-by-word/qpc-v4.db.zip", "qpc-v4.db"),
    "v4_layout": ("qul-bundle/mushaf-layout/kfgqpc-v4-layout-1441h-print/qpc-v4-tajweed-15-lines.db.zip",
                  "qpc-v4-tajweed-15-lines.db"),
}
WS = re.compile(r"\s+")


def ro(path):
    return sqlite3.connect("file:%s?mode=ro&immutable=1" % path, uri=True)


def extract_from_bundle(bundle_zip, key, outdir):
    """Extract one inner .db into outdir under a fixed name (no archive-supplied paths)."""
    member, inner = BUNDLE_MEMBERS[key]
    with zipfile.ZipFile(bundle_zip) as outer:
        data = outer.read(member)
    tmp = os.path.join(outdir, key + ".zip")
    with open(tmp, "wb") as fh:
        fh.write(data)
    with zipfile.ZipFile(tmp) as inner_zip:
        names = [n for n in inner_zip.namelist() if n.endswith(inner) and "__MACOSX" not in n]
        if len(names) != 1:
            sys.exit("unexpected members in %s: %r" % (member, inner_zip.namelist()))
        dest = os.path.join(outdir, key + ".db")
        with open(dest, "wb") as fh:
            fh.write(inner_zip.read(names[0]))
    return dest


def load_words(path):
    rows = ro(path).execute("select id,surah,ayah,word,text from words order by id").fetchall()
    return rows  # (id, s, a, w, glyph)


def load_layout(path, words):
    """location (s,a,w) -> (page, line) for every word id covered by an 'ayah' line."""
    by_id = {r[0]: (r[1], r[2], r[3]) for r in words}
    out = {}
    for page, line, ltype, first, last in ro(path).execute(
            "select page_number,line_number,line_type,first_word_id,last_word_id from pages"):
        if ltype != "ayah" or first == "" or last == "":
            continue
        for i in range(int(first), int(last) + 1):
            out[by_id[i]] = (page, line)
    return out


def load_app(fixture_dir):
    toks = []
    files = sorted(glob.glob(os.path.join(fixture_dir, "page-*.json")))
    if len(files) != 604:
        sys.exit("expected 604 page-word fixtures in %s, found %d" % (fixture_dir, len(files)))
    for f in files:
        with open(f, encoding="utf-8") as fh:
            d = json.load(fh)
        for ln in d["lines"]:
            for w in ln["words"]:
                toks.append({"s": w["surahNumber"], "a": w["ayahNumber"], "w": w["wordIndexInAyah"],
                             "page": w["pageNumber"], "line": w["lineNumber"],
                             "glyph": WS.sub("", w["glyph"]), "kind": w["charTypeName"]})
    return toks


def key(s, a, w):
    return "%d:%d:%d" % (s, a, w)


def align_ayah(app_words, qul_words):
    """Greedy glyph-stream alignment. Returns (pairs, ok) where pairs = [(app_idx_list, qul_idx_list)].
    A normal word is ([i],[j]); a QUL split is ([i],[j,j+1,..]); a QUL merge is ([i,i+1],[j])."""
    pairs, i, j = [], 0, 0
    while i < len(app_words) and j < len(qul_words):
        ag, qg = app_words[i]["glyph"], qul_words[j][4]
        if ag == qg:
            pairs.append(([i], [j])); i += 1; j += 1
        elif ag.startswith(qg):            # app word spans several QUL words
            ai, qj, acc = [i], [j], qg
            while acc != ag:
                j += 1
                if j >= len(qul_words) or not ag.startswith(acc + qul_words[j][4]):
                    return pairs, False
                acc += qul_words[j][4]; qj.append(j)
            pairs.append((ai, qj)); i += 1; j += 1
        elif qg.startswith(ag):            # QUL word spans several app words
            ai, qj, acc = [i], [j], ag
            while acc != qg:
                i += 1
                if i >= len(app_words) or not qg.startswith(acc + app_words[i]["glyph"]):
                    return pairs, False
                acc += app_words[i]["glyph"]; ai.append(i)
            pairs.append((ai, qj)); i += 1; j += 1
        else:
            return pairs, False
    return pairs, i == len(app_words) and j == len(qul_words)


def analyse(app, qwords, layouts):
    """layouts: {name: {(s,a,w):(page,line)}}"""
    res = {"presence": {"only_app": [], "only_qul": []}, "unaligned_ayahs": [],
           "splits": [], "merges": [], "index_shift_ayahs": {}}
    q_by_ayah = collections.defaultdict(list)
    for r in qwords:
        q_by_ayah[(r[1], r[2])].append(r)
    a_by_ayah = collections.defaultdict(list)
    for t in app:
        a_by_ayah[(t["s"], t["a"])].append(t)
    app_keys = {key(t["s"], t["a"], t["w"]) for t in app}
    qul_keys = {key(r[1], r[2], r[3]) for r in qwords}
    res["presence"]["only_app"] = sorted(app_keys - qul_keys)
    res["presence"]["only_qul"] = sorted(qul_keys - app_keys)
    diffs = {n: {"page": [], "line": []} for n in layouts}
    mapping = {}
    for ay in sorted(set(q_by_ayah) | set(a_by_ayah)):
        aw = sorted(a_by_ayah.get(ay, []), key=lambda t: t["w"])
        qw = sorted(q_by_ayah.get(ay, []), key=lambda r: r[3])
        pairs, ok = align_ayah(aw, qw)
        if not ok:
            res["unaligned_ayahs"].append("%d:%d" % ay)
            continue
        if len(aw) != len(qw):
            res["index_shift_ayahs"]["%d:%d" % ay] = {"app_words": len(aw), "qul_words": len(qw)}
        for ai, qj in pairs:
            if len(qj) > 1:
                res["splits"].append({"ayah": "%d:%d" % ay, "app_word": aw[ai[0]]["w"],
                                      "qul_words": [qw[j][3] for j in qj]})
            if len(ai) > 1:
                res["merges"].append({"ayah": "%d:%d" % ay, "app_words": [aw[i]["w"] for i in ai],
                                      "qul_word": qw[qj[0]][3]})
            for i in ai:
                t = aw[i]
                loc = (qw[qj[0]][1], qw[qj[0]][2], qw[qj[0]][3])
                locs = [(qw[j][1], qw[j][2], qw[j][3]) for j in qj]
                for name, lay in layouts.items():
                    pls = [lay[l] for l in locs]
                    if (t["page"], t["line"]) in pls:
                        continue
                    ref = pls[0]
                    k = key(t["s"], t["a"], t["w"])
                    if t["page"] != ref[0]:
                        diffs[name]["page"].append({"word": k, "app": [t["page"], t["line"]],
                                                    "qul": list(ref), "qul_word": key(*loc)})
                    else:
                        diffs[name]["line"].append({"word": k, "app": [t["page"], t["line"]],
                                                    "qul": list(ref), "qul_word": key(*loc)})
    res["diffs"] = diffs
    # Plain key-for-key comparison (app S:A:W vs QUL S:A:W), no alignment. Words that only one side has are
    # skipped (they are reported under "presence"). After a split this compares different words, so the
    # glyph-aligned numbers above are the accurate ones; these are kept because they are the simple baseline.
    naive = {n: {"page": [], "line": []} for n in layouts}
    for t in app:
        k = (t["s"], t["a"], t["w"])
        for name, lay in layouts.items():
            if k not in lay:
                continue
            p, l = lay[k]
            if p != t["page"]:
                naive[name]["page"].append({"word": key(*k), "app": [t["page"], t["line"]], "qul": [p, l]})
            elif l != t["line"]:
                naive[name]["line"].append({"word": key(*k), "app": [t["page"], t["line"]], "qul": [p, l]})
    res["naive"] = naive
    return res


def fingerprint(items):
    return hashlib.sha256(json.dumps(items, sort_keys=True, ensure_ascii=False).encode()).hexdigest()


def check(res, allow):
    """Return list of human-readable failures (differences not in the allowlist)."""
    fails = []
    def sub(found, allowed, label):
        extra = sorted(set(found) - set(allowed)); gone = sorted(set(allowed) - set(found))
        if extra: fails.append("%s: not allowlisted: %s" % (label, extra[:20]))
        if gone: fails.append("%s: allowlisted but no longer differs (update allowlist): %s" % (label, gone[:20]))
    sub(res["presence"]["only_app"], allow["v2"]["presence_only_app"], "words only in app")
    sub(res["presence"]["only_qul"], allow["v2"]["presence_only_qul"], "words only in QUL")
    if res["unaligned_ayahs"]: fails.append("ayahs that could not be aligned: %s" % res["unaligned_ayahs"][:20])
    sub(["%s#%d" % (s["ayah"], s["app_word"]) for s in res["splits"]], allow["v2"]["qul_splits"], "QUL splits")
    sub(["%s#%s" % (s["ayah"], s["app_words"]) for s in res["merges"]], allow["v2"]["qul_merges"], "QUL merges")
    sub(list(res["index_shift_ayahs"]), allow["v2"]["index_shift_ayahs"], "ayahs with shifted indexes")
    sub([d["word"] for d in res["diffs"]["v2"]["page"]], allow["v2"]["page_diffs"], "V2 page diffs")
    sub([d["word"] for d in res["diffs"]["v2"]["line"]], allow["v2"]["line_diffs"], "V2 line diffs")
    sub([d["word"] for d in res["naive"]["v2"]["page"]], allow["v2"]["index_page_diffs"], "V2 index-based page diffs")
    sub([d["word"] for d in res["naive"]["v2"]["line"]], allow["v2"]["index_line_diffs"], "V2 index-based line diffs")
    if "v4" in res["diffs"]:
        for label, src, akey in (("aligned", res["diffs"]["v4"], "aligned"), ("index-based", res["naive"]["v4"], "index_based")):
            allw = src["page"] + src["line"]
            got = {"words": len(allw), "pages": len({d["app"][0] for d in allw}),
                   "page_diff_words": len(src["page"]), "line_diff_words": len(src["line"]),
                   "fingerprint": fingerprint(sorted((d["word"], d["app"], d["qul"]) for d in allw))}
            exp = allow["v4"][akey]
            if got != exp:
                fails.append("V4 layout differences (%s) changed: got %s, allowlisted %s" % (label, got, exp))
    return fails


def summary(res, app, qwords):
    v2 = res["diffs"]["v2"]
    lines = ["app tokens: %d (words+end markers)   QUL V2 words: %d" % (len(app), len(qwords)),
             "word keys only in app: %d %s" % (len(res["presence"]["only_app"]), res["presence"]["only_app"][:10]),
             "word keys only in QUL: %d %s" % (len(res["presence"]["only_qul"]), res["presence"]["only_qul"][:10]),
             "ayahs with different word counts: %s" % json.dumps(res["index_shift_ayahs"]),
             "QUL splits (one app word = several QUL words): %s" % json.dumps(res["splits"], ensure_ascii=False),
             "QUL merges: %s" % json.dumps(res["merges"]),
             "unaligned ayahs: %s" % res["unaligned_ayahs"],
             "V2 layout page diffs: %d words" % len(v2["page"]),
             "V2 layout line diffs: %d words: %s" % (len(v2["line"]), [(d["word"], d["app"], d["qul"]) for d in v2["line"]])]
    n2 = res["naive"]["v2"]
    lines.append("V2 index-based (S:A:W key to key): page diffs %d, line diffs %d: %s" % (
        len(n2["page"]), len(n2["line"]), [(d["word"], d["app"], d["qul"]) for d in n2["line"]]))
    for label, src in (("aligned", res["diffs"].get("v4")), ("index-based", res["naive"].get("v4"))):
        if src:
            allw = src["page"] + src["line"]
            lines.append("V4 layout (%s): %d words differ (%d page, %d line only) on %d pages" % (
                label, len(allw), len(src["page"]), len(src["line"]), len({d["app"][0] for d in allw})))
    return "\n".join(lines)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--bundle", help="qul-bundle zip (supplies V2 words, V4 words, V4 layout)")
    ap.add_argument("--v2-layout", required=True, help="QUL V2 layout DB (qpc-v2-15-lines.db), the reference")
    ap.add_argument("--v2-words", help="qpc-v2.db words DB (if no --bundle)")
    ap.add_argument("--v4-words", help="qpc-v4.db words DB (if no --bundle)")
    ap.add_argument("--v4-layout", help="qpc-v4-tajweed-15-lines.db (if no --bundle)")
    ap.add_argument("--fixtures", default=DEFAULT_FIXTURES, help="app page-words fixture dir")
    ap.add_argument("--allowlist", default=os.path.join(HERE, "allowlist.json"))
    ap.add_argument("--json-out", help="write the full machine-readable report here")
    a = ap.parse_args(argv)
    tmp = tempfile.mkdtemp(prefix="qulverify-")
    try:
        paths = {"v2_words": a.v2_words, "v4_words": a.v4_words, "v4_layout": a.v4_layout}
        if a.bundle:
            for k in paths:
                if not paths[k]:
                    paths[k] = extract_from_bundle(a.bundle, k, tmp)
        if not paths["v2_words"]:
            sys.exit("need --bundle or --v2-words")
        qw = load_words(paths["v2_words"])
        layouts = {"v2": load_layout(a.v2_layout, qw)}
        if paths["v4_layout"]:
            w4 = load_words(paths["v4_words"]) if paths["v4_words"] else qw
            if [(r[0], r[1], r[2], r[3]) for r in w4] != [(r[0], r[1], r[2], r[3]) for r in qw]:
                sys.exit("V4 words ids/locations differ from V2 words; cannot share the alignment")
            layouts["v4"] = load_layout(paths["v4_layout"], w4)
        app = load_app(a.fixtures)
        res = analyse(app, qw, layouts)
        with open(a.allowlist, encoding="utf-8") as fh:
            allow = json.load(fh)
        print(summary(res, app, qw))
        if a.json_out:
            with open(a.json_out, "w", encoding="utf-8") as fh:
                json.dump(res, fh, ensure_ascii=False, indent=1)
        fails = check(res, allow)
        if fails:
            print("\nFAIL: differences not in allowlist.json:")
            for f in fails: print(" -", f)
            return 1
        print("\nOK: every difference is in allowlist.json")
        return 0
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
