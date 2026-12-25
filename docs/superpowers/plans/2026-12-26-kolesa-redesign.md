# «Колеса» redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rebuild the «Колеса» home around four vectors (intensity, fact, efficiency, expected) with ₴/$ and capital switches, four detail pages, and a «З Кошелів» list for transport spending with no record.

**Architecture:** Pure logic in `hub/core/.../kolesa` (new `Fact.kt`, `Efficiency.kt`, `Inbox.kt`; additions to `Model.kt`, `Metrics.kt`, `Mileage.kt`, `Forecast.kt`), TDD with kotlin.test. UI stays programmatic: home in `KolesaActivity`, detail pages as modes of `KolesaListActivity` (new `MILEAGE`, `KM`), one new `HeatmapView`.

**Tech Stack:** Kotlin, Android Views (no XML layouts), kotlinx.serialization, JUnit via kotlin.test, Gradle.

**Spec:** `docs/superpowers/specs/2026-12-26-kolesa-redesign-design.md`

## Global Constraints

- Gradle always with `--no-watch-fs`; run from `hub/`.
- Core test command: `./gradlew -q --no-watch-fs :core:test --tests 'ua.wristhub.core.kolesa.*'`; whole: `./gradlew -q --no-watch-fs :core:test :app:assembleDebug`.
- Tests and docs use fictional vehicles, names and sums only («Тест-авто», «Седан»). No real vehicle names, places, people or owner figures anywhere in the repo or commit messages.
- Money: kopecks / US cents as `Long`; dates `"YYYY-MM-DD"`, months `"YYYY-MM"`.
- Old `kolesa.json` files must decode unchanged (new fields have defaults).
- UI copy in Ukrainian; unknown/guessed figures are said, never shown as 0 silently.
- Commits end with the two trailer lines (`Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`, `Claude-Session: https://claude.ai/code/session_01Jyguyo2bMQ3h966VZNJkjw`).

## Review Focus

1. A vehicle with no `boughtOn`, no `buyKm`, and fewer than two odometer points — every new metric must return null/«—», not crash or divide by zero (Tasks 3–5 tests).
2. A record typed in $ only on a day with no rate, viewed in ₴ and in $ — `noRate` counted and said, not added as 0 (Task 2 test).
3. A «Кошелі» transport op already auto-paired with a «Колеса» record by `KPairs` must not appear in «З Кошелів» (Task 7 test).
4. Purchase month with capital on: the bar is clipped, the header average stays spending-only (Task 2 test + Task 8 check).
5. Overdue operation and a km-only operation with unknown speed in the 90-day heatmap: overdue lands on today as warning; undated is counted, not placed (Task 6 test).

---

### Task 1: Model fields

**Files:**
- Modify: `hub/core/src/main/kotlin/ua/wristhub/core/kolesa/Model.kt`
- Test: `hub/core/src/test/kotlin/ua/wristhub/core/kolesa/ModelTest.kt`

**Interfaces:**
- Produces: `Vehicle.estKop: Long? = null`, `Vehicle.estUsdCents: Long? = null`, `Vehicle.estOn: String? = null`; `Kolesa.currency: String = "UAH"`, `Kolesa.withCapital: Boolean = false`, `Kolesa.skipOps: Set<String> = emptySet()`; `val Kolesa.inUsd: Boolean get() = currency == "USD"` (extension in Model.kt).

- [ ] **Step 1: Failing tests** in `ModelTest`:
  - `oldFileDecodesWithDefaults`: decode `{"version":1,"vehicles":[{"id":"v","name":"Тест-авто","kind":"EV"}]}` → `estKop == null`, `currency == "UAH"`, `withCapital == false`, `skipOps.isEmpty()`.
  - `newFieldsRoundTrip`: a `Kolesa` with `estKop = 500_000_00`, `estOn = "2026-03-01"`, `currency = "USD"`, `withCapital = true`, `skipOps = setOf("p:1")` survives `encode`→`decode` equal; `inUsd == true`.
