# 0.24 Wallets and cash — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax.

**Goal:** pay method on app records, «Колеса» wallets, automatic cash refinement, cash pocket, card-record signals, whole-unit charts.
**Architecture:** pure logic in `hub/core` (TDD, kotlin.test); views in `hub/app`. «Кошелі» stays computed from data each time.
**Tech Stack:** Kotlin, kotlinx.serialization, Android programmatic Views.
**Spec:** `docs/superpowers/specs/2026-12-28-wallets-cash-design.md`

## Global Constraints

- New fields have defaults (old JSON decodes unchanged); empty pay = today's behaviour.
- Tests and docs use fictional data only; no owner names, sums, objects.
- Gradle: `./gradlew --no-watch-fs`.
- Core test command: `(cd hub && ./gradlew -q --no-watch-fs :core:test)`.

## Review Focus

1. Cash record bigger than all withdrawals in 60 days → split: covered part on withdrawal date, rest from pocket.
2. Withdrawal already split by hand → only its remainder is refinable.
3. Withdrawal marked «У кишеню» → never refined by cash records, not spending.
4. Pocket with no typed value → value starts at 0 from the first inflow.
5. Wallet record moved to another vehicle keeps its wallet.

---

### Task 1: Model and sources
**Files:** `core/money/Pay.kt` (new), `kolesa/Model.kt`, `builds/Model.kt`, `koshel/Model.kt`, `koshel/Classify.kt`, `koshel/Sources.kt`; test `koshel/SourcesTest.kt`.
**Produces:** `enum class Pay { CARD, CASH, WALLET }`; `Rec.pay: Pay?`, `Rec.walletId: String?`; `Wallet(id, name, hidden=false)`;
`Topup(id, walletId, date, kop)`; `Kolesa.wallets`, `Kolesa.topups`; `Expense.pay: Pay?`; `AppRecord.pay: Pay? = null`;
`OpMark.pocket: String? = null`.
- [ ] Tests: WALLET record absent from `KSources.kolesa`; topup → `AppRecord("kolesa-topup:t","kolesa",date,false,kop,"transport.fuel","Колеса · поповнення · <wallet>",false, pay=CARD)`; pay passed through for kolesa and builds.
- [ ] Implement, green, commit.

### Task 2: Pairing by pay
**Files:** `koshel/Pairs.kt`; test `PairsTest.kt`.
**Produces:** `Pairing.missing: List<AppRecord>` (default empty), `Pairing.cash: List<AppRecord>`.
- [ ] Tests: CASH record never pairs, goes to `cash`, not `unpaired`; CARD record past the window → `missing`, not `unpaired`; null pay unchanged.
- [ ] Implement, green, commit.

### Task 3: Cash refinement and pocket marks in KLife
**Files:** `koshel/Cash.kt` (new `KCash.refine(entries: List<Entry>, cash: List<AppRecord>, pocket: String?): List<Entry>`), `LifeCost.kt`; test `CashTest.kt`.
- [ ] Tests: record within 60 days of a withdrawal → withdrawal entry reduced, new entry of record category on withdrawal date, total unchanged; nearest earlier withdrawal first, spills to the next; >60 days or none → spending entry on record date (source app); hand split remainder only; op with `OpMark.pocket` → transfer, category `cash.pocket`, not refinable.
- [ ] Implement, green, commit.

### Task 4: Pocket value in «Статки»
**Files:** `koshel/Wealth.kt` (`KPocket.value(k, asset, cashFromPocket): Long?`), `Cash.kt` exposes what came from the pocket; test `WealthTest.kt`.
- [ ] Tests: latest typed + inflows after − pocket spending after; no typed value → from 0; $ pocket takes |origAmount| of 840 ops.
- [ ] Implement; `KWealth.compute` takes optional `pocketTaken: Map<String, Long>`… (records after date), green, commit.

### Task 5: Wallets core
**Files:** `kolesa/Wallets.kt` (`KWallets.balance(k, walletId): Long`, `lastWallet(k, vehicleId): String?`, `addTopup`, `topupFrom(koshel, opId, topupId)` link `kolesa-topup:<id>`); `kolesa/Ops.kt` moveRecord keeps wallet; test `WalletsTest.kt`.
- [ ] Tests, implement, green, commit.

### Task 6: App
- [ ] Record form (Колеса): «Чим оплачено» pills + wallet ▾; Builds expense form: Картка/Готівка.
- [ ] «Колеса» wallets screen (from settings/main): list, add/rename/hide, page with balance, top-ups, sessions; add top-up by hand.
- [ ] «З Кошелів»: per op «Поповнення гаманця» → wallet chooser.
- [ ] «Кошелі»: op actions «У кишеню» (cash.withdraw ops) → CASH asset chooser / «Не в кишеню»; main card «Карткові записи без операції: N» → list; Статки use pocket value.
- [ ] Chart units: whole ₴ in Builds, Koshel main/group/plans/source.
- [ ] Emulator check, commit.

### Task 7: Final review, release 0.24.0 (with owner's go), phone data redo (with owner's go).
