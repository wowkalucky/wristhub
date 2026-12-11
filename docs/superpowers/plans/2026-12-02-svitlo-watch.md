# Svitlo Watch Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Huawei Watch Fit 4 Pro app, launched from a watch-face shortcut, that shows whether the power is on now, a 24-hour ring of today's outages, and the configured queue — using the open svitlo.oe.if.ua backend.

**Architecture:** Stage 0 is a throwaway spike that gates everything: can a sideloaded app run on the Fit 4 Pro, do network requests work from it, and can it sit in the watch-face shortcut slot. Stage 1 is the watch app (approach A): pure, transport-agnostic logic modules (parse → state → ring geometry → request building → sync policy) unit-tested on Node, plus thin watch pages (main, setup) that wire them to `@system.fetch` / `@system.storage` and a canvas. The phone app (stage 2) is out of this plan.

**Tech Stack:** HarmonyOS lite-wearable JS (DevEco Studio, HML/CSS/JS, `@system.fetch`, `@system.storage`, `<canvas>`), Node ≥ 20 built-in `node:test` for logic tests. No npm dependencies. If the spike shows the Fit 4 Pro needs the ArkTS wearable stack instead, the logic modules carry over unchanged and only Tasks 6–7 are re-planned.

**Spec:** `docs/superpowers/specs/2026-12-02-svitlo-watch-design.md`

## Global Constraints

- Project root: `~/priv/svitlo-watch/`. Logic modules live in `entry/src/main/js/default/common/` (exact prefix confirmed by the spike's DevEco template; if it differs, use the template's `common/` dir and keep file names).
- Logic modules: ES module syntax, **ES2015 subset only** (JerryScript): no `?.`, `??`, `padStart`, `Intl`, `async/await`, object spread. No access to `@system.*` — those are injected.
- API base URL: `https://be-svitlo.oe.if.ua/`. Endpoints: `GET schedule-by-queue?queue=<code>`, `POST schedule-by-search` (form-urlencoded `accountNumber=<8 digits>&userSearchChoice=pob&address=`), `GET gpv-queue-list`.
- Ring: 00:00 at top, clockwise, full circle = 1440 min.
- Staleness: data older than **2 h** → state `unknown`. Refresh on open/resume if data older than **15 min**; while screen active, timer every **60 min**. Never keep the screen awake.
- No schedule for today in cache → `unknown`. Unparseable slot → `nodata`, never a guess.
- UI copy (Ukrainian, exact): `Черга {q} · наступне: {HH:MM}`, `оновлено {HH:MM}`, `відключень не заплановано`, `немає даних`, `споживача не знайдено`.
- Nothing personal hard-coded: no default account or queue; first launch opens setup.
- Main screen renders from cache immediately, network refresh afterwards.

## Review Focus

1. **Slot crossing midnight** (`22:00–02:00`, or `to: "24:00"`) — today's ring shows 22:00–24:00, and at 01:00 tomorrow the bulb is off. → test in Task 1 and Task 2.
2. **Fetched late evening, cache has only yesterday's date by next morning** — bulb `unknown`, not "on". → test in Task 2.
3. **Account not found** (HTTP 204, or `hasQueue` ≠ `"yes"`) — setup shows `споживача не знайдено`, settings not saved. → test in Task 4.
4. **Network failure on refresh** — previous cache kept and shown with its old `оновлено` time. → test in Task 5.
5. **Response lacks the configured queue key** (queue renamed/removed) — `nodata`, not "no outages". → test in Task 1.

---

### Task 0: Spike — can this run on the Fit 4 Pro? (GATE, throwaway)

No tests, no commits of spike code. Output is `docs/spike-notes.md`.

- [ ] **Step 1:** Create/log in to a Huawei developer account; install DevEco Studio (latest) and confirm which device templates list a "Lite Wearable" or "Wearable" target.
- [ ] **Step 2:** Create a throwaway lite-wearable JS project in `~/priv/svitlo-watch/spike/` with a page that shows "Hello".
- [ ] **Step 3:** Register the watch (DevEco Assistant / device registration via Huawei Health), generate a debug certificate bound to it, build and install the HAP on the Fit 4 Pro. **Owner must do the account and on-watch confirmation steps; the agent guides.**
- [ ] **Step 4:** Add a button calling `@system.fetch` GET `https://be-svitlo.oe.if.ua/schedule-by-queue?queue=6.2`; show `code` and the first 60 chars of `data` on screen. Also test a POST to `schedule-by-search`.
- [ ] **Step 5:** On the watch: long-press the face → edit shortcut slot → check whether the spike app is selectable.
- [ ] **Step 6:** Write `docs/spike-notes.md`: stack/template used, exact `js/default` path, fetch GET/POST result (works / error text), shortcut slot (yes/no), install steps that worked.
- [ ] **Step 7: Gate.** If install fails or fetch fails → STOP and report to the owner (approach B becomes required). If only the shortcut slot fails → report, continue only on owner's word. Otherwise continue to Task 1. Delete `spike/`.

