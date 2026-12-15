# Boxes: icon, shortcut, compact month, garage tab — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Own donut icon + pinnable shortcut for «Бокси», a compact month page, a standard share icon, and a «Гараж» tab (reconciliation against the supplier's receipt balance) that replaces the yearly report.
**Architecture:** Core adds garage rows, period box totals, all-box payment days and a per-month supplier balance (JUnit). App adds vector icons, the shortcut, re-lays the month card/rows, and a GARAGE mode in `BoxActivity` reusing its levels, charts, calendar and PNG rendering.
**Tech Stack:** Kotlin, Android Views/Canvas (programmatic), vector drawables, kotlinx.serialization, kotlin.test.
**Spec:** docs/superpowers/specs/2026-12-15-boxes-garage-design.md

## Global Constraints
- No personal data in repo/fixtures/copy: «Бокс N» only; no names, account/consumer numbers, address, garage number. Payment notes never on the share image.
- Running balance from the start of history; + = debt, − = overpayment.
- Box colours from `BoxPalette`; icon hues `#FFC940` → `#FF7A1A`, 108dp canvas / 66dp safe zone.
- Re-import and reopen keep `supplierBalanceKop`.
- Build debug with `./gradlew --no-watch-fs …` and confirm the APK timestamp changed (stale-APK lesson).

## Review Focus
- Month with adjustments: garage charged/balance equals Σ box `running` (no phantom Δ).
- Payments dated before the first sheet / in a month without a sheet land in the next row's balance.
- Open month with no preview (problems): no forecast row, no crash.
- Cabinet map missing a month: no kWh mismatch.
- Ledger JSON from 0.6.8 (no `supplierBalanceKop`) still decodes; reopen of a month keeps the receipt.

---

### Task 1: Core — supplier balance, garage rows, period box totals
**Files:** Modify `hub/core/src/main/kotlin/ua/wristhub/core/boxes/Boxes.kt`; Test `hub/core/src/test/kotlin/ua/wristhub/core/boxes/GarageTest.kt`, extend `RestoreTest.kt`

**Produces:**
- `MonthSheet.supplierBalanceKop: Long? = null`
- `data class GarageRow(val month: String, val totalKwh: Int, val cabinetKwh: Int?, val boxesKwh: Int, val techKwh: Int, val billKop: Long, val feesKop: Long, val chargedKop: Long, val paidKop: Long, val balanceKop: Long, val supplierBalanceKop: Long?, val deltaKop: Long?, val deltaStarts: Boolean, val kwhMismatch: Boolean, val forecast: Boolean)`
- `data class GarageBoxRow(val box: Box, val kwh: Int, val chargedKop: Long, val paidKop: Long, val balanceKop: Long)`
- `Boxes.garage(l: Ledger, months: List<String>, cabinet: Map<String, Int>, preview: MonthSheet? = null): List<GarageRow>`
  - rows only for months that have a sheet (closed/restored) or equal `preview.month` (forecast=true);
  - chargedKop = Σ over all boxes (technical included) `charge(sheet, id)` + Σ sheet.adjustments.kop; billKop = Σ kop; feesKop = Σ positive techAssign;
  - paidKop = payments dated in that month; balanceKop = Σ charged of all sheets ≤ month − Σ payments with date ≤ month end (carries payments before/between sheets);
  - boxesKwh = Σ deltas of non-technical boxes (non-null) or, for restored sheets, Σ kwh of non-technical boxes; techKwh = total − boxesKwh;
  - kwhMismatch = (cabinet[month] != null && != totalKwh) || boxesKwh > totalKwh;
  - deltaKop = balance − supplier when supplier != null && !forecast; deltaStarts = deltaKop != 0 && previous row that has a deltaKop (if any) had 0.
- `Boxes.garageBoxes(l: Ledger, months: List<String>, preview: MonthSheet? = null): List<GarageBoxRow>` — per non-technical box: Σ kwh, Σ charged, Σ paid over window from `statement`, balance = last row's balanceKop.
- `Boxes.paymentDays(l: Ledger): Map<String, Long>` — all boxes.
- `Boxes.setSupplierBalance(l: Ledger, month: String, kop: Long?): Ledger`
- `reopen` and `Restore.apply` preserve `supplierBalanceKop`.

- [ ] **Step 1: Failing tests** in `GarageTest` (fixture: boxes b1, b2 + technical t; three closed months, one with an adjustment pair +300/−300, one with techAssign on b1; payments incl. one dated before the first sheet; cabinet map missing one month):
  - `chargedIsAllBoxChargesWithFeesAndAdjustments`
  - `balanceIsRunningAndMatchesSumOfBoxRunning` — for each month, garage balance == Σ over boxes (incl. t) of `running(...).last` charged−paid … (use `Boxes.balance` per box summed)
  - `paymentBeforeFirstSheetCountsInFirstRow`
  - `kwhSplitAndMismatch` — cabinet ≠ total flags; missing cabinet does not; boxes > total flags
  - `deltaAndStart` — supplier set on months 1 and 3: Δ0 then Δ≠0 → deltaStarts only on month 3; null supplier → deltaKop null
  - `forecastRowHasNoDelta` — preview month row forecast=true, deltaKop null even if a value is set
  - `garageBoxesSumsWindow`
  - `paymentDaysAllBoxes`
  - `setAndClearSupplierBalance`; `reopenKeepsSupplierBalance`
  - `oldJsonWithoutSupplierBalanceDecodes`
  - in `RestoreTest`: `reimportKeepsSupplierBalance`
