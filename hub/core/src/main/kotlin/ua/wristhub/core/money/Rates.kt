package ua.wristhub.core.money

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

/** НБУ official ₴ per $ (or per [code]) for a date. */
object NbuRate {
    const val HOST = "bank.gov.ua"
    fun url(d: LocalDate, code: String = "USD") = "https://$HOST/NBUStatService/v1/statdirectory/exchange?valcode=$code&date=%04d%02d%02d&json".format(d.year, d.monthValue, d.dayOfMonth)
    fun parse(body: String): Double? = try {
        json.parseToJsonElement(body).jsonArray.firstOrNull()?.jsonObject?.get("rate")?.let { (it as JsonPrimitive).doubleOrNull }
    } catch (e: Exception) { null }
}

/** Ivano-Frankivsk cash market («Середній готівковий курс»), the sell price — what buying dollars costs. Read from the page's JSON-LD. */
object MinfinIfRate {
    const val HOST = "minfin.com.ua"
    const val URL = "https://$HOST/ua/currency/ivano-frankovsk/usd/"
    private val slug = mapOf(RateSource.IF to "ivano-frankovsk", RateSource.POLTAVA to "poltava", RateSource.KHARKIV to "kharkov")

    /** The city's cash-rate page; null for a city typed in by hand (Коломия — not on Minfin). */
    fun urlOf(s: RateSource): String? = slug[s]?.let { "https://$HOST/ua/currency/$it/usd/" }
    private val script = Regex("<script[^>]*application/ld\\+json[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL)

    /** A city's quote: buy and sell (cash, else the banks' average — [banks]) and the middle the apps count with. */
    data class Quote(val buy: Double, val sell: Double, val banks: Boolean) {
        val mid: Double get() = Math.round((buy + sell) / 2 * 100_000) / 100_000.0
        fun dayRate(date: String, s: RateSource) = DayRate(date, s, mid, buy = buy, sell = sell, banks = banks)
    }

    /** Cash buy and sell; when the city has no cash quote today («-»), the banks' average buy and sell there. */
    fun quote(html: String): Quote? {
        fun pair(name: String) = find(html, name, "Курс купівлі")?.let { b -> find(html, name, "Курс продажу")?.let { s -> b to s } }
        pair("Середній готівковий курс")?.let { (b, s) -> return Quote(b, s, false) }
        return pair("Середній курс валюти в банках")?.let { (b, s) -> Quote(b, s, true) }
    }

    private fun find(html: String, name: String, side: String): Double? =
        script.findAll(html).firstNotNullOfOrNull { m -> try { find(json.parseToJsonElement(m.groupValues[1]), name, side) } catch (e: Exception) { null } }

    /** The cash sell rate; when the city has none today («-»), the banks' average sell rate there. */
    fun parse(html: String): Double? = listOf("Середній готівковий курс", "Середній курс валюти в банках").firstNotNullOfOrNull { name ->
        script.findAll(html).firstNotNullOfOrNull { m -> try { find(json.parseToJsonElement(m.groupValues[1]), name, "Курс продажу") } catch (e: Exception) { null } }
    }

    private fun find(e: JsonElement, name: String, side: String): Double? = when (e) {
        is JsonObject -> {
            val hit = e["name"]?.str() == name && e["description"]?.str() == side
            if (hit) (e["currentExchangeRate"] as? JsonObject)?.get("price")?.let { p -> (p as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() } }
            else e.values.firstNotNullOfOrNull { find(it, name, side) }
        }
        is JsonArray -> e.firstNotNullOfOrNull { find(it, name, side) }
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
     * USD of a record: its own rate when both amounts were entered, else the main source's rate of that day.
     * When the main source has no rate that day, НБУ is taken if its rate is from a closer day (old expenses entered after
     * the fact get НБУ fetched back, a business rate never) — marked «≈ НБУ за DD.MM».
     */
    fun usd(date: String, kop: Long, usdCents: Long?, main: RateSource): Usd? {
        usdCents?.let { return Usd(it, null) }
        val m = latest(date, main)
        val n = if (main == RateSource.NBU || m?.date == date) null else latest(date, RateSource.NBU)
        if (n != null && (m == null || n.date > m.date)) return Usd(cents(kop, n.rate), "≈ НБУ за ${n.date.substring(8, 10)}.${n.date.substring(5, 7)}")
        val (rate, approx) = on(date, main) ?: return null
        return Usd(cents(kop, rate), approx)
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

/** Rates over the phone's relay; [app] is the relay's module key («remonty», «kolesa»). */
class RatesFetch(private val relay: HttpRelay, private val app: String) {
    private val hosts = setOf(NbuRate.HOST, MinfinIfRate.HOST)
    private fun get(url: String): String? = relay.execute(app, hosts, HttpReq("GET", url)).takeIf { it.code == 200 && !it.fromCache }?.body

    fun nbu(d: LocalDate): DayRate? = get(NbuRate.url(d))?.let(NbuRate::parse)?.let { DayRate(d.toString(), RateSource.NBU, it) }
    fun nbuEur(d: LocalDate): DayRate? = get(NbuRate.url(d, "EUR"))?.let(NbuRate::parse)?.let { DayRate(d.toString(), RateSource.NBU_EUR, it) }
    fun ivanoFrankivsk(today: LocalDate): DayRate? = city(RateSource.IF, today)
    /** A city's day rate: the middle of buy and sell, both kept. */
    fun city(s: RateSource, today: LocalDate): DayRate? = MinfinIfRate.urlOf(s)?.let(::get)?.let(MinfinIfRate::quote)?.dayRate(today.toString(), s)

}
