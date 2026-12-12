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
        val from = LocalDate.of(y1.toInt(), monthNumber(m1) ?: return null, d1.toInt())
        val to = LocalDate.of(y2.toInt(), monthNumber(m2) ?: return null, d2.toInt())
        val row = Regex("(\\d+,\\d+) \\| (\\d+,\\d+) \\| (\\d+,\\d+)").find(t, m.range.last) ?: return null
        val ex = number(row.groupValues[1]) ?: return null
        val vat = number(row.groupValues[3]) ?: return null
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
