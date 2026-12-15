# Svitlo Guide & Help Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A coach-mark guide over the real «Світло» screen (auto on first open, re-runnable from «?») with a demo schedule, plus a «Як користуватися» help screen.
**Architecture:** Core holds the guide content, help sections, demo schedule and the auto-show rule (pure, JUnit-tested). The app adds a `CoachOverlay` view, a shared day-rows renderer, the «?» menu and `SvitloHelpActivity`; `SvitloActivity` gets a demo mode that never touches stores.
**Tech Stack:** Kotlin, Android Views/Canvas (programmatic UI, `Ui.kt`), kotlin.test.
**Spec:** docs/superpowers/specs/2026-12-15-svitlo-guide-design.md

## Global Constraints
- No third-party UI libraries; no XML layouts; colours from `Ui`.
- Ukrainian copy, short, informal «ти».
- No real accounts/queues/addresses; demo queue «6.2».
- Demo data never reaches `SvitloStore`, `SvitloWidget`, calendar, watch or `SvitloJob`.
- Guide version constant = 1; auto-show iff stored version < current.
- Demo «now» fixed at 14:20 of today's date.

## Review Focus
- Guide running while the 60-s ticker or `HubLog` listener fires: demo must stay on screen, widget not updated from demo.
- Device without pin-shortcut support: step 8 skipped, counter shows «n / 8».
- Activity recreated mid-guide (rotation/theme): no crash; the seen-flag is written only on finish, so a first-run guide simply restarts.
- Small screen: target near bottom (shortcut button) — bubble flips above, both visible after scroll.
- «Детальніше →» then back: returns to the guide at the same step.

---

### Task 1: Core guide content, demo schedule, auto-show rule
**Files:** Create `hub/core/src/main/kotlin/ua/wristhub/core/svitlo/Guide.kt`; Test `hub/core/src/test/kotlin/ua/wristhub/core/svitlo/GuideTest.kt`

**Produces:**
- `enum class GuideTarget { RING, LEGEND, TODAY, TOMORROW, REFRESH, SETTINGS, CALENDAR, SHORTCUT, HELP }`
- `data class GuideStep(val target: GuideTarget, val title: String, val body: String, val helpId: String)`
- `data class HelpSection(val id: String, val title: String, val paragraphs: List<String>, val illustration: String? = null)` — illustration ∈ {null, "ring", "rows"}
- `object Guide { const val VERSION = 1; val steps: List<GuideStep>; val help: List<HelpSection>; fun shouldAutoShow(seenVersion: Int): Boolean; val DEMO_NOW_MIN = 14*60+20; fun demoDays(today: LocalDate): List<Day> }`
- Help ids: `about`, `setup`, `ring`, `days`, `refresh`, `calendar`, `shortcut`, `trouble`.

- [ ] **Step 1: Write failing tests** in `GuideTest`:
  - `stepsInSpecOrder`: `Guide.steps.map { it.target } == listOf(RING, LEGEND, TODAY, TOMORROW, REFRESH, SETTINGS, CALENDAR, SHORTCUT, HELP)`
  - `everyStepHasTextAndValidHelpLink`: titles/bodies non-blank; every `helpId` in `Guide.help.map { it.id }`
  - `helpSectionsInOrder`: ids == listOf("about","setup","ring","days","refresh","calendar","shortcut","trouble"); `ring`→illustration "ring", `days`→"rows"
  - `troubleCoversErrorTexts`: for each of "not-found","network","http","nodata", `ScreenModel.errorText(it)` text appears in `trouble` paragraphs
  - `autoShowRule`: `shouldAutoShow(0)` true, `shouldAutoShow(1)` false, `shouldAutoShow(2)` false
  - `demoHasPastFutureWithTailAndOpenTomorrow` for dates 2026-12-15 and 2027-03-28: today has an outage with `to <= DEMO_NOW_MIN`; an outage with `from > DEMO_NOW_MIN` and `day.tailEnd(o) > o.to`; no `maybe` overlaps an outage; tomorrow's `DayPlan.rows(...).last().openEnded == true`; dates equal today / today+1.
- [ ] **Step 2:** `cd hub && ./gradlew -q :core:test --tests '*GuideTest*'` → FAIL (unresolved `Guide`).
- [ ] **Step 3: Implement `Guide.kt`.** Copy per spec tables (step «суть» and help sections). Demo: today outages 08:00–10:00, 16:00–19:00 with maybe 19:00–20:00; tomorrow 06:00–09:00, 13:00–17:00 and nothing after (light to end of day → open-ended). Check `DayPlan.rows` actually marks the last row open-ended for this shape; adjust intervals if not.
- [ ] **Step 4:** same command → PASS; then `./gradlew -q :core:test` green.
- [ ] **Step 5: Commit** `feat(svitlo): guide content, help sections and demo schedule in core`.

### Task 2: Shared day-rows renderer + demo mode in SvitloActivity
**Files:** Create `hub/app/src/main/kotlin/ua/wristhub/DayRows.kt`; Modify `SvitloActivity.kt`

