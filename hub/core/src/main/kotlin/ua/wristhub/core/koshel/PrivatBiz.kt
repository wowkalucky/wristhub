package ua.wristhub.core.koshel

import ua.wristhub.core.svitlo.OutageCalendar
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong

/**
 * A PrivatBank business (FOP) account statement — «Заключна виписка» from Приват24 для бізнесу (binary .xls): the
 * account's IBAN from the title lines, one operation per row under the header. A dollar account gives each operation
 * its hryvnia equivalent (the bank's column) and its dollars. An operation's id is the bank's reference.
 */
object PrivatBizParse {
    private val IBAN = Regex("UA\\d{27}")
    private val DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val CUR = mapOf("UAH" to 980, "USD" to 840, "EUR" to 978)

    private fun text(v: Any?) = when (v) { null -> ""; is Double -> if (v == Math.floor(v)) v.toLong().toString() else v.toString(); else -> v.toString().trim() }
    private fun num(v: Any?): Double? = when (v) { is Double -> v; is String -> v.replace("\u00a0", "").replace(" ", "").replace(',', '.').toDoubleOrNull(); else -> null }

    fun ops(rows: List<List<Any?>>): PrivatParse.Result {
        val h = rows.indexOfFirst { r -> val t = r.map { text(it).lowercase() }; t.any { "дата операц" in it } && t.any { it == "сума" } && t.any { "признач" in it } }
        if (h < 0) return PrivatParse.Result(emptyList(), emptyList(), 0)
        val iban = rows.take(h).flatten().firstNotNullOfOrNull { IBAN.find(text(it))?.value } ?: return PrivatParse.Result(emptyList(), emptyList(), 0)
        val head = rows[h].map { text(it).lowercase() }
        fun col(vararg words: String) = head.indexOfFirst { c -> words.all { it in c } }
        val cDate = col("дата"); val cTime = col("час"); val cSum = head.indexOf("сума"); val cCur = head.indexOf("валюта")
        val cEq = col("еквівалент"); val cDesc = col("признач"); val cName = col("назва", "контраг"); val cAcc = col("рахунок", "контраг"); val cRef = col("референс")
        var errors = 0
        val ops = ArrayList<BankOp>()
        var currency = 980
        for (r in rows.drop(h + 1)) {
            fun at(i: Int) = if (i >= 0) r.getOrNull(i) else null
            val d = text(at(cDate)); if (d.isEmpty()) continue
            val day = runCatching { LocalDate.parse(d, DATE) }.getOrNull()
            val sum = num(at(cSum))
            if (day == null || sum == null) { errors++; continue }
            val cur = CUR[text(at(cCur)).uppercase()] ?: 980
            currency = cur
            val minor = (sum * 100).roundToLong()
            val kop = if (cur == 980) minor else num(at(cEq))?.let { (it * 100).roundToLong() } ?: 0L
            val t = runCatching { LocalTime.parse(text(at(cTime))) }.getOrDefault(LocalTime.NOON)
            val time = day.atTime(t).atZone(OutageCalendar.KYIV).toEpochSecond()
            val desc = text(at(cDesc))
            val ref = text(at(cRef)).ifEmpty { MessageDigest.getInstance("SHA-1").digest("$iban|$d|$t|$minor|$desc".toByteArray()).take(8).joinToString("") { "%02x".format(it) } }
            ops += BankOp("pb:$ref", "fop:$iban", time, day.toString(), kop, 980, if (cur == 980) null else minor, if (cur == 980) null else cur, desc,
                text(at(cName)).ifEmpty { null }, text(at(cAcc)).ifEmpty { null }, null, false, Bank.PRIVAT)
        }
        // The closing balance and the period's last day from the title lines: the account's balance on that day.
        val title = rows.take(h).flatten().map { text(it) }
        val closing = title.firstOrNull { it.startsWith("Вихідний залишок") }?.substringAfter(':')?.let { num(it.replace(Regex("[^0-9,.\\-]"), "")) }?.let { (it * 100).roundToLong() }
        val end = title.firstNotNullOfOrNull { Regex("по (\\d\\d\\.\\d\\d\\.\\d{4})").find(it)?.groupValues?.get(1) }?.let { runCatching { LocalDate.parse(it, DATE).toString() }.getOrNull() }
        val acc = Account("fop:$iban", Bank.PRIVAT, "ФОП ••${iban.takeLast(4)}" + if (currency == 840) " USD" else "", currency, own = true, sync = false, fop = true,
            balance = closing, balanceDate = end)
        return PrivatParse.Result(ops, if (ops.isEmpty()) emptyList() else listOf(acc), errors)
    }
}
