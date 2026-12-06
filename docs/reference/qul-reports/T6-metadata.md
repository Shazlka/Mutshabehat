# T6: structural metadata, QUL vs the app (read-only)

Date 2026-12-06. Script: `scripts/qul/compare_metadata.py` (`python3 -I`); full machine output reproducible with `--json-out`. QUL files: juz, hizb, rub, ruku, manzil, sajda, ayah, surah-name SQLite from the bundle; page membership from the V2 layout (`qpc-v2-15-lines.db`) and `qpc-v2.db`. App data: `packages/quran-data/mushaf1441/fixtures/{page-metadata,page-ayahs}.json` (quran.com `verses/by_page`, fetched 2026-06-27), `src/lib/juz.ts`, and the page-word fixtures.

## What the app stores

- **Per page:** first/last ayah, juz, hizb (1-60), rub el hizb (1-240), rub in juz, surah names. **Per surah:** ayah count, first/last page. `ayahToPage` for 6,236 ayahs.
- **Not in the app at all:** ruku, manzil, sajdah positions (the word fixtures contain only `word` and `end` tokens, no `sajdah` token; the `sajdah` type exists in the models but is unused). So there is nothing to compare for those; QUL's lists are given below as reference.

## QUL internal checks

juz 30 / hizb 60 / rub 240 / manzil 7 / ruku 558 units, each covering all 6,236 ayahs exactly once (verified by expanding `verse_mapping`, counts equal `verses_count`). No QUL ayah falls on two pages: **0 ayahs span pages** in the V2 layout.

## Comparison

| Item | Result |
|---|---|
| Juz of each page | 604 / 604 match QUL (juz of the page's first ayah) |
| Hizb of each page | 604 / 604 match |
| Rub el hizb of each page | 603 / 604 match; page 600: app 240, QUL (first ayah) 239 (matches QUL's last ayah) |
| Rub in juz | 603 / 604; page 600: app 8, QUL 7 |
| `src/lib/juz.ts` juz starts | 30 / 30 match QUL first_verse_key |
| Surah ayah counts | 114 / 114 match |
| Surah names | 6 differ in hamza spelling only (app folds hamza, QUL `name_arabic` keeps it): 14 `إبراهيم`/`ابراهيم`, 34 `سبأ`/`سبإ`, 76 `الإنسان`/`الانسان`, 78 `النبأ`/`النبإ`, 82 `الانفطار`/`الإنفطار`, 84 `الانشقاق`/`الإنشقاق` (app first, QUL second) |
| Surah first page | 114 / 114 match |
| Surah last page | 6 differ (app vs QUL): 80 (585 / 586), 84 (589 / 590), 88 (592 / 593), 90 (594 / 595), 94 (596 / 597), 96 (597 / 598) |
| Page first ayah | 25 pages differ |
| Page last ayah | 25 pages differ |
| `ayahToPage` / `page-ayahs` | 56 ayahs are on a page where the ayah has no words |
| Word counts per ayah (app words vs QUL ayah table) | 3 expected differences (2:181, 8:6, 13:37: the merged `بَعْدَ مَا`) plus 37:130 (app 3, QUL word table 3, QUL ayah table 4: an inconsistency inside QUL) |

11 distinct surahs have some difference (the 6 names and the 6 last pages overlap at 84).

### The page-boundary differences (the one real finding)

The app's page metadata (first/last ayah, `ayahToPage`, `page-ayahs`, surah last page) comes from quran.com's per-page verse list, which assigns **56 ayahs to a different page than the words the app itself renders** (the app's page-word fixtures were re-aligned to words' own pages on 2026-09-15 and they agree with QUL V2: 0 page diffs; the metadata was not). In the print no ayah crosses a page, so the QUL/word placement is consistent and the metadata is stale for these ayahs. App page vs page of the words:

- 5:77 (app 121, words 120), 5:83 (122, 121), 5:90 (123, 122); 6:131 (144, 145)
- 55:17, 55:18 (532, 531); 55:41 (533, 532); 55:68, 55:69 (534, 533); 68:16 (565, 564); 69:35 (568, 567); 70:40 (570, 569); 74:18 (576, 575); 79:16 (584, 583)
- 80:41-42 (585, 586); 83:5-6 (587, 588); 83:34 (588, 589); 84:25 (589, 590); 87:11-15 (591, 592); 88:23-26 (592, 593); 89:23 (593, 594); 90:19-20 (594, 595); 92:10-14 (595, 596); 94:3-8 (596, 597); 96:13-19 (597, 598); 98:6-7 (598, 599); 100:6-9 (599, 600)

Pages whose first ayah differs (app vs QUL): 121 (5:77 / 5:78), 122 (5:83 / 5:84), 123 (5:90 / 5:91), 145 (6:132 / 6:131), 532 (55:17 / 55:19), 533 (55:41 / 55:42), 534 (55:68 / 55:70), 565 (68:16 / 68:17), 568 (69:35 / 69:36), 570 (70:40 / 70:41), 576 (74:18 / 74:19), 584 (79:16 / 79:17), 586 (81:1 / 80:41), 588 (83:7 / 83:5), 589 (83:35 / 83:34), 590 (85:1 / 84:25), 592 (87:16 / 87:11), 593 (89:1 / 88:23), 594 (89:24 / 89:23), 595 (91:1 / 90:19), 596 (92:15 / 92:10), 597 (95:1 / 94:3), 598 (97:1 / 96:13), 599 (98:8 / 98:6), 600 (100:10 / 100:6). Pages whose last ayah differs: the same set shifted by one page (120, 121, 122, 144, 531, 532, 533, 564, 567, 569, 575, 583, 585, 587, 588, 589, 591, 592, 593, 594, 595, 596, 597, 598, 599).

Effect on juz/hizb/rub: none except page 600's rub (the only page where the shifted first ayah crosses a rub boundary).

## Not stored by the app; QUL reference

- **Sajdah (15, with type; page by V2 layout):** 7:206 p176, 13:15 p251, 16:50 p272, 17:109 p293, 19:58 p309, 22:18 p334 (all `optional`); 25:60 p365, 27:26 p379 (optional); **32:15 p416 required**; 38:24 p454 optional; **41:38 p480 required**; **53:62 p528 required**; 84:21 p589 optional; **96:19 p598 required**; 22:77 p341 optional (listed 15th by QUL). QUL's "required/optional" is its own classification, not checked against a fiqh source.
- **Manzil (7):** 1:1-4:176, 5:1-9:129, 10:1-16:128, 17:1-25:77, 26:1-36:83, 37:1-49:18, 50:1-114:6 (verse counts 669, 695, 665, 903, 856, 842, 1606).
- **Ruku:** 558 rukus (QUL; max 40 per surah), first 1:1-1:7, last 114:1-114:6. Full list in the QUL file.

## Limits

Juz/hizb/rub of a page is compared with the unit of the page's first ayah (as the app's data follows). Pages that contain a unit boundary (4 for juz, 22 for hizb, 168 for rub) carry two values in QUL; the app stores one, which is by design a header value, not an error. Whether quran.com's page list is itself the better source for those 56 ayahs was not examined beyond the evidence above.
