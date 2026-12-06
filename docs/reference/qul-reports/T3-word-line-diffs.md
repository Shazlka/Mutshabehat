# T3: the six word/line differences against QUL V2 (read-only)

Date 2026-12-06. Inputs: QUL V2 15-line layout (`qpc-v2-15-lines.db`, 1421H print), QUL `qpc-v2.db` words, QPC V2 page fonts (`p<N>.ttf`), app fixtures `packages/quran-data/mushaf1441/fixtures/page-words`. Nothing in the app was changed.
Scripts: `scripts/qul/analyze_line_diffs.py` (per-line view and glyph widths), `scripts/qul/line_width_stats.py` (width distribution over the whole layout). Run both with `python3 -I`; they need `fontTools`.

## Method

Both sources use the same glyph per word on the same page font, so the only question is where the line breaks. A QCF V2 mushaf line is typeset to one fixed measure. The natural width of a line (sum of the font's glyph advances, in em) is therefore a physical check on a line assignment: a line that is much wider than the measure cannot be printed, and one that is much narrower would have a visible gap.

Calibration on the whole QUL V2 layout: 8,790 non-centered ayah lines, natural width mean 15.573 em, sd 0.101, min 14.812, max 16.148 (p1 15.36, p99 15.83). This is a heuristic (kashida/justification and the exact print are not measured), not a proof, but the spread is very tight.

## Results

| Word (app key) | Page | App line (words) | QUL line | Word at the break | Width of the two lines, em (app) | Width, em (QUL) |
|---|---|---|---|---|---|---|
| 2:181:5 | 27 | 14 | 15 | `فَإِنَّمَآ` (QUL key 2:181:6) | 17.42 / 13.96 | 15.75 / 15.63 |
| 8:6:10 | 177 | 11 | 12 | `وَهُمْ` (QUL key 8:6:11) | 17.06 / 14.12 | 15.62 / 15.57 |
| 29:33:11 | 400 | 5 | 6 | `وَقَالُوا۟` | 17.50 / 13.46 | 15.48 / 15.48 |
| 36:52:10 | 443 | 12 | 13 | `ٱلرَّحْمَـٰنُ` | 18.17 / 13.25 | 15.63 / 15.79 |
| 13:37:8 and 13:37:9 | 254 | 7 | 6 | `بَعْدَ مَا` (see below) | 14.60 / 16.36 | 16.15 / 14.81 |

Page text context (app word texts, `textUthmani`): 2:181 ... `سَمِعَهُۥ` | `فَإِنَّمَآ` | `إِثْمُهُۥ` ...; 8:6 ... `يُسَاقُونَ إِلَى ٱلْمَوْتِ` | `وَهُمْ` | `يَنظُرُونَ`; 29:33 ... `بِهِمْ ذَرْعًۭا` | `وَقَالُوا۟` | `لَا تَخَفْ`; 36:52 ... `مَا وَعَدَ` | `ٱلرَّحْمَـٰنُ` | `وَصَدَقَ ٱلْمُرْسَلُونَ`. In every one of these four, the QUL line is the one whose width is normal (within 0.2 em of the layout mean), and the app line pair is far outside the range of every one of the 8,790 QUL lines (17.06-18.17 em is 1.5 to 2.0 em above the QUL maximum of 16.15; 13.25-14.12 em is 0.7 to 1.6 em below the QUL minimum of 14.81). All the other lines on those pages are identical in both sources.

**Judgement for 2:181:5, 8:6:10, 29:33:11, 36:52:10: QUL is right, the app line is wrong** (strong evidence: the app version would need an over-full line of about 17-18 em; the QUL version gives two ordinary lines). The one-word move is from the end of the app line to the start of the next line.

### 13:37 (13:37:8, 13:37:9): both sources look wrong, evidence is inconclusive about the exact break

The app's single word 13:37:8 `بَعْدَ مَا` (two glyphs, 2 QUL words) sits on line 7; QUL puts both of its words (13:37:8 `بَعْدَ`, 13:37:9 `مَا`) on line 6. Widths of the two candidate lines:

| Break after (QUL key) | Line 6 | Line 7 |
|---|---|---|
| 13:37:7 (the app's choice) | 14.60 | 16.36 |
| 13:37:8 | **15.59** | **15.37** |
| 13:37:9 (the QUL choice) | 16.15 | 14.81 |

Both existing assignments produce a line at or beyond the extreme of the QUL layout (QUL's own 16.15 and 14.81 are the single widest and the single narrowest line among the 8,790). The only break that gives two normal lines is between `بَعْدَ` and `مَا`, so the printed page most likely breaks the pair across lines, with `بَعْدَ` ending line 6 and `مَا` opening line 7. That would explain why QUL stores them as two words. I did not find a source that confirms it (no print scan was available); it rests on the width evidence only. **Status: inconclusive as to the true print; QUL's line is closer to the evidence than the app's, but neither matches the best-fit break.** Note also that this case is exactly where the word index differs (see T4), so any fix of the line should be made together with the index decision.

## Observation

All three index splits (2:181, 8:6, 13:37) are the same two words, `بَعْدَ مَا`, which the app (from quran.com word data) keeps as one word with two glyphs. In 2:181 and 8:6 the QUL line break falls right after the split word, which is why the app's neighbouring word looks displaced.

## Reproduce

```
python3 -I scripts/qul/analyze_line_diffs.py --v2-words qpc-v2.db --v2-layout qpc-v2-15-lines.db --fonts DIR_WITH_p27.ttf_p177.ttf_p254.ttf_p400.ttf_p443.ttf --fixtures packages/quran-data/mushaf1441/fixtures/page-words
python3 -I scripts/qul/line_width_stats.py --v2-words qpc-v2.db --v2-layout qpc-v2-15-lines.db --font-zip "QPC V2 Font.ttf.bz2"
```
