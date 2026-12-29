package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals

class XlsTest {
    private fun bytes(n: String) = javaClass.getResource("/$n")!!.readBytes()

    @Test fun readsTheFirstSheetOfABinaryWorkbook() {
        val rows = Xls.rows(bytes("fop-usd.xls"))
        assertEquals("Заключна виписка за період з 01.11.2026 по 31.12.2026", rows[7][4])
        assertEquals(listOf("№ документа", "Дата операції", "Час операції", "Сума", "Валюта", "Курс НБУ", "Сума еквівалент у гривні"), rows[12].take(7))
        assertEquals(1000.5, rows[13][3]); assertEquals(41520.75, rows[13][6]); assertEquals("Тест-Клієнт ТОВ", rows[13][9])
        assertEquals(-1000.5, rows[14][3])
    }

    @Test fun readsTheHryvniaVariant() {
        val rows = Xls.rows(bytes("fop-uah.xls"))
        assertEquals("Призначення платежу", rows[12][5]); assertEquals(-2500.25, rows[15][3]); assertEquals("*;101;1234567890;Єдиний податок", rows[15][5])
    }

    @Test fun aBrokenFileIsAnErrorNotACrash() {
        val b = bytes("fop-usd.xls").copyOf(); for (i in 76 until 512) b[i] = 0x7F
        kotlin.test.assertFailsWith<IllegalArgumentException> { Xls.rows(b) }
        kotlin.test.assertFailsWith<IllegalArgumentException> { Xls.rows(ByteArray(100)) }
    }
}
