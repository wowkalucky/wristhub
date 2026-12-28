# 0.24 «Гаманці й готівка» — design

Implements rule 5 (cash) and rule 6 (app records never add money) of `docs/semantics.md`.

## Why

Today an app record with no bank pair becomes spending after 7 days, so a forgotten card record or a cash record adds
money that the bank never saw, or counts it twice next to the withdrawal it was paid from. Prepaid EV-charging wallets
make it worse: the top-up is the real spending, the sessions are only analytics. A withdrawal is spending at once and
can only be refined by hand.

## Goals

1. **«Чим оплачено»** on «Колеса» records and «Будови» expenses: Картка / Готівка / Гаманець (wallet — «Колеса» only).
   Empty (old records) — behaves as today, nothing silently disappears.
   - **Картка**: a duplicate with analytics. Paired → refines the op. Unpaired past the window → a signal «бракує операції», not spending.
   - **Готівка**: never paired with a bank op; refines cash (see 3).
   - **Гаманець**: never reaches «Кошелі» at all; counts only in «Колеса».
2. **Wallets in «Колеса»**: `Wallet(id, name, hidden)`; top-ups `Topup(id, walletId, date, kop)`. A top-up is a
   «Кошелі» record (`kolesa-topup:<id>`, category `transport.fuel`, pay card) that pairs with its bank op; created from
   «З Кошелів» by «Поповнення гаманця» (confirmed link) or by hand. Top-ups are not «Колеса» spending (sessions are).
   Wallet page: balance = Σ top-ups − Σ its records, list of both. Bonuses stay outside.
3. **Cash refinement (owner chose «А», automatic)**: each cash record, in date order, takes from the nearest earlier
   unrefined withdrawal (`cash.withdraw` spending entries, after manual splits; up to 60 days before the record),
   then the next nearest, until covered. The taken part becomes an entry of the record's category **on the withdrawal's
   date** (the money was spent when withdrawn; past months keep their totals). What no withdrawal covers is taken from
   the ₴ pocket and becomes spending on the record's date.
4. **Готівкова кишеня**: a hand asset of kind CASH (₴ or $). A withdrawal marked «У кишеню» (`OpMark.pocket = assetId`)
   is not spending (a transfer to the pocket) and stays in «Статки». Pocket value in «Статки» = latest typed value +
   pocket inflows after it − cash records taken from the pocket after it. A $ pocket takes the op's dollar amount
   (`origAmount` of an 840 op). Withdrawals from a $ card stay own transfers as today.
5. **Signal list**: «Кошелі» main shows «Карткові записи без операції: N» → list (date, title, sum) next to the doubtful
   pairs; tap opens the record in its app.
6. **Chart units**: «тис. ₴» bars in «Будови» and «Кошелі» (main, group, plans, source) in whole ₴ like «Колеса» 0.23.1.
7. **Owner data redo** (phone, after release, with backups): unmark the 15 top-up transfers, make them top-ups of 3
   wallets (GO TO-U, TOKA, Ecofactor), set the 17 charges to pay = wallet, remove the 3 wallet assets.

## Non-goals

- «Оселі» pay method (0.25 moves it onto facts).
- Wallets outside «Колеса»; bonuses; wallet fees.
- Choosing the withdrawal by hand for a cash record (option «Б» rejected).

## Anti-goals

- Any old record changing how it counts without the owner setting its pay method.
- Month totals of past months moving because a cash record was entered later.

## Calls I made (correct me)

- Empty pay = as today (unpaired counts after 7 days).
- Refined cash keeps the withdrawal's date; uncovered cash → pocket on the record's date (spending).
- One ₴ pocket used for uncovered cash: the first visible CASH ₴ asset; none → plain spending on the record's date.
- Top-up category `transport.fuel` (it is fuel/charging money).
- Wallet sessions in the record form default to the vehicle's last used wallet when «Гаманець» is chosen.
