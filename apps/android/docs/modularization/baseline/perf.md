# Android device baseline (T0-1)

Measured 2026-12-04 on the owner's Samsung Galaxy A24 (SM-A245F, Android 16), installed build
0.4.4-cloud-sync (versionCode 5), real data, before any Android speed fix. Sources: `am start -W`,
`dumpsys gfxinfo`, logcat during the owner's 9-step tour (raw files in `~/Backups/qiraat-perf-traces/android/`).

| Metric | Value |
|---|---|
| Cold launch to first frame (`am start -W`, 3 runs) | 797, 610, 625 ms |
| Frames rendered during the tour | 8,341 |
| Janky frames (deadline missed) | 131 (1.6 %); legacy metric 26.7 % |
| Frame time p50 / p90 / p95 / p99 | 11 / 24 / 44 / 125 ms |
| Slow UI thread frames | 110 |
| "Skipped N frames" on the main thread | 30, 73 (launch), 34 (tour) |
| Garbage collections | ~48 in 3 minutes of use, each freeing 5–45 MB with 20–55 MB of large objects |
| Main thread blocked on the sync lock | `QuranReadingDatabase.cloudSnapshot` held by a sync worker (twice right after launch) |

Reading: the app has no screen markers yet, so these are whole-tour numbers. The large-object GC churn
matches the software-layer page canvas bitmaps (T1-3); the lock contention is T1-6; the per-swipe 77k-word
query was removed in T1-1 (after this baseline).
