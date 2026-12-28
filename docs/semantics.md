# WristHub semantics — what each app means and how money flows

Every number in WristHub answers to these rules. When an app's behaviour disagrees with them, the app is wrong.
Decided with the owner on 2026-12-28 after an end-to-end audit of all screens (30 findings, mapped below).

## The rules

1. **«Кошелі» is the ledger.** Only «Кошелі» counts the cost of living, income and wealth. A sum in ₴ and its date
   are the bank's.

2. **Income lives only in «Кошелі».** Bank inflows plus non-bank income — cash or in kind — typed by hand in
   «Кошелі». Apps may show their own income analytics (rent in «Оселі», a sale in «Колеса»); it never becomes
   «Кошелі» income.

3. **Transit.** Some inflows only pass through (received and paid on). An inflow marked «транзит» is neither income
   nor spending; the outflow that paid it on can be tied to it and leaves the counts too.

4. **Own transfers** (between one's own cards and the spouse's) leave the counts automatically. They stay visible
   and change only by a manual mark.

5. **Cash.** A withdrawal is spending («Готівка») at once. Then either:
   - **refined** — cash records of the apps, or a hand split, move parts of it to their categories; the total stays;
   - **pocketed** — the withdrawal is marked «готівкова кишеня»: not spending, the money sits in «Статки» until
     records spend it. Dollars bought as cash (through a deposit) go to a dollar pocket the same way.

6. **Apps are analytics.** Their records never add money to «Кошелі». A record says how it was paid:
   - **card** — a duplicate with analytics: it finds its bank operation and lends it category, capital flag and
     details; the sum stays the bank's. A card record with no bank pair is a "bank data missing" signal, not new
     spending;
   - **cash** — refines «Готівка» or spends a pocket;
   - **wallet** (GO TO-U, TOKA, Ecofactor, a car-wash card) — the top-up is the spending in «Кошелі»; records paid
     from the wallet are the app's analytics only (sessions, kWh, cost per km); the app shows the wallet's balance.

7. **Capital = start-up costs of a base**: buying a flat, a car, a garage — and the first renovation before moving
   in. Everywhere two views: **gross** (with capital) and **net** (without). The cost of living is always net. A
   capital decision, once made, is stored on the operation, so switching an app off never turns capital into
   running cost. Selling a base is a capital inflow, not income.

8. **Expected money is dated when it will move** — the bank day, not the period it is for.

9. **Fact and expectation.**
   - **Facts always come from «Кошелі»** (the bank, or refined cash). An app does not type facts; it attaches them
     to its object (a home, a vehicle, a build object) — «З Кошелів» — and adds analytics.
   - **Expectations** an app makes by two actions: **«Запланувати»** (from scratch: a sum, a date or a period) and
     **«Екстраполювати»** (from the facts' history: a monthly average for utilities, "as last year" for a yearly
     tax). They go to «Кошелі» on the day money will move; the matching fact closes them.
   - Meter readings are not a cost tool: they leave «Оселі» and become a separate analytics of objects later.

## What each app is

| App | Facts | Expectations | Own analytics |
|---|---|---|---|
| «Кошелі» | bank operations, hand income, cash refinements, pockets | plans + apps' expectations | cost of living, income, wealth, reserve, burn |
| «Колеса» | bank and cash records attached to a vehicle; wallet sessions | planned operations, deals; fuel extrapolated | mileage, cost per km, efficiency |
| «Будови» | bank and cash records attached to an object/stage | deals with planned payments; stage budgets | cost per m², stages, deals |
| «Оселі» | bank operations attached to a home and a type | planned and extrapolated types | upkeep per home, per type |
| «Бокси» | its own ledger of the shared garage bill (not the family's money) | — | shares and debts of boxes |
| «Курси», «Тарифи» | prices only | — | — |

## Audit findings mapped to the rules

The audit (artifact «WristHub: наскрізний аналіз даних») found 30 skews. Grouped by the rule that fixes them and the
release that carries the fix:

**0.24 — wallets and cash (rules 5, 6)**
- prepaid wallets distort «Колеса» and «Кошелі»;
- cash counted twice (withdrawal + app record);
- a card record without a pair counted as spending;
- chart axis «тис. ₴» with «k» in «Будови» and «Кошелі» (1,2 млн reads as «1,2k»);
- a plan moved to «Оселі» can double count (moot after 0.25).

**0.25 — «Оселі» on facts (rules 8, 9)**
- «Оселі» expectations a month early in «Кошелі»;
- unpaired «Оселі» charges change a closed month;
- seasonal charges averaged per billed month;
- dead $ data in «Оселі»;
- a home after its end date still in «Статки».

**0.26 — capital, gross and net (rule 7)**
- a switched-off source turns capital into running cost;
- a car sale counted as income;
- renovation is living cost in «Будови» and capital in «Оселі»;
- debts (deals, credits) not subtracted from «Статки»;
- «Статки» ignore the source switches.

**0.27 — income and transit (rules 2, 3, 4)**
- refunds counted as income instead of lowering spending;
- top-ups of one's own jar counted as donations;
- «Бокси» and «Оселі» incomes not connected (by design now: rule 2).

**0.28 — currencies and time (rules 1, 8)**
- rates not fetched for «Кошелі» and «Оселі»; stale "today" rate unmarked;
- the same fact converted at different rates; «Колеса» $ mixes sources and drops records without a rate;
- year and custom periods mix in the partial month; "12 full months" averaged differently per app;
- overdue-by-km placed differently; the 90-day heatmap hides its last days; end-of-month drift;
- money formats differ; fresh unpaired records hidden for 7 days; «Статки» change mixes in FX;
- «Факт» of «Колеса» and «Транспорт» of «Кошелі» count different vehicles.
