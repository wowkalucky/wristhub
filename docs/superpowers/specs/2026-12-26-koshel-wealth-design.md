# «Кошелі» as the apex — wealth, resilience, burn rate

## Intent

«Кошелі» are the apex where the family budget meets; «Колеса», «Будови», «Оселі» are analytics by domain and object.
The owner wants «Кошелі» to answer two more questions: **how much do we own and how does it change**, and **how long
would we last** — liquid reserves against the cost of life, with what we would cut in hard times. Plus how much of
the income is eaten («норма проїдання»), and later a yearly report.

## Roadmap (one release per stage; this document designs release A = stages 1–4)

| Stage | What |
|---|---|
| 1 | Market value of every object: vehicle (exists), owned home, build object — an estimate with its date |
| 2 | «Статки» in «Кошелі»: liquid (cards, jars, deposit, cash, the FOP account) and illiquid (objects at their value), month to month |
| 3 | Resilience: liquid reserves ÷ cost of life; basic vs cuttable spending — what would be cut |
| 4 | Burn rate: spending ÷ income, monthly and over 12 months; the rest is savings |
| 5 | Domain expectations flow into «Кошелі» «очікувані» (Колеса ops/deals, Оселі forecast, Будови payments) |
| 6 | «З Кошелів» for «Оселі» and «Будови» (bank payments with no domain record → record + link) |
| 7 | Yearly report in «Кошелі» on the base metrics, year to year |

Stages 5–7 get their own short designs when their turn comes.

## Goals (release A)

- Every owned object has an estimated market value with a date; «Кошелі» read them like they read records.
- «Статки»: total, liquid / illiquid, change since last month, history by month from now on.
- Liquid money: Monobank cards (own funds) and jars come by themselves; everything a bank does not show (cash $,
  PrivatBank deposit, the FOP account, PrivatBank cards) is typed by hand with a date, and old values are flagged.
- Resilience: months the liquid reserves last at the full cost of life and at the basic cost; the cuttable groups with
  their monthly sums.
- Burn rate: spending ÷ income per month and over 12 months, savings in ₴.

## Non-goals

- Budgets (declined: the actual track is enough).
- Investment tracking, returns, market prices from the internet.
- Reconstructing past wealth before the first snapshot (history starts when release A is installed).

## Anti-goals

- A total that silently mixes stale guesses with fresh numbers — every hand value shows its date; older than 3 months
  is flagged («онови»).
- Debts hidden: a credit-card balance below zero counts negative.

## Decisions

### Object values (stage 1)

- «Колеса»: `Vehicle.estKop/estUsdCents/estOn` exist. Sold vehicles are not wealth.
- «Оселі»: `Home` gets `estKop`, `estUsdCents`, `estOn`, edited in the home form; shown only for kinds other than
  `RENTED`.
