package ua.wristhub.core.kolesa

import ua.wristhub.core.koshel.AppRecord
import ua.wristhub.core.koshel.Bank
import ua.wristhub.core.koshel.BankOp
import ua.wristhub.core.koshel.Koshel
import ua.wristhub.core.koshel.Link
import ua.wristhub.core.koshel.OpMark
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InboxTest {
    private val today = "2026-12-24"
    private val car = Vehicle("v", "Тест-авто", Kind.EV, boughtOn = "2025-08-01")
    private val kolesa = Kolesa(vehicles = listOf(car))
    private fun op(id: String, date: String, kop: Long, desc: String = "СТО Тест") = BankOp(id, "a", 0, date, kop, description = desc, source = Bank.PRIVAT)
    private fun service(id: String) = OpMark(id, category = "transport.service")
    private fun cands(k: Koshel, kol: Kolesa = kolesa, recs: List<AppRecord> = emptyList()) = KolesaInbox.candidates(kol, k, recs, "v", today)

    @Test fun serviceOpWithoutRecordIsCandidate() {
        val c = cands(Koshel(ops = listOf(op("p1", "2026-11-13", -1_600_00)), marks = listOf(service("p1")))).single()
        assertEquals(InboxOp("p1", "2026-11-13", 1_600_00, "СТО Тест", "repair"), c)
    }
    @Test fun pairedOpIsNotCandidate() {
        val rec = AppRecord("kolesa:r", "kolesa", "2026-11-13", false, 1_600_00, "transport.service", "Колеса · Ремонт", false)
        assertTrue(cands(Koshel(ops = listOf(op("p1", "2026-11-13", -1_600_00)), marks = listOf(service("p1"))), recs = listOf(rec)).isEmpty())
    }
    @Test fun linkedOrSkippedOrIgnoredAreNot() {
        val k = Koshel(ops = listOf(op("a", "2026-11-01", -100_00), op("b", "2026-11-02", -200_00), op("c", "2026-11-03", -300_00)),
            marks = listOf(service("a"), service("b"), OpMark("c", category = "transport.service", ignored = true)),
            links = listOf(Link("a", "oseli:x", true)))
        assertTrue(cands(k, kolesa.copy(skipOps = setOf("b"))).isEmpty())
    }
    @Test fun rejectedLinkStillCandidate() {
        val k = Koshel(ops = listOf(op("a", "2026-11-01", -100_00)), marks = listOf(service("a")), links = listOf(Link("a", "kolesa:zz", false)))
        assertEquals(1, cands(k).size)
    }
    @Test fun refundsAndOtherCategoriesAreNot() {
        val k = Koshel(ops = listOf(op("a", "2026-11-01", 100_00), op("b", "2026-11-02", -200_00)),
            marks = listOf(service("a"), OpMark("b", category = "food.all")))
        assertTrue(cands(k).isEmpty())
    }
    @Test fun outsideOwnershipIsNot() {
        val sold = car.copy(soldOn = "2026-10-01")
        val k = Koshel(ops = listOf(op("a", "2025-07-01", -100_00), op("b", "2026-11-02", -200_00)), marks = listOf(service("a"), service("b")))
        assertTrue(cands(k, Kolesa(vehicles = listOf(sold))).isEmpty())
    }
    @Test fun newestFirstAndCounterAsTitle() {
        val k = Koshel(ops = listOf(op("a", "2026-11-01", -100_00), op("b", "2026-11-02", -200_00).copy(counter = "ФОП Тест")), marks = listOf(service("a"), service("b")))
        val c = cands(k); assertEquals(listOf("b", "a"), c.map { it.opId }); assertEquals("ФОП Тест", c[0].title)
    }
    @Test fun catForMapsByKind() {
        assertEquals("charge", KolesaInbox.catFor("transport.fuel", Kind.EV)); assertEquals("fuel", KolesaInbox.catFor("transport.fuel", Kind.ICE))
        assertEquals("park", KolesaInbox.catFor("transport.use", Kind.ICE)); assertEquals("insurance", KolesaInbox.catFor("transport.mandatory", Kind.ICE))
        assertEquals("credit", KolesaInbox.catFor("transport.credit", Kind.ICE))
    }
    @Test fun linkReplacesOldLink() {
        val k = Koshel(links = listOf(Link("p:1", "kolesa:old", false), Link("p:2", "oseli:x", true)))
        val n = KolesaInbox.link(k, "p:1", "r9")
        assertEquals("kolesa:r9", n.links.single { it.opId == "p:1" }.ref); assertTrue(n.links.single { it.opId == "p:1" }.confirmed); assertEquals(2, n.links.size)
    }
}
