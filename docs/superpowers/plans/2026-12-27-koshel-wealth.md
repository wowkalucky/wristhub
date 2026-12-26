# «Кошелі» wealth, resilience, burn rate — Implementation Plan (release A)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** «Кошелі» show what the family owns (liquid + objects at market value), how long the liquid reserves last at the full and basic cost of life, and how much of the income is eaten.

**Architecture:** Pure logic in `hub/core/.../koshel` (`Wealth.kt`, `Reserve.kt`; model additions; Monobank balances and jars in `Mono.kt`), object estimates added to `oseli/Model.kt` and `builds/Model.kt`. The app reads the three domain stores (as for records), saves balances on sync, adds two home cards, a «Статки» screen and settings.

**Tech Stack:** Kotlin, Android Views (programmatic), kotlinx.serialization, kotlin.test.

**Spec:** `docs/superpowers/specs/2026-12-26-koshel-wealth-design.md`

## Global Constraints

- Gradle from `hub/` with `--no-watch-fs`; core tests `./gradlew -q --no-watch-fs :core:test`, app `:app:assembleDebug`.
- Fictional data only in tests, docs, commits (no real names, banks' masked numbers of the owner, sums, objects).
- Old `koshel.json`, `oseli.json`, `remonty.json` decode unchanged (new fields default); `KoshelCodec.VERSION` stays 1.
- Money in kopecks / cents (`Long`), dates `YYYY-MM-DD`, months `YYYY-MM`, epoch seconds for Mono times.
- Hand values stale after 90 days, object estimates after 182 days.
- «Сховати доходи» hides «Статки», reserves and burn rate.
- Commit trailers as usual.

## Review Focus

1. A credit card with balance below its limit (debt) lowers liquid total; liquid ≤ 0 → «запасів немає», no division by zero (Task 4 test).
2. An object with only `estUsdCents` and no rate today → listed «без курсу», not counted as 0 (Task 3 test).
3. Two objects with the same name in «Будови» and «Оселі» → both listed, flagged as possible double count (Task 3 test).
4. Months with income but no spending data (statement only) and months with spending but no income → burn rate per month null, not 0 % or ∞ (Task 4 test).
5. The snapshot of the current month is replaced, past months never touched (Task 3 test).

---

### Task 1: Model fields

**Files:** Modify `core/.../oseli/Model.kt` (`Home`), `core/.../builds/Model.kt` (`Obj`), `core/.../koshel/Model.kt`; Tests: `oseli/ModelTest.kt`, `builds/` model test (existing codec test file), `koshel/ModelTest.kt`.

**Interfaces — Produces:**
- `Home.estKop: Long? = null, estUsdCents: Long? = null, estOn: String? = null`; same three on `Obj`.
- `Account.balance: Long? = null, creditLimit: Long? = null, balanceAt: Long? = null, reserve: Boolean = true` (counts in reserves).
- `@Serializable data class Jar(val id: String, val title: String, val currency: Int = 980, val balance: Long = 0, val at: Long? = null, val reserve: Boolean = true)`.
- `@Serializable enum class AssetKind { CASH, DEPOSIT, ACCOUNT, OTHER }`; `@Serializable data class AssetValue(val date: String, val amount: Long)`; `@Serializable data class Asset(val id: String, val name: String, val kind: AssetKind, val currency: String = "UAH", val values: List<AssetValue> = emptyList(), val reserve: Boolean = true, val hidden: Boolean = false) { val latest: AssetValue? }`.
- `@Serializable data class WealthSnap(val month: String, val liquidKop: Long, val illiquidKop: Long, val note: String = "")`.
- `Koshel.jars: List<Jar> = emptyList(), assets: List<Asset> = emptyList(), wealth: List<WealthSnap> = emptyList()`; `KSettings.cuttable: Set<String>? = null` (null — defaults not yet written).

- [ ] Step 1: tests — old JSON of each file decodes with defaults; a populated instance round-trips; `Asset.latest` is the value with the latest date.
- [ ] Step 2: run — FAIL (unresolved). Step 3: add fields. Step 4: run — PASS. Step 5: commit `feat(koshel): wealth model fields; estimates on homes and build objects`.

### Task 2: Monobank balances and jars

**Files:** Modify `core/.../koshel/Mono.kt`; Test `koshel/MonoTest.kt`, resource `mono-client-info.json` (add a credit card and a jar, fictional).

**Interfaces — Produces:** `MonoClient(name, accounts, jars: List<Jar>)`; `clientInfo()` fills `Account.balance/creditLimit/balanceAt` (now) and parses `jars[]` (`id`, `title`, `currencyCode`, `balance`). `KMerge.balances(k: Koshel, client: MonoClient, at: Long): Koshel` — updates balances of known accounts (keeps names, `sync`, `reserve`), adds new jars, updates known jars' balance/at keeping `reserve`.

- [ ] Step 1: tests `clientInfoParsesBalancesAndJars` (credit card balance 50 000 with limit 100 000 → `balance=5_000_000`, `creditLimit=10_000_000`; jar «Тест-банка» 12 345,00), `mergeBalancesKeepsOwnerFlags` (a jar with `reserve=false` stays false after merge; a new jar is added).
- [ ] Step 2–4: RED → implement → GREEN. Step 5: commit `feat(koshel): Monobank balances and jars`.

### Task 3: Wealth (`Wealth.kt`)

**Files:** Create `core/.../koshel/Wealth.kt`; Test `koshel/WealthTest.kt`.

**Interfaces — Consumes:** Task 1 models; `Kolesa`, `Builds`, `Oseli`.
**Produces:**
- `data class WealthLine(val ref: String, val name: String, val app: String, val kop: Long?, val native: String, val on: String?, val stale: Boolean, val counted: Boolean, val liquid: Boolean, val note: String = "")` — `kop` null = not valued (no estimate / no rate); `native` — the amount as typed («$ 12 000», «1 250,00 €»); `counted` — goes into totals (reserve flag, valued).
- `data class Wealth(val liquid: List<WealthLine>, val illiquid: List<WealthLine>) { val liquidKop: Long; val illiquidKop: Long; val totalKop: Long; val doubles: Set<String> }` — totals of counted lines; `doubles` — names (lowercased) present in two apps.
- `object KWealth { fun compute(k: Koshel, kolesa: Kolesa?, builds: Builds?, oseli: Oseli?, today: String, usdKop: (Long) -> Long?): Wealth; fun snapshot(k: Koshel, w: Wealth, today: String): Koshel; fun change(k: Koshel, today: String): Long? }`.
- Rules: liquid = own Mono cards (`own`) as `balance − creditLimit` (UAH; USD via `usdKop`; other currencies `kop = null`, «без курсу»), jars, non-hidden assets (latest value; stale after 90 days). Illiquid = vehicles not sold, not hidden, with estimate; homes not `RENTED`, not hidden; build objects not hidden; `$` estimates via `usdKop`, ₴ as typed; stale after 182 days; no estimate → line with `kop = null`, note «без оцінки». `snapshot`: replaces the current month's `WealthSnap` (or appends), never touches earlier months. `change`: current total − previous month's snapshot total; null without a previous snapshot.

- [ ] Step 1: tests `creditDebtLowersLiquid`, `jarAndHandAssetCounted`, `reserveFalseListedNotCounted`, `eurListedWithoutRate`, `objectsByEstimate` (vehicle $ via rate, home ₴, rented home absent, sold vehicle absent, hidden absent), `noEstimateNotCounted`, `usdEstimateWithoutRateNotCounted`, `staleFlags` (asset 91 days old, estimate 183 days old), `doublesAcrossApps`, `snapshotReplacesOnlyCurrentMonth`, `changeAgainstPreviousMonth` / `changeNullFirstMonth`.
- [ ] Step 2–4: RED → implement → GREEN. Step 5: commit `feat(koshel): wealth — liquid and objects at market value`.

### Task 4: Reserve and burn rate (`Reserve.kt`)

**Files:** Create `core/.../koshel/Reserve.kt`; Test `koshel/ReserveTest.kt`.

**Interfaces — Consumes:** `Entry`, `KLife` (make `cost`, `spending`, `data`, `spendData` `internal`).
**Produces:**
- `object KReserve { val DEFAULT_CUTTABLE: Set<String> = setOf("fun", "hobby", "shopping", "gifts", "travel", "tech", "renovation", "good", "people"); fun cuttable(s: KSettings): Set<String>; fun basicAvg(entries: List<Entry>, window: List<String>, cuttable: Set<String>): Long; fun cuts(entries, window, cuttable): List<Pair<String, Long>>; fun months(liquidKop: Long, monthlyKop: Long): Double? }` — averages over months with spending data (as `KLife.summary`); `months` null when liquid ≤ 0 or monthly ≤ 0.
- `data class Burn(val month: String, val incomeKop: Long, val spentKop: Long) { val ratio: Double? /* null when income or spending data missing */ ; val savedKop: Long }`; `object KBurn { fun monthly(entries: List<Entry>, window: List<String>): List<Burn>; fun over(entries, window): Burn? }` — income/spending as `KLife.summary` counts them (capital out).

- [ ] Step 1: tests `basicLeavesCuttableOut`, `cutsBiggestFirst`, `monthsNullWithoutReserve`, `monthsLiquidOverMonthly` (300 000 / 100 000 → 3.0), `burnRatioPerMonth`, `burnNullWithoutIncomeOrSpending`, `overTwelveMonths`, `defaultsWhenUnset` / `ownerSetWins`.
- [ ] Step 2–4: RED → implement → GREEN. Step 5: commit `feat(koshel): reserves at full and basic cost, burn rate`.

### Task 5: App data wiring

**Files:** Modify `app/.../KoshelStore.kt` (sync saves balances via `KMerge.balances`; `fun wealth(): Wealth` reading Kolesa/Builds/Oseli stores (Lab on) and today's НБУ from «Курси»; the snapshot written when the home renders), `KoshelSync` part where `clientInfo()` is merged.

- [ ] Step 1: `./gradlew -q --no-watch-fs :app:assembleDebug` — BUILD OK; emulator: after a sync with a fictional Mono token absent, «Статки» still shows hand assets and objects.
- [ ] Step 2: commit `feat(koshel): balances on sync, wealth from domain stores`.

### Task 6: Estimate fields in «Оселі» and «Будови»

**Files:** Modify `app/.../OseliForms.kt` (`home()`: «Орієнтовна ринкова ціна — ₴ або $» for kinds ≠ RENTED, sets `estOn` = today when changed), `app/.../BuildsSettingsActivity.kt` (`objectForm`: same field).

- [ ] Step 1: build; emulator: edit a fictional home and object, values persist, `estOn` set. Step 2: commit `feat(oseli,builds): estimated market value with its date`.

### Task 7: «Кошелі» screens

**Files:** Create `app/.../KoshelWealthActivity.kt`; Modify `app/.../KoshelActivity.kt` (cards «Статки» and «Стійкість» after «Ціна життя»; burn rate line on «Ціна життя»), `KoshelSettingsActivity.kt` (section «Базове чи можна урізати»: a switch per spending group, written to `KSettings.cuttable`; section «Запаси вручну»: list + «+ запас»), `AndroidManifest.xml`.

**Interfaces — Consumes:** Tasks 3–5.
- Home «Статки» card: total (bold orange), liquid / illiquid, change since last month or «перший місяць», stale/no-estimate counts; tap → `KoshelWealthActivity`. «Стійкість» card: months at full and basic cost («на N міс.»), «урізати в скруту: Розваги · Хобі …» top three; tap → same screen, reserve section.
- `KoshelWealthActivity`: liquid lines (Mono cards/jars with refresh time, hand assets with dates, stale flags, «не рахувати» toggle per line, «оновити значення» for hand assets, «+ запас»), illiquid lines (objects with value, date, stale, «без оцінки» → hint which app's form), doubles warning, snapshot bars (liquid/illiquid stacked, numeric months), reserve section (months, basic vs full, cuts list), burn bars by month with the 12-month ratio.
- «Сховати доходи» → these cards and the screen show «приховано».

- [ ] Step 1: build; emulator walk-through with fictional data (two hand assets, a stale one, a jar with reserve off, objects in three apps incl. a duplicate name) in ₴ and with dual $. Step 2: commit `feat(koshel): «Статки», reserves and burn rate screens`.

### Task 8: Guide, help, docs

**Files:** Modify `core/.../koshel/KoshelGuide.kt` (help section `wealth`; tour step `wealth` before `settings`; bump `TOUR_VERSION` to 2), tag the home «Статки» card `tour:wealth`; `README.md`, `README.uk.md`, `CHANGELOG.md` (`0.20.0`).

- [ ] Step 1: `TourTest` PASS (helpId exists); privacy grep of the diff; `:core:test :app:assembleDebug` and `npm test` PASS. Step 2: commit `docs(koshel): wealth in help, guide, README, CHANGELOG`.