---

### Task 1: Project skeleton + schedule parser

**Files:**
- Create: `package.json`, `.gitignore`, the DevEco lite-wearable project (from the template the spike used)
- Create: `entry/src/main/js/default/common/schedule.js`
- Test: `test/schedule.test.js`

**Interfaces:**
- Produces:
  - `parseTime(s: string) -> number | null` — `"08:30"` → 510, `"24:00"` → 1440, anything else → `null`.
  - `parseSchedule(json: any, queue: string) -> Schedule`
  - `Schedule = { status: 'ok' | 'nodata', queue: string, updatedAt: string|null /* "01.12.2026 21:07" */, days: Day[] }`
  - `Day = { date: string /* "2026-12-02" */, outages: {from: number, to: number}[] }` — minutes, sorted by `from`, merged if overlapping, each `0 ≤ from < to ≤ 1440`.
  - `json` may be the by-queue array or the search object (`{current, schedule}`); both handled.

- [ ] **Step 1:** `git init`; `package.json` = `{"name":"svitlo-watch","private":true,"type":"module","scripts":{"test":"node --test test/"}}`; commit the spec and this plan.
- [ ] **Step 2: Write failing tests** (`test/schedule.test.js`, fixture = the real response in the spec):

```js
test('parses real by-queue response', () => {
  const s = parseSchedule(FIXTURE_6_2, '6.2');
  assert.equal(s.status, 'ok');
  assert.equal(s.updatedAt, '01.12.2026 21:07');
  assert.deepEqual(s.days, [{ date: '2026-12-02', outages: [{from: 480, to: 630}, {from: 990, to: 1200}] }]);
});
test('accepts search-shaped object', () => { /* {current:{...}, schedule: FIXTURE_6_2} → same days */ });
test('slot crossing midnight splits onto next day', () => {
  // eventDate 02.12.2026, 22:00-02:00 → 02.12 [1320,1440] and 03.12 [0,120]
});
test('24:00 is end of day', () => { /* 20:00-24:00 → {from:1200,to:1440} */ });
test('date present but queue has empty list → ok with no outages', () => {});
test('queue key missing from response → nodata', () => {});
test('empty array → nodata', () => {});
test('garbage time "8h" → nodata', () => {});
test('overlapping/unsorted slots are sorted and merged', () => {});
```

- [ ] **Step 3:** Run `npm test` → FAIL (module not found).
- [ ] **Step 4:** Implement `parseTime` and `parseSchedule` in `common/schedule.js`. Date `"02.12.2026"` → `"2026-12-02"`. Next-day date via `Date` arithmetic on local Y/M/D.
- [ ] **Step 5:** Run `npm test` → PASS.
- [ ] **Step 6:** Commit `feat: schedule parser`.

---

### Task 2: Power state now

**Files:**
- Create: `entry/src/main/js/default/common/state.js`
- Test: `test/state.test.js`

**Interfaces:**
- Consumes: `Schedule`, `Day` (Task 1).
- Produces:
  - `dateKey(d: Date) -> string` — local `"YYYY-MM-DD"`.
  - `computeState(schedule: Schedule|null, now: Date, fetchedAt: number|null) -> State`
  - `State = { kind: 'on' | 'off' | 'unknown', reason: null | 'stale' | 'no-today' | 'nodata' | 'empty', next: null | { atMin: number, dayOffset: 0|1, toOn: boolean }, today: Day|null }`
  - `next` = the next transition (off→on or on→off), looking into tomorrow if today's are exhausted and tomorrow is in the schedule; an outage ending at 1440 that continues at 0 tomorrow is one outage.
  - `reason: 'empty'` with `kind: 'on'` = today present, no outages (→ `відключень не заплановано`).

- [ ] **Step 1: Write failing tests** (all with local `new Date(2026, 11, 2, H, M)`):