**Consumes:** `Guide.demoDays`, `Guide.DEMO_NOW_MIN`.
**Produces:**
- `class DayRows(private val a: Activity, private val ui: Ui) { fun render(box: LinearLayout, date: LocalDate, days: List<Day>?, nowMin: Int?, stale: Boolean) }` — the body of today's `renderDay` + `hoursCell`, moved verbatim.
- In `SvitloActivity`: `private var demo = false`; `fun setDemo(on: Boolean)`; `show()` when `demo`: days = `Guide.demoDays(today)`, now = today at 14:20, queue "6.2", fetchedAt = now, not refreshing, no error; `source` shows «Демо-розклад»; skip `SvitloWidget.updateAll`; `stale=false`.
- [ ] **Step 1:** Move `renderDay`/`hoursCell` into `DayRows`; `SvitloActivity` calls `rows.render(...)`. Build `./gradlew -q :app:assembleDebug` → success, screen unchanged (install, look).
- [ ] **Step 2:** Add demo mode as above. Build OK.
- [ ] **Step 3: Commit** `refactor(svitlo): shared day rows; demo mode`.

### Task 3: CoachOverlay
**Files:** Create `hub/app/src/main/kotlin/ua/wristhub/CoachOverlay.kt`

**Produces:**
- `class CoachOverlay(a: Activity, ui: Ui) : FrameLayout` with `fun show(target: View, title: String, body: String, counter: String, last: Boolean)`, callbacks `onNext`, `onSkip`, `onMore: (() -> Unit)?`.
- Draws `#CC000000` dim with a rounded cut-out (8dp padding, 16dp radius) around `target`'s on-screen rect (`getLocationInWindow`, relative to overlay); intercepts all touches outside bubble; bubble = `ui.round(ui.card)` with title (17sp bold), body (14sp), counter (12sp muted), row: «Пропустити» (plain), «Детальніше →» (plain), «Далі»/«Готово» (filled pill). Bubble below the hole if it fits, else above.
- Attached by `(a.window.decorView as ViewGroup).addView(overlay, MATCH, MATCH)`; `fun dismiss()` removes it.
- [ ] **Step 1:** Implement; build OK.
- [ ] **Step 2: Commit** `feat(app): coach-mark overlay`.

### Task 4: Guide controller, «?» menu, auto-show
**Files:** Modify `SvitloActivity.kt`

**Consumes:** Tasks 1–3.
- Header: «?» `ImageView`/label 44dp before refresh; `PopupMenu` with «Показати гід», «Інструкція».
- Map `GuideTarget` → views: RING→`ring`, LEGEND→`legend` (visible in demo), TODAY→`todayCard`, TOMORROW→`tomorrowCard`, REFRESH→`refreshIcon`, SETTINGS→settings card, CALENDAR→calendar row + reminders (wrap both in one container), SHORTCUT→shortcut pill (skip step if absent), HELP→«?».
- `startGuide()`: remember `showTomorrow` and settings expanded state; `setDemo(true)`; steps filtered by available targets; per step: on TOMORROW set `showTomorrow=true`, otherwise false; for SETTINGS..SHORTCUT expand settings; scroll `ScrollView` so target top is ≥ 1/4 screen down (`post{}` before measuring), then `overlay.show`.
- `finishGuide()`: write `prefs("guide").putInt("seen", Guide.VERSION)`; `setDemo(false)`; restore `showTomorrow`; settings expanded iff `settings.get()==null` else previous state; dismiss overlay; `show()`.
- `onBackPressed` while guide → `finishGuide()`.
- `onMore` → open help at section; on return (`onResume`) re-show the current step.
- Auto: at end of `onCreate`, `if (Guide.shouldAutoShow(seen)) root.post { startGuide() }`.
- [ ] **Step 1:** Implement; build; install on phone (ask the owner first); clear app data or reset the `guide` prefs via `adb shell run-as ua.wristhub rm shared_prefs/guide.xml`; walk the guide: every step points at a visible target, tomorrow switch, settings expanded, «Готово» → real data, re-open: no auto guide. Check widget not showing demo.
- [ ] **Step 2: Commit** `feat(svitlo): first-run guide with demo schedule and «?» menu`.

### Task 5: SvitloHelpActivity
**Files:** Create `hub/app/src/main/kotlin/ua/wristhub/SvitloHelpActivity.kt`; Modify `AndroidManifest.xml` (`android:label="Як користуватися" exported=false`), `SvitloActivity.kt` (open with `EXTRA_SECTION`)

**Produces:** `SvitloHelpActivity.open(ctx, sectionId: String?)`.
- Page: «←» + «Як користуватися»; each `HelpSection` as a card (title 17sp bold, paragraphs 14sp); illustration "ring" → `RingView` with `ScreenModel.build(true, "6.2", demoDays, now, demoNow, false, null)`; "rows" → `DayRows.render` for demo today (nowMin=DEMO_NOW_MIN) and tomorrow.
- With section: after layout, scroll so that card is at top.
- [ ] **Step 1:** Implement; build; on phone: open from menu and from «Детальніше →» of steps 1, 6; all sections and illustrations render.
- [ ] **Step 2:** CHANGELOG: add «Unreleased» line «Світло: гід по екрану та інструкція».
- [ ] **Step 3: Commit** `feat(svitlo): help screen`.

### Task 6: Final check
- [ ] `cd hub && ./gradlew -q :core:test :app:assembleDebug` green.
- [ ] Privacy grep of `git diff main` for names, numbers, «гараж».
- [ ] Owner reviews copy on the phone; apply text edits in `Guide.kt`.
