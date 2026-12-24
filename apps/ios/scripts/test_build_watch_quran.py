import os, sys, unittest
sys.path.insert(0, os.path.dirname(__file__))
import build_watch_quran

REPO = os.path.abspath(os.path.join(os.path.dirname(__file__), "../../.."))
AYAHS = [7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,98,135,112,78,118,64,77,227,93,88,69,60,34,30,73,54,45,83,182,88,75,85,54,53,89,59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,14,11,11,18,12,12,30,52,52,44,28,28,20,56,40,31,50,40,46,42,29,19,36,25,22,17,19,26,30,20,15,21,11,8,8,19,5,8,8,11,11,8,3,9,5,4,7,3,6,3,5,4,5,6]

class T(unittest.TestCase):
    def test_counts_match_quran(self):
        q = build_watch_quran.build(REPO)
        self.assertEqual([len(s["ayahs"]) for s in q["surahs"]], AYAHS)
        self.assertEqual(sum(AYAHS), 6236)
        self.assertTrue(all(a.strip() for s in q["surahs"] for a in s["ayahs"]))
    def test_first_ayah(self):
        q = build_watch_quran.build(REPO)
        self.assertEqual(q["surahs"][0]["ayahs"][0].split()[0], "بِسۡمِ")

if __name__ == "__main__":
    unittest.main()
