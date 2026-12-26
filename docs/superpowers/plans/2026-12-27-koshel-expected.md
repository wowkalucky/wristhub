# «Кошелі» expectations from the apps — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax.

**Goal:** «Колеса», «Оселі», «Будови» expectations appear in «Кошелі» «Очікувано» and «Найближчі 3 місяці», averages marked, no double counting with plans.
**Architecture:** `core/.../koshel/Expected.kt` (`KExpected`) builds lines from each app's model; `KoshelStore.expected()` reads the stores; home and «Плани» render them.
**Tech Stack:** Kotlin, kotlin.test. **Spec:** `docs/superpowers/specs/2026-12-27-koshel-expected-design.md`

## Global Constraints
- `--no-watch-fs`; fictional test data; money in kopecks; old files decode unchanged (no model changes).

## Review Focus
1. An operation with no estimate and no history → listed «сума ?», not counted (Task 1 test).
2. A plan due and an «Оселі» rent of the same month within 5 % → one line (Task 1 test).
3. An «Оселі» month already entered → not expected (Task 1 test).
4. A sold vehicle / hidden home / hidden build object → nothing (Task 1 test).
5. A $ deal payment with no rate → listed, not counted (Task 1 test).

### Task 1: `KExpected` (core)
**Files:** Create `core/.../koshel/Expected.kt`; Test `koshel/ExpectedTest.kt`; make `KForecast.opKop`/`payments` and `KSources.chargeCat`/`KOLESA` `internal`.
**Produces:** `data class ExpLine(val ref: String, val app: String, val date: String?, val month: String, val kop: Long?, val title: String, val category: String, val average: Boolean, val capital: Boolean)`; `object KExpected { fun kolesa(k: Kolesa, today: String, months: List<String>): List<ExpLine>; fun oseli(o: Oseli, forecast: List<ua.wristhub.core.oseli.Expected>, months: List<String>): List<ExpLine>; fun builds(r: Builds, today: String, months: List<String>, usdKop: (Long) -> Long?): List<ExpLine>; fun withoutPlans(lines: List<ExpLine>, dues: List<KPlans.Due>): List<ExpLine>; fun months(today: String): List<String> }`.
- [ ] Tests: ops on due dates with estimate; op without sum → kop null; usage average one line a month, average=true; deal payments (Колеса, Будови); sold/hidden skipped; Оселі FIXED not average, METERED average, entered month skipped, income type skipped; Будови $ without rate → kop null; capital stage → capital=true; plan within 5 % drops the line, 10 % keeps it.
- [ ] RED → implement → GREEN → commit.

### Task 2: App
**Files:** `KoshelStore.kt` (`fun expected(k: Koshel): List<ExpLine>` — sources on + Lab on, Оселі forecast with `OseliStore.tariffPrice`, НБУ today), `KoshelActivity.kt` (home «Очікувано» with split), `KoshelPlansActivity.kt` («Найближчі 3 місяці» merged by date).
- [ ] Build; emulator walk-through with fictional data. Commit.

### Task 3: Docs
**Files:** `KoshelGuide.kt` help «plans» paragraph; `CHANGELOG.md` 0.21.0; README lines.
- [ ] Tests + privacy grep; commit.