```js
test('09:00 inside 08:00-10:30 → off, next 10:30 toOn', () => {});
test('11:00 → on, next 16:30 toOn=false', () => {});
test('21:00 after last slot, no tomorrow → on, next null', () => {});
test('21:00 with tomorrow 08:00 → next {atMin:480, dayOffset:1}', () => {});
test('01:00 on 03.12 inside carried-over 22:00-02:00 → off', () => {});
test('outage ending 24:00 continuing tomorrow 00:00-01:00 → next is 01:00 tomorrow', () => {});
test('fetchedAt 2h01m ago → unknown/stale', () => {});
test('fetchedAt 1h59m ago → not stale', () => {});
test('cache has only 01.12, now 02.12 → unknown/no-today', () => {});
test('schedule.status nodata → unknown/nodata', () => {});
test('today with no outages → on/empty', () => {});
test('null schedule → unknown/nodata', () => {});
```

- [ ] **Step 2:** `npm test` → FAIL.
- [ ] **Step 3:** Implement in `common/state.js`. Stale limit constant `STALE_MS = 2*60*60*1000`, exported.
- [ ] **Step 4:** `npm test` → PASS.
- [ ] **Step 5:** Commit `feat: compute power state`.

---

### Task 3: Ring geometry + labels

**Files:**
- Create: `entry/src/main/js/default/common/ring.js`
- Test: `test/ring.test.js`

**Interfaces:**
- Consumes: `Day`, `State` (Tasks 1–2).
- Produces:
  - `minToRad(min: number) -> number` — canvas angle: 0 min → `-π/2`, clockwise, 1440 → `3π/2`.
  - `outageArcs(day: Day|null) -> {start: number, end: number}[]` — radians, for `ctx.arc(cx, cy, r, start, end)`.
  - `hhmm(min: number) -> string` — `510` → `"08:30"`, `1440` → `"24:00"`.
  - `statusLine(queue: string, state: State) -> string` — exact copy from Global Constraints: `Черга 6.2 · наступне: 16:30`; `Черга 6.2` when `next` null; `відключень не заплановано` for `empty`; `немає даних` for `nodata`.
  - `updatedLine(fetchedAt: number|null) -> string` — `оновлено 09:46` (local time) or `немає даних`.

- [ ] **Step 1: Write failing tests:** `minToRad(0)=-π/2`, `minToRad(360)=0`, `minToRad(720)=π/2`; `outageArcs` for 6.2 fixture gives 2 arcs with `start=minToRad(480)`; `hhmm` cases; each `statusLine` variant with exact strings above; `updatedLine` for a fixed local Date.
- [ ] **Step 2:** `npm test` → FAIL.
- [ ] **Step 3:** Implement (zero-pad by hand, no `padStart`).
- [ ] **Step 4:** `npm test` → PASS.
- [ ] **Step 5:** Commit `feat: ring geometry and labels`.

---

### Task 4: API requests and responses

**Files:**
- Create: `entry/src/main/js/default/common/api.js`
- Test: `test/api.test.js`

**Interfaces:**
- Consumes: `parseSchedule` (Task 1).
- Produces:
  - `Settings = { mode: 'queue', queue: string } | { mode: 'account', account: string, queue: string|null }`
  - `BASE = 'https://be-svitlo.oe.if.ua/'`
  - `scheduleRequest(settings: Settings) -> { url, method: 'GET'|'POST', header: object, data: string|null }` — matches `@system.fetch` option names. Account mode → POST `schedule-by-search`, header `Content-Type: application/x-www-form-urlencoded`, data `accountNumber=<acc>&userSearchChoice=pob&address=`.
  - `queueListRequest() -> same shape` (GET `gpv-queue-list`).
  - `handleScheduleResponse(settings, code: number, body: string) -> { ok: true, settings: Settings, schedule: Schedule } | { ok: false, error: 'not-found' | 'http' | 'parse' }` — account mode fills `settings.queue` from `current.queue + '.' + current.subQueue`.
  - `parseQueueList(body: string) -> string[]` — `["1.1", …]`.
  - `isValidAccount(s: string) -> boolean` — exactly 8 digits.

- [ ] **Step 1: Write failing tests:** request shape for each mode (exact url/body); account response fixture (from spec) → `settings.queue === '6.2'` and 1 day; code 204 → `not-found`; `hasQueue: "no"` → `not-found`; code 500 → `http`; body `"<html>"` → `parse`; queue-list fixture → codes; `isValidAccount('12345678')` true, `'2602412'` / `'2602412a'` false.
- [ ] **Step 2:** `npm test` → FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** `npm test` → PASS.
- [ ] **Step 5:** Commit `feat: api requests and response handling`.

---

### Task 5: Sync policy and cache

**Files:**
- Create: `entry/src/main/js/default/common/sync.js`
- Test: `test/sync.test.js`

