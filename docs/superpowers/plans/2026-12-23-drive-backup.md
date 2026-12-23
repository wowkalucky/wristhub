# Резервні копії на Google Диску — план реалізації

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Щоденна автоматична копія всіх даних WristHub у папку «WristHub» на Google Диску користувача, з ротацією та відновленням з дати.

**Architecture:** Уся логіка (формат файлу, ротація, «чи змінилось», білі списки prefs, правила відновлення, тонкий
Drive REST клієнт і оркестрація одного запуску) — у `hub/core/.../backup` з JUnit TDD на фейках. App-шар лише збирає
стан з наявних store'ів, застосовує його назад, отримує токен через `AuthorizationClient` і показує екран.

**Tech Stack:** Kotlin, kotlinx-serialization-json, WorkManager, `com.google.android.gms:play-services-auth:21.3.0`, Drive REST v3 через наявний `HttpTransport`.

**Spec:** `docs/superpowers/specs/2026-12-23-drive-backup-design.md` (включно з розділом «Уточнення після рецензії»).

## Global Constraints

- Gradle завжди з `--no-watch-fs`: `cd hub && ./gradlew -q --no-watch-fs :core:test`, `./gradlew -q --no-watch-fs :app:assembleDebug`.
- Scope лише `https://www.googleapis.com/auth/drive.file`.
- Ім'я файлу копії — точно `wristhub-YYYY-MM-DD.json`; папка — `WristHub`; mime файлу `application/json`, папки `application/vnd.google-apps.folder`.
- Ротація: 7 останніх дат, найсвіжіша на кожен з останніх 4 ISO-тижнів, найсвіжіша на кожен з останніх 6 календарних місяців.
- Сповіщення: коли від останньої успішної копії ≥ 3 доби; повтор не раніше ніж через 7 діб після попереднього. Канал тихий.
- Знімок перед відновленням `files/restore-before.json`, живе 14 діб.
- Секрети (`BoxesSecrets`: email, password, consumer) і кеші ніколи не потрапляють у копію.
- Жодних персональних даних, пошт, client id у репозиторії. UI-тексти українською, стиль `HubKit.kt`.
- Коміти закінчуються рядками `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` і `Claude-Session: https://claude.ai/code/session_01Jyguyo2bMQ3h966VZNJkjw`.

## Review Focus

1. Ротація ніколи не видаляє найсвіжішу копію й не чіпає файлів з іншим ім'ям (напр. `wristhub-2026-12-23 (1).json`) — тест у Task 2.
2. Відновлення, що падає посередині, повертає весь стан як був — тест на `RestorePlan`/оркестрацію застосування в Task 3, ручна перевірка в Task 6.
3. Пошкоджений `kursy.json`/`remonty.json` не зриває копію, а дає частину `broken` — тест у Task 1 (кодек) і Task 5 (запуск).
4. Видалений вручну файл/папка або інший акаунт при тому ж хеші — копія все одно завантажується — тест у Task 5.
5. Частина з новішою версією або невідомий ключ частини не ламає розбір цілого файлу — тест у Task 1.

---

### Task 1: Формат повної копії (core)

**Files:**
- Create: `hub/core/src/main/kotlin/ua/wristhub/core/backup/FullBackup.kt`
- Test: `hub/core/src/test/kotlin/ua/wristhub/core/backup/FullBackupTest.kt`

**Interfaces:**
- Produces:
  - `data class Part(val version: Int, val body: JsonElement, val broken: Boolean = false)`
  - `data class Snapshot(val createdAt: String, val appVersion: String, val parts: Map<String, Part>)`
  - `object FullBackup { const val FORMAT = 1; val PARTS = listOf("hub","svitlo","tarify","boxes","remonty","kolesa","kursy"); fun encode(s: Snapshot): String; fun decode(text: String): Snapshot?; fun status(p: Part, max: Int): PartStatus; fun hash(s: Snapshot): String; fun rawPart(text: String): Part }`
  - `enum class PartStatus { OK, TOO_NEW, BROKEN }`
  - `object BackupNames { fun file(d: LocalDate): String; fun date(name: String): LocalDate? }`

