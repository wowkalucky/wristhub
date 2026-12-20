# «Ремонти» on the watch — design

**Why.** A glance at the wrist: how far the renovation has gone, what it costs against the forecast (total and per m²), and what money is due next. Reading only; everything is entered on the phone.

**What (approved 2026-12-20).** A third lite-wearable app `ua.wristhub.build`, three screens switched by swipe, like «Бокси»:
1. **Етапи** — a ring, one sector per stage (not «Придбання»): green done, orange under way, grey ahead; centre «done / all» and the object's name.
2. **Гроші** — paid (₴, $ under it), forecast total, a bar paid / committed / expected, price per m² «now → forecast».
3. **Далі** — up to three nearest expected outgoings: deal payments with dates, stage money still to spend by month («≈»); «оновлено HH:mm» at the bottom.

The object is the one chosen on the phone. The watch asks for a fresh summary on every show and keeps the last one.

**How.**
- Phone: `RemontyModule` (core, app "remonty", type "remonty.state") builds the summary from `RemontyScope.view` (the chosen object, its «Локальний» course); `{off:true}` when «Ремонти» is switched off. ≈1 KB, under the 4 KB message.
- A separate process `:build` (`BuildLinkService`) with its own WearLink — HiWear keeps one P2P client per process. Runs while «Ремонти» is on (⚙ switch starts/stops it); tray: «WristHub · Ремонти».
- Watch: `watch-build/` copied from `watch-boxes/` (hublink, envelope, platform), own `buildview.js` with pure view-model functions under node tests; signing profile `signing/wristhub-build-debugDebug.p7b` (same certificate).

**Not on the watch.** Entering expenses, switching objects, monthly charts, breakdowns.

**Approaches considered.** One dense screen (numbers too small); one screen + tap for details (tap less familiar than the swipe the owner already uses). Chosen: three swipe pages.
