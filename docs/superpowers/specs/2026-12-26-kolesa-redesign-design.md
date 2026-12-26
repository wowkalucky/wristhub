# «Колеса» redesign — four vectors

## Intent

The «Колеса» home is a pile of tiles, a mixed chart (6 months of fact + 11 of forecast) and three buttons at the bottom.
The owner wants to see the vehicle's pulse along four control vectors, each with its own page to go deeper:

| Vector | Question | Detail page |
|---|---|---|
| Intensity | is the car standing or driving | «Пробіг» |
| Fact | what was spent — now and over the whole history | «Записи» |
| Efficiency | what a kilometre costs | «Кілометр» |
| Expected | what is coming — planning and reminders | «План» |

The home shows the pulse and leads deeper; it no longer needs the «Записи / План / Домовленості» buttons.

Also found: spending marked as transport in «Кошелі» never reaches «Колеса» unless someone types a record (a rim
repair paid by card sat in «Кошелі» only). The redesign closes that gap.

## Goals

- Home: header switches (₴/$, capital), one technical+economic card, a fact card, an expected-quarter card, quick add.
- Fact and forecast are separate charts: the whole history of fact on the home, 12 months of forecast on «План».
- A ₴ ⇄ $ switch for every sum and chart in «Колеса».
- A capital switch (as in «Будови») that also works for a vehicle still owned, through an estimated sale price.
- Four detail pages, each starting with its chart.
- «Кошелі» transport spending with no «Колеса» record shows up on «Записи» and becomes a record in one tap.

## Non-goals

- Day-level «standing or driving»: the odometer is known only from readings and records with km, so the finest
  honest grain is the month.
- Car telemetry / vendor APIs, budgets, new record categories.
- Changing how «Кошелі» count anything.

## Anti-goals

- A forecast bar that looks like money already spent.
- A number computed from a guess without saying so (unknown sums, missing rates, months with no odometer data are said).
- Purchase dwarfing every other month so the fact chart becomes unreadable.

## Decisions

### Data (core `kolesa/Model.kt`)

- `Vehicle` gets `estKop: Long?`, `estUsdCents: Long?`, `estOn: String?` — the owner's estimated sale price now and the
  date it was set. Edited in the vehicle form, only while the vehicle is not sold. Old files decode (defaults null).
- `Kolesa` gets `currency: String = "UAH"` (`"UAH" | "USD"`) and `withCapital: Boolean = false` — the two header switches,
  remembered.
- `Kolesa` gets `skipOps: Set<String> = emptySet()` — «Кошелі» operation ids the owner said are not about a vehicle
  (hidden from the «З Кошелів» list only; «Кошелі» numbers do not change).
- «Подвійний облік у USD» stays as it is: it decides whether the second currency is shown under a sum. The new switch
  decides which currency is the main one.

### Currency

- A record's $ is its typed $ or its day's rate (`RateBook.usd`), as today. A purchase/sale/estimate: typed $ or its
  date's rate. Forecast sums: today's rate.
- Whatever has no rate is left out of the $ figure and said («без частини курсів»), never counted as 0 silently.

### Capital

- Capital = the purchase (`buyKop`/`buyUsdCents`) plus records in category `buy` («Купівля»: delivery, restoration,
  certification…), minus the sale or the estimate.
- Switch off: everything as now — purchase and `buy` records out of spending.
- Switch on:
  - the fact chart includes the purchase (in its month) and `buy` records;
  - the kilometre tile shows the capital kilometre:
    `(purchase + buy records + all spending − estimate) / (odometer now − buyKm)`;
  - no estimate → «—» and «впиши орієнтовну ціну продажу» (tap opens the vehicle form);
  - a sold vehicle uses its sale instead of the estimate — that is today's `Metrics.ownership`.
- The estimate's age is shown next to the capital kilometre («оцінка від 03.2026»); older than 6 months → muted hint
  to update it.
- The switch shows only when the vehicle (or any owned one for «Усі») has a purchase or `buy` records.

### Home

