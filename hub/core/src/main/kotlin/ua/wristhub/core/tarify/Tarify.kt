package ua.wristhub.core.tarify

import java.time.LocalDate
import java.time.YearMonth

/** Fixed household price for a period (КМУ № 483), in kopecks per kWh. */
data class HouseholdPrice(val fromDate: LocalDate, val toDate: LocalDate, val kopExVat: Int, val kopVat: Int)

/** A monthly non-household price page on pret.com.ua. */
data class MonthLink(val month: YearMonth, val id: String)

/** Universal-service price for small non-household consumers, kopecks per kWh without VAT (Прикарпаттяобленерго area). */
data class NonHouseholdPrice(val month: YearMonth, val class1KopExVat: Double, val class2KopExVat: Double)

object PretUrls {
    const val HOST = "pret.com.ua"
    const val HOME = "https://pret.com.ua/tariff?hard_tag_meta=for_home"
    const val NONHH_INDEX = "https://pret.com.ua/tariff?hard_tag_id=5b928d832c8b8311901c3947&type_id=5b9651742c8b8336e1492631"
    fun month(id: String) = "https://pret.com.ua/tariff?hard_tag_id=5b928d832c8b8311901c3947&tariff_id=$id"
}

/** pret.com.ua has no API: these read its public tariff pages. Every parser returns null/empty on unknown markup. */
object PretParse {
    private val nominative = listOf("січень", "лютий", "березень", "квітень", "травень", "червень", "липень", "серпень", "вересень", "жовтень", "листопад", "грудень")
    private val genitive = listOf("січня", "лютого", "березня", "квітня", "травня", "червня", "липня", "серпня", "вересня", "жовтня", "листопада", "грудня")

    fun monthNumber(word: String): Int? {
        val w = word.lowercase()
        val i = nominative.indexOf(w).takeIf { it >= 0 } ?: genitive.indexOf(w).takeIf { it >= 0 } ?: return null
        return i + 1
    }

    fun genitive(month: Int) = genitive[month - 1]
    fun nominative(month: Int) = nominative[month - 1]

    /** Page text: scripts/styles dropped, tags → " | ", entities decoded, whitespace collapsed. */
    fun text(html: String): String {
        var t = html.replace(Regex("<script.*?</script>|<style.*?</style>", RegexOption.DOT_MATCHES_ALL), " ")
        t = t.replace(Regex("<[^>]+>"), " | ")
        t = t.replace("&nbsp;", " ").replace("&quot;", "\"").replace("&middot;", "·").replace("&amp;", "&")
            .replace("&laquo;", "«").replace("&raquo;", "»").replace("&#8217;", "’").replace(' ', ' ')
        return t.replace(Regex("\\s+"), " ").replace(Regex("(\\|\\s*)+"), "| ")
    }

    private fun number(s: String) = s.replace(" ", "").replace(",", ".").toDoubleOrNull()

    fun household(html: String): HouseholdPrice? {
        val t = text(html)
        val m = Regex("становлять з (\\d{1,2}) (\\p{L}+) (\\d{4}) року по (\\d{1,2}) (\\p{L}+) (\\d{4}) року").find(t) ?: return null
        val (d1, m1, y1, d2, m2, y2) = m.destructured
        val (from, to) = try {
            LocalDate.of(y1.toInt(), monthNumber(m1) ?: return null, d1.toInt()) to LocalDate.of(y2.toInt(), monthNumber(m2) ?: return null, d2.toInt())
        } catch (e: java.time.DateTimeException) { return null }
        val row = Regex("(\\d+,\\d+) \\| (\\d+,\\d+) \\| (\\d+,\\d+)").find(t, m.range.last) ?: return null
        val ex = number(row.groupValues[1]) ?: return null
        val vat = number(row.groupValues[3]) ?: return null
        if (ex <= 0 || Math.abs(vat - ex * 1.2) > 0.02) return null // not the price row we expect: better nothing than a wrong price
        return HouseholdPrice(from, to, Math.round(ex * 100).toInt(), Math.round(vat * 100).toInt())
    }

