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
    /** The supplier table starts here (Naftogaz from 11.2020); before 08.2020 the city had one regulated price. */
    val FIRST: YearMonth = YearMonth.of(2020, 8)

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
        // Since 05.2021 a nested «місячний | річний» table; 08.2020–04.2021 one price cell (and an empty one) per row.
        val nested = Regex("<tr><td>([^<]+)</td><td[^>]*colspan=2><table[^>]*><tr><td[^>]*>([\\d,]*)<br></td><td[^>]*>([\\d,]*)<br>")
        val flat = Regex("<tr><td>([^<]+)</td><td align='center' class='norightborder'>([\\d,]*)(?:<br>)?</td><td[^>]*>([\\d,]*)(?:<br>)?</td></tr>")
        val offers = (nested.findAll(t1) + flat.findAll(t1)).map { GasOffer(clean(it.groupValues[1]), num(it.groupValues[2]), num(it.groupValues[3])) }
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

    /**
     * The price paid: the annual (fixed) one when there is one — since 05.2021 most households were on it, and since
     * winter 2021/22 it is the state-fixed price for all; before that only the monthly market price existed.
     */
    private fun gasPrice(o: GasOffer) = o.annual ?: o.monthly!!

    private fun uah(v: Double) = java.math.BigDecimal.valueOf(v).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',')

    private fun total(p: MeterPoint, g: GasMonth): Double? = offer(p, g)?.let { gasPrice(it) + g.delivery }

    private fun parts(o: GasOffer, g: GasMonth) = "газ ${uah(gasPrice(o))} + доставка ${uah(g.delivery)}"

    /** «річний тариф» when the fixed price is the one paid; plus «місячний тариф 11,94» when a different monthly price sat beside it. */
    private fun annualNote(o: GasOffer) = when {
        o.annual == null -> null
        o.monthly != null && o.monthly != o.annual -> "річний тариф · місячний ${uah(o.monthly)}"
        else -> "річний тариф"
    }

    private fun monthlyAside(o: GasOffer) = o.monthly?.takeIf { o.annual != null && it != o.annual }

    /** Over a period the monthly price may have moved: one value — «місячний тариф 11,94», several — «місячний тариф до 12,98». */
    private fun monthlyNote(values: List<Double>) = when (values.distinct().size) {
        0 -> null
        1 -> "місячний тариф ${uah(values[0])}"
        else -> "місячний тариф до ${uah(values.max())}"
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

    /** Monthly totals, oldest first — the chart. */
    fun totals(p: MeterPoint, months: List<GasMonth>): List<Double> =
        months.distinctBy { it.month }.sortedBy { it.month }.mapNotNull { total(p, it) }

    /**
     * Periods of unchanged price, newest first: consecutive months with the same gas price, delivery and annual offer
     * become one row «травень 2023 – грудень 2026». The change is against the period right before (no gap between them).
     */
    fun history(p: MeterPoint, months: List<GasMonth>): List<HistoryRow> {
        val rows = months.distinctBy { it.month }.filter { offer(p, it) != null }.sortedByDescending { it.month }
        fun key(g: GasMonth) = offer(p, g)!!.let { gasPrice(it) to g.delivery }
        val periods = mutableListOf<MutableList<GasMonth>>()
        rows.forEach { g ->
            val last = periods.lastOrNull()?.last()
            if (last != null && key(last) == key(g) && YearMonth.parse(last.month).minusMonths(1).toString() == g.month) periods.last().add(g)
            else periods.add(mutableListOf(g))
        }
        return periods.mapIndexed { i, per ->
            val newest = per.first(); val oldest = per.last()
            val o = offer(p, newest)!!
            val label = if (per.size == 1) name(YearMonth.parse(newest.month)) else "${name(YearMonth.parse(oldest.month))} – ${name(YearMonth.parse(newest.month))}"
            val before = periods.getOrNull(i + 1)?.first()?.takeIf { it.month == YearMonth.parse(oldest.month).minusMonths(1).toString() }
            val op = newest.operator.substringBefore(",").trim()
            HistoryRow(label, "${uah(total(p, newest)!!)} ₴", before?.let { TariffModel.pct(total(p, newest)!!, total(p, it)!!) }, total(p, newest)!!,
                parts(o, newest) + " ($op)" + (monthlyNote(per.mapNotNull { offer(p, it)?.let(::monthlyAside) })?.let { " · $it" } ?: ""))
        }
    }
}

/** One Minfin month page (current, next or an old one for the history). */
class GasFetch(private val relay: ua.wristhub.core.HttpRelay) {
    fun month(m: YearMonth): GasMonth? =
        relay.execute("tarify", setOf(MinfinGas.HOST), ua.wristhub.core.HttpReq("GET", MinfinGas.url(m)))
            .takeIf { it.error == null && it.code in 200..299 }?.body?.let { MinfinGas.parse(it, m) }
}
