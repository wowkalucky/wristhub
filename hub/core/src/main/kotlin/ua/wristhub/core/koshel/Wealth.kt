package ua.wristhub.core.koshel

import java.time.LocalDate
import ua.wristhub.core.builds.Builds
import ua.wristhub.core.kolesa.Kolesa
import ua.wristhub.core.oseli.Oseli

/**
 * One line of «Статки». [kop] — its value in ₴ (null: not valued — no estimate or no rate); [native] — as typed
 * («$ 12 000»); [counted] — goes into the totals (valued, not set aside); [liquid] — money vs an object.
 */
data class WealthLine(val ref: String, val name: String, val app: String, val kop: Long?, val native: String, val on: String?,
                      val stale: Boolean, val counted: Boolean, val liquid: Boolean, val note: String = "",
                      /** In the reserves (not set aside); a debt always is. */ val reserve: Boolean = true)

/** «Статки»: liquid money and objects at market value; [doubles] — object names met in two apps (maybe counted twice). */
data class Wealth(val liquid: List<WealthLine>, val illiquid: List<WealthLine>) {
    val liquidKop: Long get() = liquid.filter { it.counted }.sumOf { it.kop ?: 0 }
    /** What the reserves are: liquid lines not set aside, and every debt (a debt is never set aside). */
    val reserveKop: Long get() = liquid.filter { it.counted && (it.reserve || (it.kop ?: 0) < 0) }.sumOf { it.kop ?: 0 }
    val illiquidKop: Long get() = illiquid.filter { it.counted }.sumOf { it.kop ?: 0 }
    val totalKop: Long get() = liquidKop + illiquidKop
    val doubles: Set<String> get() = illiquid.groupBy { it.name.trim().lowercase() }.filterValues { l -> l.map { it.app }.distinct().size > 1 }.keys
}

object KWealth {
    const val HAND_STALE_DAYS = 90L
    const val ESTIMATE_STALE_DAYS = 182L

    private fun older(date: String?, today: String, days: Long) = date != null && date < LocalDate.parse(today).minusDays(days).toString()
    private fun money(minor: Long, cur: String) = if (cur == "USD") "$ " + "%,d".format(minor / 100).replace(',', ' ') else "%,d".format(minor / 100).replace(',', ' ') + " ₴"

    /** [usdKop]: US cents → ₴ at today's НБУ (null — no rate). */
    fun compute(k: Koshel, kolesa: Kolesa?, builds: Builds?, oseli: Oseli?, today: String, usdKop: (Long) -> Long?): Wealth {
        val liquid = ArrayList<WealthLine>()
        k.accounts.filter { it.bank == Bank.MONO && it.own && it.balance != null }.forEach { a ->
            val own = a.balance!! - (a.creditLimit ?: 0)
            val kop = when (a.currency) { 980 -> own; 840 -> usdKop(own); else -> null }
            liquid += WealthLine("mono:${a.id}", a.name, "mono", kop, if (a.currency == 840) money(own, "USD") else if (a.currency == 980) money(own, "UAH") else "${own / 100} (${a.currency})",
                a.balanceAt?.let { java.time.Instant.ofEpochSecond(it).atZone(ua.wristhub.core.svitlo.OutageCalendar.KYIV).toLocalDate().toString() },
                false, kop != null, true, if (kop == null) "без курсу" else if (own < 0) "борг" else "", a.reserve)
        }
        k.jars.forEach { j ->
            val kop = when (j.currency) { 980 -> j.balance; 840 -> usdKop(j.balance); else -> null }
            liquid += WealthLine("jar:${j.id}", j.title, "jar", kop, money(j.balance, if (j.currency == 840) "USD" else "UAH"),
                j.at?.let { java.time.Instant.ofEpochSecond(it).atZone(ua.wristhub.core.svitlo.OutageCalendar.KYIV).toLocalDate().toString() }, false, kop != null, true,
                if (kop == null) "без курсу" else "", j.reserve)
        }
        k.assets.filter { !it.hidden }.forEach { s ->
            val v = s.latest
            val kop = v?.let { if (s.currency == "USD") usdKop(it.amount) else it.amount }
            liquid += WealthLine("asset:${s.id}", s.name, "hand", kop, v?.let { money(it.amount, s.currency) } ?: "—", v?.date,
                older(v?.date, today, HAND_STALE_DAYS), kop != null, true, if (v == null) "без значення" else if (kop == null) "без курсу" else "", s.reserve)
        }
        val illiquid = ArrayList<WealthLine>()
        fun obj(ref: String, name: String, app: String, estKop: Long?, estUsd: Long?, on: String?) {
            val kop = estKop ?: estUsd?.let(usdKop)
            illiquid += WealthLine(ref, name, app, kop, estKop?.let { money(it, "UAH") } ?: estUsd?.let { money(it, "USD") } ?: "—", on,
                older(on, today, ESTIMATE_STALE_DAYS), kop != null, false, if (estKop == null && estUsd == null) "без оцінки" else if (kop == null) "без курсу" else "")
        }
        kolesa?.vehicles?.filter { !it.sold && !it.hidden }?.forEach { obj("kolesa-veh:${it.id}", it.name, "kolesa", it.estKop, it.estUsdCents, it.estOn) }
        oseli?.homes?.filter { !it.hidden && it.kind != ua.wristhub.core.oseli.Kind.RENTED }?.forEach { obj("oseli-home:${it.id}", it.name, "oseli", it.estKop, it.estUsdCents, it.estOn) }
        builds?.objects?.filter { !it.hidden }?.forEach { obj("remonty-obj:${it.id}", it.name, "remonty", it.estKop, it.estUsdCents, it.estOn) }
        return Wealth(liquid, illiquid)
    }

    /** This month's snapshot replaced (or added); earlier months never change. */
    fun snapshot(k: Koshel, w: Wealth, today: String): Koshel {
        val m = today.substring(0, 7)
        val snap = WealthSnap(m, w.liquidKop, w.illiquidKop)
        return k.copy(wealth = (k.wealth.filter { it.month != m } + snap).sortedBy { it.month })
    }

    /** This month's total minus the previous snapshot's; null in the first month. */
    fun change(k: Koshel, today: String): Long? {
        val m = today.substring(0, 7)
        val cur = k.wealth.firstOrNull { it.month == m } ?: return null
        val prev = k.wealth.filter { it.month < m }.maxByOrNull { it.month } ?: return null
        return cur.liquidKop + cur.illiquidKop - prev.liquidKop - prev.illiquidKop
    }
}