- [ ] **Step 2:** Run core test command. Expected: FAIL (unresolved `estKop`).
- [ ] **Step 3:** Add the fields and `inUsd`.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(kolesa): estimate, currency, capital and skip fields`.

### Task 2: Fact history (`Fact.kt`)

**Files:**
- Create: `hub/core/src/main/kotlin/ua/wristhub/core/kolesa/Fact.kt`
- Test: `hub/core/src/test/kotlin/ua/wristhub/core/kolesa/FactTest.kt`

**Interfaces:**
- Consumes: `SumUsd`, `Metrics` (make `Metrics.sum(k, recs)` and `Metrics.pair(...)` `internal`).
- Produces:
  - `data class FactMonth(val month: String, val groups: Map<Group, SumUsd>, val capital: SumUsd)` with `val total: SumUsd` (groups + capital).
  - `data class FactHeader(val thisMonth: SumUsd, val avg12: SumUsd?)`.
  - `object KFact { fun months(k: Kolesa, vehicleId: String?, today: String, withCapital: Boolean): List<FactMonth>; fun header(k: Kolesa, vehicleId: String?, today: String): FactHeader; fun clipAt(totals: List<Long>): Long? }`.
- Rules: `vehicleId == null` → every vehicle not sold (as `Metrics.owned`); a given id → that vehicle even if sold. Months run from the earliest of (first record, `boughtOn` when `withCapital`) to today's month, every month present (zeros included); empty list when nothing. Groups: spending records (`catId !in {buy, sell}`) by category group. `capital`: when `withCapital`, purchase (`buyKop`/`buyUsdCents` via `pair` on `boughtOn`) in its month + `buy` records in theirs; else zero. `header`: spending only; `avg12` = average of the last 12 **full** months before today's month that fall on/after the first record's month (fewer → average of those; none → null). `clipAt`: 3 × median of non-zero totals, null when fewer than 3 non-zero.

- [ ] **Step 1: Failing tests** (`FactTest`, a fictional EV «Тест-авто» bought `2025-01-10` for `buyUsdCents = 20_000_00`, rate 40.0 on dates used):
  - `monthsAreContinuousFromFirstRecord`: records in 2025-02 and 2025-05, today `2025-06-15` → months `2025-02..2025-06` (5), 2025-03 total `0`.
  - `groupsSplitByCategoryGroup`: charge 1 000 ₴ + insurance 4 000 ₴ in one month → `groups[USE].kop == 1_000_00`, `groups[MANDATORY].kop == 4_000_00`.
  - `capitalOffLeavesPurchaseOut` / `capitalOnAddsPurchaseAndBuyRecords`: with `withCapital = true` the 2025-01 month exists and `capital.usdCents == 20_000_00 + buy record's cents`; off → no 2025-01 month, `capital == SumUsd(0,0,0)`.
  - `usdOnlyNoRateCountsUnknown`: a `usdCents`-less record on a date with no rate → its month `total.noRate == 1`.
  - `headerAverageIsSpendingOnly`: purchase + `buy` record inside the last 12 months do not change `avg12`; `thisMonth` = this month's spending.
  - `headerAvgNullWithoutFullMonths`: first record this month → `avg12 == null`.
  - `clipAtIsThreeMedians`: `[100, 200, 300, 0, 10_000]` → `600`; `[100, 0]` → null.