- [ ] **Step 1: Write the failing tests** — `FullBackupTest`:
  - `roundTrip`: `decode(encode(s)) == s` для знімка з частинами `hub` і `kolesa`.
  - `envelope`: `encode` дає об'єкт з `"app":"wristhub"`, `"kind":"full"`, `"version":1`.
  - `otherFileIsNull`: `decode(Backup.wrap("kolesa",1,body)) == null`; `decode("not json") == null`; `decode` з `"version":2` → `null`.
  - `unknownPartKept`: файл з частиною `"future"` декодується, частина є в `parts` (UI її пропустить).
  - `statusTooNew`: `status(Part(3, body), max = 2) == TOO_NEW`; `status(Part(1, body, broken = true), 1) == BROKEN`.
  - `rawPartIsBroken`: `rawPart("{oops")` → `broken == true`, `body == JsonPrimitive("{oops")`, `version == 0`.
  - `hashIgnoresCreatedAt`: два знімки, що різняться лише `createdAt`/`appVersion`, мають однаковий `hash`; зміна тіла — різний; хеш — 64 hex-символи (SHA-256).
  - `names`: `file(2026-12-23) == "wristhub-2026-12-23.json"`; `date("wristhub-2026-12-23.json") == 2026-12-23`; `date("wristhub-2026-12-23 (1).json") == null`; `date("wristhub-2026-13-01.json") == null`; `date("kolesa-2026-12-23.json") == null`.
- [ ] **Step 2: Run** `cd hub && ./gradlew -q --no-watch-fs :core:test --tests '*FullBackupTest*'` — Expected: FAIL (unresolved references).
- [ ] **Step 3: Implement** у `FullBackup.kt`. JSON: `{"app","kind","version","createdAt","appVersion","parts":{key:{"version","body","broken"?}}}`; `broken` пишеться лише коли true. `hash` — SHA-256 від канонічного `encode` з порожніми `createdAt`/`appVersion` (порядок ключів частин — відсортований).
- [ ] **Step 4: Run** the same command — Expected: PASS.
- [ ] **Step 5: Commit** `feat(backup): full backup format, names and content hash`.

### Task 2: Ротація, пропуск, сповіщення (core)

**Files:**
- Create: `hub/core/src/main/kotlin/ua/wristhub/core/backup/Rotation.kt`
- Test: `hub/core/src/test/kotlin/ua/wristhub/core/backup/RotationTest.kt`

**Interfaces:**
- Produces:
  - `object Rotation { fun keep(dates: Collection<LocalDate>): Set<LocalDate>; fun drop(dates: Collection<LocalDate>): Set<LocalDate> }` — `drop = dates - keep`.
  - `data class LastUpload(val hash: String, val account: String, val folderId: String, val fileId: String)`
  - `object Skip { fun unchanged(hash: String, last: LastUpload?, account: String, folderId: String, fileIds: Set<String>): Boolean }`
  - `object Nag { fun due(lastSuccess: Long?, lastNag: Long?, now: Long, since: Long): Boolean }` — `since` = коли бекап увімкнено (щоб не сповіщати одразу після увімкнення, коли `lastSuccess == null`).

