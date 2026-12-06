"""Unit tests for scripts/qul/verify_core.py. Run: python3 -I -m unittest discover -s scripts/qul/tests -t scripts/qul
(or python3 -I scripts/qul/tests/test_verify_core.py). Uses tiny synthetic data; the final class runs the real
verifier only when the QUL inputs are present."""
import importlib.util, json, os, sqlite3, subprocess, sys, tempfile, unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(os.path.dirname(HERE), "verify_core.py")
spec = importlib.util.spec_from_file_location("verify_core", SCRIPT)
vc = importlib.util.module_from_spec(spec)
spec.loader.exec_module(vc)


def app(glyphs, s=1, a=1, page=1, line=1):
    return [{"s": s, "a": a, "w": i + 1, "page": page, "line": line, "glyph": g, "kind": "word"}
            for i, g in enumerate(glyphs)]


def qul(glyphs, s=1, a=1):
    return [(100 + i, s, a, i + 1, g) for i, g in enumerate(glyphs)]


class AlignTests(unittest.TestCase):
    def test_equal(self):
        pairs, ok = vc.align_ayah(app(["a", "b"]), qul(["a", "b"]))
        self.assertTrue(ok); self.assertEqual(pairs, [([0], [0]), ([1], [1])])

    def test_qul_split(self):
        pairs, ok = vc.align_ayah(app(["ab", "c"]), qul(["a", "b", "c"]))
        self.assertTrue(ok); self.assertEqual(pairs, [([0], [0, 1]), ([1], [2])])

    def test_qul_merge(self):
        pairs, ok = vc.align_ayah(app(["a", "b", "c"]), qul(["ab", "c"]))
        self.assertTrue(ok); self.assertEqual(pairs, [([0, 1], [0]), ([2], [1])])

    def test_mismatch_not_ok(self):
        self.assertFalse(vc.align_ayah(app(["a"]), qul(["z"]))[1])

    def test_length_mismatch_not_ok(self):
        self.assertFalse(vc.align_ayah(app(["a", "b"]), qul(["a"]))[1])


class AnalyseTests(unittest.TestCase):
    def lay(self, loc_to_pl):
        return {"v2": loc_to_pl}

    def test_clean(self):
        t = app(["a", "b"]); q = qul(["a", "b"])
        r = vc.analyse(t, q, self.lay({(1, 1, 1): (1, 1), (1, 1, 2): (1, 1)}))
        self.assertEqual(r["diffs"]["v2"], {"page": [], "line": []})
        self.assertEqual(r["presence"], {"only_app": [], "only_qul": []})

    def test_line_and_page_diff(self):
        t = app(["a", "b"])
        t[1]["line"] = 2
        t = t + app(["c"], a=2, page=2, line=1)
        q = qul(["a", "b"]) + qul(["c"], a=2)
        lay = {(1, 1, 1): (1, 1), (1, 1, 2): (1, 1), (1, 2, 1): (3, 1)}
        r = vc.analyse(t, q, self.lay(lay))
        self.assertEqual([d["word"] for d in r["diffs"]["v2"]["line"]], ["1:1:2"])
        self.assertEqual([d["word"] for d in r["diffs"]["v2"]["page"]], ["1:2:1"])

    def test_split_reports_presence_and_shift(self):
        t = app(["ab", "c"]); q = qul(["a", "b", "c"])
        lay = {(1, 1, 1): (1, 1), (1, 1, 2): (1, 1), (1, 1, 3): (1, 1)}
        r = vc.analyse(t, q, self.lay(lay))
        self.assertEqual(r["presence"]["only_qul"], ["1:1:3"])
        self.assertEqual(r["splits"], [{"ayah": "1:1", "app_word": 1, "qul_words": [1, 2]}])
        self.assertIn("1:1", r["index_shift_ayahs"])
        self.assertEqual(r["diffs"]["v2"], {"page": [], "line": []})

    def test_unaligned_reported(self):
        r = vc.analyse(app(["a"]), qul(["z"]), self.lay({(1, 1, 1): (1, 1)}))
        self.assertEqual(r["unaligned_ayahs"], ["1:1"])


