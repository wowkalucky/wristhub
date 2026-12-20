# «Ремонти» on the watch — plan

Spec: docs/superpowers/specs/2026-12-20-remonty-watch-design.md

1. Core `remonty/WatchSummary.kt`: `RemontyWatch.summary(r, objId, today)` → JSON
   `{o, st:[0|1|2], paid, com, exp, fc, usd, m2:[now,fc]?, next:[{d,t,k,a}]}` (₴ whole, usd whole $); `RemontyModule(src)`.
   Tests: stage states, money, per m², next (deal payments dated, stage money by month, ≤3, sorted), off.
2. App: `RemontySource` (fresh file + prefs, multi-process), `BuildLinkService` in `:build`, `WatchApps` entry
   `build`, start/stop with the ⚙ switch and on open, manifest.
3. Watch `watch-build/`: config bundle `ua.wristhub.build`, label «Ремонти», icon; `buildview.js` (pages, ring arcs,
   money lines, next lines) with `test/buildview.test.js`; page with three views by swipe.
4. Build HAP, install via DevEco Assistant, check on the watch with real data.