- [ ] **Step 2:** `cd hub && ./gradlew --no-watch-fs -q :core:test --tests '*GarageTest*' --tests '*RestoreTest*'` → FAIL (unresolved).
- [ ] **Step 3:** Implement in `Boxes.kt` / `Restore.apply`.
- [ ] **Step 4:** same command → PASS; `./gradlew --no-watch-fs -q :core:test` green.
- [ ] **Step 5: Commit** `feat(boxes): garage reconciliation rows and supplier balance in core`.

### Task 2: Icons and shortcut
**Files:** Create `hub/app/src/main/res/drawable/ic_boxes_foreground.xml`, `res/mipmap-anydpi-v26/ic_boxes.xml`, `res/drawable/ic_share.xml`; Modify `MainActivity.kt` (hub row icon), `BoxesActivity.kt` (header icon, ⚙ «Ярлик на робочий стіл»), `AndroidManifest.xml` (BoxesActivity exported with action `ua.wristhub.BOXES`), `res/values/strings.xml` (`boxes_label` = «Бокси»)

- Donut: 5 stroked arcs on r=26 circle, stroke 7, gaps ~8°, lengths e.g. 100°/80°/70°/60°/50° (sum + gaps = 360°), colours `#FFC940`, `#FFB733`, `#FFA226`, `#FF8E1F`, `#FF7A1A`; empty centre.
- Shortcut: `ShortcutInfo` id `boxes-pin`, intent `BoxesActivity` action `ua.wristhub.BOXES` + CLEAR_TASK. In `BoxesActivity.onCreate`: if `!Lab.on(this, "boxes")` and launched with that action → start `MainActivity`, finish.
- `ic_share`: Material «share» path, tint `ui.muted`.
- [ ] **Step 1:** Implement; build (`--no-watch-fs`), check APK timestamp.
- [ ] **Step 2: Commit** `feat(boxes): donut icon, pinnable shortcut, share icon asset`.

### Task 3: Compact month page
**Files:** Modify `BoxesActivity.kt` (`show()` first card, `refreshPreview()`), remove `share(year)` and the yearly button.
- First card: total row = label (weight 1) · ⟳ · field (right-aligned text, gravity END); add «Рахунок … ₴» row (closed/restored: «Разом … ₴» with the same suffix notes); tap → `BoxActivity.openGarage(this, key)`.
- Box row line 1: dot · name › (weight 1) · `kwhText` = `own(+tech)*` (`own = kwh − techKwh`; no «(+…)*» when tech 0) + « кВт·год» · sum (bold, «≈ » as now). Line 2: reading pill/«пок. N» · «опл. …» (weight 1) · right small muted «12% · тех. 8,40».
- Technical box: line 1 «Технічне» · kWh · sum; line 2 «втрати, штрафи · на Б1, Б2» / «нікому не призначено».
- Keep «у т.ч. штрафи й послуги», «перерахунок» lines (12sp) under the two lines.
- Footer: `* (+N) — очікуване технічне: частка втрат лічильника, уже в сумі · % — частка суми місяця · тап по боксу — показник і оплата` (closed: «технічне»).
- [ ] **Step 1:** Implement; build; commit `feat(boxes): compact month page, bill on top, no yearly report button`.

### Task 4: Garage tab in BoxActivity
**Files:** Modify `BoxActivity.kt`
**Consumes:** Task 1 API, Task 2 `ic_share`, `ic_boxes`.
**Produces:** `BoxActivity.openGarage(ctx, month: String)`; constant `GARAGE = "__garage"` as `boxId`.
- Tabs row: «Гараж» pill first (with small `ic_boxes`), then boxes.
- Header: «Гараж», balance now (incl. forecast), share icon (`ic_share`) for both garage and box. Below: «за квитанцією MM.YYYY: … · Δ …» for the latest month with a receipt and Δ≠0.
- Charts: kWh → stacked bars by box (reuse `BoxesActivity.monthBars` logic: move it to a shared helper in `BoxesStore.kt` or a new `BoxCharts.kt`); ₴ → bars of garage charged + `Cumulative(charged, paid)` garage; month level → split «рахунок / штрафи / оплачено».
- Calendar: `Boxes.paymentDays(l)`; month level list «дд.мм · Бокс N · сума» (+note on screen only).
- Reconciliation card: month level → block with rows + «За квитанцією: … (тап)» dialog (amount + борг/переплата, Зберегти/Очистити → `setSupplierBalance`), hidden for forecast; year/all → table (horizontal scroll if needed), mismatch/Δ cells in `ui.warn`, «тут з'явилась розбіжність» marker, tap row → month.
- Boxes-for-period card (`garageBoxes`), tap → that box tab.
- Report render: title «Гараж · <період>», end balance (ours + receipt), charts, tables, payments (all-level: grouped per month), footer.
- [ ] **Step 1:** Implement; build; commit `feat(boxes): garage tab with reconciliation and share`.

### Task 5: Phone check + changelog
- [ ] Ask the owner before driving the phone; guard every input with the foreground check.
- [ ] Check: hub icon; pin shortcut → opens «Бокси»; month page layout, star footer, «Рахунок» → Гараж; Гараж at month/year/all, kWh/₴; enter + clear a receipt, Δ; share image (no notes, no personal data); box share icon.
- [ ] CHANGELOG `## 0.6.9 — <date>` at release time; privacy grep of `git diff main`.