```
[Седан] [Усі]                     ₴|$   капітальні ◯
┌───────────────────────────────────────────────┐
│ ОДОМЕТР ≈ 41 200 км     │  КІЛОМЕТР 1,62 ₴     │
│ ≈ 38 км/день  ›         │  повний 2,05 ₴  ›    │
│ 17,1 кВт·год/100 км     │                      │
└───────────────────────────────────────────────┘
┌ ФАКТ ›   цей місяць 2 900 ₴ · сер. 5 400/міс ─┐
│ ▂▁▃█▂▁▂▃▁▂▅▁▂▃▁▂▁▂▃   уся історія, тап = місяць │
└───────────────────────────────────────────────┘
┌ ОЧІКУВАНІ · 90 ДНІВ ›  ≈ 8 600 ₴ · 5 подій ───┐
│ heatmap 13 тижнів × 7 днів                      │
│ 12.01  Фільтр салону          ≈ 700 ₴           │
│ 03.02  Страхування            ≈ 5 900 ₴         │
│ лют    Перевзування           сума ?            │
└───────────────────────────────────────────────┘
[+ зарядка] [+ витрата] [+ пробіг]
```

(Figures are illustrative.)

- **Card 1** — left, technical: odometer, km/day (tap → «Пробіг»), consumption per 100 km. Right, economic: the
  kilometre — clean as the big figure, full below; with capital on, the capital kilometre is the big figure and clean
  below. Tap → «Кілометр».
- **Fact card** — the header (tap → «Записи») says this month's spending and the monthly average over the last 12 full
  months. The chart: fact only, every month from the first record or the purchase to this month, stacked by group
  colour. Tap on a month → «Записи» scrolled to that month. More than 24 months → year labels (as `MonthBarsView`
  already does). A month taller than 3× the median of non-zero months is clipped with its value written on top (the
  purchase month with capital on).
- **Expected card** — the next 90 days: the ₴/$ sum (`KForecast.window(…, 90)`), the number of events (operation dues and
  deal payments, overdue included), «ще N без суми» when there are, the three nearest from `KForecast.soon`, and a
  heatmap: 13 columns (weeks from this week's Monday) × 7 rows (Mon..Sun). A day's colour grows with the sum due that
  day (operations + payments; fuel/charging average is not placed on days). A day with only unknown-sum events: outlined.
  Overdue events count into today and colour it as warning. Tap anywhere → «План».
- Quick add stays as now.
- The bottom «Записи / План / Домовленості» row goes away.
- A sold vehicle: the ownership card (as now; with capital on it is the same figure) and the fact card.
- **«Усі»**: card 1 becomes one row per owned vehicle (name, odometer, km/day, clean kilometre; tap → that vehicle's
  tab); fact and expected cards aggregate every owned vehicle, as `money()`/`soon()`/`months()` already do.

### «Пробіг» (intensity)

- New core `Mileage.monthly(k, vehicleId, today): List<MonthKm>` with `MonthKm(month, km: Long?, exact: Boolean)`:
  km at month end minus km at month start, both **linearly interpolated** between odometer points; `exact` when points
  exist on both sides within that month or the next/previous one; months before the first point or after the last
  one → `km = null` (the current month may extrapolate at `Mileage.speed`, marked not exact).
- Page: a heatmap years × 12 months, cell colour = km/day for that month; unknown months grey; tap a cell → its figure.
  Below: km per month bars, total since purchase, km/day for the last 90 days and since purchase, «+ пробіг», then the
  readings list (readings move here from «Записи»).

### «Записи» (fact)

- The same chart as the home's fact card on top (tap → scroll to the month); then month sections as now (readings
  removed — they live on «Пробіг»).
- **«З Кошелів: N без запису»** (only when «Кошелі» are on in Lab and hold operations):
  - candidates: «Кошелі» operations whose final category is `transport.fuel`, `transport.use`, `transport.service`,
    `transport.mandatory` or `transport.credit`; not covered by any link or automatic pair to a `kolesa:`/`kolesa-buy:`
    record as «Кошелі» compute it; not in `skipOps`; not ignored in «Кошелі»; dated on or after this vehicle's
    `boughtOn` (no `boughtOn` → its first record) and not after its sale.
  - the list: date, sum, description; per row «+ запис» and «не авто».
  - «+ запис» opens the record form prefilled: date, sum, place = the operation's description, category mapped
    (`transport.fuel` → `charge` for EV, else `fuel`; `transport.use` → `park`; `transport.service` → `repair`;
    `transport.mandatory` → `insurance`; `transport.credit` → `credit`), vehicle = the tab's. On save «Колеса» write the
    record and «Кошелі» get a confirmed link `{opId, ref: "kolesa:<recId>"}`, so nothing is counted twice.
  - «не авто» adds the id to `skipOps`.
  - On «Усі» the list is not shown (the vehicle is unknown); a vehicle's own «Записи» shows it.

