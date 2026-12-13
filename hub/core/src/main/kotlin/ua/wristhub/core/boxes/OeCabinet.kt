package ua.wristhub.core.boxes

/**
 * Прикарпаттяобленерго consumer cabinet (my.oe.if.ua). No API: an ASP.NET login form (anti-forgery token,
 * Email, Password) and an HTML table «Період споживання … Споживання» with whole kWh per month.
 */
object OeCabinet {
    const val HOST = "my.oe.if.ua"

    fun calculationsUrl(consumer: String) = "https://$HOST/consumers/$consumer/calculations"
    fun loginUrl(consumer: String) = "https://$HOST/Account/Login?ReturnUrl=%2Fconsumers%2F$consumer%2Fcalculations"

    fun token(loginHtml: String): String? =
        Regex("""<form action="/Account/Login[^>]*>.*?name="__RequestVerificationToken" type="hidden" value="([^"]+)"""", RegexOption.DOT_MATCHES_ALL)
            .find(loginHtml)?.groupValues?.get(1)

    /** Anti-forgery token of the period filter on the calculations page (the page shows one year by default). */
    fun filterToken(html: String): String? =
        Regex("""id="filter-form"[^>]*>.*?name="__RequestVerificationToken" type="hidden" value="([^"]+)"""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1)

    /** Form body for all months from [from] to [to] ("YYYY-MM"); the cabinet keeps data since 2023-12. */
    fun periodBody(consumer: String, token: String, from: String, to: String) =
        "ConsumerId=$consumer&__RequestVerificationToken=" + java.net.URLEncoder.encode(token, "UTF-8") + "&PeriodFrom=$from&PeriodTo=$to"

    /** The cabinet locked the account after failed logins («тимчасово заблоковано»). */
    fun blocked(html: String) = html.contains("тимчасово заблоковано") || html.contains("Заблоковано</h1>")

    /** The page is the calculations table (we are logged in), not the login form. */
    fun loggedIn(html: String) = html.contains("Період споживання") && !html.contains("name=\"Password\"")

    /** "YYYY-MM" → kWh from the «Споживання» (last) column. */
    fun monthlyKwh(html: String): Map<String, Int> {
        if (!loggedIn(html)) return emptyMap()
        val out = linkedMapOf<String, Int>()
        Regex("<tr[^>]*>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL).findAll(html).forEach { row ->
            val cells = Regex("<td[^>]*>(.*?)</td>", RegexOption.DOT_MATCHES_ALL).findAll(row.groupValues[1])
                .map { it.groupValues[1].replace(Regex("<[^>]+>"), "").trim() }.toList()
            val period = cells.firstOrNull()?.let { Regex("^(\\d{2})\\.(\\d{4})$").find(it) } ?: return@forEach
            val kwh = cells.lastOrNull()?.replace(" ", "")?.toIntOrNull() ?: return@forEach
            out["${period.groupValues[2]}-${period.groupValues[1]}"] = kwh
        }
        return out
    }
}
