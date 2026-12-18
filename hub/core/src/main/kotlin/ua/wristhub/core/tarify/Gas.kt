package ua.wristhub.core.tarify

import java.time.YearMonth
import java.time.ZonedDateTime

/** One supplier's household gas price for a month, ₴/м³ with VAT. [supplier] without «ТОВ», «ГК» and quotes. */
@kotlinx.serialization.Serializable
data class GasOffer(val supplier: String, val monthly: Double?, val annual: Double?)

/** A Minfin month page for Ivano-Frankivsk: every supplier's offer and the distribution operator's delivery price. */
@kotlinx.serialization.Serializable
data class GasMonth(val month: String, val offers: List<GasOffer>, val operator: String, val delivery: Double)

object MinfinGas {
    const val HOST = "index.minfin.com.ua"
    /** The city's archive starts here; earlier months fall back to the current page. */
    val FIRST: YearMonth = YearMonth.of(2020, 1)

    fun url(m: YearMonth) = "https://$HOST/ua/tariff/gas/ivanofrankovsk/%d-%02d-01/".format(m.year, m.monthValue)

    private fun num(s: String) = s.trim().replace(",", ".").toDoubleOrNull()
    private fun clean(s: String) = s.replace("&quot;", "\"").replace("&nbsp;", " ").replace("\"", "").replace(Regex("^(ТОВ|ПАТ|АТ|ПрАТ)\\s+"), "")
        .replace(Regex("^ГК\\s+"), "").trim()

    /** Null unless the page really is [m] (Minfin answers months it lacks with the current page). */
    fun parse(html: String, m: YearMonth): GasMonth? {
        val head = Regex("<h1 class='headline'>.*?з\\s*(\\d{1,2})\\.(\\d{2})\\.(\\d{4})", RegexOption.DOT_MATCHES_ALL).find(html) ?: return null
        if (YearMonth.of(head.groupValues[3].toInt(), head.groupValues[2].toInt()) != m) return null
        val t1 = html.substringAfter("id='tariff-table1'", "").substringBefore("id='tariff-table2'")
        val t2 = html.substringAfter("id='tariff-table2'", "").substringBefore("</table>")
        val offers = Regex("<tr><td>([^<]+)</td><td[^>]*colspan=2><table[^>]*><tr><td[^>]*>([\\d,]*)<br></td><td[^>]*>([\\d,]*)<br>")
            .findAll(t1).map { GasOffer(clean(it.groupValues[1]), num(it.groupValues[2]), num(it.groupValues[3])) }
            .filter { !it.supplier.contains("останньої надії") && (it.monthly != null || it.annual != null) }.toList()
        val d = Regex("<tr><td>([^<]+)</td><td align='center'>([\\d,]+)</td></tr>").find(t2) ?: return null
        val delivery = num(d.groupValues[2]) ?: return null
        if (offers.isEmpty()) return null
        return GasMonth(m.toString(), offers, clean(d.groupValues[1]), delivery)
    }

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val ser = kotlinx.serialization.builtins.ListSerializer(GasMonth.serializer())
    fun encode(l: List<GasMonth>): String = json.encodeToString(ser, l)
    fun decode(s: String?): List<GasMonth> = s?.let { runCatching { json.decodeFromString(ser, it) }.getOrNull() } ?: emptyList()
}

object GasModel {
    const val DEFAULT_SUPPLIER = "Нафтогаз України"
    val SUPPLIERS = listOf(DEFAULT_SUPPLIER, "Прикарпатенерготрейд")

    fun offer(p: MeterPoint, g: GasMonth): GasOffer? = g.offers.firstOrNull { it.supplier.contains(p.supplier) }

    /** The price paid: the monthly tariff, else the annual one. */
    private fun gasPrice(o: GasOffer) = o.monthly ?: o.annual!!

    private fun uah(v: Double) = java.math.BigDecimal.valueOf(v).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',')

    private fun total(p: MeterPoint, g: GasMonth): Double? = offer(p, g)?.let { gasPrice(it) + g.delivery }

    private fun parts(o: GasOffer, g: GasMonth) = "газ ${uah(gasPrice(o))} + доставка ${uah(g.delivery)}"

    /** «річний тариф» when that is the price paid; «річний тариф 7,96» when a different annual offer sits beside the monthly one. */
    private fun annualNote(o: GasOffer) = when {
        o.monthly == null -> "річний тариф"
        o.annual != null && o.annual != o.monthly -> "річний тариф ${uah(o.annual)}"
        else -> null
    }

    private fun name(ym: YearMonth) = "${PretParse.nominative(ym.monthValue)} ${ym.year}"

    fun card(p: MeterPoint, months: List<GasMonth>, now: ZonedDateTime): PriceCard {
        val title = "${p.icon} ${p.name}".trim()
        val subtitle = "побутовий · ${p.supplier}"
        val ym = YearMonth.from(now)
        val known = months.filter { offer(p, it) != null }
        val exact = known.firstOrNull { it.month == ym.toString() }
        val cur = exact ?: known.filter { !YearMonth.parse(it.month).isAfter(ym) }.maxByOrNull { it.month }
            ?: return PriceCard(title, subtitle, "—", "немає даних", null, null, null, "", true)
        val o = offer(p, cur)!!
        val curYm = YearMonth.parse(cur.month)
        val next = known.firstOrNull { it.month == curYm.plusMonths(1).toString() }?.let { n ->
            "з 1 ${PretParse.genitive(curYm.plusMonths(1).monthValue)} ${uah(total(p, n)!!)} ₴ ${TariffModel.pct(total(p, n)!!, total(p, cur)!!)}"
        }
        return PriceCard(title, subtitle, "${uah(total(p, cur)!!)} ₴", parts(o, cur), annualNote(o), null, next,
            "діє з 01.%02d.%d".format(curYm.monthValue, curYm.year), exact == null)
    }

    /** Newest first; the change only against the month right before. */
    fun history(p: MeterPoint, months: List<GasMonth>): List<HistoryRow> {
        val rows = months.distinctBy { it.month }.filter { offer(p, it) != null }.sortedByDescending { it.month }
        return rows.mapIndexed { i, g ->
            val ym = YearMonth.parse(g.month)
            val o = offer(p, g)!!
            val prev = rows.getOrNull(i + 1)?.takeIf { it.month == ym.minusMonths(1).toString() }
            val op = g.operator.substringBefore(",").trim()
            HistoryRow(name(ym), "${uah(total(p, g)!!)} ₴", prev?.let { TariffModel.pct(total(p, g)!!, total(p, it)!!) }, total(p, g)!!,
                parts(o, g) + " ($op)" + (annualNote(o)?.takeIf { o.monthly != null }?.let { " · $it" } ?: ""))
        }
    }
}

/** One Minfin month page (current, next or an old one for the history). */
class GasFetch(private val relay: ua.wristhub.core.HttpRelay) {
    fun month(m: YearMonth): GasMonth? =
        relay.execute("tarify", setOf(MinfinGas.HOST), ua.wristhub.core.HttpReq("GET", MinfinGas.url(m)))
            .takeIf { it.error == null && it.code in 200..299 }?.body?.let { MinfinGas.parse(it, m) }
}
