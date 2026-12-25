# «Кошелі»: джерела доходу — план реалізації

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Джерела доходу з універсальними виписками (JSON): дохід = gross виписки, утримання — витрати, компенсації зменшують витрати, надходження від платників — «виплата джерела»; групи «Добрі справи» й «Допомога армії»; екрани доходів і джерела.

**Architecture:** Нові типи й логіка — у `hub/core` (`ua.wristhub.core.koshel`, новий файл `Income.kt` + правки `Model.kt`, `Categories.kt`, `Classify.kt`, `LifeCost.kt`), з JUnit-тестами. `KLife.entries` отримує конвертер валют і додає записи виписок; `Entry` — вид запису. UI — нові `KoshelIncomeActivity`, `KoshelSourceActivity`, розділ у `KoshelSettingsActivity`.

**Tech Stack:** Kotlin, kotlinx-serialization (лише core), Android views (programmatic), JUnit (kotlin.test). Gradle завжди з `--no-watch-fs`.

**Spec:** `docs/superpowers/specs/2026-12-25-koshel-income-sources-design.md`

## Global Constraints

- Суми — мінорні одиниці (Long); `StatementLine.amount` > 0, знак задає `kind`.
- Нові поля `Koshel` — з типовими значеннями; старі `koshel.json` читаються без змін.
- Конвертація не-UAH — НБУ на `Statement.date` через `RateBook` (як `KoshelStore.load` для `KFx`); без курсу — запис `NO_RATE`, у суми не йде.
- `gifts.charity` → `good.deeds` (міграція при завантаженні); нові групи `good` «Добрі справи», `army` «Допомога армії».
- Тести й приклади — лише вигадані назви та суми (публічний репозиторій). Платники власника — лише в його даних.
- Коміти закінчуються рядками `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` і `Claude-Session: https://claude.ai/code/session_01Jyguyo2bMQ3h966VZNJkjw`.
- Тести: `cd hub && ./gradlew -q --no-watch-fs :core:test :app:compileDebugKotlin`; Node: `npm test` (101 pass).

## Review Focus

1. Подвійний облік: надходження від платника джерела, яке водночас підпадало під SENDER (ФОП/зарплата) — має бути PAYOUT, не дохід; виписка — єдиний дохід. (Task 4 test `payoutIsNotIncomeStatementIs`.)
2. Повторний імпорт того самого файлу й файлу з виправленою випискою (той самий id) — не дублює, замінює. (Task 3 test `reimportReplacesSameKey`.)
3. Компенсація більша за витрати групи в місяці — група не показується від'ємною в стовпчиках, але середнє зменшується. (Task 4 test `compensationOffsetsGroupNotBelowZeroInMonth`.)
4. Виписка у USD без курсу на дату — не в сумах, але видна в джерелі як «без курсу». (Task 4 test `noRateStatementStaysOutOfTotals`.)
5. Старі дані з `gifts.charity` у позначках/правилах/розподілах/планах/ручних — переходять у `good.deeds`, ніщо не губиться. (Task 2 test `migratesCharityEverywhere`.)

---

### Task 1: Модель джерел і виписок

**Files:**
- Modify: `hub/core/src/main/kotlin/ua/wristhub/core/koshel/Model.kt`
- Test: `hub/core/src/test/kotlin/ua/wristhub/core/koshel/ModelTest.kt`

**Interfaces — Produces:**
```kotlin
@Serializable enum class LineKind { TAX, ARMY, GOOD, COMPENSATION, OTHER_DEDUCTION }
@Serializable data class StatementLine(val kind: LineKind, val label: String, val amount: Long, val category: String? = null)
@Serializable data class Detail(val key: String, val label: String, val value: Double, val unit: String = "")
@Serializable data class IncomeSource(val id: String, val name: String, val currency: String = "UAH", val payers: List<String> = emptyList(), val hidden: Boolean = false)
@Serializable data class Statement(val id: String, val sourceId: String, val date: String, val period: String? = null, val currency: String,
    val gross: Long, val lines: List<StatementLine> = emptyList(), val details: List<Detail> = emptyList(), val note: String = "")
// Koshel: + val sources: List<IncomeSource> = emptyList(), val statements: List<Statement> = emptyList()
```

