# «Тарифи»: газ — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A «Газ» metering point in «Тарифи»: current ₴/м³ (gas + delivery), components, validity, change, and month-by-month history from 01.2020, all from Minfin's Ivano-Frankivsk pages.
**Architecture:** Core parses a Minfin month page into `GasMonth` (every supplier's monthly/annual price + the delivery operator and price), models the card and history rows (JUnit with saved pages). App stores gas months in `TarifyStore`, fetches current+next in `TarifyJob`, renders the card and reuses `TarifyHistoryActivity`.
**Tech Stack:** Kotlin, kotlinx.serialization, kotlin.test, programmatic Android Views.
**Spec:** docs/superpowers/specs/2026-12-18-tarify-gas-design.md

## Global Constraints
- Source only `https://index.minfin.com.ua/ua/tariff/gas/ivanofrankovsk/YYYY-MM-01/`; host `index.minfin.com.ua` on the relay allowlist under app `tarify`.
- Prices ₴/м³ **with VAT** (Minfin gives no ex-VAT); never shown as «без ПДВ».
- A page whose header date ≠ requested month (Minfin serves the current page for months it lacks) → no data for that month, never the wrong month.
- Supplier match: name contains «Нафтогаз України» and not «останньої надії»; default supplier `Нафтогаз України`; also offer `Прикарпатенерготрейд`.
- Main price = «Місячний тариф»; if empty → «Річний»; the annual price, when present and different, is shown small.
- Past months are kept for good; history starts 2020-01.
- Build debug with `./gradlew --no-watch-fs …`, confirm the APK timestamp.

## Review Focus
- Month where Naftogaz has only an annual price, or monthly ≠ annual (06.2021 fixture).
- Page for a month Minfin does not have (2015) → null, not December's prices.
- Delivery operator renamed between months (ПАТ «Івано-Франківськгаз» → «Газмережі»): history still continuous.
- Meters saved by 0.6.11 (no `supplier` field) still decode; existing electricity cards unchanged.
- No gas data yet (first run / offline): card says «немає даних», no crash.

---

### Task 1: Core — parse, store, model
**Files:** Create `hub/core/src/main/kotlin/ua/wristhub/core/tarify/Gas.kt`, test `hub/core/src/test/kotlin/ua/wristhub/core/tarify/GasTest.kt`, fixtures `hub/core/src/test/resources/minfin-gas-2026-12.html`, `minfin-gas-2021-06.html`, `minfin-gas-2015-01.html` (saved pages); Modify `Tarify.kt` (`Category.GAS`, `MeterPoint.supplier: String = "Нафтогаз України"`, `HistoryRow.detail: String? = null`).

**Produces:**
- `@Serializable data class GasOffer(val supplier: String, val monthly: Double?, val annual: Double?)` — supplier normalised (no «ТОВ», «ГК», quotes).
- `@Serializable data class GasMonth(val month: String /*YYYY-MM*/, val offers: List<GasOffer>, val operator: String, val delivery: Double)`
- `object MinfinGas { const val HOST = "index.minfin.com.ua"; fun url(m: YearMonth): String; fun parse(html: String, m: YearMonth): GasMonth?; fun encode(l: List<GasMonth>): String; fun decode(s: String?): List<GasMonth> }`
- `object GasModel { fun offer(p: MeterPoint, g: GasMonth): GasOffer?; fun card(p: MeterPoint, months: List<GasMonth>, now: ZonedDateTime): PriceCard; fun history(p: MeterPoint, months: List<GasMonth>): List<HistoryRow> }`
  - card: main = total «10,19 ₴»; mainNote = «газ 7,96 + доставка 2,23»; subtitle = «побутовий · <supplier>»; validity = «діє з 01.12.2026»; next = next month's total with ▲/▼ % if a page for next month exists; zones = annual note if any; stale when no row for the current month.
  - history row: month name, total, change vs previous month, detail «газ 7,96 + доставка 2,23 (Газмережі)» (+ « · річний 7,96» when different).
- `class GasFetch(relay: HttpRelay) { fun month(m: YearMonth): GasMonth? }`

- [ ] **Step 1: Failing tests** in `GasTest`:
  - `parsesDecember2026` — Naftogaz monthly 7.96, annual null; Prykarpatenerhotreid 7.98; operator contains «Газмережі»; delivery 2.232.
  - `parsesJune2021WithAnnualAndSkipsLastResort` — Naftogaz monthly 11.94, annual 7.96; no offer named «останньої надії»; operator contains «Івано-Франківськгаз»; delivery 2.148.
  - `pageForAnotherMonthIsNull` — 2015-01 fixture parsed as 2015-01 → null; December fixture parsed as 2026-11 → null.
  - `cardShowsTotalComponentsAndValidity` — now 2026-12-18: main «10,19 ₴», mainNote «газ 7,96 + доставка 2,23», validity «діє з 01.12.2026», stale false.
  - `cardWithoutDataSaysNoData` — main «—», mainNote «немає даних», stale true.
  - `historyNewestFirstWithChange` — months 2026-11 (7.96/2.232) and 2021-06: rows newest first; change only between adjacent months; 2021-06 detail contains «річний 7,96».
  - `oldMetersDecodeWithDefaultSupplier` — 0.6.11 JSON without `supplier` → «Нафтогаз України».
  - `codecRoundTrips`.
- [ ] **Step 2:** `cd hub && ./gradlew --no-watch-fs -q :core:test --tests '*GasTest*'` → FAIL (unresolved).
- [ ] **Step 3:** Implement `Gas.kt` and the `Tarify.kt` additions.
- [ ] **Step 4:** same → PASS; `./gradlew --no-watch-fs -q :core:test` green.
- [ ] **Step 5: Commit** `feat(tarify): gas prices from Minfin in core`.

### Task 2: App — store, fetch, card, history, edit dialog
**Files:** Modify `TarifyStore.kt`, `TarifyActivity.kt`, `TarifyHistoryActivity.kt`.
**Consumes:** Task 1 API.
- `TarifyStore.gas: List<GasMonth>` (prefs key `gas`, newest first, distinct by month).
- `TarifyJob.run`: also `GasFetch.month(current)` and `month(current+1)`; merge into `store.gas`; a gas failure alone does not mark the electricity fetch failed, but is logged.
- Card: `Category.GAS` → `GasModel.card`, unit label «за м³»; «Історія цін ›» for GAS too.
- History: for GAS, rows from `GasModel.history`, `detail` as a second small line; header «🔥 Газ · <supplier> · з ПДВ»; «Ще 12 місяців» loads the 12 months older than the oldest known, not before 2020-01 (then «Це вся історія»).
- Edit dialog: category row gains «газ»; for gas: supplier row (Нафтогаз / Прикарпатенерготрейд), no zoning/voltage/VAT rows; icon list gains 🔥; default name «Газ».
- [ ] **Step 1:** Implement; build (`--no-watch-fs`), check APK timestamp.
- [ ] **Step 2: Commit** `feat(tarify): gas card, history and settings`.

### Task 3: Phone check + changelog
- [ ] Ask before driving the phone; foreground check before every input.
- [ ] Add «Газ» point; card numbers match the Minfin December page; history loads back to 2020-01; editing supplier switches to 7,98.
- [ ] CHANGELOG `## 0.6.12 — <date>`; privacy grep of `git diff main`.
