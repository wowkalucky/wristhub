package ua.wristhub.core

import ua.wristhub.core.koshel.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WealthModelTest {
    @Test fun oldKoshelDecodesWithDefaults() {
        val k = KoshelCodec.decode("""{"version":1,"accounts":[{"id":"a","bank":"MONO","name":"Тест"}]}""")!!
        assertTrue(k.jars.isEmpty() && k.assets.isEmpty() && k.wealth.isEmpty()); assertNull(k.settings.cuttable)
        val a = k.accounts.single(); assertNull(a.balance); assertNull(a.creditLimit); assertTrue(a.reserve)
    }
    @Test fun koshelWealthRoundTrips() {
        val k = Koshel(accounts = listOf(Account("a", Bank.MONO, "Тест", balance = 5_000_00, creditLimit = 10_000_00, balanceAt = 1, reserve = false)),
            jars = listOf(Jar("j", "Тест-банка", 980, 12_345_00, 2, reserve = false)),
            assets = listOf(Asset("s", "Готівка", AssetKind.CASH, "USD", listOf(AssetValue("2026-12-01", 1_000_00)))),
            wealth = listOf(WealthSnap("2026-12", 1, 2, "перший")), settings = KSettings(cuttable = setOf("fun")))
        assertEquals(k, KoshelCodec.decode(KoshelCodec.encode(k)))
    }
    @Test fun assetLatestIsTheLatestDate() {
        val a = Asset("s", "Депозит", AssetKind.DEPOSIT, values = listOf(AssetValue("2026-12-01", 2), AssetValue("2026-10-01", 1), AssetValue("2026-11-01", 3)))
        assertEquals("2026-12-01", a.latest?.date); assertNull(Asset("e", "x", AssetKind.OTHER).latest)
    }
    @Test fun homeAndObjectEstimatesDecodeAndRoundTrip() {
        val o = ua.wristhub.core.oseli.OseliCodec.decode("""{"homes":[{"id":"h","name":"Тест","kind":"HOUSE"}]}""")!!
        assertNull(o.homes.single().estKop)
        val o2 = o.copy(homes = o.homes.map { it.copy(estUsdCents = 50_000_00, estOn = "2026-12-01") })
        assertEquals(o2, ua.wristhub.core.oseli.OseliCodec.decode(ua.wristhub.core.oseli.OseliCodec.encode(o2)))
        val obj = ua.wristhub.core.builds.Obj("o", "Тест-об'єкт", estKop = 3_000_000_00, estOn = "2026-12-01")
        assertEquals(3_000_000_00L, obj.estKop)
    }
}