- [ ] **Step 2:** Run. Expected: FAIL (no `KFact`).
- [ ] **Step 3:** Implement `Fact.kt`.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(kolesa): fact history by month and group`.

### Task 3: Capital kilometre

**Files:**
- Modify: `hub/core/src/main/kotlin/ua/wristhub/core/kolesa/Metrics.kt`
- Test: `hub/core/src/test/kotlin/ua/wristhub/core/kolesa/MetricsTest.kt`

**Interfaces:**
- Produces: `enum class CapitalGap { NO_ESTIMATE, FEW_KM, SOLD }`; `data class CapitalKm(val perKmKop: Long?, val estOn: String?, val gap: CapitalGap?)`; `fun Metrics.capitalPerKmKop(k: Kolesa, vehicleId: String, today: String): CapitalKm`; `fun Metrics.estimateStale(v: Vehicle, today: String): Boolean` (estOn older than 6 months).
- Formula (owned): `(purchase ₴ + buy records ₴ + spent(all) ₴ − estimate ₴) / km`, km = `Mileage.at(today) − buyKm`, else `driven()`; gate `MIN_KM`. Estimate ₴ = `estKop` or `estUsdCents` at `estOn`'s rate (via `pair`). Sold → `gap = SOLD`, `perKmKop = ownership.perKmKop`.

- [ ] **Step 1: Failing tests:**
  - `capitalKmUsesEstimate`: buy 400 000 ₴ at 10 000 km, spending 20 000 ₴, estimate 360 000 ₴, odometer 30 000 → `perKmKop == (400_000_00 + 20_000_00 - 360_000_00) / 20_000` = `300`.
  - `capitalKmWithoutEstimate`: → `perKmKop == null`, `gap == NO_ESTIMATE`.
  - `capitalKmFewKm`: odometer 10 300 → `gap == FEW_KM`.
  - `capitalKmFallsBackToFirstPoint`: no `buyKm`, readings 5 000 and 7 000 → denominator 2 000.
  - `capitalKmSoldUsesOwnership`: sold vehicle → `gap == SOLD`, equals `ownership(...).perKmKop`.
  - `estimateStaleAfterSixMonths`: `estOn = "2026-01-01"`, today `2026-07-02` → true; `2026-06-30` → false.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(kolesa): capital kilometre with an estimated sale price`.

### Task 4: Monthly mileage

**Files:**
- Modify: `hub/core/src/main/kotlin/ua/wristhub/core/kolesa/Mileage.kt`
- Test: `hub/core/src/test/kotlin/ua/wristhub/core/kolesa/MileageTest.kt`

**Interfaces:**
- Produces: `data class MonthKm(val month: String, val km: Long?, val exact: Boolean) { val perDay: Double? }` (km / days in month; current month — days elapsed); `fun Mileage.monthly(k: Kolesa, vehicleId: String, today: String): List<MonthKm>` from the first point's month to today's month.
- Rules: odometer at an instant = linear interpolation between surrounding points (`points()`); month km = value at month end − value at month start (start clamped to the first point, end to the last). `km = null` for months entirely before the first point. After the last point: current month extrapolated with `speed()` (`exact = false`), earlier months past the last point `null`. `exact = true` when there is a point within the month or both neighbouring points lie in the adjacent months.

- [ ] **Step 1: Failing tests:**
  - `monthlyInterpolatesBetweenPoints`: points `2025-01-01 → 10 000`, `2025-03-01 → 15 900` (59 days) → Jan ≈ `3 100` (31/59 × 5 900 rounded), Feb ≈ `2 800`, sum = 5 900.
  - `monthlyNullBeforeFirstAndAfterLast`: last point in 2025-03, today `2025-06-10`, speed unknown → Apr, May `km == null`.
  - `monthlyCurrentMonthExtrapolatedNotExact`: with a known speed → current month `exact == false`, `km != null`.
  - `monthlyEmptyWithOnePoint`: a single point → `km` of its month `0` or null; never throws.
  - `perDayUsesDaysInMonth`: Feb 2025 km 2 800 → `perDay == 100.0`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(kolesa): monthly mileage by interpolation`.

### Task 5: Efficiency series (`Efficiency.kt`)

**Files:**
- Create: `hub/core/src/main/kotlin/ua/wristhub/core/kolesa/Efficiency.kt`
- Test: `hub/core/src/test/kotlin/ua/wristhub/core/kolesa/EfficiencyTest.kt`

**Interfaces:**
- Consumes: `Mileage.monthly` (Task 4), `KFact.months` (Task 2).
- Produces: `data class RollKm(val month: String, val cleanKop: Long?, val fullKop: Long?, val months: Int)`; `data class P100Month(val month: String, val liters: Double?, val kwh: Double?)`; `object KEfficiency { fun rolling(k: Kolesa, vehicleId: String, today: String): List<RollKm>; fun per100Monthly(k: Kolesa, vehicleId: String, today: String): List<P100Month> }`.
- Rules: for each month M, the window = up to 12 months ending at M **that have known km**; clean = spending without OWNERSHIP group; full = all spending (no capital). Null when window km < `Metrics.MIN_KM`. `months` = window size (UI says «за N міс.» when < 12). `per100Monthly`: per month, qty of fuel/charge records with `km` in that month over the km between consecutive such records (same method as `Metrics.rate` but per month); null when < 2 records reach into it.

- [ ] **Step 1: Failing tests:**
  - `rollingSkipsUnknownKmMonths`: a month with `km == null` contributes neither spending nor km.
  - `rollingNullBelowMinKm`: window with 300 km → both null.
  - `rollingCountsWindowMonths`: 4 known months → `months == 4`.
  - `rollingCleanLeavesOwnershipOut`: an `acc`-like OWNERSHIP category record raises `fullKop` only.
  - `per100MonthlyFromConsecutiveCharges`: charges 2025-02-01 (10 000 km), 2025-02-15 (10 500 km, 85 kWh) → Feb `kwh == 17.0`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(kolesa): rolling kilometre and monthly consumption`.