- [ ] **Step 1: Write the failing tests** — `RotationTest`:
  - `fewKeptAll`: 3 дати → `drop` порожній.
  - `thirtyDailies`: щоденні з 2026-11-24 по 2026-12-23 (30 дат) → `keep` == {2026-11-30, 2026-12-06, 2026-12-13, 2026-12-17..2026-12-23} (10 дат: 7 останніх; найсвіжіші ISO-тижнів W49–W52 = 12-06, 12-13, 12-20, 12-23; найсвіжіші місяців = 11-30, 12-23); `drop` = решта 20.
  - `newestAlwaysKept`: одна дата → `keep == {вона}`.
  - `sparseKept`: 2026-01-15, 2026-03-10, 2026-12-01 → усі три лишаються («останні N місяців» = N найновіших місяців, у яких є копії).
  - `nineMonthlies`: по одній копії 1-го числа з 2026-04 по 2026-12 (9 дат) → `keep` = 7 найновіших (2026-06-01..2026-12-01), 2026-04-01 і 2026-05-01 у `drop`.
  - `Skip`: `unchanged` true лише коли hash, account, folderId збігаються і `last.fileId in fileIds`; false при `last == null`, іншому акаунті, іншій папці, відсутньому файлі.
  - `Nag`: `due(null, null, now = since + 3d, since)` true; `due(now-2d, …)` false; `due(now-4d, lastNag = now-1d, …)` false; `due(now-10d, lastNag = now-8d, …)` true.
- [ ] **Step 2: Run** `./gradlew -q --no-watch-fs :core:test --tests '*RotationTest*'` — Expected: FAIL.
- [ ] **Step 3: Implement.** Тижні — ISO (`WeekFields.ISO`), «останні N тижнів/місяців» = N найновіших різних тижнів/місяців серед наявних дат.
- [ ] **Step 4: Run** — Expected: PASS.
- [ ] **Step 5: Commit** `feat(backup): rotation, unchanged-skip and nag rules`.

### Task 3: Prefs-частини і правила відновлення (core)

**Files:**
- Create: `hub/core/src/main/kotlin/ua/wristhub/core/backup/PrefsPart.kt`, `hub/core/src/main/kotlin/ua/wristhub/core/backup/RestorePlan.kt`
- Test: `hub/core/src/test/kotlin/ua/wristhub/core/backup/PrefsPartTest.kt`, `RestorePlanTest.kt`

**Interfaces:**
- Produces:
  - `object PrefsPart { val ALLOW: Map<String, Set<String>>; fun encode(store: String, all: Map<String, Any?>): JsonObject; fun decode(o: JsonElement): Map<String, Any?>? }` — значення String/Boolean/Int/Long з тегом типу (`{"k":{"s":"…"}}`, `"b"`, `"i"`, `"l"`); ключі поза `ALLOW[store]` відкидаються.
  - `ALLOW`: `"lab"` → `svitlo, tarify, boxes, remonty, kolesa, kursy, order, log`; `"calendar"` → `enabled, reminder`; `"svitlo"` → `mode, queue, account, operator`; `"tarify"` → `meters, data, history, gas`; `"remonty"` → `obj`; `"kolesa"` → `vehicle`; `"kursy"` → `shown`.
  - `object RestorePlan { fun enable(selected: Set<String>, hubOn: Map<String, Boolean>?): Map<String, Boolean>; fun localEmpty(remontyObjects: Int, kolesaVehicles: Int, boxesMonths: Int, tarifyMeters: Int): Boolean; fun order(selected: Set<String>): List<String> }`
    - `enable`: якщо `"hub" in selected` і `hubOn != null` → `hubOn`; інакше кожен ключ з `selected ∩ HubApps.ALL.keys` → `true`.
    - `order`: `hub` останнім (щоб його прапорці мали останнє слово), решта в порядку `FullBackup.PARTS`.

- [ ] **Step 1: Write the failing tests:**
  - `PrefsPartTest.secretsNeverPass`: `encode("boxes", mapOf("email" to "x","password" to "y"))` → порожній об'єкт (немає `"boxes"` в ALLOW).
  - `PrefsPartTest.unknownKeysDropped`: `encode("svitlo", mapOf("mode" to "q","days" to "…","fetchedAt" to 1L))` містить лише `mode`.
  - `PrefsPartTest.typedRoundTrip`: `decode(encode("lab", mapOf("kolesa" to true, "order" to "a,b")))` == той самий мап; `decode(encode("calendar", mapOf("reminder" to 30)))["reminder"]` — `Int` 30; Long 5_000_000_000L → `Long`.
  - `PrefsPartTest.brokenIsNull`: `decode(JsonPrimitive("x")) == null`.
  - `RestorePlanTest.hubWins`: `enable(setOf("hub","kolesa"), mapOf("kolesa" to false))` == `{kolesa=false}`.
  - `RestorePlanTest.restoredAppsTurnOn`: `enable(setOf("kolesa","svitlo"), null)` == `{kolesa=true, svitlo=true}`.
  - `RestorePlanTest.empty`: `localEmpty(0,0,0,0)` true; будь-яке >0 → false.
  - `RestorePlanTest.hubLast`: `order(setOf("hub","kursy","boxes")) == listOf("boxes","kursy","hub")`.
