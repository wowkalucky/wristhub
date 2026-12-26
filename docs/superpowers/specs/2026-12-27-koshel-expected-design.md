# «Кошелі»: expectations of «Колеса», «Оселі», «Будови» (roadmap stage 5)

## Intent

«Кошелі» are the apex: what is still to be paid should meet there too, not only the owner's plans. The domain apps already
forecast their objects; their expectations flow into «Кошелі» the way their records do.

## Decisions

- **Sources (switched by the same «джерела» toggles as records):**
  - «Колеса»: planned operations on their due dates (estimate or last sum; unknown — listed «сума ?», not counted),
    open deal payments, fuel/charging at the monthly average (one line a month, «≈ за середнім»). Vehicles still owned.
  - «Оселі»: each expense type's forecast for the month (`OForecast.next`): FIXED types as they are, METERED and
    PER_PERSON — «≈ за середнім»; months already entered in «Оселі» are not expected; not rented-out income types.
  - «Будови»: open deal payments with dates (₴, or $ at today's НБУ); capital stages marked capital.
- **Window:** this month (from today) and the next two.
- **One line per item:** date (or month for averages), app, object · title, ₴, category (the same mapping as records:
  Колеса `KSources` map, Оселі `chargeCat`, Будови `renovation.all`), capital flag, average flag.
- **No double counting with plans:** an expected line in the same month as a plan due (paid or not) within ±5 % of its sum
  and about the same thing (same spending group, or a title word in common) is dropped — the closest sum wins; the plan
  stays (a paid plan means the app's item is already paid).
- **Irregular «Оселі» types** (a yearly tax) come as their monthly share, marked «≈ за середнім».
- **Dollars:** «Будови» and «Колеса» deal payments use the app's own rate (as the app shows them); with no rate today a
  dollar payment is listed «сума ?», not dropped.
- **Done disappears by itself:** operation done in «Колеса», month entered in «Оселі», payment paid in «Будови» — the
  domain forecast no longer has it. Paid by bank but not entered in the app stays expected until stage 6.
- **Where:** the home «Очікувано» line (this month's rest and next month, with the split «плани · Оселі · Колеса ·
  Будови»); «Плани» → «Найближчі 3 місяці» lists plans and app lines together by date, averages marked «≈ за
  середнім», capital marked «капітальне». Not in the «Кошелі» calendar (each app keeps its own).

## Approaches

1. **Domain forecasts as a read-only source in «Кошелі»** (chosen) — like records: `KExpected` in core turns each app's
   model into lines; the app reads the stores. No duplicated forecasting.
2. Plans generated in «Кошелі» from the apps — would duplicate data and go stale.

## Left to the builder

Layout and copy of the split; how many lines «Найближчі» shows before folding.
