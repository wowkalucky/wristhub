package ua.wristhub.core.remonty

import ua.wristhub.core.money.MoneyInput
import kotlin.test.Test
import kotlin.test.assertEquals

/** A deal's sum and its payments are typed in ₴ or in $ — whichever field is filled says which. */
class OneCurrencyTest {
    @Test fun hryvnias() = assertEquals(MoneyInput.OneSum(1_500_00, null), Input.oneCurrency("1500", ""))
    @Test fun dollars() = assertEquals(MoneyInput.OneSum(null, 2_000_00), Input.oneCurrency(" ", "2000"))
    @Test fun noneIsEmpty() = assertEquals(MoneyInput.OneSum(null, null), Input.oneCurrency("", ""))
    @Test fun bothIsAmbiguous() = assertEquals(null, Input.oneCurrency("80000", "2000"))
}

/** Planned payments edited one by one; what is due and not paid is overdue. */
class DealPaymentsTest {
    private val cats = listOf(Category("docs", "Документи"), Category("mat", "Матеріали"))
    private fun r(deal: Deal, vararg paid: Long) = Remonty(objects = listOf(Obj("o", "Квартира")), categories = cats, deals = listOf(deal),
        expenses = paid.mapIndexed { i, k -> Expense("e$i", "2027-01-0${i + 1}", k, catId = "docs", objId = "o", dealId = deal.id) })
    private val deal = Deal("d", "Двері", objId = "o", catId = "mat", totalKop = 300_00,
        planned = listOf(Planned("2027-01-10", kop = 100_00), Planned("2027-02-10", kop = 100_00), Planned("2027-03-10", kop = 100_00)))

    @Test fun addKeepsDateOrder() {
        val d = Money.withPayment(deal, null, Planned("2027-01-20", kop = 50_00))
        assertEquals(listOf("2027-01-10", "2027-01-20", "2027-02-10", "2027-03-10"), d.planned.map { it.date })
    }
    @Test fun replace() {
        val d = Money.withPayment(deal, deal.planned[1], Planned("2027-02-15", usdCents = 3_00))
        assertEquals(Planned("2027-02-15", usdCents = 3_00), d.planned[1]); assertEquals(3, d.planned.size)
    }
    @Test fun remove() = assertEquals(2, Money.withPayment(deal, deal.planned[0], null).planned.size)

    @Test fun overdueIsDueAndUnpaid() =
        assertEquals(listOf("2027-02-10"), Money.overdue(deal, r(deal, 100_00), "2027-02-20").map { it.first.date })
    @Test fun paidAheadIsNotOverdue() =
        assertEquals(emptyList(), Money.overdue(deal, r(deal, 200_00), "2027-02-20").map { it.first.date })
    @Test fun dueTodayIsNotOverdueYet() =
        assertEquals(emptyList(), Money.overdue(deal, r(deal), "2027-01-10").map { it.first.date })
}

/** Stage first: its budget categories come first and the likeliest one is suggested. */
class CategoryPickTest {
    private val cats = listOf(Category("light", "Освітлення"), Category("work", "Робота"), Category("mat", "Матеріали"),
        Category("docs", "Документи"), Category("old", "Старе", hidden = true))
    private val r = Remonty(objects = listOf(Obj("o", "Квартира")), categories = cats, stages = listOf(
        Stage("s", "o", "Стяжка", budget = mapOf("mat" to 500_00, "work" to 900_00)),
        Stage("buy", "o", "Придбання", capital = true), Stage("e", "o", "Електрика")))

    @Test fun budgetFirstLargestFirst() = assertEquals(listOf("work", "mat", "light", "docs"), CategoryPick.order(r, "s").map { it.id })
    @Test fun noStageKeepsOrder() = assertEquals(listOf("light", "work", "mat", "docs"), CategoryPick.order(r, null).map { it.id })
    @Test fun suggestsLargestBudget() = assertEquals("work", CategoryPick.suggest(r, "s"))
    @Test fun purchaseIsPaperwork() = assertEquals("docs", CategoryPick.suggest(r, "buy"))
    @Test fun nothingToSuggest() = assertEquals(null, CategoryPick.suggest(r, "e"))
}

/** Only the next payments are planned: what was paid before them pays off the unplanned head of the deal first. */
class PlannedTailTest {
    private val cats = listOf(Category("docs", "Документи"))
    private val rates = listOf(DayRate("2027-01-01", RateSource.NBU, 40.0), DayRate("2027-01-20", RateSource.NBU, 40.0))
    private val deal = Deal("d", "Комора", objId = "o", catId = "docs", totalUsdCents = 5_000_00,
        planned = listOf(Planned("2027-01-10", usdCents = 900_00)))
    private val r = Remonty(objects = listOf(Obj("o", "Квартира")), categories = cats, deals = listOf(deal), rates = rates, mainRate = RateSource.NBU,
        expenses = listOf(Expense("e", "2027-01-01", 120_000_00, usdCents = 3_000_00, catId = "docs", objId = "o", dealId = "d")))

    @Test fun earlierPaymentDoesNotCoverTheNextOne() =
        assertEquals(listOf(900_00L * 40), Money.openPlanned(deal, r, "2027-01-20").map { it.second })
    @Test fun nextPaymentIsOverdue() =
        assertEquals(listOf("2027-01-10"), Money.overdue(deal, r, "2027-01-20").map { it.first.date })
    @Test fun warningInDollars() =
        assertEquals("заплановані платежі $ 900, а залишок $ 2 000", Money.dealWarning(deal, r, "2027-01-20"))
    @Test fun fullSchedulePaidInFull() {
        val full = deal.copy(planned = listOf(Planned("2027-01-01", usdCents = 3_000_00), Planned("2027-02-01", usdCents = 2_000_00)))
        assertEquals(listOf("2027-02-01"), Money.openPlanned(full, r.copy(deals = listOf(full)), "2027-01-20").map { it.first.date })
        assertEquals(null, Money.dealWarning(full, r.copy(deals = listOf(full)), "2027-01-20"))
    }
}
