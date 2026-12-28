package ua.wristhub.core.kolesa

import ua.wristhub.core.koshel.Koshel
import ua.wristhub.core.koshel.Link
import ua.wristhub.core.money.Pay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WalletsTest {
    private val v = Vehicle("v", "Тест-EV", Kind.EV)
    private fun session(id: String, date: String, kop: Long, w: String?, vid: String = "v") =
        Rec(id, vid, date, kop, catId = "charge", pay = if (w != null) Pay.WALLET else null, walletId = w)

    @Test fun balanceIsTopupsMinusSessions() {
        val k = Kolesa(vehicles = listOf(v), wallets = listOf(Wallet("w", "Тест-мережа"), Wallet("x", "Інша")),
            topups = listOf(Topup("t1", "w", "2026-11-01", 100000), Topup("t2", "w", "2026-11-20", 50000), Topup("t3", "x", "2026-11-01", 9000)),
            records = listOf(session("r1", "2026-11-02", 30000, "w"), session("r2", "2026-11-05", 20000, "w"), session("r3", "2026-11-06", 7000, null)))
        assertEquals(100000L, KWallets.balance(k, "w")); assertEquals(9000L, KWallets.balance(k, "x"))
    }

    @Test fun lastWalletOfTheVehicle() {
        val k = Kolesa(vehicles = listOf(v), records = listOf(session("r1", "2026-11-02", 1, "w"), session("r2", "2026-11-09", 1, "x"), session("r3", "2026-11-10", 1, null),
            session("r4", "2026-11-11", 1, "y", vid = "other")))
        assertEquals("x", KWallets.lastWallet(k, "v")); assertNull(KWallets.lastWallet(k, "none"))
    }

    @Test fun topupFromKoshelLinksTheOperation() {
        val (k, kosh) = KWallets.topupFrom(Kolesa(wallets = listOf(Wallet("w", "Тест-мережа"))), Koshel(links = listOf(Link("o", "kolesa:old", true))),
            "o", "2026-11-03", 50000, "w", "t")
        assertEquals(listOf(Topup("t", "w", "2026-11-03", 50000, pay = Pay.CARD)), k.topups)
        assertEquals(listOf(Link("o", "kolesa-topup:t", true)), kosh.links)
    }

    @Test fun removingAWalletKeepsItsHistoryHidden() {
        val k = KWallets.hide(Kolesa(wallets = listOf(Wallet("w", "Тест"))), "w")
        assertEquals(true, k.wallets.single().hidden)
    }

    @Test fun movedRecordKeepsItsWallet() {
        val k = Kolesa(vehicles = listOf(v, Vehicle("v2", "Друге", Kind.EV)), records = listOf(session("r", "2026-11-02", 1, "w")))
        val r = KOps.moveRecordTo(k, "r", "v2").records.single()
        assertEquals("v2", r.vehicleId); assertEquals("w", r.walletId); assertEquals(Pay.WALLET, r.pay)
    }
}
