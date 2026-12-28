package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals

class PeriodTest {
    private val today = "2026-12-24"
    private var n = 0
    private fun op(date: String, kop: Long, mcc: Int? = 5411, desc: String = "Тест") =
        BankOp("o${n++}", "a", java.time.LocalDate.parse(date).toEpochDay() * 86400, date, kop, description = desc, mcc = mcc, source = Bank.MONO)

    @Test fun periodMonths() {
        assertEquals(KLife.window(today), KPeriod.LAST12.months(today))
        assertEquals((1..12).map { "2025-%02d".format(it) }, KPeriod.year(2025).months(today))
        assertEquals(listOf("2024-11", "2024-12", "2025-01"), KPeriod.custom("2024-11", "2025-01").months(today))
        assertEquals(listOf("2024-11", "2024-12", "2025-01"), KPeriod.custom("2025-01", "2024-11").months(today))   // swapped ends
    }

    @Test fun periodRoundTripsAsText() {
        for (p in listOf(KPeriod.LAST12, KPeriod.year(2024), KPeriod.custom("2023-02", "2024-05"))) assertEquals(p, KPeriod.parse(p.encode()))
        assertEquals(KPeriod.LAST12, KPeriod.parse("зламано"))
    }

    @Test fun yearsAndByYear() {
        val k = Koshel(ops = listOf(op("2024-03-01", -100_000), op("2024-04-01", -300_000), op("2025-01-05", -50_000),
            op("2025-02-05", -10_000, mcc = 5812), op("2025-03-05", 900_000, mcc = null)))
        val e = KLife.entries(k, emptyList(), today)
        assertEquals(listOf(2025, 2024), KLife.years(e))
        val food = KLife.byYear(e) { it.group == "food" }
        assertEquals(listOf(2025, 2024), food.map { it.year })
        val y24 = food.first { it.year == 2024 }
        // From the year's first month with data to its end: March..December 2024.
        assertEquals(400_000L, y24.total); assertEquals(10, y24.months); assertEquals(40_000L, y24.avg)
        assertEquals(50_000L, food.first { it.year == 2025 }.total); assertEquals(12, food.first { it.year == 2025 }.months)
    }

    @Test fun topTitlesInPeriod() {
        val k = Koshel(ops = listOf(op("2025-01-05", -50_000, desc = "Сільпо"), op("2025-02-05", -70_000, desc = "Сільпо"), op("2025-02-06", -30_000, desc = "АТБ")))
        val e = KLife.entries(k, emptyList(), today)
        assertEquals(listOf("Сільпо" to 120_000L, "АТБ" to 30_000L), KLife.topTitles(e, KPeriod.year(2025).months(today), 5) { it.group == "food" })
    }

    @Test fun incomeByYear() {
        val k = Koshel(ops = listOf(op("2024-05-01", 100_000, mcc = null), op("2025-05-01", 300_000, mcc = null), op("2025-06-01", -1000)))
        val rows = KIncome.byYear(KLife.entries(k, emptyList(), today), null)
        assertEquals(listOf(2025 to 300_000L, 2024 to 100_000L), rows.map { it.year to it.total })
    }

    @Test fun topTitlesIgnorePaymentIds() {
        val k = Koshel(ops = listOf(op("2025-01-02", -600_000, mcc = null, desc = "KOLO, ID платежу: 111"), op("2025-02-02", -600_000, mcc = null, desc = "KOLO, ID платежу: 222")),
            marks = listOf(OpMark("o0", category = "army.help"), OpMark("o1", category = "army.help")))
        assertEquals(listOf("KOLO" to 1_200_000L), KLife.topTitles(KLife.entries(k, emptyList(), today), KPeriod.year(2025).months(today), 3) { it.group == "army" })
    }

    @Test fun theCurrentMonthIsNeverInAPeriodsAverage() {
        assertEquals((1..11).map { "2026-%02d".format(it) }, KPeriod.year(2026).months(today))
        assertEquals(listOf("2026-10", "2026-11"), KPeriod.custom("2026-10", "2027-02").months(today))
    }

    @Test fun anEmptyMonthInsideTheRangeIsZero() {
        val k = Koshel(ops = listOf(op("2026-09-03", -30_000), op("2026-11-03", -30_000)))
        val s = KLife.summary(KLife.entries(k, emptyList(), today), KLife.window(today), today)
        assertEquals(20_000L, s.avg)
    }

    @Test fun yearRowsUseFullMonthsAndTheSameSpan() {
        val k = Koshel(ops = listOf(op("2026-09-03", -30_000), op("2026-11-03", -30_000), op("2026-12-03", -90_000)))
        val row = KLife.byYear(KLife.entries(k, emptyList(), today), today) { it.group == "food" }.single()
        assertEquals(60_000L, row.total); assertEquals(3, row.months); assertEquals(20_000L, row.avg)
    }
}
