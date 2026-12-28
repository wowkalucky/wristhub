# 0.25 «Оселі» on facts — design

Implements rules 8 and 9 of `docs/semantics.md` for «Оселі».

## Why
«Оселі» lived on typed charges by month: expectations landed a month early in «Кошелі», an unpaired charge became
spending after a month and changed a closed month, meters/tariffs/dollars carried a cost model the owner does not
want to type from bills. Facts must come from «Кошелі»; «Оселі» attaches them to a home and a type and adds analytics.

## Owner decisions
- One bank operation always pays exactly one type (no splitting).
- Facts: attach «Кошелі» operations («З Кошелів» in «Оселі»); a cash payment typed by hand refines cash (0.24).
- Expectations per type: «Запланувати» (sum + day, monthly or once a year in a month) or «Екстраполювати» (from facts).
- Old charges: paired ones become facts on first run; the rest are read-only history, no longer in «Кошелі».
- Meters, tariff points, readings, dollars leave «Оселі» (data kept in the file, not shown).
- A home past its «until» leaves «Статки».

## Design
- **A fact is a `Charge` with `date`** (the day money moved; `month` = its month), `opId` (the operation it is) and
  `pay`. A charge without `date` is legacy history. Reusing `Charge` keeps analysis, month and type screens.
- **What counts** (`OFacts.counted`): all facts + legacy charges of a type in months before that type's first fact.
- **«Кошелі»**: facts are `AppRecord("oseli:<id>", date = day, monthOnly = false, pay)`; a fact from an operation has a
  confirmed link. Legacy charges and «разом за місяць» groups are no longer records.
- **Migration** (once, `Oseli.factsOn` marks it): every legacy charge auto-paired or linked to an operation (single,
  not a group) becomes a fact: date = the operation's date, kop = its sum, opId, pay CARD; a confirmed link is added.
- **«З Кошелів»** in «Оселі»: unlinked outflows (and inflows for income types) of categories `home.*`, `tax.all`;
  the type is suggested by the counterparty of earlier facts; tap → choose type (home + type) → fact + link.
- **Hand payment**: «+ Оплата» on a type/month: sum, date, «Чим оплачено», note.
- **Expectations** (`CType.expect`: PLAN / EXTRAPOLATE / NONE; null → PLAN when a rate is set and no facts, else
  EXTRAPOLATE; irregular → NONE unless yearly): PLAN — `rateKop` (× residents for PER_PERSON), monthly or `yearMonth`;
  EXTRAPOLATE — with ≥ 13 months of facts the same month last year, else the average of the last 3 months with facts;
  yearly — «як торік». Dated on the type's day, else yearly the 30th, else `Oseli.payDay` (20). A type already
  having a fact in that month is not expected.
- **Removed from UI**: meter readings and quantities in the payment form, METERED basis, tariff point, read days,
  zones, «Передати показники» calendar events, year-over-year by quantity, «Подвійний облік у USD» in «Оселі».
- **«Статки»**: homes with `until` before this month are not counted.

## Calls I made
- Legacy charge months stay as typed; migrated facts move to the month the money moved (rule 8).
- Legacy group-paid charges stay history.
- A hand payment with no «Чим оплачено» counts as before (spending if no pair after 7 days).
