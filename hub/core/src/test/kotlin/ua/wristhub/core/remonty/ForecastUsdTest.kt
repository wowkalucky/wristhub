package ua.wristhub.core.remonty

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Dollars of the forecast: what is paid at each payment's own day rate, only what is still to pay at today's. */
class ForecastUsdTest {
    private val today = "2026-12-20"
    private val flat = Obj("flat", "Квартира", areaM2 = 10.0, rooms = listOf(Room("k", "Кухня"), Room("b", "Ванна")))
    private val base = Acquisition.ensure(Remonty(objects = listOf(flat), categories = Defaults.categories(),
        stages = listOf(Stage("s", "flat", "Плитка", roomIds = listOf("k", "b"), budget = mapOf("mat" to 9_000_00))),
        rates = listOf(DayRate("2024-03-01", RateSource.NBU, 40.0), DayRate(today, RateSource.NBU, 45.0))))
    private val done = base.copy(expenses = listOf(
        Expense("a", "2024-03-01", 4_000_00, catId = "mat", objId = "flat", stageId = "s"),
        Expense("b", "2024-03-01", 4_000_00, catId = "work", objId = "flat", roomIds = listOf("k")),
    ))

    @Test fun finishedRenovationForecastEqualsPaid() {
        val r = done.copy(stages = done.stages.map { it.copy(done = true) })
        assertEquals(Forecast.paidUsd(r, "flat"), Forecast.forecastUsd(r, "flat", today))
        assertEquals(UsdSum(200_00, false), Forecast.forecastUsd(r, "flat", today))
        assertEquals(20_00L, Forecast.perM2ForecastUsd(r, "flat", today)!!.cents)
    }

    @Test fun onlyWhatIsLeftGoesAtTodaysRate() {
        // paid 8 000 ₴ at 40 = $200; expected 9 000 − 4 000 = 5 000 ₴ at 45 = $111.11
        assertEquals(UsdSum(200_00 + 111_11, false), Forecast.forecastUsd(done, "flat", today))
    }

    @Test fun noRateAtAllNoForecastDollars() {
        assertNull(Forecast.forecastUsd(done.copy(rates = emptyList()), "flat", today))
    }

    @Test fun anOlderRateForTheRestIsMarkedApprox() {
        val r = done.copy(rates = done.rates.filter { it.date != today })
        assertEquals(UsdSum(200_00 + 125_00, true), Forecast.forecastUsd(r, "flat", today))
    }

    @Test fun slicesCarryTheirPaidDollars() {
        assertEquals(100_00, Forecast.byCategory(done, "flat", today).single { it.key == "work" }.paidUsd.cents)
        assertEquals(100_00, Forecast.byWorkType(done, "flat", today).single().paidUsd.cents)
        val rooms = Forecast.byRoom(done, "flat", today).associate { it.key to it.paidUsd.cents }
        assertEquals(mapOf("k" to 150_00L, "b" to 50_00L), rooms)
    }

    @Test fun withCapitalAddsThePurchaseDollars() {
        val buy = Acquisition.stageId("flat")
        val r = done.copy(stages = done.stages.map { it.copy(done = true) },
            expenses = done.expenses + Expense("p", "2023-10-02", 900_000_00, 20_000_00, "docs", "flat", buy))
        assertEquals(UsdSum(200_00 + 20_000_00, false), Forecast.forecastUsd(r, "flat", today, withCapital = true))
    }

    @Test fun pricePerM2NowWithCapitalUsesPaymentDayRates() {
        val buy = Acquisition.stageId("flat")
        val r = done.copy(expenses = done.expenses + Expense("p", "2023-10-02", 900_000_00, 20_000_00, "docs", "flat", buy))
        assertEquals(UsdSum((200_00 + 20_000_00) / 10, false), Forecast.perM2NowUsd(r, "flat", withCapital = true))
        assertEquals(UsdSum(200_00 / 10, false), Forecast.perM2NowUsd(r, "flat"))
    }
}