- [ ] **Step 1: Failing tests** `statementsRoundTrip` (Koshel з джерелом і випискою → encode/decode → equal) і `oldJsonWithoutSourcesDecodes` (JSON без полів `sources`/`statements` → порожні списки).
- [ ] **Step 2:** Run `./gradlew -q --no-watch-fs :core:test --tests '*koshel.ModelTest'` — Expected: FAIL (unresolved).
- [ ] **Step 3:** Додати типи й поля.
- [ ] **Step 4:** Run — Expected: PASS.
- [ ] **Step 5:** Commit `feat(koshel): income sources and statements in the model`.

### Task 2: Групи «Добрі справи» / «Допомога армії» і міграція

**Files:**
- Modify: `Categories.kt`, `Classify.kt`, Create: `hub/core/src/main/kotlin/ua/wristhub/core/koshel/Migrate.kt`
- Test: `ClassifyTest.kt`, Create: `MigrateTest.kt`

**Interfaces — Produces:** `KCats` має групи `"good" to "Добрі справи"`, `"army" to "Допомога армії"`, категорії `c("good.deeds", "Добрі справи")`, `c("army.help", "Допомога армії")`, без `gifts.charity`; `fun KCats.military(text: String): Boolean`; `object KMigrate { fun upgrade(k: Koshel): Koshel }`.

- Військові слова (нижній регістр, підрядок): `зсу, fpv, дрон, реб, бригад, батальйон, полк, азов, фронт, армі, тоннік, дробовик, мавік, mavic, starlink, kolo, коло, повернись живим, come back alive, притул`.
- Класифікація: поповнення чужої банки → `army.help` якщо `military(назва банки)`, інакше `good.deeds`; банківська категорія «фонди та організації» → `army.help` якщо `military(опис)`, інакше `good.deeds`; MCC/банк-мапи, що вели в `gifts.charity`, ведуть у `good.deeds`.
- `KMigrate.upgrade`: `gifts.charity` → `good.deeds` у `marks.category`, `rules.category`, `splits.parts.category`, `plans` (поле категорії), `manual.category`; ідемпотентно.

- [ ] **Step 1: Failing tests** `foreignJarArmyOrGood` («Поповнення «На FPV»» → army.help; «Поповнення «Лікування Тест»» → good.deeds), `foundationKoloIsArmy` (bankCategory «Фонди та організації», опис «KOLO, ID платежу: 1» → army.help; «Тест-фонд» → good.deeds), `charityGoneGroupsExist` (byId("gifts.charity") == null; groupName("army") == "Допомога армії"), `migratesCharityEverywhere` (у кожному з 5 місць), `migrateIsIdempotent`. Оновити наявні тести, що очікували `gifts.charity`.
- [ ] **Step 2:** Run `:core:test --tests '*koshel.*'` — Expected: нові FAIL.
- [ ] **Step 3:** Реалізувати.
- [ ] **Step 4:** Run — Expected: PASS (усі koshel-тести).
- [ ] **Step 5:** Commit `feat(koshel): «Добрі справи» and «Допомога армії» groups; charity migrates`.

### Task 3: Універсальний формат імпорту

**Files:** Create `hub/core/src/main/kotlin/ua/wristhub/core/koshel/Income.kt`, Test: Create `IncomeTest.kt`

**Interfaces — Produces:**
```kotlin
data class ImportFile(val sourceName: String, val currency: String, val payers: List<String>, val statements: List<Statement> /* sourceId = "" */, val warnings: List<String>)
data class ImportSummary(val added: Int, val replaced: Int, val sourceCreated: Boolean, val warnings: List<String>)
object KIncome {
    fun parse(text: String): Result<ImportFile>   // format "wristhub-income", version 1; помилка → failure з людським повідомленням
    fun merge(k: Koshel, f: ImportFile, newId: () -> String): Pair<Koshel, ImportSummary>
}
```
- Ключ виписки: `(sourceId, id)`; без `id` у файлі → `period ?: date` стає id. Джерело — за назвою без регістру; нове — з валютою й платниками файлу; платники файлу додаються до наявних без дублів (без регістру).
- `kind`: `tax|army|good|compensation|other` (без регістру); невідомий → OTHER_DEDUCTION + попередження. `amount ≤ 0` або відсутній `gross` → помилка файлу.