### Task 6: Expected quarter and forecast-only months

**Files:**
- Modify: `hub/core/src/main/kotlin/ua/wristhub/core/kolesa/Forecast.kt`
- Test: `hub/core/src/test/kotlin/ua/wristhub/core/kolesa/KForecastTest.kt`

**Interfaces:**
- Produces: `data class DayLoad(val kop: Long, val unknown: Int, val overdue: Boolean)`; `data class Quarter(val sumKop: Long, val events: Int, val unknown: Int, val undated: Int, val days: Map<String, DayLoad>, val nearest: List<Soon>, val start: String)`; `fun KForecast.quarter(k: Kolesa, vehicleId: String?, today: String): Quarter`; `fun KForecast.ahead(k: Kolesa, vehicleId: String?, today: String): List<KMonth>` (= `months()` filtered to today's month and later, `factKop` zeroed).
- Rules: window 90 days from today; `sumKop = window(…, 90)`; days from `Dues.next` per op (overdue → today, `overdue = true`) and open deal payments dated ≤ end (overdue → today); unknown-sum ops add to `unknown` of their day; ops with `Dues.of(...).date == null` → `undated`; `events` = dated ops + payments; `nearest = soon(...).take(3)`; `start` = Monday of today's week.

- [ ] **Step 1: Failing tests:**
  - `quarterPlacesOpsOnDueDays`: an op due in 20 days with estimate 700 ₴ → `days[that date].kop == 700_00`, `events == 1`.
  - `quarterOverdueLandsOnToday`: overdue op → `days[today].overdue`.
  - `quarterCountsUndated`: km-only op, no speed → `undated == 1`, not in `days`.
  - `quarterUnknownSum`: op without estimate or history → `days[d].unknown == 1`, `unknown == 1`.
  - `quarterStartsOnMonday`: today `2026-12-24` (Thu) → `start == "2026-12-21"`.
  - `aheadHasNoFact`: every `KMonth` from `ahead` has `factKop == 0` and month ≥ today's.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(kolesa): 90-day expected quarter and forecast-only months`.

### Task 7: «З Кошелів» candidates (`Inbox.kt`)

**Files:**
- Create: `hub/core/src/main/kotlin/ua/wristhub/core/kolesa/Inbox.kt`
- Test: `hub/core/src/test/kotlin/ua/wristhub/core/kolesa/InboxTest.kt`

**Interfaces:**
- Consumes: `ua.wristhub.core.koshel.{Koshel, BankOp, AppRecord, KPairs, KClassify, Link, OpMark}`.
- Produces: `data class InboxOp(val opId: String, val date: String, val kop: Long /* > 0 */, val title: String, val catId: String)`; `object KolesaInbox { val CATEGORIES: Set<String>; fun catFor(category: String, kind: Kind): String; fun candidates(kolesa: Kolesa, koshel: Koshel, records: List<AppRecord>, vehicleId: String, today: String): List<InboxOp>; fun link(koshel: Koshel, opId: String, recId: String): Koshel }`.
- Rules: `CATEGORIES = {transport.fuel, transport.use, transport.service, transport.mandatory, transport.credit}`. Candidate: `op.kop < 0`; `KPairs.pair(koshel, records, today).byOp[op.id] == null`; no `Link` for the op at all; final category = `KClassify.category(koshel, op, null)` ∈ CATEGORIES; mark not ignored; not in `kolesa.skipOps`; date in [vehicle `boughtOn` or its first record's date, `soldOn` or today]. Sorted newest first. `catFor`: fuel → `charge` for EV, else `fuel`; use → `park`; service → `repair`; mandatory → `insurance`; credit → `credit`. `link` adds `Link(opId, "kolesa:$recId", true)`, replacing an existing link of that op. Title = `counter` if not blank, else `description`.

- [ ] **Step 1: Failing tests** (fictional ops, descriptions like «СТО Тест»):
  - `serviceOpWithoutRecordIsCandidate`: op −1 600 ₴ marked `transport.service` → one `InboxOp(kop = 1_600_00, catId = "repair")`.
  - `pairedOpIsNotCandidate`: a «Колеса» record of the same sum/date passed as an `AppRecord` that `KPairs` pairs → empty.
  - `linkedOrSkippedOrIgnoredAreNot`: three ops — linked, in `skipOps`, mark ignored → empty.
  - `refundsAndOtherCategoriesAreNot`: `kop > 0` transport op and a `food.*` op → empty.
  - `outsideOwnershipIsNot`: op before `boughtOn` and after `soldOn` → empty.
  - `catForMapsByKind`: `catFor("transport.fuel", Kind.EV) == "charge"`, `Kind.ICE → "fuel"`.
  - `linkReplacesOldLink`: `link(k, "p:1", "r9").links.single { it.opId == "p:1" }.ref == "kolesa:r9"`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS; then the whole core suite `./gradlew -q --no-watch-fs :core:test` — PASS.
- [ ] **Step 5:** Commit `feat(kolesa): transport spending from Кошелі with no record`.

### Task 8: Home rebuild (app)

**Files:**
- Create: `hub/app/src/main/kotlin/ua/wristhub/HeatmapView.kt`
- Modify: `hub/app/src/main/kotlin/ua/wristhub/KolesaActivity.kt`, `KolesaForms.kt` (helper `KFmt.money(k, s: SumUsd)` / `KFmt.moneyKop(k, kop, today)` honouring `k.inUsd`)

**Interfaces:**
- Consumes: Tasks 1–6.
- Produces: `class HeatmapView(ctx) : View` with `data class Cell(val value: Float, val state: State)`, `enum State { NORMAL, OUTLINE, WARN, MUTED, UNKNOWN }`, `var rows: List<List<Cell?>>`, `var rowLabels: List<String>`, `var colLabels: List<String>`, `var onTap: ((row: Int, col: Int) -> Unit)?`. `KolesaListActivity.open(c, mode, vehicleId, month: String? = null)` (Task 9 adds the param; call sites here pass it).

- [ ] **Step 1:** Header row under the tabs: pill pair «₴ | $» (writes `currency`) and, when the spec's condition holds (purchase or `buy` records; not for sold), «капітальні» `ui.switch` (writes `withCapital`).
- [ ] **Step 2:** Card 1 per spec (odometer/km per day → `MILEAGE`; consumption; kilometre clean/full or capital+estimate age/«впиши орієнтовну ціну продажу» → `KM`; «—» hint opens `KForms.vehicle`). «Усі»: one row per owned vehicle (name, odometer, km/day, clean km; tap → `store.setVehicle(id)`).
- [ ] **Step 3:** Fact card: header «цей місяць … · сер. …/міс» (+ «без капітальних» when the switch is on), `MonthBarsView` bars from `KFact.months` stacked by group colours (capital as its own colour), clipped at `KFact.clipAt` with the value drawn; `yearLabels` when > 24 months; `onTap = { m -> KolesaListActivity.open(this, RECORDS, id, m) }`; header tap → `RECORDS`.
- [ ] **Step 4:** Expected card from `KForecast.quarter`: sum (+ «ще N без суми», «N без дати»), events, 3 nearest rows (current `soon` row look), `HeatmapView` 7 × 13 (MUTED before today, WARN overdue, OUTLINE unknown-only); tap → `PLAN`.
- [ ] **Step 5:** Keep quick add; remove `money()`, `months()`, `links()`; sold vehicle = ownership card + fact card.
- [ ] **Step 6:** `./gradlew -q --no-watch-fs :app:assembleDebug` — Expected: BUILD OK. Install on the emulator (AVD `wristhub`, port 5560) with a fictional data file; screenshot home for «one vehicle», «Усі», sold; ₴ and $; capital on/off.
- [ ] **Step 7:** Commit `feat(kolesa): four-vector home with ₴/$ and capital switches`.

### Task 9: Detail pages, estimate field, «З Кошелів» (app)

**Files:**
- Modify: `hub/app/src/main/kotlin/ua/wristhub/KolesaListActivity.kt`, `KolesaForms.kt`

**Interfaces:**
- Consumes: Tasks 1–8; `KoshelStore(ctx).load()`, `.records(k)`, `.update { }`; `Lab.on(ctx, "koshel")` (or the existing Lab check used elsewhere).
- Produces: modes `MILEAGE = "mileage"`, `KM = "km"`; `EXTRA_MONTH`; `DEALS` opens `PLAN` scrolled to deals; `KForms.record(..., prefill: Rec? = null, saved: (Rec) -> Unit = {})`.

- [ ] **Step 1: «Записи»:** fact chart on top (same data/colours as home; tap scrolls to the month section; `EXTRA_MONTH` scrolls on open); month totals follow `withCapital`; readings moved out; «З Кошелів: N без запису» section when «Кошелі» are on — rows with «+ запис» (opens `KForms.record` prefilled from `InboxOp`: date, sum, `place = title`, `catId`; on save → `KoshelStore.update { KolesaInbox.link(it, opId, rec.id) }`) and «не авто» (adds to `skipOps`).
- [ ] **Step 2: «Пробіг»:** `HeatmapView` years × 12 from `Mileage.monthly` (value km/day, UNKNOWN for null), km-per-month bars, totals (since purchase, 90-day and lifetime km/day), «+ пробіг», readings list.
- [ ] **Step 3: «Кілометр»:** three tiles (clean, full, capital with gap text), rolling chart (two series from `KEfficiency.rolling`, «за N міс.» note), per-100 by month, group structure bars (`Metrics.byGroup`, ₴/$ + share).
- [ ] **Step 4: «План»:** forecast chart from `KForecast.ahead` on top (+ «ще N операцій без суми»), operations list, deals section (today's `deals()` content).
- [ ] **Step 5: Vehicle form:** «Орієнтовна ціна продажу — ₴ або $» (`BuildsForms.twin`) shown when not sold; saving a changed value sets `estOn = today`.
- [ ] **Step 6:** `./gradlew -q --no-watch-fs :core:test :app:assembleDebug` — Expected: PASS / BUILD OK. Emulator walk-through of every page in ₴ and $, «З Кошелів» with a fictional Кошелі file (create record → row disappears, link written; «не авто» → row disappears).
- [ ] **Step 7:** Commit `feat(kolesa): detail pages, estimate and records from Кошелі`.

### Task 10: Docs

**Files:**
- Modify: `hub/core/src/main/kotlin/ua/wristhub/core/kolesa/KolesaGuide.kt`, `README.md`, `README.uk.md`, `CHANGELOG.md` (section `0.18.0`)

- [ ] **Step 1:** Update help text and READMEs for the four vectors, switches, estimate, «З Кошелів»; CHANGELOG `0.18.0` entry.
- [ ] **Step 2:** Exact-case privacy grep of `git diff main...HEAD` and commit messages for owner terms (vehicle names, places, people) — Expected: no hits.
- [ ] **Step 3:** `./gradlew -q --no-watch-fs :core:test :app:assembleDebug` and `npm test` — Expected: all pass.
- [ ] **Step 4:** Commit `docs(kolesa): four vectors in help, README, CHANGELOG`.