- [ ] **Step 2: Run** `./gradlew -q --no-watch-fs :core:test --tests '*PrefsPartTest*' --tests '*RestorePlanTest*'` — Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** — Expected: PASS.
- [ ] **Step 5: Commit** `feat(backup): prefs whitelist parts and restore rules`.

### Task 4: Drive REST клієнт (core)

**Files:**
- Create: `hub/core/src/main/kotlin/ua/wristhub/core/backup/Drive.kt`
- Test: `hub/core/src/test/kotlin/ua/wristhub/core/backup/DriveRestTest.kt`

**Interfaces:**
- Consumes: `HttpTransport`, `HttpReq` (`ua.wristhub.core`).
- Produces:
  - `data class DriveFile(val id: String, val name: String, val size: Long?)`
  - `class DriveError(val code: Int, val auth: Boolean) : Exception()` — `auth = code == 401 || code == 403 && body містить "insufficient"`.
  - `interface Drive { fun account(): String?; fun folder(name: String): String; fun list(folderId: String): List<DriveFile>; fun create(folderId: String, name: String, text: String): String; fun update(fileId: String, text: String); fun download(fileId: String): String; fun delete(fileId: String) }`
  - `class DriveRest(private val http: HttpTransport, private val token: () -> String) : Drive`

- [ ] **Step 1: Write the failing tests** з фейковим `HttpTransport`, що записує запити й віддає заготовлені відповіді:
  - `folderFoundByName`: GET `https://www.googleapis.com/drive/v3/files?q=…` з `name='WristHub' and mimeType='application/vnd.google-apps.folder' and trashed=false` (URL-кодовано), заголовок `Authorization: Bearer t` → повертає id першого.
  - `folderCreatedWhenMissing`: порожній список → POST `…/drive/v3/files` з тілом `{"name":"WristHub","mimeType":"application/vnd.google-apps.folder"}` → id з відповіді.
  - `listInFolder`: q містить `'F' in parents and trashed=false`, `fields=files(id,name,size)`, `pageSize=1000`.
  - `createMultipart`: POST `https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id`, `Content-Type: multipart/related; boundary=…`, тіло містить метадані з `parents:["F"]` і текст файлу.
  - `updateUsesOverride`: POST `…/upload/drive/v3/files/ID?uploadType=media` з `X-HTTP-Method-Override: PATCH` (HttpURLConnection не вміє PATCH).
  - `downloadMedia`: GET `…/files/ID?alt=media`.
  - `deleteFile`: метод `DELETE`, 204 — без винятку.
  - `accountEmail`: GET `…/about?fields=user(emailAddress)` → email; помилка → `null`.
  - `authErrors`: 401 → `DriveError(auth = true)`; 500 → `DriveError(auth = false)`.
- [ ] **Step 2: Run** `./gradlew -q --no-watch-fs :core:test --tests '*DriveRestTest*'` — Expected: FAIL.
- [ ] **Step 3: Implement** `DriveRest` (JSON-розбір через kotlinx `Json.parseToJsonElement`).
- [ ] **Step 4: Run** — Expected: PASS.
- [ ] **Step 5: Commit** `feat(backup): thin Drive REST client`.

### Task 5: Один запуск бекапу (core)

