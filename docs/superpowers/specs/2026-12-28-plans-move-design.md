# «Плани»: one list, a day for everything, links, plans living in their apps — design

## Why
«Кошелі» is where the family budget meets; the apps are where objects live. A plan about a car, a home or a build
object belongs to that app — «Кошелі» only shows it back. Plans and facts must be easy to tie together, and every
planned line needs at least a formal day so the month's sum and its calendar agree.

## Decided by the owner
- One list «Плани» (no separate «Записи» / «Усі плани»), filtered by the month bars, a calendar day, «Усі (6 міс)».
- Every planned line has a day. Utilities of «Оселі» are planned for the 20th (a setting); yearly taxes (property,
  land) are one sum around the end of June — not spread over months.
- A plan with an object **moves** into that app and is only projected into «Кошелі» (no two-way sync).
- 0 ₴ is a valid charge in «Оселі» (a free service bundled with another one).

## Design
- **Days.** Оселі: the type's `payDay`, else 30 for a yearly type, else `Oseli.payDay` (default 20). Колеса fuel and
  charging averages: the month's last day. Undated lines that remain are summed under the calendar.
- **Yearly types (Оселі).** `CType.yearMonth` (1–12) on a FIXED type: expected only in that month — the last 12 months'
  charges, else `rateKop`; averaged over the year; reminded only then; not «missing» in other months. A FIXED type with
  only `rateKop` and no charges is expected at the rate.
- **Plan ↔ fact.** Automatic as before (a word of the description or the sum, near the date). The owner's word wins:
  `Koshel.planLinks` (`PlanLink(planId, date, opId?)`, `opId` null = not paid); candidates within 10 days and 20 %
  of the sum, the closest first. App records close in their app (a record, a charge, a payment) and pair with the bank
  through the existing pairing — bank ↔ app record ↔ app plan, each sum counted once.
- **Moving a plan (`PlanMove`).** Vehicle → `Op` (one-off: due date; monthly: every month; every N: every N months;
  the next due kept via `lastDate`). Home → FIXED `CType` with the rate and day (monthly, or every 12 months → yearly).
  Build object → `Deal` with one `Planned` payment (one-offs only). The app is written first, then the plan and its
  links leave «Кошелі» — never lost, never in both.

## Builder's calls
- Categories: Колеса by the reverse of the sources map, then words of the title, else «ТО»; Будови — «Робота».
- A one-off can't move to «Оселі» and a repeating plan can't move to «Будови»: the form says why.
- Tapping an app's line opens its screen: Колеса plan or deals, an Оселі type, a Будови deal.