    fun monthLinks(html: String): List<MonthLink> {
        val seen = LinkedHashMap<String, MonthLink>()
        Regex("tariff_id=([0-9a-f]{24})[^>]*>\\s*[^<]*?класом напруги на (\\p{L}+) (\\d{4})").findAll(html).forEach { m ->
            val n = monthNumber(m.groupValues[2]) ?: return@forEach
            seen.putIfAbsent(m.groupValues[1], MonthLink(YearMonth.of(m.groupValues[3].toInt(), n), m.groupValues[1]))
        }
        return seen.values.toList()
    }

    fun nonHousehold(html: String): NonHouseholdPrice? {
        val t = text(html)
        val title = Regex("Ціна на універсальні послуги для малих непобутових споживачів згідно з класом напруги на (\\p{L}+) (\\d{4})").find(t) ?: return null
        val month = YearMonth.of(title.groupValues[2].toInt(), monthNumber(title.groupValues[1]) ?: return null)
        val row = Regex("Прикарпаттяобленерго\" ?\\| І клас напруги ?\\| ([\\d ]+,\\d+) .*?ІІ клас напруги ?\\| ([\\d ]+,\\d+)").find(t, title.range.last) ?: return null
        return NonHouseholdPrice(month, number(row.groupValues[1]) ?: return null, number(row.groupValues[2]) ?: return null)
    }
}

enum class Category { HOUSEHOLD, NON_HOUSEHOLD, GAS }
enum class Zoning { SINGLE, TWO_ZONE }

/** A user's metering point. [name]/[icon] are the user's context («Дім», «Гараж»); the app itself speaks in categories. */
@kotlinx.serialization.Serializable
data class MeterPoint(
    val id: String,
    val name: String,
    val icon: String,
    val category: Category,
    val voltageClass: Int = 2,
    val zoning: Zoning = Zoning.SINGLE,
    val vat: Boolean = true,
    val supplier: String = GasModel.DEFAULT_SUPPLIER, // gas only
)

object MeterCodec {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    fun encode(list: List<MeterPoint>): String = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(MeterPoint.serializer()), list)
    fun decode(s: String?): List<MeterPoint> = try {
        if (s == null) emptyList() else json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(MeterPoint.serializer()), s)
    } catch (e: Exception) { emptyList() }
}

/** Last good fetch. [months] newest first. */
data class TariffData(val household: HouseholdPrice?, val months: List<NonHouseholdPrice>, val fetchedAt: Long) {
    companion object {
        /** A fetch may bring only part of the data: keep whatever the new one lacks from the last good one. */
        fun merge(old: TariffData?, new: TariffData?): TariffData {
            val months = ((new?.months ?: emptyList()) + (old?.months ?: emptyList()))
                .distinctBy { it.month }.sortedByDescending { it.month }.take(3)
            return TariffData(new?.household ?: old?.household, months, maxOf(old?.fetchedAt ?: 0L, new?.fetchedAt ?: 0L))
        }
    }
}

object TariffCodec {
    fun encode(d: TariffData): String = kotlinx.serialization.json.buildJsonObject {
        d.household?.let { h ->
            put("household", kotlinx.serialization.json.buildJsonObject {
                put("from", kotlinx.serialization.json.JsonPrimitive(h.fromDate.toString())); put("to", kotlinx.serialization.json.JsonPrimitive(h.toDate.toString()))
                put("ex", kotlinx.serialization.json.JsonPrimitive(h.kopExVat)); put("vat", kotlinx.serialization.json.JsonPrimitive(h.kopVat))
            })
        }
        put("months", kotlinx.serialization.json.buildJsonArray {
            d.months.forEach { m ->
                add(kotlinx.serialization.json.buildJsonObject {
                    put("month", kotlinx.serialization.json.JsonPrimitive(m.month.toString()))
                    put("c1", kotlinx.serialization.json.JsonPrimitive(m.class1KopExVat)); put("c2", kotlinx.serialization.json.JsonPrimitive(m.class2KopExVat))
                })
            }
        })
        put("fetchedAt", kotlinx.serialization.json.JsonPrimitive(d.fetchedAt))
    }.toString()

