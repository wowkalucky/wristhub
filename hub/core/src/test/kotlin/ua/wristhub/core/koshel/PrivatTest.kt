package ua.wristhub.core.koshel

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PrivatTest {
    /** A tiny xlsx: shared strings for text, numbers inline; [rows] of cells (String or Double). */
    private fun xlsx(rows: List<List<Any>>, inline: Boolean = false): ByteArray {
        val strings = mutableListOf<String>()
        fun idx(s: String) = strings.indexOf(s).takeIf { it >= 0 } ?: run { strings += s; strings.size - 1 }
        val sheet = StringBuilder("<?xml version=\"1.0\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
        rows.forEachIndexed { r, cells ->
            sheet.append("<row r=\"${r + 1}\">")
            cells.forEachIndexed { c, v ->
                val ref = "${'A' + c}${r + 1}"
                when {
                    v is Double -> sheet.append("<c r=\"$ref\"><v>$v</v></c>")
                    inline -> sheet.append("<c r=\"$ref\" t=\"inlineStr\"><is><t>${(v as String).replace("&", "&amp;")}</t></is></c>")
                    else -> sheet.append("<c r=\"$ref\" t=\"s\"><v>${idx(v as String)}</v></c>")
                }
            }
            sheet.append("</row>")
        }
        sheet.append("</sheetData></worksheet>")
        val sst = "<?xml version=\"1.0\"?><sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
            strings.joinToString("") { "<si><t>${it.replace("&", "&amp;")}</t></si>" } + "</sst>"
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml")); z.write(sheet.toString().toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("xl/sharedStrings.xml")); z.write(sst.toByteArray()); z.closeEntry()
        }
        return out.toByteArray()
    }

    /** Through a real xlsx, as from Приват24. */
    private fun parse(rows: List<List<Any>>) = PrivatParse.ops(Xlsx.rows(xlsx(rows)))

    private val header = listOf<Any>("Дата", "Категорія", "Картка", "Опис операції", "Сума в валюті картки", "Валюта картки", "Сума в валюті транзакції", "Валюта транзакції")
    private fun row(date: String, desc: String, sum: Double, card: String = "5168 **** **** 1111", cur: String = "UAH", tsum: Double = sum, tcur: String = "UAH") =
        listOf<Any>(date, "Тест-категорія", card, desc, sum, cur, tsum, tcur)

    @Test fun sharedAndInline() {
        val rows = listOf(listOf<Any>("a", 1.5), listOf<Any>("b & c", 2.0))
        assertEquals(listOf(listOf("a", "1.5"), listOf("b & c", "2.0")), Xlsx.rows(xlsx(rows)))
        assertEquals(listOf(listOf("a", "1.5"), listOf("b & c", "2.0")), Xlsx.rows(xlsx(rows, inline = true)))
    }

    @Test fun excelDateNumber() = assertEquals("2026-11-01", Xlsx.excelDate(46327.0))

    @Test fun headersAnyOrderAndTitleRowsAbove() {
        val h: List<Any> = header.reversed()
        val r = row("01.11.2026 10:15:00", "Тест-маркет", -123.45).reversed()
        val res = parse(listOf(listOf("Виписка з 01.11.2026"), emptyList(), h, r))
        assertEquals(1, res.ops.size); assertEquals(-12345L, res.ops.single().kop); assertEquals("2026-11-01", res.ops.single().date)
    }

    @Test fun signsAndCurrency() {
        val res = parse(listOf(header, row("02.11.2026 09:00", "Test Shop", -410.0, tsum = -10.0, tcur = "USD"), row("03.11.2026 12:00", "Зарахування", 5000.0)))
        val usd = res.ops.first { it.description == "Test Shop" }
        assertEquals(-41000L, usd.kop); assertEquals(-1000L, usd.origAmount); assertEquals(840, usd.origCurrency); assertEquals(Bank.PRIVAT, usd.source)
        assertEquals(500000L, res.ops.first { it.description == "Зарахування" }.kop)
    }

    @Test fun idsStableAcrossReimport() {
        val a = parse(listOf(header, row("01.11.2026 10:00", "Кава", -50.0), row("02.11.2026 10:00", "Хліб", -30.0)))
        val b = parse(listOf(header, row("02.11.2026 10:00", "Хліб", -30.0), row("01.11.2026 10:00", "Кава", -50.0), row("03.11.2026 10:00", "Сир", -90.0)))
        assertEquals(a.ops.map { it.id }.toSet(), b.ops.map { it.id }.toSet() - b.ops.first { it.description == "Сир" }.id)
    }

    @Test fun twoIdenticalRowsKept() {
        val r = parse(listOf(header, row("01.11.2026 10:00", "Кава", -50.0), row("01.11.2026 10:00", "Кава", -50.0)))
        assertEquals(2, r.ops.size); assertNotEquals(r.ops[0].id, r.ops[1].id)
    }

    @Test fun cardMaskToAccount() {
        val r = parse(listOf(header, row("01.11.2026 10:00", "А", -1.0, card = "5168 **** **** 1111"), row("01.11.2026 11:00", "Б", -1.0, card = "4149 **** **** 2222")))
        assertEquals(2, r.accounts.size); assertTrue(r.accounts.all { it.bank == Bank.PRIVAT })
        assertEquals(r.accounts.map { it.id }.toSet(), r.ops.map { it.accountId }.toSet())
    }

    @Test fun badRowsReported() {
        val r = parse(listOf(header, row("не дата", "А", -1.0), row("01.11.2026 10:00", "Б", -1.0)))
        assertEquals(1, r.ops.size); assertEquals(1, r.errors)
    }

    @Test fun noHeaderNoOps() = assertEquals(0, parse(listOf(listOf("щось"), listOf("інше"))).ops.size)

    @Test fun usdCardNotCountedAsHryvnias() {
        val r = parse(listOf(header, row("01.11.2026 10:00", "Shop", -50.0, card = "4149 **** **** 7777", cur = "USD", tsum = -2050.0, tcur = "UAH"),
            row("02.11.2026 10:00", "Abroad", -20.0, card = "4149 **** **** 7777", cur = "USD", tsum = -18.0, tcur = "EUR")))
        val shop = r.ops.first { it.description == "Shop" }; val abroad = r.ops.first { it.description == "Abroad" }
        assertEquals(-205000L, shop.kop)
        assertEquals(0L, abroad.kop); assertEquals(-2000L, abroad.origAmount); assertEquals(840, abroad.origCurrency)
        assertEquals(840, r.accounts.single().currency)
    }

    @Test fun doctypeRejected() {
        val evil = xlsx(listOf(listOf<Any>("a"))).let { bytes ->
            val out = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(out).use { z ->
                z.putNextEntry(java.util.zip.ZipEntry("xl/worksheets/sheet1.xml"))
                z.write("<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><worksheet><sheetData><row><c t=\"inlineStr\"><is><t>&e;</t></is></c></row></sheetData></worksheet>".toByteArray())
                z.closeEntry()
            }
            out.toByteArray()
        }
        assertTrue(Xlsx.rows(evil).isEmpty())
    }

    @Test fun bankCategoryKept() = assertEquals("Тест-категорія", parse(listOf(header, row("01.11.2026 10:00", "А", -1.0))).ops.single().bankCategory)
}