### «Кілометр» (efficiency)

- Tiles: clean, full, capital (as defined above) per km.
- A chart by month of the rolling 12-month kilometre: spending in the trailing 12 months / km in the trailing 12 months
  (from `Mileage.monthly`), clean and full as two series; months with unknown km left blank.
- Consumption per 100 km by month (litres and/or kWh), from records with `qty` and `km`.
- Structure: spending by group for the whole ownership (`Metrics.byGroup`), as horizontal bars with ₴/$ and share.

### «План» (expected)

- On top: the 12-month forecast chart (operations, fuel/charging average, deal payments — the expected half of today's
  `months()` chart) with «ще N операцій без суми».
- Then the operations list as today, then the deals section (what «Домовленості» shows today). The `DEALS` mode opens
  «План» scrolled to the deals section; the separate page goes.

### Everything else

- `KolesaGuide.help`, README (en/uk), CHANGELOG updated; version 0.18.0.
- Tests use fictional vehicles and sums only.

### Calls made after the builder check (the author's, not the owner's)

- **Capital and «Усі».** The capital kilometre is strictly per vehicle (`capitalPerKmKop(k, vehicleId, today)`). On «Усі»
  the per-vehicle rows always show the clean kilometre; the capital switch there affects only the fact chart.
- **Header figures.** «цей місяць» and «сер./міс» are always spending only (purchase and `buy` records out), whatever
  the switch; with capital on the header adds «без капітальних». «Записи» month totals follow the switch, like the chart.
- **Sold vehicles.** The ownership card is shown always (it is capital by nature); the capital switch is hidden for a
  sold vehicle.
- **Kilometre denominators.** Capital kilometre: `odometer now − buyKm`; without `buyKm` — the first odometer point
  (as `driven()` does). `Metrics.MIN_KM` (500) gates it like the others. Rolling 12-month kilometre: only months with
  known km count (their spending and their km both); the window may be shorter than 12 months until there are 12
  known months, said as «за N міс.»; blank while the known km in the window < `MIN_KM`.
- **«З Кошелів».** Only outflows (`kop < 0`); refunds and zero sums are not candidates. The count is per vehicle. An
  operation inside two vehicles' ownership periods shows on both; «+ запис» or «не авто» settles it for all. The
  candidates come from a core function taking both stores — `KolesaInbox.candidates(kolesa, koshelEntries, vehicleId)`
  over the «Кошелі» entries with their final category and pairing as `KoshelStore` already computes them.
- **Heatmap placement.** Days come from `Dues.next` (km-only operations already get a projected date from
  `Mileage.speed`); operations with no date are not placed, but counted and said («N без дати»). Days of the current
  week before today are muted. The window sum stays `KForecast.window` — payments beyond 90 days are not in it.

## Approaches

1. **Re-layout inside the existing activities** (chosen): home rebuilt in `KolesaActivity`, detail pages as modes of
   `KolesaListActivity` (plus two new modes «Пробіг», «Кілометр»), new core functions next to `Metrics`/`Mileage`/
   `KForecast`. Matches how «Будови» and «Кошелі» are built; smallest new surface.
2. One activity per vector — cleaner files, but four near-identical page shells and manifest entries.
3. A single scrolling home with expandable sections — no navigation, but the pulse drowns again; rejected by the
   intent.

## Left to the builder

- Colours of groups and heatmap ramps (reuse `ui.accent`/`ui.ok`/`ui.warn` and the group colours where they exist).
- Whether «Кілометр» gets a new small line view or reuses `MonthBarsView` cumulative drawing.
- Exact copy of hints, within the Ukrainian tone of the app.