    fun decode(s: String?): TariffData? = try {
        val o = kotlinx.serialization.json.Json.parseToJsonElement(s ?: return null) as kotlinx.serialization.json.JsonObject
        fun str(x: kotlinx.serialization.json.JsonElement?) = (x as kotlinx.serialization.json.JsonPrimitive).content
        val h = (o["household"] as? kotlinx.serialization.json.JsonObject)?.let {
            HouseholdPrice(LocalDate.parse(str(it["from"])), LocalDate.parse(str(it["to"])), str(it["ex"]).toInt(), str(it["vat"]).toInt())
        }
        val months = (o["months"] as kotlinx.serialization.json.JsonArray).map {
            val m = it as kotlinx.serialization.json.JsonObject
            NonHouseholdPrice(YearMonth.parse(str(m["month"])), str(m["c1"]).toDouble(), str(m["c2"]).toDouble())
        }
        TariffData(h, months, str(o["fetchedAt"]).toLong())
    } catch (e: Exception) { null }
}

data class HistoryRow(val month: String, val price: String, val change: String?, val kopExVat: Double, val detail: String? = null)

data class PriceCard(
    val title: String,
    val subtitle: String,
    val main: String,
    val mainNote: String,
    val zones: String?,
    val zoneNow: String?,
    val next: String?,
    val validity: String,
    val stale: Boolean,
)

object TariffModel {
    private const val VAT = 1.2

    /** kopecks → «13,88 ₴» (half-up, Ukrainian decimal comma). */
    fun money(kopecks: Double, vat: Boolean): String {
        val uah = java.math.BigDecimal.valueOf(kopecks).multiply(java.math.BigDecimal(if (vat) "1.2" else "1"))
            .divide(java.math.BigDecimal(100)).setScale(2, java.math.RoundingMode.HALF_UP)
        return uah.toPlainString().replace('.', ',') + " ₴"
    }

    /** Two-zone household: night 23:00–07:00 (wall clock). */
    fun zoneNow(now: java.time.ZonedDateTime): Pair<Boolean, String> {
        val night = now.hour >= 23 || now.hour < 7
        return night to (if (night) "ніч до 07:00" else "день до 23:00")
    }

    private fun roman(c: Int) = if (c == 1) "І" else "ІІ"

    internal fun pct(cur: Double, prev: Double): String {
        val v = (cur - prev) / prev * 100
        val arrow = if (v > 0) "▲" else if (v < 0) "▼" else "="
        return "$arrow " + java.math.BigDecimal(Math.abs(v)).setScale(1, java.math.RoundingMode.HALF_UP).toPlainString().replace('.', ',') + " %"
    }

    /** Non-household price per month for [p]'s voltage class, newest first, with the change against the previous month. */
    fun history(p: MeterPoint, months: List<NonHouseholdPrice>): List<HistoryRow> {
        fun kop(x: NonHouseholdPrice) = if (p.voltageClass == 1) x.class1KopExVat else x.class2KopExVat
        val sorted = months.distinctBy { it.month }.sortedByDescending { it.month }
        return sorted.mapIndexed { i, m ->
            val prev = sorted.getOrNull(i + 1)?.takeIf { it.month == m.month.minusMonths(1) }
            HistoryRow("${PretParse.nominative(m.month.monthValue)} ${m.month.year}", money(kop(m), p.vat), prev?.let { pct(kop(m), kop(it)) }, kop(m))
        }
    }

    fun card(p: MeterPoint, d: TariffData?, now: java.time.ZonedDateTime): PriceCard {
        val title = "${p.icon} ${p.name}".trim()
        return if (p.category == Category.HOUSEHOLD) household(p, title, d?.household, now) else nonHousehold(p, title, d?.months ?: emptyList(), now)
    }

