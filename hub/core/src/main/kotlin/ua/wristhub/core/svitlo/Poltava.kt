package ua.wristhub.core.svitlo

import ua.wristhub.core.HttpReq
import java.net.URLEncoder
import java.time.LocalDate

/**
 * Полтаваобленерго (beta). No official API: the site's own request returns an HTML table with
 * 12 sub-queues × 48 half-hour cells: gpv-s1 = power, gpv-s2 = outage, gpv-s3 = switching («може не бути»).
 */
object PoltavaSchedule {
    const val HOST = "www.poe.pl.ua"
    private const val URL = "https://$HOST/customs/newgpv-info.php"

    fun request(date: LocalDate): HttpReq {
        val d = "%02d-%02d-%04d".format(date.dayOfMonth, date.monthValue, date.year)
        return HttpReq("POST", URL, mapOf("Content-Type" to "application/x-www-form-urlencoded"),
            "seldate=" + URLEncoder.encode("{\"date_in\":\"$d\"}", "UTF-8"))
    }

    /** One day for [queue], or null when the table is missing (not published) or has no such queue. */
    fun parse(html: String, queue: String, date: String): Day? {
        val row = Regex("""<td class="gpv-q"[^>]*>\s*""" + Regex.escape(queue) + """\s*</td>(.*?)</tr>""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1) ?: return null
        val cells = Regex("""class="gpv-c (gpv-s\d)""").findAll(row).map { it.groupValues[1] }.toList()
        if (cells.size != 48) return null
        return Day(date, runs(cells, "gpv-s2"), runs(cells, "gpv-s3"))
    }

    private fun runs(cells: List<String>, state: String): List<Outage> {
        val out = mutableListOf<Outage>()
        var i = 0
        while (i < cells.size) {
            if (cells[i] != state) { i++; continue }
            var j = i
            while (j < cells.size && cells[j] == state) j++
            out += Outage(i * 30, j * 30)
            i = j
        }
        return out
    }
}
