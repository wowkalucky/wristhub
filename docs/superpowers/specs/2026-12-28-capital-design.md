# 0.26 Capital, gross and net — design

Implements rule 7 of `docs/semantics.md`.

## Owner decisions
- «Будови»: specific stages are marked as start-up (gross); everything in them is capital.
- «Оселі»: start-up costs are the home's purchase records and/or an incoming «Будова» with all its expenses.
- Approved: capital decisions stored on the operation; a car sale is a capital inflow; credits are debts in «Статки»,
  «Будови» deals are commitments shown apart; sources switched off are out of «Статки»; gross/net in «Кошелі».

## Design
1. `Stage.startup` (separate from `capital`, which marks «Придбання»). `KSources.builds`: capital = capital || startup.
   Stage form: «Стартовий — капітальне в «Кошелях»».
2. `Home.buildId`: the incoming «Будова». `OAnalysis.capital(o, homeId, buildKop)` adds the linked object's expenses.
3. `OpMark.capitalRef`: an automatic capital mark, set from a paired capital record (`KCapital.sync`), cleared when
   that record stops being capital; a mark without `capitalRef` is the owner's and never touched.
4. `AppRecord.inflow`: «Колеса» emits `kolesa-sale:<vehicle>` (sold date/sum, capital); it pairs only with inflows.
5. «Статки»: «Колеса» credit/leasing deals' unpaid rest → liquid debt lines; «Будови» deals' unpaid rest → lines
   not counted («зобов'язання»); apps whose source is off are not passed in.
6. «Кошелі» summary: `capitalIn` (capital inflows) and gross = cost + capital out − capital in, shown as tiles.
