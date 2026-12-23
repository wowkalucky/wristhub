package ua.wristhub.core.oseli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelTest {
    private val full = Oseli(
        homes = listOf(Home("h", "Тестова", Kind.FLAT, listOf(Residents("2026-01", 3)), listOf(Capital("c", "2020-05-01", CapWhat.BUY, 100_000_00, null, "x")), "2020-05", null)),
        types = listOf(CType("t", "h", "Газ", Sign.EXPENSE, Basis.METERED, "м³", 1, "p1", null, null, 20, 1, 5, false, false)),
        charges = listOf(Charge("ch", "t", "2026-11", 1234_00, null, 120.5, null, 1024, null, 3456.0, null, false, "n")),
        events = listOf(Event("e", "h", "Повірка", "2027-03-01", 48, "")),
    )

    @Test fun roundTrip() {
        assertEquals(full, OseliCodec.decode(OseliCodec.encode(full)))
        assertNull(OseliCodec.decode("x")); assertNull(OseliCodec.decode(null))
        assertEquals(Oseli(), OseliCodec.decode("""{"future":1}"""))
    }

    @Test fun dualHas() {
        assertFalse(ODual.has(full)); assertFalse(ODual.on(full))
        assertTrue(ODual.has(full.copy(charges = full.charges.map { it.copy(usdCents = 100) })))
        assertTrue(ODual.has(full.copy(homes = full.homes.map { h -> h.copy(capital = h.capital.map { it.copy(usdCents = 5) }) })))
        assertTrue(ODual.on(full.copy(usd = true)))
    }
}
