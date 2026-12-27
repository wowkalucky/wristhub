<img src="media/wristhub-icon-512.png" width="96" align="right" alt="WristHub icon">

# WristHub

**A small Android hub of micro-apps for everyday Ukrainian life, with companion apps on Huawei lite wearables: «Світло» (power-outage schedule), «Тарифи» (electricity and gas prices), «Бокси» (a shared garage's electricity bill), «Будови» (building and renovation spending), «Колеса» (vehicle costs and maintenance), «Курси» (the dollar rate), «Оселі» (what keeping a home costs) and «Кошелі» (the cost of living) — with a daily backup to your own Google Drive.**

[Українською →](README.uk.md) · [![Ko-fi](https://img.shields.io/badge/Ko--fi-support-FF5E5B?logo=ko-fi&logoColor=white)](https://ko-fi.com/wowkalucky)

Lightweight Huawei watches (WATCH FIT, Band, GT lite OS) run small JS apps but have **no internet access** of their own. WristHub is the phone-side companion: it fetches data, keeps it fresh in the background and serves it to watch apps over Huawei Wear Engine. Every watch micro-app gets its own phone screen, home-screen shortcut and widget.

The first micro-app, **Svitlo** («світло» = “electricity/light”), answers one question at a glance: *is the power on right now, and when does that change?* It reads the public scheduled-outage (ГПВ) data of **Prykarpattiaoblenergo** (Ivano-Frankivsk region) by outage queue (e.g. `6.2`) or by personal account number, and — in beta — of **Poltavaoblenergo** (Poltava region, by queue; its half-hour «switching, power may be absent» slots are drawn as a dashed arc).

| Hub | Svitlo · today | Svitlo · tomorrow | Тарифи |
|---|---|---|---|
| <img src="docs/screenshots/hub.png" width="200"> | <img src="docs/screenshots/svitlo.png" width="200"> | <img src="docs/screenshots/svitlo-tomorrow.png" width="200"> | <img src="docs/screenshots/tarify.png" width="200"> |

| Watch (today, before Wear Engine approval) | Watch app list | Wear Engine scenario |
|---|---|---|
| <img src="docs/wear-engine/watch-nolink.png" width="200"> | <img src="docs/wear-engine/watch-apps.png" width="200"> | <img src="docs/wear-engine/ux-flow.png" width="360"> |

> Unofficial personal project. Not affiliated with Huawei or with any energy company. Schedules come from the utility's public website and may change at any time — always double-check official sources.

## Features

**Svitlo on the phone** (works on any Android 8+ phone, no watch needed)
- 24-hour outage ring, same design as on the watch: past outages dimmed, upcoming ones bright, a dot for *now*, a bulb with the current state.
- «Черга 6.2 · наступне: 16:30» / «увімкнуть: 20:00», last update time, stale-data warning (> 2 h).
- «нема вже 1 год 10 хв · буде через 2 год 20 хв» — how long the current state lasts and when it changes; the screen ticks every minute.
- **Сьогодні / Завтра** sections: each outage with its hours (empty red bulb) and the hours of power until the next one (green bulb) — for planning batteries and charging. Tap a section and the ring draws that day.
- Operator picker: Prykarpattiaoblenergo (default) or Poltavaoblenergo β (queue only).
- **Home-screen widget** (2×2, resizable) — redraws on every fetch, at the next on/off switch, at midnight and every 15 min.
- **Shortcut** straight to the Svitlo screen (pinned shortcut + long-press menu of the app icon).
- **Calendar events** for every outage in a local «Світло» calendar with configurable reminders (none / 15 / 30 / 60 min). Huawei Health syncs the phone calendar to the watch, so outages show up in the watch calendar and reminders arrive as watch notifications — even without Wear Engine.
- Hourly background refresh (WorkManager), survives reboot; a failed fetch never erases the last good schedule.

**Тарифи on the phone** (phone-only for now)
- Your own metering points, named by you («Дім», «Дача», «Гараж», «Майстерня» …): the app speaks in tariff categories, the names are your context.
- Household: the fixed price (КМУ № 483) and, for a two-zone meter, night/day prices and which zone is on now.
- Small non-household (voltage class I/II): this month's universal-service price and — once published (~10th) — next month's with the change in %. No zones for non-household since 2019.
- Prices with or without VAT; source: pret.com.ua (Prykarpatenergotrade), refreshed daily; a partial or failed fetch keeps the last good prices.
- Gas: a «Газ» metering point with its supplier (Naftogaz of Ukraine or Prykarpatenergotrade) — the price per m³ with VAT as gas + delivery, next month's change once published, and the price history since November 2020 (index.minfin.com.ua).

**Налаштування** (⚙ on the hub screen) — switch each micro-app on or off and set their order on the hub screen (long press and drag); the hub log lives there. Experimental apps carry a flask.

**Бокси** (experimental) — splits a shared garage's electricity bill between boxes: the total kWh from the utility's customer cabinet, each box's sub-meter reading, payments and balances; a picture of the month for the group chat. Home-screen widget and a watch app with the same ring: one sector per box — green when its reading is in, orange when not; an orange «?» while the cabinet has no kWh for the month yet.

**Svitlo on the watch** (HUAWEI WATCH FIT 4 Pro, HarmonyOS lite wearable, API 23)
- The same ring with the current state; swipe for tomorrow; cached data with a staleness marker when the phone is unreachable.
- Gets data from WristHub over Wear Engine P2P messaging (see *Status*).

**Будови** (formerly «Ремонти», experimental) — plan and track building and renovation spending across objects (flat, storage room, parking space): stages as work types over rooms with plan/fact dates and dependencies, budgets by category, deals with prepayments, a forecast of what is still to come, price per m² now and forecast. Hryvnia first, dollars always alongside — at the expense's own rate or the day's НБУ / the object's «local» city rate (Ivano-Frankivsk, Poltava automatic; Kolomyia manual). Time analysis per stage, charts in ₴ or $, export/import by object, a dashboard picture to share. A watch app (`ua.wristhub.build`): a stage ring (progress / paid), the expected total in $, price per m², the end month; swipe for money and time.

**Колеса** (experimental) — money and maintenance of vehicles (car, van, motorcycle) from purchase to sale: records (fuel, charging, service, insurance, fines) in ₴ or $ at the day's rate, odometer readings, credit/leasing deals with planned payments; planned operations every N km and/or M months with the due date forecast from the owner's mileage, typical sets for ICE / EV / hybrid / motorcycle; a local calendar «Колеса» (09:00 on the due day, reminders days ahead — Huawei Health carries it to the watch); a home of four vectors — intensity (odometer, km a day), efficiency (clean / full / capital cost per km, the capital one with an estimated sale price), fact (the whole history by month and group) and expected (the next 90 days with a 13-week heatmap) — each with its own page, a ₴/$ switch and a capital switch; transport spending seen in «Кошелі» but missing here becomes a linked record in one tap; the cost of ownership after the sale; export/import by vehicle.

**Курси** (experimental) — the dollar today at a glance: the official НБУ rate and the cash rate in cities (Ivano-Frankivsk, Poltava, Kharkiv — from Minfin, automatic; Kolomyia typed in), the change since the previous day, and each source's history (30 days / 90 days / a year). One shared store of day rates that «Будови» and «Колеса» read from; one daily job.

**Оселі** (experimental) — what keeping each home costs: flats, houses, rented places. Charges by the month they arose in (from a bill or from memory), by type — a fixed sum, per resident (rubbish) or by meter (a reading gives the quantity; the unit price comes from «Тарифи» when linked; two-zone electricity), incomes as plus entries (rent, solar). The average per month over the last 12 months (each type only over its own months, so a missing bill never drags it down), the year, net of income, months as bars by type, «incomplete» months flagged; per type — quantity and price in time, a year ago split into «used more» and «price changed», seasons, the next 3 months expected. Optional capital (purchase, renovation): upkeep as % of it a year and the total cost of ownership. «Внести місяць» walks every type of a home for one month; a local calendar «Оселі» reminds to send readings and to pay.

**Кошелі** (experimental) — the cost of living, where the money goes: bank operations are the base (Monobank by a personal read-only token kept encrypted on the phone, synced in parts within the API's one-call-a-minute limit; PrivatBank by importing a Приват24 Excel statement), categorised by itself (your correction → a learned rule per counterparty → the paired app record → merchant code → words). Records of «Колеса», «Будови», «Оселі» find their pair in the statement and refine it, counted once; transfers between your own accounts are not spending; capital (a car, a home, a big renovation) apart. The average month over 12 full months, this month against it, months as bars by group, groups and categories, biggest and what grew; incomes with a hide switch and their own analysis by income source (an employer's statements imported in an open JSON format — `docs/income-format.md`: the gross is income, taxes and donations withheld are spending, compensations lower spending, the source's payouts to cards are not income twice; details such as the hourly rate in time); «Good deeds» and «Help to the army» as groups of their own; «Статки» — liquid money (Monobank cards and jars by themselves, cash, deposits and accounts the banks don't show typed with a date) and the objects of «Колеса», «Будови», «Оселі» at their estimated market value, month by month; how many months the liquid reserves last at the full and the basic cost of life, what to cut first, and the share of income the cost of life eats; regular and planned payments with «expected» — together with what «Колеса», «Оселі», «Будови» expect (operations, payments, averages marked), auto-«paid» and suggestions of repeating ones; a local calendar «Кошелі».

**Резервні копії** (⚙ → «Резервні копії») — a daily backup of every micro-app's data and the hub settings to the user's own Google Drive: one file `wristhub-YYYY-MM-DD.json` in a «WristHub» folder (scope `drive.file` — the app sees only what it created), 7 daily / 4 weekly / 6 monthly copies kept, a copy is skipped when nothing changed. Restore from any date with a choice of apps and «Повернути як було»; on a new phone, after sign-in, WristHub offers the newest copy. Passwords (the «Бокси» cabinet login) never go into a copy. Each app's own export/import («Поділитися») stays as well.

**Бокси on the watch** — the widget's ring; swipe between open months; «оновлено HH:mm».

### How fresh the data is

| Link | When |
|---|---|
| Svitlo: utility site → phone | hourly in the background (WorkManager), and on opening the screen if older than 15 min |
| Svitlo: phone → watch | when the watch app is opened and its data is older than 15 min, then hourly while it stays open |
| Тарифи: price sites → phone | daily |
| Бокси: utility cabinet → phone | on opening «Бокси»; in the background only while an open month still has no kWh (from the 1st of the next month), at most every 6 h; none after a wrong password, a 3 h pause after a lock or an error |
| Бокси: phone → widget | on leaving «Бокси», when cabinet kWh arrive, after reboot, every 30 min |
| Бокси: phone → watch | every time the watch app is opened (answered from what the phone already knows — the watch never waits for the cabinet) |
| Курси: rates → phone | daily in the background and on opening if today's is missing: НБУ (missed days and dates records lack backfilled), every automatic city (Minfin cash sell, else banks' average); Kolomyia typed in — shared by «Будови» and «Колеса» |
| Колеса: phone → calendar | after every change and daily: the local calendar «Колеса»: an event moves with its forecast; one done ahead of time leaves the calendar |
| Будови: phone → watch | every time the watch app is opened, from its own phone process (`:build`) while «Будови» is on |
| Оселі: phone → calendar | after every change and daily: readings and payment reminders for the next 3 months, a home's own events on their next date |
| Резервні копії: phone → Google Drive | daily in the background when switched on, and on «Зробити копію зараз»; skipped when nothing changed |

A watch app receives only while it is open (sends to a closed app return 206). The watch shows its last data with «немає зв'язку» when the phone does not answer.

## Status

| Part | State |
|---|---|
| Svitlo on the phone: screen, widget, shortcut, calendar | ✅ working |
| Тарифи on the phone | ✅ working |
| Updates from GitHub Releases + «Оновлено до X» changelog | ✅ working |
| Watch app UI, cache, protocol | ✅ installed and running on a WATCH FIT 4 Pro |
| Watch ↔ phone link (Wear Engine) | ✅ working (Huawei approved the permission on 2026-12-16) |
| Бокси: phone, widget, watch app | ✅ working (experimental) |
| Будови: phone, watch app | ✅ working (experimental) |
| Колеса: phone, calendar | ✅ working (experimental) |
| Курси: phone, shared rate store | ✅ working (experimental) |
| Оселі: phone, calendar | ✅ working (experimental) |
| Кошелі: banks, apps, plans | 🧪 new (0.15.0) |
| Резервні копії on Google Drive | 🧪 in testing (0.13.0) |

Huawei grants Wear Engine per app ID after a manual review (screenshots / UX diagram and a usage period are required for apps not on AppGallery). Until then the watch shows «немає зв’язку» and the calendar path is the way outages reach the wrist.

## How it works

```
 watch app «Світло»                     phone: WristHub                          utility
 ───────────────────                    ─────────────────                        ───────
 open app ──► {"v":1,"app":"svitlo",    HubService (foreground)
               "type":"svitlo.refresh"}  └─ Router → SvitloModule ──HTTPS POST──► be-svitlo.oe.if.ua
              Wear Engine P2P ─────────►     HttpRelay (host allow-list,          /schedule-by-search
                                              last-good cache)
 draws ring ◄── reply envelope ≈1–2 KB ◄─┘
                                        SvitloJob (hourly, WorkManager)
                                         ├─ SvitloStore  → Svitlo screen + widget
                                         └─ CalendarSync → «Світло» calendar → Huawei Health → watch
```

- **Envelope protocol** (`v`, `app`, `id`, `type`, `payload`): each watch micro-app talks to its own module in the hub. A receiver answers only envelopes addressed to its own watch app.
- **One watch app per phone process.** HiWear's `P2pClient` is a per-process singleton that hears only the peer set last, so Svitlo is served by `HubService` and «Бокси» by `BoxesLinkService` in a separate `:boxes` process, each with its own client.
- **HttpRelay** only lets a module reach its own hosts, and serves the last good response (marked `fromCache` with its original timestamp) when offline.
- **Core logic is pure Kotlin** (`hub/core`) and mirrors the watch JS (`watch/.../common`) rule for rule, with shared fixtures: schedule parsing (midnight-crossing slots, overlaps), current state, ring model, calendar diffing (DST-safe wall-clock times, only our own future events are touched).

## Repository layout

```
hub/                    Android app (Gradle, Kotlin) — the phone side
  core/                 pure Kotlin, no Android: everything that can be unit-tested (JUnit)
    src/main/kotlin/ua/wristhub/core/
      Envelope, Router, HttpRelay, SafeJsonFile, Backup, HubApps, UpdateCheck, Changelog   hub plumbing
      svitlo/           schedule parsing (Prykarpattia, Poltava), power state, day plan, ring/screen model, calendar diff
      tarify/           metering points, electricity tariffs (pret.com.ua), gas (Minfin)
      boxes/            garage ledger, bill split, the utility customer cabinet client
      remonty/          «Будови»: objects, stages, expenses, deals, forecast, timing, watch summary, export/import
      kolesa/           «Колеса»: vehicles, records, mileage, planned operations, calendar events, forecast, metrics
      kursy/ money/     «Курси» and the shared money layer: day rates (НБУ, cities), rate book, deals, money input
      oseli/            «Оселі»: homes, types, charges with meter readings, analysis, expected costs, calendar events
      koshel/           «Кошелі»: categories and MCC, rules, own transfers, pairs with apps, life cost, plans, Monobank client, xlsx/PrivatBank
      backup/           Google Drive backup: file format, rotation, Drive REST client, one backup run, restore rules
    src/test/…          the tests, same packages, with fixtures from the real sites
  app/                  Android glue, one flat package ua.wristhub:
                        *Activity (screens), *Store (storage), *Job/*Worker (WorkManager), *Widget, *LinkService
                        (Wear Engine per watch app), HubKit/Ui (shared UI), HubState/BackupActivity/DriveBackupJob (backup)
watch/                  «Світло» watch app (ua.wristhub.svitlo), HarmonyOS lite-wearable JS, DevEco Studio / hvigor
watch-boxes/            «Бокси» watch app (ua.wristhub.boxes)
watch-build/            «Будови» watch app (ua.wristhub.build)
  */entry/src/main/js/MainAbility/common/   per-app view + the shared envelope / hub link / cache code
test/                   Node tests for the watch JS (`npm test`), with fixtures
docs/
  superpowers/specs/    design of every feature (why, goals, decisions) — start here for any micro-app
  superpowers/plans/    the implementation plans that followed
  design/               design canvas and SVG mock-ups
  wear-engine/          Huawei Wear Engine application material
  screenshots/          README pictures
  wristhub-notes.md     operational notes: signing, watch builds, gotchas
media/                  WristHub logo and app icon (SVG, PNG)
release.sh              tests → signed APK → tag → GitHub Release (notes from CHANGELOG.md)
PRIVACY.md              privacy policy (also for the Google Drive backup consent screen)
```

## Build & test

Requirements: JDK 17, Android SDK (API 35), Node 22+, DevEco Studio (for the watch app).

```bash
# watch logic tests
npm test

# hub: core tests + debug APK (add --no-watch-fs if Gradle's file watching misbehaves on macOS)
cd hub && ./gradlew :core:test :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The hub build signs with a keystore described by `signing/wristhub.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; the `signing/` directory is git-ignored). Create your own keystore there, or point the `hub` signing config at your debug keystore.

Watch app: open `watch/` in DevEco Studio, set up signing (File → Project Structure → Signing Configs) with your own certificate and profile, then build the HAP (or use the hvigor command in [`docs/wristhub-notes.md`](docs/wristhub-notes.md)). Keep your local `build-profile.json5` out of commits with `git update-index --skip-worktree watch/build-profile.json5`.

### Releases and updates

Add a `## 0.3.0` section to [`CHANGELOG.md`](CHANGELOG.md), commit, then `./release.sh 0.3.0`: it runs the tests, builds the signed release APK locally, bumps `hub/version.properties`, tags `v0.3.0`, pushes and creates a GitHub Release with `wristhub-0.3.0.apk` and that changelog section as the notes. The update card shows the notes before installing, and after an update WristHub shows «Оновлено до 0.3.0» with what changed (the changelog ships inside the APK).

Installed phones check the latest GitHub Release once a day and show a notification; the main screen has «Перевірити / Оновити». The APK is downloaded only from `github.com`, checked to be `ua.wristhub` with a higher version code, and installed through the system installer (Android always asks the user to confirm; the first time it also asks to allow installs from WristHub). Updates work only between APKs signed with the same key. [Obtainium](https://github.com/ImranR98/Obtainium) pointed at this repository works as well.

### Google Drive backup in your own build

The Drive backup signs in through Google Play Services with an Android OAuth client bound to the package `ua.wristhub` and the APK's signing certificate — nothing secret lives in the repository. A build signed with another key needs its own registration: a Google Cloud project with the Drive API on, an OAuth consent screen with the single scope `https://www.googleapis.com/auth/drive.file` (non-sensitive — no Google verification, can be published straight to production), and an *Android* OAuth client with your package name and SHA-1 (one for the release key, one for the debug key).

### Running it with your own watch

1. Register an Android app in AppGallery Connect, put its app ID into `hub/app/src/main/AndroidManifest.xml` (`com.huawei.hms.client.appid`) and apply for the **Wear Engine** service (*Basic device information* is enough).
2. Sign the watch app with your own certificate and update the fingerprint in `hub/app/.../WatchApps.kt` (how to compute it is in `docs/wristhub-notes.md`), and the phone fingerprint on the watch side.
3. Huawei Health must be installed on the phone and paired with the watch.

Without Wear Engine approval everything phone-side still works: screen, widget, shortcut and calendar events (which Huawei Health brings to the watch).

## Lessons from the lite-wearable JS engine

Hard-won, not documented anywhere obvious (details in [`docs/wristhub-notes.md`](docs/wristhub-notes.md)):

- **No `RegExp`.** A single regex literal in page JS makes the install fail with the opaque *error 34 «Internal error»*. There is a test that forbids regex in watch code.
- **Never name a page method `render` or `styleSheet`.** The loader overwrites them; you get a `TypeError` and a blank page.
- **No Bluetooth JS module** (`system.bluetooth`, `ohos.bluetooth*` are all undefined) — Wear Engine is the only data path; there is no BLE side channel.
- **The canvas drops arcs with a negative angle** — keep `arc()` angles within 0..2π (split an arc that crosses 3 o'clock); the font has no `✓`.
- **One Wear Engine P2P client per phone process** — two watch apps need two processes on the phone.
- Caches live in `@system.file` (`internal://app/…`) rather than `@system.storage`, which is meant for small key/value pairs.
- On the WATCH FIT 4 Pro third-party apps cannot add watch-face complications or widgets; the bottom button's single press can be mapped to the app.

## License

[MIT](LICENSE)
