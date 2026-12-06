# QUL: trusted reference for the core Quran layer

Added 2026-12-06. Scope: reference data and a read-only verifier. No app data, UI or app source is changed by this work.

## What QUL is

QUL (Quranic Universal Library, https://qul.tarteel.ai/resources) is a resource library published by Tarteel: Quran scripts, mushaf layouts, fonts, word-by-word data, metadata (juz, hizb, rub, ruku, manzil, sajdah, surah names), similar-ayah data and others, downloadable as SQLite/JSON.

**Role in this project.** QUL is the trusted reference for the **core Quran layer**: page layout (page and line of every word), the page fonts, the word list, and the structural metadata (ruku, manzil, sajdah, juz, hizb, rub). The **Qiraat layer is separate** and sits on top of the core layer; QUL is not a source for it. **Tafsir is excluded** (deferred): no tafsir resource was downloaded or used.

## Resources used

Downloaded archives are untrusted: extract into a fresh empty directory and read SQLite read-only.

| Resource | File | Size (bytes) | MD5 | SHA-256 |
|---|---|---|---|---|
| QUL bundle (all items below except V2 layout and font) | `qul-bundle 2.zip` | 355,204,787 | 6e41833529c440c5f32447710014de2b | a2b69599c5de5b5bc5451cfa905aa3ad39130eade94bc8929e0aac872ca49a68 |
| **QPC V2 layout, 15 lines (reference for V2 layout; uploaded separately, NOT in the bundle)** | `qpc-v2-15-lines.db`; info row `QCF V2 ( 1421H print )`, 604 pages, 15 lines | 241,664 | 89f96260a612bee17ab4720a61d43f1f | e4df98f35dd3b8927ff096337c8739e0f0b12c8ba622834c345eaa4c3e28dd8c |
| QPC V2 page fonts | `QPC V2 Font.ttf.bz2` (really a zip of `p1.ttf` .. `p604.ttf`, 208,121,760 bytes unpacked) | 136,208,148 | f29f58da628e17c19e4831f3593af5db | 9ead3836904f22324b5805c079c2911e13f384f2ca820254a36b8a22c28de555 |
| V4 layout (KFGQPC 1441H print, 15 lines) | `mushaf-layout/kfgqpc-v4-layout-1441h-print/qpc-v4-tajweed-15-lines.db.zip` | 99,376 | da3bc6a4c5a207aa2a6d1ba59027cd52 | 8b16109d662e5bbad8716703a6f140a91b290bf2aa479d99a81e96c288e0324a |
| ... its inner db | `qpc-v4-tajweed-15-lines.db` | 241,664 | 173741c1be5e6158567701a2bd1068bf | 4b3fb1cbe8dff749ab0173c4b86cb40fe3c48dd072f41d3c7e715654a9f843cd |
| QPC V2 glyph word-by-word | `quran-script/qpc-v2-glyph-word-by-word/qpc-v2.db.zip` | 1,197,952 | c2bc740fb760a178cdda8a7d278aaa48 | a766a033cad47b36f00f493f5f0541d5f07e1336857eaa6feba92465af3f68bb |
| ... its inner db | `qpc-v2.db` | 2,437,120 | 4d7de06fa495bf1afd0462635eb07453 | 4bf9549dfcfd367d4d4b151bd58b51af63b677d1c980cf5e52541c2f981d7e6d |
| V4 tajweed glyph word-by-word | `quran-script/v4-glyphs-with-tajweed-word-by-word/qpc-v4.db.zip` | 1,197,952 | d4bc3c8042f8f27f307d9fbbe3ade350 | d039c01557427842582b91cf6bf826b19787501f0e906833d6538d409eef5bad |
| ... its inner db | `qpc-v4.db` | 2,437,120 | 4d7de06fa495bf1afd0462635eb07453 | 4bf9549dfcfd367d4d4b151bd58b51af63b677d1c980cf5e52541c2f981d7e6d |
| Matching ayah (similar ayah) | `similar-ayah/similar-ayah/matching-ayah.db.zip` | 40,077 | 42f40969c6f6d1d05721d0622d08211b | f0d911bdff94e1e95dd63224bdae4c1885c24933bb6bc957caac6d37dbc06cec |
| Mutashabihat ul Quran | `mutashabihat/mutashabihat-ul-quran/.../phrases.json` | 133,899 | af97904f9e017473fc73df16927676ec | 179e8ae3affdd42db9eb82e0748a6c8d7a9ff9e1e170a6c58a9146c21c0e94c6 |
| ... | `.../phrase_verses.json` | 41,256 | e025c2f4abfcd59be2006ec811e21990 | 10a82f12653fff106994408d89c6a6ca5c31bef4af9fd20fd9327452711fe02c |
| Ruku metadata | `quran-metadata/ruku/quran-metadata-ruku.sqlite.zip` | 10,011 | e4b3ebbc958604b59fc37ef17f7d06e5 | 27d9327382455ead95d8f7c1f3c09e89174e83967b7794c0ea02a6bd2699abdd |
| Manzil metadata | `quran-metadata/manzil/quran-metadata-manzil.sqlite.zip` | 998 | 8ea658e33c1cfe4cec572f80a143c7da | 549ef56223df1fe73fdd045f7a480b50ca382dc1132de6c63c6da8a39b2efded |
| Sajdah metadata | `quran-metadata/sajda/quran-metadata-sajda.sqlite.zip` | 523 | 5a6b8b3b999133ad2848a2ef05b48d06 | 88494739b12a246077c0369ec5b00bf2460a1df30ceb97fe6aca107480afd86d |
| Juz / Hizb / Rub metadata | `quran-metadata/{juz,hizb,rub}/*.sqlite.zip` | 1,493 / 2,025 / 5,026 | b020c4674b23d51b6a3f50280201e65b / e68fcd2cb2b7cbd6434208813886425c / 67f2953f918a16c3dd55e79f48ce0829 | 32412ac4395b3a7dbca4d32ecf0d87c2d51a9feb8e83204a976bc994bb4b3ea9 / 890c3aecccd8840d2d7724975157eefe1a12d8e8c790b933dc84bea43c00a601 / 950334c31f819b1afe2cccc2aec7a73ca23aab8012433c4da1cdcd224c397805 |

All checksums were computed by us on 2026-12-06 from the files received. The bundle also holds ayah and surah-name metadata and JSON copies of the above; they are not used by the verifier.

**Finding: the bundle's "V2" and "V4" word databases are the same file.** `qpc-v2.db` and `qpc-v4.db` have identical bytes (MD5 above). The V4 word glyph text is therefore not available from this bundle; only the V4 *layout* differs. The verifier compares V4 on layout only.

## Licence status

**Not yet confirmed.** The licence and permitted use of the QUL V2 layout (and of the other QUL files) has not been checked or agreed with Tarteel / the underlying rights holders (KFGQPC for the QPC fonts and scripts). Store-release risk: **do not ship any QUL-derived data in an App Store or Play Store build until the licence is confirmed in writing.** Using QUL here as a verification reference (nothing copied into the app) carries no such risk.

## How to re-verify

Read-only; nothing is written to the inputs.

```
python3 -I scripts/qul/verify_core.py \
  --bundle "/path/to/qul-bundle 2.zip" \
  --v2-layout /path/to/qpc-v2-15-lines.db
# exit 0: every difference is listed in scripts/qul/allowlist.json; exit 1: a new or vanished difference
python3 -I -m unittest discover -s scripts/qul/tests
```

Options: `--fixtures` (default `packages/quran-data/mushaf1441/fixtures/page-words`, the web fixtures that also feed iOS), `--allowlist`, `--json-out`. Re-compute checksums with `md5sum` / `sha256sum` and compare with the table before trusting a new download.

The verifier compares the app's tokens (77,429 words plus 6,236 ayah-end markers = 83,665) with QUL's 83,668: per-word presence (S:A:W), page, line, and split/merged words (found by aligning each ayah's glyph stream, ignoring the spaces the app fixtures put between glyphs of one word).

## Verified results (2026-12-06)

- **Presence:** no key exists only in the app; 3 keys exist only in QUL: 2:181:15, 8:6:13, 13:37:21.
- **Split words:** 3 ayahs where one app glyph-word equals two consecutive QUL words: 2:181 (app word 3 = QUL 3+4), 8:6 (app 4 = QUL 4+5), 13:37 (app 8 = QUL 8+9). In these ayahs the app's later word indexes are one lower than QUL's, not higher. All other ayahs align exactly.
- **Page diffs vs V2 layout: 0.**
- **Line diffs vs V2 layout:** a plain S:A:W key comparison gives 4 words (13:37:8 and 13:37:9 on p254, app line 7 vs QUL 6; 29:33:11 p400, 5 vs 6; 36:52:10 p443, 12 vs 13). Aligning by glyph gives 5 words: 2:181:5 (p27, 14 vs 15), 8:6:10 (p177, 11 vs 12), 13:37:8, 29:33:11, 36:52:10. 13:37:9 drops out (after the 13:37 split it is a different word on each side), and the two words after the other two splits appear.
- **V4 layout:** 0 page diffs; line-only differences: 3,582 words on 375 pages by plain key comparison, 3,583 words on 377 pages by glyph alignment (fingerprint in `allowlist.json`).

Earlier unverified claims (0 page diffs; 4 line-diff words; 3 split ayahs; V4: 375 pages / 3,582 words) are reproduced by the plain key comparison. The glyph-aligned numbers are the more accurate ones and differ slightly (5 and 3,583 / 377), as stated above.

Known differences are recorded with reasons in `scripts/qul/allowlist.json`; the verifier also fails when an allowlisted difference disappears.
