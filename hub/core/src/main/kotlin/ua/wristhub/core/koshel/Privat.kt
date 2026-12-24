package ua.wristhub.core.koshel

import ua.wristhub.core.svitlo.OutageCalendar
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.roundToLong

/**
 * A PrivatBank statement exported from Приват24: finds the header row by its words (any column order, title lines
 * above are skipped), one operation per row. An operation's id is a hash of card, time, sum and description plus its
 * number among identical rows — the same file imported again gives the same ids, two identical coffees stay two.
 */
object PrivatParse {
    data class Result(val ops: List<BankOp>, val accounts: List<Account>, val errors: Int)

    private class Cols(val date: Int, val card: Int, val desc: Int, val sum: Int, val cur: Int, val tsum: Int, val tcur: Int, val time: Int, val cat: Int)

    private fun header(row: List<String>): Cols? {
        val h = row.map { it.lowercase().trim() }
        fun find(vararg must: String, not: List<String> = emptyList()) = h.indexOfFirst { c -> must.all { it in c } && not.none { it in c } }
        val date = find("дата"); val sum = find("сума", "картк")
        val sumAny = if (sum >= 0) sum else find("сума", not = listOf("транзак"))
        if (date < 0 || sumAny < 0) return null
        return Cols(date, find("картк", not = listOf("сума", "валют")), find("опис").takeIf { it >= 0 } ?: find("признач"),
            sumAny, find("валют", "картк", not = listOf("сума")), find("сума", "транзак"), find("валют", "транзак", not = listOf("сума")), find("час", not = listOf("дата")),
            find("категор"))
    }

    private fun money(s: String): Long? = s.replace("\u00a0", "").replace(" ", "").replace("−", "-").replace(',', '.').toDoubleOrNull()?.let { (it * 100).roundToLong() }

    private val CUR = mapOf("UAH" to 980, "ГРН" to 980, "USD" to 840, "EUR" to 978, "PLN" to 985, "GBP" to 826)

    private fun dateTime(d: String, t: String?): LocalDateTime? {
        d.toDoubleOrNull()?.let { serial ->
            val day = LocalDate.parse(Xlsx.excelDate(serial))
            val secs = ((serial - Math.floor(serial)) * 86400).roundToLong()
            return day.atStartOfDay().plusSeconds(secs)
        }
        val m = Regex("(\\d{2})\\.(\\d{2})\\.(\\d{4})(?:\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?)?").find(d.trim()) ?: return null
        val (dd, mm, yy, hh, mi, ss) = m.destructured
        val time = when {
            hh.isNotEmpty() -> LocalTime.of(hh.toInt(), mi.toInt(), ss.ifEmpty { "0" }.toInt())
            t != null && Regex("\\d{1,2}:\\d{2}").containsMatchIn(t) -> LocalTime.parse(t.trim().let { if (it.length == 4) "0$it" else it }.take(8).let { if (it.length == 5) "$it:00" else it })
            else -> LocalTime.MIDNIGHT
        }
        return try { LocalDateTime.of(yy.toInt(), mm.toInt(), dd.toInt(), time.hour, time.minute, time.second) } catch (e: Exception) { null }
    }

    private fun sha(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

    fun ops(rows: List<List<String>>): Result {
        val hi = rows.indexOfFirst { header(it) != null }
        if (hi < 0) return Result(emptyList(), emptyList(), 0)
        val c = header(rows[hi])!!
        val seen = mutableMapOf<String, Int>()
        val accounts = linkedMapOf<String, Account>()
        val ops = mutableListOf<BankOp>(); var errors = 0
        for (r in rows.drop(hi + 1)) {
            if (r.all { it.isBlank() }) continue
            fun cell(i: Int) = if (i >= 0) r.getOrNull(i)?.trim() ?: "" else ""
            val dt = dateTime(cell(c.date), cell(c.time).takeIf { c.time >= 0 })
            val kop = money(cell(c.sum))
            if (dt == null || kop == null) { errors++; continue }
            val card = cell(c.card).ifEmpty { "Приват" }
            val digits = card.filter { it.isDigit() }.takeLast(4)
            val accId = "privat:" + digits.ifEmpty { sha(card).take(6) }
            accounts.getOrPut(accId) { Account(accId, Bank.PRIVAT, "Приват" + (if (digits.isNotEmpty()) " ••$digits" else ""), CUR[cell(c.cur).uppercase()] ?: 980, true, card, sync = false) }
            val desc = cell(c.desc)
            val key = "$card|$dt|$kop|$desc"
            val n = seen.merge(key, 1, Int::plus)!!
            val ccur = CUR[cell(c.cur).uppercase()] ?: 980
            val tcur = CUR[cell(c.tcur).uppercase()]
            val tsum = money(cell(c.tsum))
            // A card in dollars or euros: hryvnias only when the purchase itself was in hryvnias; else 0 with the original kept.
            val uah = if (ccur == 980) kop else if (tcur == 980 && tsum != null) tsum else 0L
            val orig = when { ccur != 980 && tcur != 980 -> kop to ccur; tcur != null && tcur != 980 && tsum != null -> tsum to tcur; else -> null }
            ops += BankOp("p:" + sha(key) + "#$n", accId, dt.atZone(OutageCalendar.KYIV).toEpochSecond(), dt.toLocalDate().toString(), uah,
                980, orig?.first, orig?.second, desc, null, null, null, false, Bank.PRIVAT, cell(c.cat).ifEmpty { null })
        }
        return Result(ops, accounts.values.toList(), errors)
    }
}