- «Будови»: `Obj` gets `estKop`, `estUsdCents`, `estOn` («орієнтовна ринкова ціна»), edited in the object form. A build
  in progress is valued at its estimated market price, not at what was paid (owner's decision).
- Hidden objects (any app) are not wealth — as for spending.
- No estimate → the object is listed in «Статки» as «без оцінки» with a hint, not counted as 0 silently.
- `KSources.assets(kolesa, builds, oseli)`: one line per object — ref (`kolesa-veh:<id>`, `remonty-obj:<id>`,
  `oseli-home:<id>`), name, app, ₴ / $ as typed, date. Read only, like records.

### Liquid money (stage 2)

- Monobank: `client-info` already fetched on sync. `Account` gets `balance: Long?`, `creditLimit: Long?`,
  `balanceAt: Long?` (epoch s); own funds = balance − creditLimit (negative = debt). Jars: new `Jar(id, title,
  currency, balance, at)` list from `client-info` «jars». Refreshed on every sync and on «Оновити» in «Статки»
  (respecting the one-call-a-minute limiter).
- The FOP account (PrivatBank) is a hand asset of kind ACCOUNT and counts as family reserve (owner's decision).
- Hand assets: `Koshel.assets: List<Asset>`, `Asset(id, name, kind: CASH | DEPOSIT | ACCOUNT | OTHER, currency "UAH" |
  "USD", values: List<AssetValue(date, amount minor)>, hidden)`. Each update appends a dated value; the latest counts.
- $ values in ₴ at today's НБУ («Курси»); both shown when «Подвійний облік» is on.

### «Статки» (stage 2)

- On the «Кошелі» home a card «Статки»: total ₴ (and $), liquid / illiquid split, change since the previous month's
  snapshot; tap → the «Статки» screen.
- Snapshot: `Koshel.wealth: List<WealthSnap(month, liquidKop, illiquidKop)>` — written when «Кошелі» open (the latest
  values replace the current month's snapshot); past months stay as they were.
- «Статки» screen: liquid lines (Mono cards and jars with their refresh time; hand assets with dates, stale flags,
  «+ запас»), illiquid lines (objects with values and estimate dates, «без оцінки», tap opens the object's form in its
  app), the snapshots as a bar chart (liquid / illiquid stacked).

### Resilience (stage 3)

- Basic vs cuttable by group, defaults (owner can flip any group in ⚙ «Кошелі»):
  basic — Житло, Їжа й побут, Здоров'я, Діти, Транспорт, Податки й збори, Зв'язок, Одяг, Безпека, Допомога батькам,
  Допомога армії, Готівка, Інше; cuttable — Розваги й кафе, Хобі, Покупки, Подарунки, Подорожі, Техніка, Ремонт і
  облаштування, Добрі справи, Перекази людям. Transfers, income and capital are not spending (as now).
- Months of reserve = liquid ₴ ÷ average monthly cost of life (the period's average, as on the home) and ÷ the basic
  part of it.
- The cuttable groups with their monthly average, biggest first — «що урізати в скруту».

### Burn rate (stage 4)

- Per month: spending ÷ income (statement-only months count as today); over the last 12 full months; savings =
  income − spending. Shown as a percentage and ₴ on the home's «Ціна життя» card and as monthly bars on «Статки».
- «Сховати доходи» hides the burn rate and savings too.

### Calls made after the builder check (the author's, not the owner's)

- **One property, one value.** Every object form (vehicle, home, build object) has the estimate field; a property that
  lives in two apps (a flat both renovated in «Будови» and kept in «Оселі») gets its estimate in one of them only. In
  «Статки» two objects with the same name in different apps show «можливо, рахується двічі».
- **Monobank lines.** Every own (`own = true`) card counts, whatever `sync` says; own funds = balance − creditLimit
  (a debt counts negative and lowers the total). Jars come from `client-info` «jars» (balance, no limit). UAH and USD
  are valued (USD at today's НБУ); other currencies (EUR) are listed with their amount and «без курсу», not counted.
  Each card and jar has «не рахувати в запасах» (a savings jar set aside); hand assets too.
- **Burn rate uses the home's own figures:** income = «Доходи на місяць» (statements' gross + bank income), spending =
  the cost of life (withheld tax and donations are spending, as now). Capital is not consumption: it moves money from
  liquid to illiquid, shown apart, not in the burn rate.
- **Reserve edge cases.** Liquid total ≤ 0 → «запасів немає»; fewer months of spending data → the average of the months
  there are, said («за N міс.»), as on the home.
- **Snapshots** store totals only; written with the values known at that moment (Mono balances carry their refresh
  time, shown on «Статки»); a month's snapshot is replaced until the month ends. The first month shows «перший місяць»
  instead of a change. An object without an estimate is not counted until it has one (the jump is said in the
  snapshot's note: «+ оцінка …»).
- **Dollars.** A $ value (asset or estimate) is valued at today's НБУ — the market value in dollars is today's; history
  therefore includes the rate's drift, and that is honest for wealth. An estimate typed in ₴ stays ₴. Hand values are
  stale after 3 months, object estimates after 6 (as in «Колеса»).
- **Settings.** `KSettings.cuttable: Set<String>` — the groups the owner marked cuttable, written once with the defaults
  on first use; a group added later is basic until marked. Default sets use the code's group ids (`comm` = «Зв'язок і
  підписки»; transfers, income are not spending; «Інше», «Готівка» basic).
- **Privacy and backup.** Everything lives in `koshel.json` and the apps' own files, so Drive backups and exports carry
  it. «Сховати доходи» hides «Статки», reserves and the burn rate too (they are as sensitive). `KoshelCodec.VERSION`
  stays (new fields have defaults; old files decode).

## Approaches

1. **Wealth inside «Кошелі», objects keep their own value** (chosen): each domain app owns its object's estimate (where
   the object is edited), «Кошелі» read them as sources and own the liquid side. Matches the owner's model (apex vs
   domain analytics) and the existing records flow.
2. A separate «Статки» app — rejected by the owner.
3. All values typed in «Кошелі» — duplicates the objects, loses the link to where they are edited.

## Left to the builder

- Exact card layout and copy on the home and the «Статки» screen (following the «Колеса» panel style: bold orange
  figures).
- Chart colours for liquid / illiquid.
