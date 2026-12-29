# 0.29 Income sources — design
Approved by the owner 2026-12-30. Extends rule 2 of `docs/semantics.md`.

## Why
Income came only from imported statement files; sources could not be made by hand; a manual income category on an
operation beat the source's payer words, so a source's payout was counted twice (once as the accrual, once as income).

## Decisions
1. **«Кошелі» ⚙ → «Доходи»: sources are the primary configuration.** Built-ins, never deleted: «Готівковий» (cash, ₴
   or $, lands in a cash pocket) and «Натуральний» (in kind, valued, adds no money). Own sources added by hand: name,
   currency, mode, distribution rules (words in the description or counterparty, a counterparty IBAN). Every channel
   (bank sync, statement files, the FOP account file) only distributes to existing sources; what no rule takes stays
   «Без джерела», visible. An operation can be put to a source by hand (`OpMark.source`). A source's rules beat an
   income category on the operation.
2. **Two modes.** *Accruals* (an employer, a client): income is the accrual — planned like an expense deal: month,
   gross, withheld lines (taxes, donations), analytics (hours, rate…); typed by hand («+ нарахування») or imported into a
   chosen source. Inflows matched by the source's rules realize accruals and are never income again. *Receipts*
   (state, rent): income is the matched inflows themselves.
3. **Realization.** Each accrual shows gross, withheld, realized (into the FOP account or straight to a card), and the
   rest still on the way; realized is allocated oldest accrual first, in the source's currency. Nothing is lost.
4. **The FOP account is a «Кошель»**: imported from the bank's business statement (Privat business, binary .xls).
   Client inflows realize accruals; taxes paid from it are spending («Податки»); currency sold inside it and money moved
   to one's own cards are own transfers; its balance is liquid in «Статки».
5. **Cash and in-kind income** typed by hand under their built-in source; cash goes into the chosen pocket.
6. **Income page**: a panel for the current period (income, per month, expected still on the way, the FOP balance);
   the monthly chart and the source structure stay; a donut by source with % and actual sums; «За роками» goes.
7. **From today's data**: a source with statements becomes an accrual source, its payer words its rules; income
   categories on operations no longer decide a source's money.

## Calls made
- An accrual's income stays in its month (as now); realization only shows when and where the money came.
- Matching realization to accruals by the source currency (USD for a USD source: the inflow's original amount).