**Interfaces:**
- Consumes: Tasks 1, 2, 4.
- Produces:
  - `Cache = { settings: Settings|null, schedule: Schedule|null, fetchedAt: number|null }`; storage key `'svitlo.cache'`, JSON string.
  - `REFRESH_MS = 15*60*1000`, `TIMER_MS = 60*60*1000`.
  - `needsRefresh(cache: Cache, nowMs: number) -> boolean` — true if `fetchedAt` null or older than `REFRESH_MS`, false if no settings.
  - `refresh(cache: Cache, deps: { fetch(req, onDone(code, body), onFail(err)), now(): number }, onResult(cache: Cache, error: string|null))` — callback-style (no Promises assumption on the watch). On success returns new cache with possibly updated `settings.queue`; on any failure returns the **old cache unchanged** plus the error.
  - `loadCache(raw: string|null) -> Cache`, `saveCache(cache) -> string` — tolerate corrupt/empty raw → empty cache.

- [ ] **Step 1: Write failing tests:** `needsRefresh` at 14 min / 16 min / null / no settings; `refresh` with a fake fetch returning the 6.2 fixture → new `fetchedAt = now()`; fake `onFail` → old cache, error `'network'`; fake 204 in account mode → old cache, `'not-found'`; `loadCache('{bad')` → empty cache; round-trip save/load.
- [ ] **Step 2:** `npm test` → FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** `npm test` → PASS.
- [ ] **Step 5:** Commit `feat: sync policy and cache`.

---

### Task 6: Main page (watch)

**Files:**
- Modify/Create: `entry/src/main/js/default/pages/index/index.hml`, `index.css`, `index.js`
- Create: `entry/src/main/js/default/common/platform.js` — the only file touching `@system.fetch` / `@system.storage`; adapts them to the `deps` / raw-string shapes of Task 5.

**Interfaces:**
- Consumes: everything above.
- Produces: page `pages/index` (app entry). Navigates to `pages/setup` when `cache.settings` is null or on tap of the status line.

- [ ] **Step 1:** `onInit`: load cache from storage → compute state → render (no network wait). Then if `needsRefresh` → `refresh` → save → re-render. On `onShow` (resume) repeat the check. While shown, `setInterval(TIMER_MS)` → refresh; cleared in `onHide`/`onDestroy`.
- [ ] **Step 2:** Canvas: grey full ring, red `outageArcs(state.today)`, white tick at `minToRad(nowMin)`, bulb in centre — on: lit, off: crossed out (as the PWA icon), unknown: grey with `?`. Text: `statusLine`, `updatedLine`. Re-draw every minute while shown (state can flip). Swipe up/down toggles the ring to tomorrow's `Day` (if present in `schedule.days`), with a small `завтра` label and no now-tick; bulb always shows the current state.
- [ ] **Step 3:** Verify in DevEco previewer with three cache fixtures injected via a temporary dev flag (on / off / stale) — screenshots match the descriptions above. Remove the flag.
- [ ] **Step 4:** `npm test` still PASS; build HAP without errors.
- [ ] **Step 5:** Commit `feat: main watch screen`.

---

### Task 7: Setup page (watch)

**Files:**
- Create: `entry/src/main/js/default/pages/setup/setup.hml`, `setup.css`, `setup.js`
- Modify: `config.json` (register page)

**Interfaces:**
- Consumes: `queueListRequest`, `parseQueueList`, `isValidAccount`, `refresh`, `platform.js`.

- [ ] **Step 1:** Two choices: «Черга» → scrollable list from `gpv-queue-list` (fallback list `1.1…6.2` if offline); «Рахунок» → 8 single-digit pickers + «Готово».
- [ ] **Step 2:** On confirm: build `Settings`, run `refresh`; on success save cache and `router.replace` to index; on `not-found` show `споживача не знайдено` and stay; on network error show `немає даних` and stay.
- [ ] **Step 3:** Verify in previewer: queue pick → index shows that queue; account `12345678` → index shows `Черга 6.2`; account `00000000` → `споживача не знайдено`.
- [ ] **Step 4:** Commit `feat: setup screen`.

---

### Task 8: On-watch acceptance

- [ ] **Step 1:** Build signed HAP, install on the Fit 4 Pro (steps from `docs/spike-notes.md`).
- [ ] **Step 2:** Owner assigns the app to the watch-face shortcut slot.
- [ ] **Step 3:** Check against the site at the same moment: bulb state, ring sectors, `наступне` time match svitlo.oe.if.ua for the owner's queue.
- [ ] **Step 4:** Airplane-mode the phone, reopen app → cached screen with old `оновлено`; after 2 h → grey `?`.
- [ ] **Step 5:** Note any visual tweaks for the final polish pass (owner: «фінальний вигляд доточуємо в кінці»). Commit notes to `docs/polish-notes.md`.
