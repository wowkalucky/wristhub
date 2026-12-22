package ua.wristhub.core.kolesa

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Sum, price per litre (kWh) and quantity: any two give the third. */
class FuelMathTest {
    @Test fun sumFromPriceAndQty() = assertEquals(2_299_60L, FuelMath.sum(57_49, 40.0))
    @Test fun priceFromSumAndQty() = assertEquals(55_00L, FuelMath.price(2_200_00, 40.0))
    @Test fun qtyFromSumAndPrice() = assertEquals(40.03, FuelMath.qty(2_300_00, 57_45))
    @Test fun zeroGivesNothing() { assertNull(FuelMath.price(2_200_00, 0.0)); assertNull(FuelMath.qty(2_200_00, 0)) }

    @Test fun thirdIsTheOneNotTouchedLast() {
        assertEquals(FuelMath.Field.SUM, FuelMath.toCompute(listOf(FuelMath.Field.PRICE, FuelMath.Field.QTY)))
        assertEquals(FuelMath.Field.QTY, FuelMath.toCompute(listOf(FuelMath.Field.QTY, FuelMath.Field.SUM, FuelMath.Field.PRICE)))
        assertNull(FuelMath.toCompute(listOf(FuelMath.Field.SUM)))
    }
    @Test fun touchMovesToEnd() =
        assertEquals(listOf(FuelMath.Field.QTY, FuelMath.Field.SUM), FuelMath.touch(listOf(FuelMath.Field.SUM, FuelMath.Field.QTY), FuelMath.Field.SUM))
}