- [ ] **Step 1: Failing tests** `parsesValidFile` (приклад зі специфікації з вигаданими назвами), `unknownKindWarns`, `wrongFormatFails` (інший `format` / зламаний JSON → failure), `mergeCreatesSourceAndAddsPayers`, `reimportReplacesSameKey` (той самий файл двічі → added 0, replaced N, виписок не більше; змінений gross з тим самим id → замінено), `idFallsBackToPeriodThenDate`.
- [ ] **Step 2:** Run — FAIL. **Step 3:** Реалізувати (kotlinx.serialization `JsonObject`, `ignoreUnknownKeys`). **Step 4:** PASS.
- [ ] **Step 5:** Commit `feat(koshel): universal income statement import`.

### Task 4: Облік виписок у ціні життя

**Files:** Modify `LifeCost.kt`, `Income.kt`; Test `IncomeTest.kt`, `LifeCostTest.kt`

**Interfaces:**
- Consumes: Task 1 types, Task 2 categories.
- Produces:
```kotlin
enum class EntryKind { NORMAL, REDUCTION, PAYOUT, NO_RATE }
// Entry: + val kind: EntryKind = EntryKind.NORMAL, + val sourceId: String? = null
typealias Fx = (currency: String, date: String, minor: Long) -> Long?   // → kop; UAH → minor як є
fun KLife.entries(k: Koshel, records: List<AppRecord>, today: String, fx: Fx = { c, _, m -> if (c == "UAH") m else null }): List<Entry>
fun KIncome.payer(k: Koshel, op: BankOp): IncomeSource?   // підрядок payer (без регістру) в description чи counter
```
- Виписка → Entry: дохід `+gross` (`income.source`, група income, title = назва джерела, sourceId); утримання → `−amount` у категорії за LineKind (TAX→tax.all, ARMY→army.help, GOOD→good.deeds, OTHER→category ?: other.other), title «<джерело> · <label>»; COMPENSATION → `+amount`, kind REDUCTION, у `category ?: health.sport`. Без курсу → kind NO_RATE (усі записи цієї виписки).
- Банк: `kop > 0` і `payer(k, op) != null` і немає OpMark.transfer/категорії → kind PAYOUT, category `transfer.payout` («Виплата джерела», група transfer), transfer = true.
- `spending`: NORMAL і `kop < 0` (як зараз) мінус REDUCTION тієї ж групи/категорії; `income`: лише kind NORMAL; NO_RATE і PAYOUT — ні туди, ні туди. `monthGroups`: група не нижче 0.
- Додати категорії `income.source` («Дохід джерела») і `transfer.payout` («Виплата джерела») у `KCats`.

- [ ] **Step 1: Failing tests** `payoutIsNotIncomeStatementIs` (банк +ФОП-надходження від платника + виписка → income = gross×курс, надходження PAYOUT), `deductionsAreSpending` (tax/army/good у своїх групах), `compensationOffsetsGroupNotBelowZeroInMonth`, `noRateStatementStaysOutOfTotals`, `markOverridesPayout`, `usdConvertedOnStatementDate`.
- [ ] **Step 2:** FAIL. **Step 3:** Реалізувати. **Step 4:** PASS + увесь `:core:test`.
- [ ] **Step 5:** Commit `feat(koshel): statements count — gross income, deductions spent, compensations reduce, payouts aside`.

### Task 5: Аналітика доходів (core)

**Files:** Modify `Income.kt`; Test `IncomeTest.kt`

**Interfaces — Produces:**
```kotlin
data class SourceStats(val grossByMonth: Map<String, Long>, val deductions: Map<LineKind, Long>, val compensations: Long, val paidOut: Long, val noRate: Int,
                       val details: Map<String, List<Pair<String, Double>>> /* key → (date, value) */, val changes: Map<String, List<Pair<String, Double>>> /* лише зміни значення */)
object KIncome {
    fun byMonthBySource(entries: List<Entry>, months: List<String>): Map<String, Map<String, Long>>   // month → sourceId ("bank" для інших доходів) → kop
    fun source(k: Koshel, entries: List<Entry>, sourceId: String, months: List<String>): SourceStats
}
```
- [ ] **Step 1: Failing tests** `byMonthSplitsSourcesAndOtherIncome`, `sourceStatsSumsAndDetails` (дві виписки з rate 10 → 12: changes = [(d1,10),(d2,12)]; paidOut = сума PAYOUT-записів джерела у вікні).
- [ ] **Step 2:** FAIL. **Step 3:** Реалізувати. **Step 4:** PASS.
- [ ] **Step 5:** Commit `feat(koshel): income analytics by source and month`.