**Files:**
- Create: `hub/core/src/main/kotlin/ua/wristhub/core/backup/BackupRun.kt`
- Test: `hub/core/src/test/kotlin/ua/wristhub/core/backup/BackupRunTest.kt`

**Interfaces:**
- Consumes: `Drive`, `FullBackup`, `BackupNames`, `Rotation`, `Skip`, `LastUpload`.
- Produces:
  - `sealed class RunResult { data class Uploaded(val last: LastUpload, val deleted: Int) : RunResult(); object Unchanged : RunResult(); object NeedsSignIn : RunResult(); data class Failed(val message: String) : RunResult() }`
  - `class BackupRun(private val drive: Drive) { fun run(s: Snapshot, today: LocalDate, account: String, last: LastUpload?, folderId: String?): RunResult; fun copies(folderId: String): List<Pair<LocalDate, DriveFile>> }` — `copies` відсортовані від найновішої, лише імена з `BackupNames.date != null`.

- [ ] **Step 1: Write the failing tests** з фейковим in-memory `Drive`:
  - `firstRunCreatesFolderAndFile`: порожній Drive → `Uploaded`, у папці `WristHub` один файл `wristhub-<today>.json`, вміст `decode`-иться в знімок.
  - `sameDayUpdates`: файл за сьогодні вже є → `update` того самого id, файлів лишається один.
  - `unchangedSkips`: той самий хеш, акаунт, папка й файл існує → `Unchanged`, жодного запису.
  - `deletedFileUploadsAgain`: той самий хеш, але файлу з `last.fileId` нема → `Uploaded`.
  - `otherAccountUploads`: інший `account` → `Uploaded`.
  - `rotatesAfterUpload`: 30 щоденних копій → після запуску на 31-й день лишається рівно `Rotation.keep` + сьогоднішня; чужі імена (`notes.txt`, `wristhub-2026-12-01 (1).json`) не видалені.
  - `deleteFailureIgnored`: `delete` кидає → результат все одно `Uploaded`, `deleted` рахує лише вдалі.
  - `authErrorNeedsSignIn`: `DriveError(401, auth = true)` з `folder` → `NeedsSignIn`; `DriveError(500)` → `Failed`.
- [ ] **Step 2: Run** `./gradlew -q --no-watch-fs :core:test --tests '*BackupRunTest*'` — Expected: FAIL.
- [ ] **Step 3: Implement.** Порядок: папка (кеш `folderId` або `drive.folder("WristHub")`) → `list` → `Skip.unchanged` → create/update сьогоднішнього → ротація по датах з `list` + сьогодні.
- [ ] **Step 4: Run** the whole core suite `./gradlew -q --no-watch-fs :core:test` — Expected: PASS.
- [ ] **Step 5: Commit** `feat(backup): one backup run — upload, skip, rotate`.

### Task 6: Збирання і застосування стану (app)

**Files:**
- Create: `hub/app/src/main/kotlin/ua/wristhub/HubState.kt`, `hub/app/src/main/kotlin/ua/wristhub/HubApply.kt`
- Modify: `hub/app/src/main/kotlin/ua/wristhub/HubSettingsActivity.kt` (тіло `applied(key)` переїжджає в `HubApply.applied(ctx, key)`; активність викликає його)

