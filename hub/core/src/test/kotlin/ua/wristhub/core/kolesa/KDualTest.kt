package ua.wristhub.core.kolesa

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KDualTest {
    private val car = Vehicle("v", "Т", Kind.ICE)
    @Test fun newDataIsHryvniaOnly() = assertFalse(KDual.on(Kolesa(vehicles = listOf(car))))
    @Test fun dollarPurchaseTurnsItOn() = assertTrue(KDual.on(Kolesa(vehicles = listOf(car.copy(buyUsdCents = 8_000_00)))))
    @Test fun dollarSaleTurnsItOn() = assertTrue(KDual.on(Kolesa(vehicles = listOf(car.copy(soldUsdCents = 1)))))
    @Test fun dollarRecordTurnsItOn() = assertTrue(KDual.on(Kolesa(vehicles = listOf(car), records = listOf(Rec("r", "v", "2027-01-01", 1, 1, catId = "fuel")))))
    @Test fun switchWins() = assertFalse(KDual.on(Kolesa(vehicles = listOf(car.copy(buyUsdCents = 1)), usd = false)))
}