### Task 6: Екрани доходів і джерела, міграція й курс у застосунку

**Files:** Modify `KoshelStore.kt` (load: `KMigrate.upgrade` + передати Fx), `KoshelActivity.kt` (плитка доходів клікабельна, кольори `good`, `army`, передача Fx у entries), `KoshelOpsActivity.kt`, `KoshelGroupActivity.kt` (Fx у entries), Create `KoshelIncomeActivity.kt`, `KoshelSourceActivity.kt`, Modify `AndroidManifest.xml`.

- `KoshelStore.fx(): Fx` — RateBook(KursyStore) НБУ: `RateBook.kop(minorCents, rate)` для USD/EUR за наявності курсу; UAH — як є.
- Плитка «Доходи на місяць»: тап → `KoshelIncomeActivity` (якщо `hideIncome` — нічого).
- `KoshelIncomeActivity`: картка «Дохід» (середнє за 12 міс, цей місяць), `MonthBarsView` за джерелами (кольори з палітри по порядку джерел, «інші» — сірий), список джерел (середнє, частка) → тап → `KoshelSourceActivity` (extra `sourceId`).
- `KoshelSourceActivity`: стовпчики gross; картка утримань за 12 міс (Податки, Допомога армії, Добрі справи, Інше) і «Компенсації»; «Дійшло на картки»; «Без курсу: N»; деталі — для кожного key таблиця змін «значення · з дати»; список виписок (дата, період, gross, net).
- [ ] **Step 1:** Реалізувати; `./gradlew -q --no-watch-fs :app:assembleDebug` — Expected: BUILD OK.
- [ ] **Step 2:** Емулятор (`emulator-5560`, вигадані дані): імпорт тестового файлу (Task 7) → екрани відкриваються, суми як у тестах. Скріншоти переглянути.
- [ ] **Step 3:** Commit `feat(koshel): income and source screens`.

### Task 7: Налаштування «Джерела доходу» й імпорт

**Files:** Modify `KoshelSettingsActivity.kt`

- Розділ «Джерела доходу»: список (назва · валюта · N виписок), тап → діалог (назва, валюта: UAH/USD/EUR, платники — по рядку), «Видалити джерело» з підтвердженням (видаляє й виписки).
- «Імпорт виписок…»: `ACTION_GET_CONTENT` + `EXTRA_ALLOW_MULTIPLE`, `application/json` і `*/*`; для кожного файлу `KIncome.parse` → `merge` у `store.update`; підсумок діалогом (додано / замінено / нове джерело / попередження / помилки по файлах).
- [ ] **Step 1:** Реалізувати; assembleDebug — OK.
- [ ] **Step 2:** Емулятор: вигаданий файл з 2 виписками імпортується, повторний імпорт — «замінено 2», редагування платників зберігається.
- [ ] **Step 3:** Commit `feat(koshel): income sources in settings, statement import`.

### Task 8: Документація формату, довідка, changelog

**Files:** Create `docs/income-format.md`; Modify `hub/core/.../koshel/KoshelGuide.kt`, `CHANGELOG.md` (розділ `## 0.16.0 — <дата>`), `README.md`, `README.uk.md`.

- `docs/income-format.md`: поля, kind-и, ключ виписки, валюта/курс, приклад (вигаданий), як робити файл щомісяця.
- Довідка «Кошелів»: абзац «Джерела доходу».
- [ ] **Step 1:** Написати; `npm test` і `:core:test` — PASS.
- [ ] **Step 2:** Commit `docs: income statement format, help, changelog 0.16.0`.

### Task 9 (поза репозиторієм): дані власника

- Конвертація розрахункових власника у `wristhub-income` і імпорт — у приватному журналі сесії, не в репозиторії.

---

## Self-review

- Spec coverage: модель (T1), групи й міграція (T2), формат і дедуплікація (T3), облік А + payouts + компенсації + без курсу (T4), аналітика й деталі (T5), екрани (T6), налаштування й імпорт (T7), довідка/формат (T8), дані власника (T9). Приховування доходів — T6.
- Типи: `LineKind`, `EntryKind`, `Fx`, `KIncome.parse/merge/payer/byMonthBySource/source` — однакові в усіх задачах.
