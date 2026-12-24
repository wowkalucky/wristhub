package ua.wristhub.core.koshel

import ua.wristhub.core.svitlo.OutageCalendar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlansTest {
    private var n = 0
    private fun op(date: String, kop: Long, desc: String = "Тест", counter: String? = null) =
        BankOp("o${n++}", "m", java.time.LocalDate.parse(date).toEpochDay() * 86400, date, kop, description = desc, counter = counter, source = Bank.MONO)
    private val net = Plan("p", "Інтернет", "comm.internet", -30000, PlanKind.MONTHLY, day = 31)

    @Test fun monthlyDayClamped() {
        val d = KPlans.dues(Koshel(plans = listOf(net)), "2027-01-01", "2027-03-31").map { it.date }
        assertEquals(listOf("2027-01-31", "2027-02-28", "2027-03-31"), d)
    }

    @Test fun everyN() {
        val p = Plan("i", "Страховка", "transport.mandatory", -500000, PlanKind.EVERY_N, everyMonths = 6, date = "2026-03-15")
        assertEquals(listOf("2027-03-15"), KPlans.dues(Koshel(plans = listOf(p)), "2027-01-01", "2027-06-30").map { it.date })
    }

    @Test fun onceOnly() {
        val p = Plan("t", "Відпустка", "travel.all", -2_000_000, PlanKind.ONCE, date = "2027-08-01")
        assertEquals(listOf("2027-08-01"), KPlans.dues(Koshel(plans = listOf(p)), "2027-01-01", "2027-12-31").map { it.date })
        assertTrue(KPlans.dues(Koshel(plans = listOf(p)), "2027-01-01", "2027-07-31").isEmpty())
    }

    @Test fun untilStops() {
        val p = net.copy(until = "2027-02-15")
        assertEquals(listOf("2027-01-31"), KPlans.dues(Koshel(plans = listOf(p)), "2027-01-01", "2027-04-30").map { it.date })
    }

    @Test fun paidByMatch() {
        val k = Koshel(plans = listOf(net.copy(match = "провайдер")), ops = listOf(op("2027-01-29", -31000, "ТОВ Провайдер Тест")))
        val due = KPlans.dues(k, "2027-01-01", "2027-01-31").single()
        assertEquals(k.ops.single().id, due.paidBy)
    }

    @Test fun paidByAmountWindow() {
        val k = Koshel(plans = listOf(net), ops = listOf(op("2027-01-27", -31000), op("2027-03-10", -30000)))
        val dues = KPlans.dues(k, "2027-01-01", "2027-03-31")
        assertEquals(k.ops[0].id, dues[0].paidBy); assertNull(dues[2].paidBy)
    }

    @Test fun expectedSumsUnpaid() {
        val k = Koshel(plans = listOf(net, Plan("x", "Абонемент", "health.sport", -80000, PlanKind.MONTHLY, day = 5)), ops = listOf(op("2027-02-05", -80000)))
        assertEquals(30000L, KPlans.expected(k, "2027-02"))
    }

    @Test fun suggestsRegular() {
        val k = Koshel(ops = listOf("2026-08-03", "2026-09-04", "2026-10-03", "2026-11-05").map { op(it, -19900, "Тест Стрім", "TEST STREAM") } + op("2026-11-10", -5000, "Разове"))
        val s = KPlans.suggestions(k, "2026-12-24")
        assertEquals(1, s.size); assertEquals(19900L, s.single().second)
    }

    @Test fun noSuggestionWhenPlanned() {
        val k = Koshel(plans = listOf(Plan("s", "Стрім", "comm.subs", -19900, PlanKind.MONTHLY, day = 4, match = "test stream")),
            ops = listOf("2026-08-03", "2026-09-04", "2026-10-03", "2026-11-05").map { op(it, -19900, "Тест Стрім", "TEST STREAM") })
        assertTrue(KPlans.suggestions(k, "2026-12-24").isEmpty())
    }

    @Test fun eventsSkipPaid() {
        val k = Koshel(plans = listOf(net), ops = listOf(op("2026-12-30", -30000)))
        val ev = KPlans.events(k, "2026-12-24", OutageCalendar.KYIV)
        assertTrue(ev.none { it.key == "koshel:plan:p:2026-12-31" })
        assertTrue(ev.any { it.key == "koshel:plan:p:2027-01-31" })
        assertTrue(KPlans.events(k.copy(settings = KSettings(calendar = false)), "2026-12-24", OutageCalendar.KYIV).isEmpty())
    }
}
