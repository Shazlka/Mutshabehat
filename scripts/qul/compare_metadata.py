#!/usr/bin/env python3
"""Read-only: compare app structural metadata (page-metadata.json, page-ayahs.json, src/lib/juz.ts, page-word fixtures)
with QUL juz/hizb/rub/ruku/manzil/sajdah/ayah/surah-name metadata and the V2 layout.
Usage: python3 -I compare_metadata.py --meta-dir DIR(with quran-metadata-*.sqlite) --v2-words DB --v2-layout DB [--json-out F]"""
import argparse, collections, glob, json, os, re, sqlite3, sys
HERE = os.path.dirname(os.path.abspath(__file__)); REPO = os.path.dirname(os.path.dirname(HERE))
FIX = os.path.join(REPO, "packages", "quran-data", "mushaf1441", "fixtures")
def ro(p): return sqlite3.connect("file:%s?mode=ro&immutable=1" % p, uri=True)
def vk(k): s, a = k.split(":"); return int(s), int(a)
def expand(mapping):
    out = []
    for s, r in json.loads(mapping).items():
        lo, hi = map(int, r.split("-")); out += [(int(s), a) for a in range(lo, hi + 1)]
    return out
def main():
    ap = argparse.ArgumentParser()
    for n in ("meta-dir", "v2-words", "v2-layout"): ap.add_argument("--" + n, required=True)
    ap.add_argument("--json-out"); a = ap.parse_args()
    M = lambda n: ro(os.path.join(a.meta_dir, "quran-metadata-%s.sqlite" % n))
    rep = {}
    # QUL ayah -> unit tables
    unit = {}
    for name, tbl, col in (("juz", "juz", "juz_number"), ("hizb", "hizbs", "hizb_number"), ("rub", "rub", "rub_number"),
                           ("manzil", "manzil", "manzil_number"), ("ruku", "ruku", "ruku_number")):
        m = {}; rows = M(name).execute("select %s,verses_count,first_verse_key,last_verse_key,verse_mapping from %s order by 1" % (col, tbl)).fetchall()
        for n, cnt, f, l, mp in rows:
            ays = expand(mp)
            assert len(ays) == cnt and ays[0] == vk(f) and ays[-1] == vk(l), (name, n)
            for ay in ays:
                assert ay not in m, (name, ay, "in two units"); m[ay] = n
        unit[name] = m
        rep["qul_%s" % name] = {"units": len(rows), "ayahs_covered": len(m)}
    words = ro(a.v2_words).execute("select id,surah,ayah,word from words order by id").fetchall()
    byid = {r[0]: r for r in words}
    qul_ayahs = sorted({(r[1], r[2]) for r in words}); rep["qul_ayahs"] = len(qul_ayahs)
    rep["ayahs_not_in_each_unit_table"] = {n: len(set(qul_ayahs) - set(m)) for n, m in unit.items()}
    # layout -> page of each ayah (first and last word)
    page_words = collections.defaultdict(list)
    for page, first, last in ro(a.v2_layout).execute("select page_number,first_word_id,last_word_id from pages where line_type='ayah'"):
        for i in range(int(first), int(last) + 1): page_words[page].append(byid[i])
    ay_pages = collections.defaultdict(set)
    for p, ws in page_words.items():
        for r in ws: ay_pages[(r[1], r[2])].add(p)
    qpage = {}
    for p, ws in page_words.items():
        ks = sorted((r[1], r[2]) for r in ws); qpage[p] = (ks[0], ks[-1])
    # ---- app page metadata
    meta = json.load(open(os.path.join(FIX, "page-metadata.json")))
    pg = {p["pageNumber"]: p for p in meta["pages"]}
    d = {"first_ayah": [], "last_ayah": [], "juz": [], "hizb": [], "rub": [], "rubInJuz": [], "spans_multiple_units": collections.defaultdict(list)}
    cmp_ = collections.Counter()
    for p in range(1, 605):
        m = pg[p]; qf, ql = qpage[p]
        if vk(m["firstAyahKey"]) != qf: d["first_ayah"].append({"page": p, "app": m["firstAyahKey"], "qul": "%d:%d" % qf})
        if vk(m["lastAyahKey"]) != ql: d["last_ayah"].append({"page": p, "app": m["lastAyahKey"], "qul": "%d:%d" % ql})
        pays = [ay for ay in qul_ayahs if qf <= ay <= ql]
        for name, key, tag in (("juz", "juzNumber", "juz"), ("hizb", "hizbNumber", "hizb"), ("rub", "rubElHizbNumber", "rub")):
            vals_first = unit[name][qf]; vals_last = unit[name][ql]; vals = sorted({unit[name][x] for x in pays})
            if len(vals) > 1: d["spans_multiple_units"][name].append({"page": p, "units": vals})
            av = m[key]
            cmp_[(name, "first" if av == vals_first else "last" if av == vals_last else "other")] += 1
            if av != vals_first:
                d[tag].append({"page": p, "app": av, "qul_first_ayah": vals_first, "qul_last_ayah": vals_last, "qul_all": vals, "matches_last": av == vals_last})
        exp_rij = (unit["rub"][qf] - 1) % 8 + 1
        if m["rubInJuz"] != exp_rij: d["rubInJuz"].append({"page": p, "app": m["rubInJuz"], "qul_first_ayah_rub_in_juz": exp_rij})
    rep["page_metadata"] = {k: (len(v) if not isinstance(v, dict) else {kk: len(vv) for kk, vv in v.items()}) for k, v in d.items()}
    rep["page_metadata_cmp"] = {"%s:%s" % k: v for k, v in sorted(cmp_.items())}
    rep["page_metadata_diffs"] = d
    # ayahToPage
    a2p = meta["ayahToPage"]; dd = []
    for k, p in a2p.items():
        ps = ay_pages.get(vk(k))
        if not ps or p not in ps: dd.append({"ayah": k, "app": p, "qul_pages": sorted(ps or [])})
    rep["ayahToPage"] = {"app_count": len(a2p), "qul_count": len(ay_pages), "not_equal_to_any_qul_page": len(dd),
                         "equals_first_qul_page": sum(1 for k, p in a2p.items() if ay_pages.get(vk(k)) and p == min(ay_pages[vk(k)])),
                         "ayahs_spanning_pages_qul": sum(len(v) > 1 for v in ay_pages.values()), "diffs": dd}
    # surahs
    chap = {r[0]: r for r in M("surah-name").execute("select id,name_arabic,verses_count from chapters")}
    sp = collections.defaultdict(set)
    for ay, ps in ay_pages.items(): sp[ay[0]] |= ps
    sd = []
    for s in meta["surahs"]:
        n = s["surahNumber"]; c = chap[n]
        issues = {}
        if s["ayahCount"] != c[2]: issues["ayahCount"] = [s["ayahCount"], c[2]]
        if s["firstPage"] != min(sp[n]): issues["firstPage"] = [s["firstPage"], min(sp[n])]
        if s["lastPage"] != max(sp[n]): issues["lastPage"] = [s["lastPage"], max(sp[n])]
        if s["name"] != c[1]: issues["name"] = [s["name"], c[1]]
        if issues: sd.append({"surah": n, **issues})
    rep["surahs"] = {"app": len(meta["surahs"]), "qul": len(chap), "with_differences": len(sd), "diffs": sd}
    # app ayah/word counts from fixtures vs QUL
    app_w = collections.Counter(); app_ay = set()
    for f in glob.glob(os.path.join(FIX, "page-words", "page-*.json")):
        for l in json.load(open(f))["lines"]:
            for w in l["words"]:
                if w["charTypeName"] == "word": app_w[(w["surahNumber"], w["ayahNumber"])] += 1
                app_ay.add((w["surahNumber"], w["ayahNumber"]))
    aq = {(r[1], r[2]): r[4] for r in M("ayah").execute("select id,surah_number,ayah_number,verse_key,words_count from verses")}
    wd = [{"ayah": "%d:%d" % k, "app": app_w[k], "qul_ayah_table": aq[k], "qul_word_table": sum(1 for r in words if (r[1], r[2]) == k) - 1} for k in sorted(aq) if app_w[k] != aq[k]]
    rep["word_counts"] = {"ayahs": len(aq), "app_ayahs": len(app_ay), "differ_app_vs_qul_ayah_table": wd}
    # juz.ts
    src = open(os.path.join(REPO, "src", "lib", "juz.ts"), encoding="utf-8").read()
    js = {int(j): (int(s), int(ay)) for j, s, ay in re.findall(r"juz:\s*(\d+),\s*surah:\s*(\d+),\s*ayah:\s*(\d+)", src)}
    qj = {n: vk(f) for n, f in M("juz").execute("select juz_number,first_verse_key from juz")}
    rep["src_lib_juz_ts"] = {"entries": len(js), "differences": [{"juz": j, "app": "%d:%d" % js[j], "qul": "%d:%d" % qj[j]} for j in sorted(qj) if js.get(j) != qj[j]]}
    # QUL-only datasets (app has none)
    rep["qul_sajdah"] = M("sajda").execute("select sajdah_number,verse_key,sajdah_type from sajdah order by 1").fetchall()
    rep["qul_manzil"] = M("manzil").execute("select manzil_number,verses_count,first_verse_key,last_verse_key from manzil order by 1").fetchall()
    rk = M("ruku").execute("select ruku_number,surah_ruku_number,verses_count,first_verse_key,last_verse_key from ruku order by 1").fetchall()
    rep["qul_ruku"] = {"count": len(rk), "per_surah_max": max(r[1] for r in rk), "first": rk[0], "last": rk[-1]}
    # ruku/page boundary: rukus starting mid-ayah impossible; list ruku-start ayahs for appendix
    if a.json_out: json.dump(rep, open(a.json_out, "w"), ensure_ascii=False, indent=1, default=list)
    print(json.dumps({k: v for k, v in rep.items() if k not in ("page_metadata_diffs",)}, ensure_ascii=False, default=list)[:6000])
main()
