"""Page metadata must agree with the page-word fixtures, and the T7 fix must change nothing else.
Run: python3 -I -m unittest discover -s scripts/qul/tests -t scripts/qul   (needs git for the HEAD-diff test)"""
import collections, glob, json, os, subprocess, unittest

REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
FIX = os.path.join(REPO, "packages", "quran-data", "mushaf1441", "fixtures")
BASE_COMMIT = "920b8895"  # last commit before the T7 data fix; revert the fix with `git revert <fix sha>`

def load(n): return json.load(open(os.path.join(FIX, n), encoding="utf-8"))
def vk(k): s, a = k.split(":"); return int(s), int(a)

def words():
    ay = collections.defaultdict(set)
    for f in glob.glob(os.path.join(FIX, "page-words", "page-*.json")):
        d = json.load(open(f, encoding="utf-8"))
        for l in d["lines"]:
            for w in l["words"]: ay[(w["surahNumber"], w["ayahNumber"])].add(d["pageNumber"])
    return ay

class PageMetadata(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.w = words(); cls.meta = load("page-metadata.json"); cls.pa = load("page-ayahs.json")

    def test_no_ayah_spans_pages(self):
        self.assertEqual([k for k, v in self.w.items() if len(v) > 1], [])

    def test_ayah_to_page_equals_word_page(self):
        bad = [k for k, p in self.meta["ayahToPage"].items() if {p} != self.w[vk(k)]]
        self.assertEqual(bad, [])

    def test_page_ayahs_equal_word_page(self):
        bad = [(o["ayahKey"], pg["pageNumber"]) for pg in self.pa["pages"] for o in pg["ayahs"]
               if o["pageNumber"] != pg["pageNumber"] or {pg["pageNumber"]} != self.w[vk(o["ayahKey"])]]
        self.assertEqual(bad, [])
        self.assertEqual(sum(len(pg["ayahs"]) for pg in self.pa["pages"]), 6236)

    def test_first_last_ayah_match_words(self):
        by = collections.defaultdict(list)
        for k, ps in self.w.items(): by[next(iter(ps))].append(k)
        bad = []
        for pg in self.meta["pages"]:
            ks = sorted(by[pg["pageNumber"]])
            if (vk(pg["firstAyahKey"]), vk(pg["lastAyahKey"])) != (ks[0], ks[-1]): bad.append(pg["pageNumber"])
        self.assertEqual(bad, [])

    def test_surah_pages_match_words(self):
        for s in self.meta["surahs"]:
            ps = [next(iter(v)) for k, v in self.w.items() if k[0] == s["surahNumber"]]
            self.assertEqual((s["firstPage"], s["lastPage"]), (min(ps), max(ps)), s["surahNumber"])

    def test_no_other_fields_changed_vs_base(self):
        def base(n):
            r = subprocess.run(["git", "show", "%s:packages/quran-data/mushaf1441/fixtures/%s" % (BASE_COMMIT, n)],
                               cwd=REPO, capture_output=True)
            if r.returncode: self.skipTest("base commit not available")
            return json.loads(r.stdout)
        allowed_page = {"firstAyahKey", "lastAyahKey", "surahNumbers", "surahNames"}
        bm, bp = base("page-metadata.json"), base("page-ayahs.json")
        self.assertEqual(bm["source"], self.meta["source"]); self.assertEqual(bp["source"], self.pa["source"])
        self.assertEqual(set(bm), set(self.meta)); self.assertEqual(set(bm["ayahToPage"]), set(self.meta["ayahToPage"]))
        for o, n in zip(bm["pages"], self.meta["pages"]):
            self.assertEqual(set(o), set(n))
            self.assertEqual({k for k in o if o[k] != n[k]} - allowed_page, set(), o["pageNumber"])
        for o, n in zip(bm["surahs"], self.meta["surahs"]):
            self.assertEqual({k for k in o if o[k] != n[k]} - {"firstPage", "lastPage"}, set(), o["surahNumber"])
        oa = {x["ayahKey"]: x for pg in bp["pages"] for x in pg["ayahs"]}
        na = {x["ayahKey"]: x for pg in self.pa["pages"] for x in pg["ayahs"]}
        self.assertEqual(set(oa), set(na))
        for k in oa:
            self.assertEqual({f for f in oa[k] if oa[k][f] != na[k][f]} - {"pageNumber"}, set(), k)
        self.assertEqual(sum(oa[k]["pageNumber"] != na[k]["pageNumber"] for k in oa), 56)
        # juz/hizb/rub untouched, incl. page 600 rub
        self.assertEqual(self.meta["pages"][599]["rubElHizbNumber"], bm["pages"][599]["rubElHizbNumber"])

if __name__ == "__main__": unittest.main()
