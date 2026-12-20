package ua.wristhub.core.remonty

import java.time.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.math.roundToLong
import ua.wristhub.core.HttpRelay
import ua.wristhub.core.HttpReq

private val json = Json { ignoreUnknownKeys = true }

/** НБУ official ₴ per $ for a date. */
object NbuRate {
    const val HOST = "bank.gov.ua"
    fun url(d: LocalDate) = "https://$HOST/NBUStatService/v1/statdirectory/exchange?valcode=USD&date=%04d%02d%02d&json".format(d.year, d.monthValue, d.dayOfMonth)
    fun parse(body: String): Double? = try {
        json.parseToJsonElement(body).jsonArray.firstOrNull()?.jsonObject?.get("rate")?.let { (it as JsonPrimitive).doubleOrNull }
    } catch (e: Exception) { null }
}

/** Ivano-Frankivsk cash market («Середній готівковий курс»), the sell price — what buying dollars costs. Read from the page's JSON-LD. */
object MinfinIfRate {
    const val HOST = "minfin.com.ua"
    const val URL = "https://$HOST/ua/currency/ivano-frankovsk/usd/"
    private val script = Regex("<script[^>]*application/ld\\+json[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL)

    fun parse(html: String): Double? = script.findAll(html).firstNotNullOfOrNull { m ->
        try { find(json.parseToJsonElement(m.groupValues[1])) } catch (e: Exception) { null }
    }

    private fun find(e: JsonElement): Double? = when (e) {
        is JsonObject -> {
            val hit = e["name"]?.str() == "Середній готівковий курс" && e["description"]?.str() == "Курс продажу"
            if (hit) (e["currentExchangeRate"] as? JsonObject)?.get("price")?.let { p -> (p as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() } }
            else e.values.firstNotNullOfOrNull { find(it) }
        }
        is JsonArray -> e.firstNotNullOfOrNull { find(it) }
        else -> null
    }

    private fun JsonElement.str() = (this as? JsonPrimitive)?.contentOrNull
}

data class Usd(val cents: Long, val approxFrom: String?)

/** Every day's rates, kept for good. */
class RateBook(private val rates: List<DayRate>) {
    /** The rate of [source] on [date], else the nearest earlier day's with «≈ курс за DD.MM». */
    fun on(date: String, source: RateSource): Pair<Double, String?>? {
        rates.firstOrNull { it.date == date && it.source == source }?.let { return it.rate to null }
        val prev = rates.filter { it.source == source && it.date < date }.maxByOrNull { it.date } ?: return null
        return prev.rate to "≈ курс за ${prev.date.substring(8, 10)}.${prev.date.substring(5, 7)}"
    }

    /**
     * USD of an expense: its own rate when both amounts were entered, else the main source's rate of that day.
     * When the main source has no rate that day, НБУ is taken if its rate is from a closer day (old expenses entered after
     * the fact get НБУ fetched back, a business rate never) — marked «≈ НБУ за DD.MM».
     */
    fun usd(e: Expense, main: RateSource): Usd? {
        e.usdCents?.let { return Usd(it, null) }
        val m = latest(e.date, main)
        val n = if (main == RateSource.NBU || m?.date == e.date) null else latest(e.date, RateSource.NBU)
        if (n != null && (m == null || n.date > m.date)) return Usd(cents(e.kop, n.rate), "≈ НБУ за ${n.date.substring(8, 10)}.${n.date.substring(5, 7)}")
        val (rate, approx) = on(e.date, main) ?: return null
        return Usd(cents(e.kop, rate), approx)
    }

    private fun latest(date: String, source: RateSource) = rates.filter { it.source == source && it.date <= date }.maxByOrNull { it.date }

    fun today(main: RateSource, today: String): Double? = on(today, main)?.first

    /** Today's rate with «≈ курс за DD.MM» when it is an earlier day's. */
    fun todayWithNote(main: RateSource, today: String): Pair<Double, String?>? = on(today, main)

    companion object {
        fun cents(kop: Long, rate: Double): Long = (kop / rate).roundToLong()
        fun kop(cents: Long, rate: Double): Long = (cents * rate).roundToLong()
    }
}

/** Adds or replaces a day's rate; a manual one is never replaced by an automatic one. */
fun upsert(rates: List<DayRate>, r: DayRate): List<DayRate> {
    val same = rates.firstOrNull { it.date == r.date && it.source == r.source }
    if (same != null && same.manual && !r.manual) return rates
    return (rates.filterNot { it.date == r.date && it.source == r.source } + r).sortedWith(compareBy({ it.date }, { it.source }))
}

object RatesNeeded {
    /** Expense and payment dates (₴ only) with no НБУ rate of their own — to fetch back. */
    fun nbuDates(r: Remonty): List<String> {
        val have = r.rates.filter { it.source == RateSource.NBU }.map { it.date }.toSet()
        return r.expenses.filter { it.usdCents == null && it.date !in have }.map { it.date }.distinct().sorted()
    }
}

class RatesFetch(private val relay: HttpRelay) {
    private val hosts = setOf(NbuRate.HOST, MinfinIfRate.HOST)
    private fun get(url: String): String? = relay.execute(APP, hosts, HttpReq("GET", url)).takeIf { it.code == 200 && !it.fromCache }?.body

    fun nbu(d: LocalDate): DayRate? = get(NbuRate.url(d))?.let(NbuRate::parse)?.let { DayRate(d.toString(), RateSource.NBU, it) }
    fun ivanoFrankivsk(today: LocalDate): DayRate? = get(MinfinIfRate.URL)?.let(MinfinIfRate::parse)?.let { DayRate(today.toString(), RateSource.IF, it) }

    companion object { const val APP = "remonty" }
}