**Interfaces:**
- Consumes: Task 1 `Snapshot/Part/FullBackup`, Task 3 `PrefsPart/RestorePlan`; store'и `RemontyStore`, `KolesaStore`, `BoxesStore`, `TarifyStore`, `PrefsSettingsStore`, `KursyStore`, `Lab`, `CalendarSync`.
- Produces:
  - `object HubApply { fun applied(ctx: Context, key: String) }` — те, що було в `HubSettingsActivity.applied`, плюс у кінці `KursyJob.schedule`, `Shortcuts.refreshLauncher`.
  - `object HubState { fun collect(ctx: Context): Snapshot; fun describe(key: String, p: Part): String?; fun apply(ctx: Context, s: Snapshot, selected: Set<String>); fun restore(ctx: Context, s: Snapshot, selected: Set<String>): String?; fun localEmpty(ctx: Context): Boolean; fun undoKeptOn(ctx: Context): String?; fun undo(ctx: Context): Boolean; val MAX: Map<String, Int> }`
    - `collect`: частини за специфікацією; тіла `boxes` = `Backup.boxesBody(ledger, cabinet)`, `remonty`/`kolesa` = кодек + prefs (`{"data":…, "prefs":…}`), `kursy` = `{"rates": KursyCodec, "prefs": …}`; `hub` = `{"lab":…, "calendar":…}`. Файл, що не читається (`store.broken`/`readOrNull() == null`) → `FullBackup.rawPart(сирий текст)`.
    - `restore`: пише `collect()` у `files/restore-before.json` → `apply` у порядку `RestorePlan.order` → `RestorePlan.enable` через `Lab.set` + `HubApply.applied` для кожного зміненого ключа → `CalendarSync` `pendingRebuild = true` → `BoxesWidget.updateAll`, `SvitloWidget` update. Будь-який виняток → `apply(before, all)` і повертає назву частини, що впала; `null` = успіх.
    - `describe`: для `remonty`/`kolesa`/`boxes` — ті самі рядки, що в ручному імпорті; `tarify` — «N точок обліку»; `svitlo` — «черга X» / «рахунок»; `kursy` — «N курсів»; `hub` — «увімкнені застосунки, порядок, календар».
    - `undoKeptOn` — «DD.MM», якщо знімок існує й молодший за 14 діб (старший — видаляється).

Цей task без нових unit-тестів: логіка рішень (білі списки, порядок, увімкнення, формат) уже покрита в Tasks 1–3; тут лише виклики Android store'ів. Наживо перевіряється в Task 9.

- [ ] **Step 1: Move `applied` to `HubApply`**, збірка `./gradlew -q --no-watch-fs :app:assembleDebug` — Expected: успіх; на емуляторі перемикач застосунку в налаштуваннях хаба працює як раніше (ярлики оновлюються).
- [ ] **Step 2: Implement `HubState`** за Interfaces.
- [ ] **Step 3: Build** `:app:assembleDebug` і `:core:test` — Expected: успіх.
- [ ] **Step 4: Commit** `feat(backup): collect and apply hub state; HubApply extracted`.

### Task 7: Вхід і фоновий бекап (app)

**Files:**
- Modify: `hub/app/build.gradle.kts` (+`implementation("com.google.android.gms:play-services-auth:21.3.0")`)
- Create: `hub/app/src/main/kotlin/ua/wristhub/DriveBackupJob.kt`

**Interfaces:**
- Consumes: Task 4 `DriveRest`, Task 5 `BackupRun/RunResult`, Task 6 `HubState.collect`, Task 2 `Nag`.
- Produces:
  - `object DriveAuth { fun available(ctx): Boolean /* GoogleApiAvailability */; fun request(): AuthorizationRequest; fun tokenSilently(ctx): String? /* authorize; hasResolution → null */ }`
  - `class BackupPrefs(ctx)` над prefs `backup`: `enabled`, `enabledAt`, `account`, `folderId`, `last: LastUpload?`, `lastSuccess`, `lastNag`, `status` (`ok`/`signin`/`error`), `lastSize`.
  - `object DriveBackupJob { fun schedule(ctx); fun cancel(ctx); fun runNow(ctx) /* OneTimeWork "drive-backup-now" */; fun run(ctx): RunResult }` — унікальна періодична `drive-backup`, 1 день, `NetworkType.CONNECTED`, `KEEP`; `Failed` → `Result.retry()`.
  - Сповіщення: канал `backup` «Резервні копії», `IMPORTANCE_LOW`; текст «Резервна копія не робилась N діб»; тап → `BackupActivity`.
  - `BootReceiver`/старт хаба нічого нового не роблять (WorkManager переживає перезавантаження).

