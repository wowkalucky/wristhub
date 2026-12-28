# 0.28 Currencies and time — design
Implements rules 1 and 8 of `docs/semantics.md`; closes the audit's remaining findings. Approved 2026-12-29.
- **One ₴ per $ fact** (owner: «А»): the bank's sum when an operation exists; otherwise НБУ on the fact's day.
  An app's main rate source is only for that app's own $ views.
- Rates fetched for «Кошелі» operation dates too; an operation with no rate is marked «без курсу», never 0.
- «Today's» rate shows its age («курс за 12.11») when it is not today's.
- «Колеса» $ views: «≈» when rates of several sources are mixed, «*» when records without a rate are left out.
- Averages: the current partial month is never in an average (shown apart); everywhere = months from the first month
  with data, at most 12, empty months inside count as zero. «Колеса» skip a partial first month (records start on a
  known day); «Кошелі» cannot tell a partial first bank month, so they count it (review ruling).
- Monthly repeats count from the anchor date (31st stays end of month); the 90-day heatmap draws its last days;
  an overdue «by km» operation is placed today everywhere.
- «Статки» month change split into real and currency.
- «Колеса» Fact and «Кошелі» transport: a sold vehicle counts for its months of ownership, a hidden one nowhere.
- A fresh card record without a pair is shown as «очікує пари», not hidden for 7 days.
- One money formatter.
