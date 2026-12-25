package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IncomeTest {
    private fun file(vararg st: String, source: String = """{"name":"Тест-компанія","currency":"USD","payers":["Тест ФОП"]}""") =
        """{"format":"wristhub-income","version":1,"source":$source,"statements":[${st.joinToString(",")}]}"""
    private val nov = """{"id":"2026-11","date":"2026-12-18","period":"2026-11","currency":"USD","gross":500000,
        "lines":[{"kind":"army","label":"Донат","amount":15000},{"kind":"tax","label":"Податок","amount":25000},
                 {"kind":"compensation","label":"Спорт","amount":3000,"category":"health.sport"}],
        "details":[{"key":"rate","label":"Ставка","value":30.0,"unit":"$/год"}]}"""
    private val oct = """{"date":"2026-11-18","period":"2026-10","currency":"USD","gross":480000}"""
    private var n = 0
    private val id = { "id${n++}" }

    @Test fun parsesValidFile() {
        val f = KIncome.parse(file(nov)).getOrThrow()
        assertEquals("Тест-компанія", f.sourceName); assertEquals("USD", f.currency); assertEquals(listOf("Тест ФОП"), f.payers)
        val s = f.statements.single()
        assertEquals("2026-11", s.id); assertEquals(500000L, s.gross)
        assertEquals(listOf(LineKind.ARMY, LineKind.TAX, LineKind.COMPENSATION), s.lines.map { it.kind })
        assertEquals("health.sport", s.lines[2].category); assertEquals(30.0, s.details.single().value)
    }

    @Test fun unknownKindWarns() {
        val f = KIncome.parse(file("""{"id":"x","date":"2026-12-01","currency":"UAH","gross":100,"lines":[{"kind":"fee","label":"Комісія","amount":5}]}""")).getOrThrow()
        assertEquals(LineKind.OTHER_DEDUCTION, f.statements.single().lines.single().kind); assertTrue(f.warnings.isNotEmpty())
    }

    @Test fun wrongFormatFails() {
        assertTrue(KIncome.parse("""{"format":"other","version":1}""").isFailure)
        assertTrue(KIncome.parse("{ зламано").isFailure)
        assertTrue(KIncome.parse(file("""{"id":"x","date":"2026-12-01","currency":"UAH"}""")).isFailure)           // no gross
        assertTrue(KIncome.parse(file("""{"id":"x","date":"2026-12-01","currency":"UAH","gross":100,"lines":[{"kind":"tax","label":"t","amount":0}]}""")).isFailure)
    }

    @Test fun mergeCreatesSourceAndAddsPayers() {
        val (k1, s1) = KIncome.merge(Koshel(), KIncome.parse(file(nov)).getOrThrow(), id)
        assertTrue(s1.sourceCreated); assertEquals(1, s1.added); assertEquals(1, k1.sources.size)
        assertEquals(k1.sources[0].id, k1.statements[0].sourceId)
        val (k2, s2) = KIncome.merge(k1, KIncome.parse(file(oct, source = """{"name":"тест-КОМПАНІЯ","currency":"USD","payers":["тест фоп","Зарплата, Тест"]}""")).getOrThrow(), id)
        assertTrue(!s2.sourceCreated); assertEquals(1, k2.sources.size); assertEquals(2, k2.statements.size)
        assertEquals(listOf("Тест ФОП", "Зарплата, Тест"), k2.sources[0].payers)
    }

    @Test fun reimportReplacesSameKey() {
        val f = KIncome.parse(file(nov, oct)).getOrThrow()
        val (k1, _) = KIncome.merge(Koshel(), f, id)
        val (k2, s2) = KIncome.merge(k1, f, id)
        assertEquals(0, s2.added); assertEquals(2, s2.replaced); assertEquals(2, k2.statements.size)
        val fixed = KIncome.parse(file(nov.replace("500000", "510000"))).getOrThrow()
        val (k3, s3) = KIncome.merge(k2, fixed, id)
        assertEquals(1, s3.replaced); assertEquals(510000L, k3.statements.first { it.id == "2026-11" }.gross); assertEquals(2, k3.statements.size)
    }

    @Test fun idFallsBackToPeriodThenDate() {
        val f = KIncome.parse(file(oct, """{"date":"2026-12-05","currency":"UAH","gross":100}""")).getOrThrow()
        assertEquals(listOf("2026-10", "2026-12-05"), f.statements.map { it.id })
    }

    // ---- statements in the cost of living
    private val today = "2026-12-24"
    private val src = IncomeSource("s", "Тест-компанія", "USD", listOf("Тест ФОП"))
    private val fx: Fx = { c, _, m -> if (c == "UAH") m else if (c == "USD") m * 40 else null }
    private fun st(gross: Long, vararg l: StatementLine, date: String = "2026-11-18") = Statement("st-$date", "s", date, "2026-10", "USD", gross, l.toList())
    private fun bop(id: String, date: String, kop: Long, desc: String, mcc: Int? = null) =
        BankOp(id, "a", java.time.LocalDate.parse(date).toEpochDay() * 86400, date, kop, description = desc, mcc = mcc, source = Bank.PRIVAT)
    private val win = KLife.window(today)

    @Test fun payoutIsNotIncomeStatementIs() {
        val k = Koshel(sources = listOf(src), statements = listOf(st(100_000)), ops = listOf(bop("in", "2026-11-20", 3_900_000, "Зарахування, Тест ФОП. Коментар:")))
        val en = KLife.entries(k, emptyList(), today, fx)
        assertEquals(4_000_000L, KLife.summary(en, win, today).incomeAvg)
        val p = en.first { it.id == "in" }
        assertEquals(EntryKind.PAYOUT, p.kind); assertEquals("transfer.payout", p.category); assertEquals("s", p.sourceId)
    }

    @Test fun deductionsAreSpending() {
        val k = Koshel(sources = listOf(src), statements = listOf(st(100_000, StatementLine(LineKind.TAX, "Податок", 10_000),
            StatementLine(LineKind.ARMY, "Донат", 5_000), StatementLine(LineKind.GOOD, "Фонд", 2_000), StatementLine(LineKind.OTHER_DEDUCTION, "Інше", 1_000))))
        val g = KLife.byGroup(KLife.entries(k, emptyList(), today, fx), win)
        assertEquals(400_000L, g["tax"]); assertEquals(200_000L, g["army"]); assertEquals(80_000L, g["good"]); assertEquals(40_000L, g["other"])
    }

    @Test fun compensationOffsetsGroupNotBelowZeroInMonth() {
        fun k(sport: Long) = Koshel(sources = listOf(src), ops = listOf(bop("sp", "2026-11-05", -sport, "Спортзал", mcc = 7997)),
            statements = listOf(st(100_000, StatementLine(LineKind.COMPENSATION, "Спорт", 5_000, "health.sport"))))
        val small = KLife.entries(k(100_000), emptyList(), today, fx)
        assertEquals(0L, KLife.monthGroups(small, "2026-11")["health"] ?: 0L); assertEquals(0L, KLife.byGroup(small, win)["health"] ?: 0L)
        val big = KLife.entries(k(300_000), emptyList(), today, fx)
        assertEquals(100_000L, KLife.monthGroups(big, "2026-11")["health"]); assertEquals(100_000L, KLife.summary(big, win, today).avg)
        assertEquals(4_000_000L, KLife.summary(big, win, today).incomeAvg)   // the compensation is not income
    }

    @Test fun noRateStatementStaysOutOfTotals() {
        val k = Koshel(sources = listOf(src), statements = listOf(st(100_000, StatementLine(LineKind.TAX, "Податок", 10_000))))
        val en = KLife.entries(k, emptyList(), today) { c, _, m -> if (c == "UAH") m else null }
        val s = KLife.summary(en, win, today)
        assertEquals(0L, s.incomeAvg); assertEquals(0L, s.avg); assertEquals(2, en.count { it.kind == EntryKind.NO_RATE })
    }

    @Test fun markOverridesPayout() {
        val k = Koshel(sources = listOf(src), ops = listOf(bop("in", "2026-11-20", 3_900_000, "Тест ФОП")), marks = listOf(OpMark("in", transfer = false)))
        val p = KLife.entries(k, emptyList(), today, fx).first { it.id == "in" }
        assertEquals(EntryKind.NORMAL, p.kind)
    }

    @Test fun usdConvertedOnStatementDate() {
        val seen = mutableListOf<String>()
        KLife.entries(Koshel(sources = listOf(src), statements = listOf(st(100_000))), emptyList(), today) { _, d, m -> seen += d; m }
        assertEquals(listOf("2026-11-18"), seen.distinct())
    }

    // ---- analytics
    @Test fun byMonthSplitsSourcesAndOtherIncome() {
        val k = Koshel(sources = listOf(src), statements = listOf(st(100_000)),
            ops = listOf(bop("in", "2026-11-20", 3_900_000, "Тест ФОП"), bop("gift", "2026-11-21", 50_000, "Подарунок")))
        val m = KIncome.byMonthBySource(KLife.entries(k, emptyList(), today, fx), win)
        assertEquals(mapOf("s" to 4_000_000L, "bank" to 50_000L), m["2026-11"])
    }

    @Test fun sourceStatsSumsAndDetails() {
        val a = Statement("a", "s", "2026-10-18", "2026-09", "USD", 100_000, listOf(StatementLine(LineKind.TAX, "П", 5_000), StatementLine(LineKind.COMPENSATION, "Спорт", 1_000)),
            listOf(Detail("rate", "Ставка", 10.0)))
        val b = Statement("b", "s", "2026-11-18", "2026-10", "USD", 120_000, listOf(StatementLine(LineKind.TAX, "П", 6_000), StatementLine(LineKind.ARMY, "Д", 2_000)),
            listOf(Detail("rate", "Ставка", 12.0)))
        val c = Statement("c", "s", "2026-12-18", "2026-11", "USD", 120_000, details = listOf(Detail("rate", "Ставка", 12.0)))
        val k = Koshel(sources = listOf(src), statements = listOf(a, b, c), ops = listOf(bop("in", "2026-11-20", 3_000_000, "Тест ФОП")))
        val en = KLife.entries(k, emptyList(), today, fx)
        val s = KIncome.source(k, en, "s", win)
        assertEquals(mapOf("2026-10" to 4_000_000L, "2026-11" to 4_800_000L), s.grossByMonth)
        assertEquals(440_000L, s.deductions[LineKind.TAX]); assertEquals(80_000L, s.deductions[LineKind.ARMY])
        assertEquals(40_000L, s.compensations); assertEquals(3_000_000L, s.paidOut); assertEquals(0, s.noRate)
        assertEquals(listOf("2026-10-18" to 10.0, "2026-11-18" to 12.0, "2026-12-18" to 12.0), s.details["rate"])
        assertEquals(listOf("2026-10-18" to 10.0, "2026-11-18" to 12.0), s.changes["rate"])
    }

    // ---- review fixes
    @Test fun statementOnlyMonthsDoNotDiluteSpending() {
        val sts = (6..11).map { m -> Statement("m$m", "s", "2026-%02d-15".format(m), null, "UAH", 1_000_000) }
        val k = Koshel(sources = listOf(src), statements = sts, ops = listOf(bop("x", "2026-11-05", -100_000, "Сільпо", mcc = 5411)))
        val s = KLife.summary(KLife.entries(k, emptyList(), today, fx), win, today)
        assertEquals(100_000L, s.avg); assertEquals(1_000_000L, s.incomeAvg)
        assertEquals(100_000L, KLife.byGroup(KLife.entries(k, emptyList(), today, fx), win)["food"])
    }

    @Test fun payoutOnlyFromTheSourcesFirstStatement() {
        val k = Koshel(sources = listOf(src), statements = listOf(st(100_000, date = "2026-10-15")),
            ops = listOf(bop("old", "2026-08-20", 3_000_000, "Тест ФОП"), bop("new", "2026-10-20", 3_000_000, "Тест ФОП")))
        val en = KLife.entries(k, emptyList(), today, fx)
        assertEquals(EntryKind.NORMAL, en.first { it.id == "old" }.kind); assertEquals(EntryKind.PAYOUT, en.first { it.id == "new" }.kind)
    }

    @Test fun onlyHryvniaAndDollarStatements() {
        assertTrue(KIncome.parse(file("""{"id":"x","date":"2026-12-01","currency":"EUR","gross":100}""")).isFailure)
        assertTrue(KIncome.parse(file(oct, source = """{"name":"Т","currency":"EUR"}""")).isFailure)
    }

    @Test fun taxAlsoPaidFromCardIsFlagged() {
        val k = Koshel(sources = listOf(src), statements = listOf(st(100_000, StatementLine(LineKind.TAX, "Податок", 5_000))),
            ops = listOf(bop("t", "2026-11-25", -200_000, "Тест-ГУК. Коментар: 18050400 Єдиний податок", null).copy(bankCategory = "Платежі до бюджету")))
        assertEquals(1, KIncome.source(k, KLife.entries(k, emptyList(), today, fx), "s", win).bankTaxMonths)
    }

    @Test fun landTaxAndFinesAreNotIncomeTax() {
        val k = Koshel(sources = listOf(src), statements = listOf(st(100_000, StatementLine(LineKind.TAX, "Податок", 5_000))),
            ops = listOf(bop("l", "2026-11-25", -100_000, "ГУК Тест/18010900. Коментар: Orendna plata").copy(bankCategory = "Платежі до бюджету"),
                bop("f", "2026-11-26", -17_400, "diia.app.fine.auto").copy(bankCategory = "Платежі до бюджету"),
                bop("r", "2026-11-27", -5_100, "diia.app.e.register").copy(bankCategory = "Платежі до бюджету")),
            manual = listOf(Manual("g", "2026-11-28", -3_000, "tax.all", "Оселі · Тест · Плата за землю")))
        assertEquals(0, KIncome.source(k, KLife.entries(k, emptyList(), today, fx), "s", win).bankTaxMonths)
    }
}

