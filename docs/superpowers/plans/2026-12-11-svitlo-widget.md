# Віджет «Світло» — Implementation Plan

> Executed inline (superpowers:executing-plans). **Spec:** `docs/superpowers/specs/2026-12-02-svitlo-watch-design.md` § «Віджет».

## Review Focus
- Widget placed before any data / without settings → readable placeholder, no crash.
- Day rollover at 00:00 → ring switches to the new day (alarm fires at or before midnight).
- Process killed → alarm still updates the widget; reboot → widget redraws (onUpdate) and alarm re-armed.
- Several widget instances / resizing → each gets a bitmap of its own size; no OOM (cap bitmap side).
- Exact-alarm permission denied → inexact window, no SecurityException.

### Task 1: core `ScreenModel`
`hub/core/.../svitlo/ScreenModel.kt`: `data class Arc(from,to,color:String)`; `data class Screen(bulb, stateText, stateColor, track, arcs, nowMin:Int?, line1, line2, line2Warn, short:String, nextChangeMin:Int?)`; `object ScreenModel { build(hasSettings, queue, days, fetchedAt, now: ZonedDateTime, refreshing, error): Screen }` — moves SvitloActivity.show() logic; `short` = widget line. Tests: on / off split / stale grey / no settings / no data / short lines.

### Task 2: `RingPainter` + activity refactor
Extract drawing from RingView into `RingPainter.draw(canvas, size, screen)`; RingView + SvitloActivity use ScreenModel.

### Task 3: `SvitloWidget`
AppWidgetProvider + `res/xml/svitlo_widget_info.xml` + `res/layout/widget_svitlo.xml`; `updateAll(ctx)` renders per-instance bitmap (side ≤ 600 px), PendingIntent → SvitloActivity; `WidgetAlarm.arm(ctx, screen)`; hooks: SvitloJob end, onUpdate, onAppWidgetOptionsChanged, BootReceiver. Verify on device.