- [ ] **Step 1: Implement** `DriveAuth`, `BackupPrefs`, `DriveBackupJob` (токен → `DriveRest(UrlConnectionTransport(), { token })` → `BackupRun.run` → оновити prefs → `Nag.due` → сповіщення). `NeedsSignIn` → `status = signin`, без ретраю.
- [ ] **Step 2: Build** `./gradlew -q --no-watch-fs :app:assembleDebug` і `:core:test` — Expected: успіх.
- [ ] **Step 3: Commit** `feat(backup): Google authorization and daily backup job`.

### Task 8: Екран «Резервні копії», відновлення, новий телефон (app)

**Files:**
- Create: `hub/app/src/main/kotlin/ua/wristhub/BackupActivity.kt`
- Modify: `HubSettingsActivity.kt` (картка «Резервні копії» з рядком статусу), `AndroidManifest.xml` (activity, не exported), `README.md`, `CHANGELOG.md`, `hub/app/version.properties` не чіпати (версію ставить `release.sh`).

**Interfaces:**
- Consumes: Tasks 6–7.
- Produces: екран за специфікацією (розділ UI) у стилі `Ui.settingsHeader`.

- [ ] **Step 1: Implement** екран:
  - перемикач → `AuthorizationClient.authorize`; `hasResolution` → `startIntentSenderForResult`; успіх → `account = drive.account()`, `enabledAt`, `schedule`, `runNow`; потім `BackupRun.copies` → якщо є копії і `HubState.localEmpty` → діалог «Знайдено копію від DD.MM — відновити?».
  - без GMS (`DriveAuth.available == false`) → «Потрібні сервіси Google Play», перемикач вимкнений.
  - «Змінити» → вимкнути, `prefs` очистити (`account`, `folderId`, `last`), знову `authorize` (вибір акаунта).
  - статус: «Остання копія: сьогодні 03:12 · 18 КБ» / «Потрібен вхід — [Увійти]» / «Не вдалося: …».
  - «Відновити з копії…» → список дат (`copies`) → `download` → `FullBackup.decode` → діалог з галочками по `PARTS`, де статус `TOO_NEW`/`BROKEN` — вимкнені з поясненням, невідомі ключі не показуються → «Відновити» → `HubState.restore` → діалог «Відновлено: …» з «Повернути як було» або «Не вдалося відновити <частина> — дані повернуто як було».
  - рядок «Повернути дані до відновлення (DD.MM)», поки `undoKeptOn != null`.
  - мережеві виклики — у фоновому потоці, UI через `runOnUiThread`.
- [ ] **Step 2: Build** `./gradlew -q --no-watch-fs :app:assembleDebug`, `:core:test`, `npm test` — Expected: успіх.
- [ ] **Step 3: README** — розділ «Резервні копії» + абзац для форків (власна реєстрація в Google Cloud для свого підпису). **CHANGELOG** — 0.13.0.
- [ ] **Step 4: Commit** `feat(backup): backups screen, restore with undo, new-phone offer`.

### Task 9: Реєстрація в Google Cloud і перевірка наживо

- [ ] **Step 1:** Отримати SHA-1 релізного і debug-ключів (`keytool -list -v`), передати власнику; провести власника через консоль (Drive API, consent screen External / In production, scope `drive.file`, два Android OAuth-клієнти `ua.wristhub`). Нічого з консолі не комітиться.
- [ ] **Step 2:** Емулятор: власник сам додає Google-акаунт (або перевірка на телефоні з його дозволу, foreground-перевірка перед кожним вводом). Сценарій: увімкнути → файл у папці «WristHub» на Диску → «Зробити копію зараз» без змін → `Unchanged` → змінити запис у Колесах → копія оновлена → «Відновити з копії…» лише Колеса → дані повернулись → «Повернути як було».
- [ ] **Step 3:** Фінальне ревʼю гілки субагентом (opus), фікси, privacy-grep `git log -p main..HEAD`, реліз 0.13.0 — лише за «го» власника.
