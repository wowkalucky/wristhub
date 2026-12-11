# Світло на телефоні — Implementation Plan

> Executed inline (superpowers:executing-plans).

**Goal:** phone screen for Svitlo with a home-screen shortcut. **Spec:** `docs/superpowers/specs/2026-12-02-svitlo-watch-design.md` § «Світло на телефоні».
**Architecture:** pure state/format logic + day (de)serialization in `:core` (tested); Android view/activity glue in `:app`.

## Global Constraints
- Zone `Europe/Kiev`; STALE = 2 h; refresh-on-open threshold 15 min; strings identical to watch (`світло є`, `немає світла`, `стан невідомий`, `Черга X · наступне: HH:MM`, `· увімкнуть:`, `завтра `, `оновлено [dd.MM ]HH:mm`, `відключень не заплановано`, `немає даних`).
- No regex-free constraint on phone; minSdk 26.

## Review Focus
- Outage running past midnight (to = 1440 and tomorrow starts at 0) → «увімкнуть: завтра HH:MM».
- Failed fetch must not erase the last good days.
- Shortcut on a launcher that does not support pinning → button hidden/disabled, no crash.
- Settings change (queue) → stored days of the old queue must not be shown as the new queue.
- Opening from shortcut while the process is dead → screen renders from stored data.

### Task 1: core `PowerState` + `DaysCodec`
Files: `hub/core/src/main/kotlin/ua/wristhub/core/svitlo/PowerState.kt`, test `.../svitlo/PowerStateTest.kt`.
- `data class Next(atMin:Int, dayOffset:Int, toOn:Boolean)`; `data class State(kind:String /*on|off|unknown*/, reason:String?, next:Next?, today:Day?)`
- `object PowerState { STALE_MS; compute(days, nowDate:LocalDate, nowMin:Int, nowMs:Long, fetchedAt:Long?): State; statusLine(queue, State); updatedLine(fetchedAt, now:ZonedDateTime); hhmm(min) }` — port of state.js/ring.js.
- `object DaysCodec { encode(queue, days): String; decode(s): Pair<String, List<Day>>? }` (kotlinx json).
- Tests: on with next; off split; off past midnight → tomorrow; stale → unknown; empty → reason empty; no-today; status/updated lines; codec round-trip + garbage → null.

### Task 2: persist in `SvitloJob`
On `r.days != null` save `days` (DaysCodec) + `fetchedAt`; on settings change clear them (MainActivity/SvitloActivity save path). Glue, verified on device.

### Task 3: `RingView` + `SvitloActivity` + shortcuts
- `RingView` draws ring from `State`/arcs (colors from watch COLORS).
- `SvitloActivity`: ring, state, lines, tomorrow list, Оновити, settings card (moved from MainActivity), «Додати на робочий стіл».
- `MainActivity`: drop Svitlo card; micro-app row clickable → SvitloActivity.
- Manifest: SvitloActivity exported with `ua.wristhub.SVITLO` action; `res/xml/shortcuts.xml` static shortcut; pinned via `ShortcutManager.requestPinShortcut` (hidden when `!isRequestPinShortcutSupported`).
- Verify: `:core:test`, `:app:assembleDebug`, install, screenshot.