    private fun household(p: MeterPoint, title: String, h: HouseholdPrice?, now: java.time.ZonedDateTime): PriceCard {
        val two = p.zoning == Zoning.TWO_ZONE
        val subtitle = "побутовий · " + if (two) "двозонний" else "однозонний"
        if (h == null) return PriceCard(title, subtitle, "—", "немає даних", null, null, null, "", true)
        val base = (if (p.vat) h.kopVat else h.kopExVat).toDouble()
        fun m(k: Double) = money(k, vat = false)
        val zones = if (two) "ніч ${m(base * 0.5)} · день ${m(base)}" else null
        val zoneNow = if (two) zoneNow(now).let { (night, text) -> "зараз $text · ${m(if (night) base * 0.5 else base)}" } else null
        val stale = now.toLocalDate().isAfter(h.toDate) || now.toLocalDate().isBefore(h.fromDate)
        val note = if (p.vat) "без ПДВ ${m(h.kopExVat.toDouble())}" else "з ПДВ ${m(h.kopVat.toDouble())}"
        return PriceCard(title, subtitle, m(base), note, zones, zoneNow, null,
            "діє до %02d.%02d.%d".format(h.toDate.dayOfMonth, h.toDate.monthValue, h.toDate.year), stale)
    }

    private fun nonHousehold(p: MeterPoint, title: String, months: List<NonHouseholdPrice>, now: java.time.ZonedDateTime): PriceCard {
        val subtitle = "малий непобутовий · ${roman(p.voltageClass)} клас · без зонності"
        val ym = YearMonth.from(now)
        fun kop(x: NonHouseholdPrice) = if (p.voltageClass == 1) x.class1KopExVat else x.class2KopExVat
        val exact = months.firstOrNull { it.month == ym }
        val cur = exact ?: months.filter { !it.month.isAfter(ym) }.maxByOrNull { it.month }
            ?: return PriceCard(title, subtitle, "—", "немає даних", null, null, null, "", true)
        val monthName = "${PretParse.nominative(cur.month.monthValue)} ${cur.month.year}"
        val note = monthName + if (p.vat) " · без ПДВ ${money(kop(cur), false)}" else " · з ПДВ ${money(kop(cur), true)}"
        val nxt = months.firstOrNull { it.month == cur.month.plusMonths(1) }
        val next = nxt?.let { "з 1 ${PretParse.genitive(it.month.monthValue)} ${money(kop(it), p.vat)} ${pct(kop(it), kop(cur))}" }
        return PriceCard(title, subtitle, money(kop(cur), p.vat), note, null, null, next, "ціна на $monthName", exact == null)
    }
}

/** Older months for the history: the index of month pages, then single pages on demand (past months never change). */
class TariffHistoryFetch(private val relay: ua.wristhub.core.HttpRelay) {
    private fun get(url: String): String? =
        relay.execute("tarify", setOf(PretUrls.HOST), ua.wristhub.core.HttpReq("GET", url))
            .takeIf { it.error == null && it.code in 200..299 }?.body
    fun links(): List<MonthLink> = get(PretUrls.NONHH_INDEX)?.let { PretParse.monthLinks(it) } ?: emptyList()
    fun month(link: MonthLink): NonHouseholdPrice? = get(PretUrls.month(link.id))?.let { PretParse.nonHousehold(it) }?.takeIf { it.month == link.month }
}

/** Household page + the non-household index, then the two newest month pages (current and, once published, next). */
class TariffFetch(private val relay: ua.wristhub.core.HttpRelay) {
    fun fetch(): TariffData? {
        var at = 0L
        fun get(url: String): String? =
            relay.execute("tarify", setOf(PretUrls.HOST), ua.wristhub.core.HttpReq("GET", url))
                .takeIf { it.error == null && it.code in 200..299 }?.also { at = maxOf(at, it.fetchedAt) }?.body
        val household = get(PretUrls.HOME)?.let { PretParse.household(it) }
        val links = get(PretUrls.NONHH_INDEX)?.let { PretParse.monthLinks(it) } ?: emptyList()
        val months = links.take(2).mapNotNull { l -> get(PretUrls.month(l.id))?.let { PretParse.nonHousehold(it) } }
            .sortedByDescending { it.month }
        if (household == null && months.isEmpty()) return null
        return TariffData(household, months, at)
    }
}