class LoadTests(unittest.TestCase):
    def test_layout_and_words_readonly(self):
        with tempfile.TemporaryDirectory() as d:
            p = os.path.join(d, "l.db")
            c = sqlite3.connect(p)
            c.execute("create table pages(page_number,line_number,line_type,is_centered,first_word_id,last_word_id,surah_number)")
            c.execute("insert into pages values(1,1,'ayah',0,'1','2','')")
            c.execute("insert into pages values(1,2,'surah_name',0,'','','1')")
            c.execute("create table words(id,location,surah,ayah,word,text)")
            c.executemany("insert into words values(?,?,?,?,?,?)", [(1, "1:1:1", 1, 1, 1, "a"), (2, "1:1:2", 1, 1, 2, "b")])
            c.commit(); c.close()
            words = vc.load_words(p)
            self.assertEqual(vc.load_layout(p, words), {(1, 1, 1): (1, 1), (1, 1, 2): (1, 1)})
            with self.assertRaises(sqlite3.OperationalError):
                vc.ro(p).execute("insert into words values(9,'x',1,1,3,'z')")

    def test_load_app_strips_whitespace_and_requires_604(self):
        with tempfile.TemporaryDirectory() as d:
            with self.assertRaises(SystemExit):
                vc.load_app(d)
            for n in range(1, 605):
                w = {"surahNumber": 1, "ayahNumber": 1, "wordIndexInAyah": 1, "pageNumber": n, "lineNumber": 1,
                     "glyph": "a b\n", "charTypeName": "word"}
                with open(os.path.join(d, "page-%03d.json" % n), "w") as fh:
                    json.dump({"lines": [{"words": [w]}]}, fh)
            toks = vc.load_app(d)
            self.assertEqual(len(toks), 604); self.assertEqual(toks[0]["glyph"], "ab")


class CheckTests(unittest.TestCase):
    def base(self):
        t = app(["ab", "c"]); q = qul(["a", "b", "c"])
        lay = {(1, 1, 1): (1, 1), (1, 1, 2): (1, 1), (1, 1, 3): (1, 2)}
        res = vc.analyse(t, q, {"v2": lay})
        allow = {"v2": {"presence_only_app": [], "presence_only_qul": ["1:1:3"], "qul_splits": ["1:1#1"],
                        "qul_merges": [], "index_shift_ayahs": ["1:1"], "page_diffs": [],
                        "line_diffs": ["1:1:2"], "index_page_diffs": [], "index_line_diffs": []}}
        return res, allow

    def test_passes_when_allowlisted(self):
        res, allow = self.base()
        self.assertEqual(vc.check(res, allow), [])

    def test_fails_when_not_allowlisted(self):
        res, allow = self.base()
        allow["v2"]["line_diffs"] = []
        self.assertTrue(any("not allowlisted" in f for f in vc.check(res, allow)))

    def test_fails_when_allowlist_stale(self):
        res, allow = self.base()
        allow["v2"]["page_diffs"] = ["9:9:9"]
        self.assertTrue(any("no longer differs" in f for f in vc.check(res, allow)))

    def test_fingerprint_stable(self):
        self.assertEqual(vc.fingerprint([["a", 1]]), vc.fingerprint([["a", 1]]))
        self.assertNotEqual(vc.fingerprint([["a", 1]]), vc.fingerprint([["a", 2]]))


BUNDLE = "/mnt/project-files/qul-bundle 2.zip"
V2 = "/mnt/user-data/uploads/cf80b2ca-qpc-v2-15-lines.db"


@unittest.skipUnless(os.path.exists(BUNDLE) and os.path.exists(V2), "QUL inputs not present")
class IntegrationTest(unittest.TestCase):
    def test_real_run_matches_allowlist(self):
        r = subprocess.run([sys.executable, "-I", SCRIPT, "--bundle", BUNDLE, "--v2-layout", V2],
                           capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)

    def test_empty_allowlist_fails(self):
        with tempfile.TemporaryDirectory() as d:
            p = os.path.join(d, "a.json")
            empty = {"v2": {k: [] for k in ("presence_only_app", "presence_only_qul", "qul_splits", "qul_merges",
                                            "index_shift_ayahs", "page_diffs", "line_diffs", "index_page_diffs",
                                            "index_line_diffs")},
                     "v4": {"aligned": {}, "index_based": {}}}
            json.dump(empty, open(p, "w"))
            r = subprocess.run([sys.executable, "-I", SCRIPT, "--bundle", BUNDLE, "--v2-layout", V2, "--allowlist", p],
                               capture_output=True, text=True)
            self.assertEqual(r.returncode, 1)


if __name__ == "__main__":
    unittest.main()
