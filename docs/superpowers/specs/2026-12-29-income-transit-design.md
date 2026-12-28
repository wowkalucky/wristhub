# 0.27 Income and transit — design
Implements rules 2–4 of `docs/semantics.md`. Approved by the owner 2026-12-29.
1. **Refunds**: an inflow whose final category is a spending category (not income, transfer, people, cash) is a
   REDUCTION of that category, never income.
2. **Own jars**: jars the bank returns as the owner's (`Koshel.jars`) and jars paid out to the owner are own; topping
   them up is `transfer.own`.
3. **Transit**: `OpMark.transit` on an inflow; `OpMark.transitFor` (inflow id) on outflows paid from it. Both are
   transfers in category `transfer.transit` («Транзит»), visible, out of income and spending.
4. **Non-bank income**: category `income.kind` («Натуральний дохід») for hand records.
