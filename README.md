# WristHub

**A tiny Android hub that feeds micro-apps on Huawei lite wearables — starting with «Світло» (Svitlo), a power-outage schedule for Ukraine.**

[Українською →](README.uk.md)

Lightweight Huawei watches (WATCH FIT, Band, GT lite OS) run small JS apps but have **no internet access** of their own. WristHub is the phone-side companion: it fetches data, keeps it fresh in the background and serves it to watch apps over Huawei Wear Engine. Every watch micro-app gets its own phone screen, home-screen shortcut and widget.

The first micro-app, **Svitlo** («світло» = “electricity/light”), answers one question at a glance: *is the power on right now, and when does that change?* It reads the public scheduled-outage (ГПВ) data of **Prykarpattiaoblenergo** (Ivano-Frankivsk region) by outage queue (e.g. `6.2`) or by personal account number, and — in beta — of **Poltavaoblenergo** (Poltava region, by queue; its half-hour «switching, power may be absent» slots are drawn as a dashed arc).

| Phone: hub | Phone: Svitlo screen | Watch | Wear Engine scenario |
|---|---|---|---|
| <img src="docs/wear-engine/phone.jpg" width="200"> | 24-hour ring, state, next change, tomorrow | <img src="docs/wear-engine/watch-nolink.png" width="200"> | <img src="docs/wear-engine/ux-flow.png" width="360"> |

> Unofficial personal project. Not affiliated with Huawei or with any energy company. Schedules come from the utility's public website and may change at any time — always double-check official sources.

## Features

**Svitlo on the phone** (works on any Android 8+ phone, no watch needed)
- 24-hour outage ring, same design as on the watch: past outages dimmed, upcoming ones bright, a dot for *now*, a bulb with the current state.
- «Черга 6.2 · наступне: 16:30» / «увімкнуть: 20:00», last update time, stale-data warning (> 2 h).
- Tomorrow's outages as a list as soon as the utility publishes them.
- **Home-screen widget** (2×2, resizable) — redraws on every fetch, at the next on/off switch, at midnight and every 15 min.
- **Shortcut** straight to the Svitlo screen (pinned shortcut + long-press menu of the app icon).
- **Calendar events** for every outage in a local «Світло» calendar with configurable reminders (none / 15 / 30 / 60 min). Huawei Health syncs the phone calendar to the watch, so outages show up in the watch calendar and reminders arrive as watch notifications — even without Wear Engine.
- Hourly background refresh (WorkManager), survives reboot; a failed fetch never erases the last good schedule.

**Svitlo on the watch** (HUAWEI WATCH FIT 4 Pro, HarmonyOS lite wearable, API 23)
- The same ring with the current state; swipe for tomorrow; cached data with a staleness marker when the phone is unreachable.
- Gets data from WristHub over Wear Engine P2P messaging (see *Status*).

## Status

| Part | State |
|---|---|
| Phone screen, widget, shortcut, calendar | ✅ working |
| Watch app UI, cache, protocol | ✅ installed and running on a WATCH FIT 4 Pro |
| Watch ↔ phone link (Wear Engine) | ⏳ waiting for Huawei to approve the Wear Engine permission for the app ID |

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

- **Envelope protocol** (`v`, `app`, `id`, `type`, `payload`): each watch micro-app talks to its own module in the hub. The router checks that the envelope's `app` matches the watch app that actually sent it.
- **HttpRelay** only lets a module reach its own hosts, and serves the last good response (marked `fromCache` with its original timestamp) when offline.
- **Core logic is pure Kotlin** (`hub/core`) and mirrors the watch JS (`watch/.../common`) rule for rule, with shared fixtures: schedule parsing (midnight-crossing slots, overlaps), current state, ring model, calendar diffing (DST-safe wall-clock times, only our own future events are touched).

## Repository layout

```
watch/            HarmonyOS lite-wearable JS app (bundle ua.wristhub.svitlo), built with DevEco Studio / hvigor
  entry/src/main/js/MainAbility/common/   schedule, state, ring, view, cache, envelope, hub link
test/             Node tests for the watch logic (node --test)
hub/              Android app (Gradle, Kotlin)
  core/           pure Kotlin: envelope, router, HTTP relay, Svitlo parsing/state/screen model, calendar diff (+ tests)
  app/            Android glue: HubService, WearLink, SvitloActivity, RingView, SvitloWidget, CalendarSync, SvitloJob
docs/             design spec & plans, design canvas, Wear Engine application material, operational notes
```

## Build & test

Requirements: JDK 17, Android SDK (API 35), Node 22+, DevEco Studio (for the watch app).

```bash
# watch logic tests
npm test

# hub: core tests + debug APK
cd hub && ./gradlew :core:test :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The hub build signs with a keystore described by `signing/wristhub.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; the `signing/` directory is git-ignored). Create your own keystore there, or point the `hub` signing config at your debug keystore.

Watch app: open `watch/` in DevEco Studio, set up signing (File → Project Structure → Signing Configs) with your own certificate and profile, then build the HAP (or use the hvigor command in [`docs/wristhub-notes.md`](docs/wristhub-notes.md)). Keep your local `build-profile.json5` out of commits with `git update-index --skip-worktree watch/build-profile.json5`.

### Releases and updates

Add a `## 0.3.0` section to [`CHANGELOG.md`](CHANGELOG.md), commit, then `./release.sh 0.3.0`: it runs the tests, builds the signed release APK locally, bumps `hub/version.properties`, tags `v0.3.0`, pushes and creates a GitHub Release with `wristhub-0.3.0.apk` and that changelog section as the notes. The update card shows the notes before installing, and after an update WristHub shows «Оновлено до 0.3.0» with what changed (the changelog ships inside the APK).

Installed phones check the latest GitHub Release once a day and show a notification; the main screen has «Перевірити / Оновити». The APK is downloaded only from `github.com`, checked to be `ua.wristhub` with a higher version code, and installed through the system installer (Android always asks the user to confirm; the first time it also asks to allow installs from WristHub). Updates work only between APKs signed with the same key. [Obtainium](https://github.com/ImranR98/Obtainium) pointed at this repository works as well.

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
- Caches live in `@system.file` (`internal://app/…`) rather than `@system.storage`, which is meant for small key/value pairs.
- On the WATCH FIT 4 Pro third-party apps cannot add watch-face complications or widgets; the bottom button's single press can be mapped to the app.

## License

[MIT](LICENSE)
