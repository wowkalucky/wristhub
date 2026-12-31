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
                      /** In the reserves (not set aside); a debt always is. */ val reserve: Boolean = true,
                      /** Its value in dollars when it is held in dollars. */ val usdCents: Long? = null)

/** «Статки»: liquid money and objects at market value; [doubles] — object names met in two apps (maybe counted twice). */
data class Wealth(val liquid: List<WealthLine>, val illiquid: List<WealthLine>) {
    val liquidKop: Long get() = liquid.filter { it.counted }.sumOf { it.kop ?: 0 }
    /** What the reserves are: liquid lines not set aside, and every debt (a debt is never set aside). */
    val reserveKop: Long get() = liquid.filter { it.counted && (it.reserve || (it.kop ?: 0) < 0) && !it.ref.startsWith("kolesa-deal:") }.sumOf { it.kop ?: 0 }
    val illiquidKop: Long get() = illiquid.filter { it.counted }.sumOf { it.kop ?: 0 }
    val totalKop: Long get() = liquidKop + illiquidKop
    /** Dollars inside the totals. */
    val usdCents: Long get() = (liquid + illiquid).filter { it.counted }.sumOf { it.usdCents ?: 0 }
    val doubles: Set<String> get() = illiquid.groupBy { it.name.trim().lowercase() }.filterValues { l -> l.map { it.app }.distinct().size > 1 }.keys
}

object KWealth {
    /** 2 — debts of «Колеса» subtracted, switched-off sources left out (0.26). */
    const val BASIS = 3
    const val HAND_STALE_DAYS = 90L
    const val ESTIMATE_STALE_DAYS = 182L

    private fun older(date: String?, today: String, days: Long) = date != null && date < LocalDate.parse(today).minusDays(days).toString()
    private fun money(minor: Long, cur: String) = ua.wristhub.core.money.MoneyInput.uah(minor).let { if (cur == "USD") "$ $it" else if (cur == "EUR") "€ $it" else "$it ₴" }
    private fun cur(code: Int) = when (code) { 840 -> "USD"; 978 -> "EUR"; else -> "UAH" }

    /** [usdKop]: US cents → ₴ at today's НБУ (null — no rate); [eurKop]: euro cents → ₴ the same way. */
    /** [fromPocket]: cash records no withdrawal covered ([Life.fromPocket]) — they come out of the ₴ pocket. */
    fun compute(k: Koshel, kolesa: Kolesa?, builds: Builds?, oseli: Oseli?, today: String, usdKop: (Long) -> Long?,
                fromPocket: List<Entry> = emptyList(), eurKop: (Long) -> Long? = { null }): Wealth {
        val uahPocket = KPocket.uah(k)?.id
        val liquid = ArrayList<WealthLine>()
        k.accounts.filter { it.bank == Bank.MONO && it.own && it.balance != null }.forEach { a ->
            val own = a.balance!! - (a.creditLimit ?: 0)
            val kop = when (a.currency) { 980 -> own; 840 -> usdKop(own); 978 -> eurKop(own); else -> null }
            liquid += WealthLine("mono:${a.id}", a.name, "mono", kop, if (a.currency in setOf(840, 978, 980)) money(own, cur(a.currency)) else "${own / 100} (${a.currency})",
                a.balanceAt?.let { java.time.Instant.ofEpochSecond(it).atZone(ua.wristhub.core.svitlo.OutageCalendar.KYIV).toLocalDate().toString() },
                false, kop != null, true, if (kop == null) "без курсу" else if (own < 0) "борг" else "", a.reserve, own.takeIf { a.currency == 840 })
        }
        // A FOP account (from its business statements): its balance is the sum of its operations, in its own currency.
        k.accounts.filter { it.fop && it.own }.forEach { a ->
            // The statement's closing balance and what moved after its day; without one — not counted (a partial history).
            val mine = k.ops.filter { it.accountId == a.id && (a.balanceDate == null || it.date > a.balanceDate) }
            val moved = if (a.currency == 840) mine.sumOf { it.origAmount ?: 0 } else mine.sumOf { it.kop }
            val native = (a.balance ?: 0) + moved
            val kop = if (a.currency == 840) usdKop(native) else native
            val known = a.balance != null
            liquid += WealthLine("fop:${a.id}", a.name, "fop", kop, money(native, if (a.currency == 840) "USD" else "UAH"), a.balanceDate ?: mine.maxOfOrNull { it.date }, false,
                kop != null && known, true, if (!known) "залишку немає — імпортуй заключну виписку" else if (kop == null) "без курсу" else "за випискою", a.reserve, native.takeIf { a.currency == 840 })
        }
        k.jars.forEach { j ->
            val kop = when (j.currency) { 980 -> j.balance; 840 -> usdKop(j.balance); 978 -> eurKop(j.balance); else -> null }
            liquid += WealthLine("jar:${j.id}", j.title, "jar", kop, money(j.balance, cur(j.currency)),
                j.at?.let { java.time.Instant.ofEpochSecond(it).atZone(ua.wristhub.core.svitlo.OutageCalendar.KYIV).toLocalDate().toString() }, false, kop != null, true,
                if (kop == null) "без курсу" else "", j.reserve, j.balance.takeIf { j.currency == 840 })
        }
        k.assets.filter { !it.hidden }.forEach { s ->
            val v = if (s.kind == AssetKind.CASH) KPocket.value(k, s, if (s.id == uahPocket) fromPocket else emptyList()) else s.latest
            val kop = v?.let { if (s.currency == "USD") usdKop(it.amount) else it.amount }
            liquid += WealthLine("asset:${s.id}", s.name, "hand", kop, v?.let { money(it.amount, s.currency) } ?: "—", v?.date,
                older(v?.date, today, HAND_STALE_DAYS), kop != null, true, if (v == null) "без значення" else if (kop == null) "без курсу" else "", s.reserve,
                v?.amount?.takeIf { s.currency == "USD" })
        }
        // Credits and leasing of «Колеса» still owed: debts. «Будови» deals not yet paid: commitments, shown, not subtracted.
        kolesa?.let { k ->
            val hidden = k.vehicles.filter { it.hidden }.map { it.id }.toSet()
            val book = ua.wristhub.core.money.DealBook(k.rates, k.mainRate, today)
            k.deals.filter { it.vehicleId !in hidden }.forEach { d ->
                val left = book.remaining(ua.wristhub.core.money.Terms(d.totalKop, d.totalUsdCents, d.planned),
                    k.records.filter { it.dealId == d.id }.map { ua.wristhub.core.money.Paid(it.date, it.kop, it.usdCents) })
                if (left == 0L) return@forEach
                liquid += WealthLine("kolesa-deal:${d.id}", d.title, "kolesa", left?.let { -it }, left?.let { money(it, "UAH") } ?: "—", today, false,
                    left != null, true, if (left == null) "без курсу" else "борг", true)
            }
        }
        builds?.let { r ->
            val hidden = r.objects.filter { it.hidden }.map { it.id }.toSet()
            val stageObj = r.stages.associate { it.id to it.objId }
            r.deals.filter { (it.objId ?: it.stageId?.let(stageObj::get)) !in hidden }.forEach { d ->
                val left = ua.wristhub.core.builds.Money.dealRemaining(d, r, today)
                if (left == 0L) return@forEach
                liquid += WealthLine("builds-deal:${d.id}", d.title, "remonty", left?.let { -it }, left?.let { money(it, "UAH") } ?: "—", today, false,
                    false, true, "зобов'язання — не віднімається", false)
            }
        }
        val illiquid = ArrayList<WealthLine>()
        fun obj(ref: String, name: String, app: String, estKop: Long?, estUsd: Long?, on: String?) {
            val kop = estKop ?: estUsd?.let(usdKop)
            illiquid += WealthLine(ref, name, app, kop, estKop?.let { money(it, "UAH") } ?: estUsd?.let { money(it, "USD") } ?: "—", on,
                older(on, today, ESTIMATE_STALE_DAYS), kop != null, false, if (estKop == null && estUsd == null) "без оцінки" else if (kop == null) "без курсу" else "",
                usdCents = estUsd.takeIf { estKop == null })
        }
        kolesa?.vehicles?.filter { !it.sold && !it.hidden }?.forEach { obj("kolesa-veh:${it.id}", it.name, "kolesa", it.estKop, it.estUsdCents, it.estOn) }
        oseli?.homes?.filter { !it.hidden && it.kind != ua.wristhub.core.oseli.Kind.RENTED && (it.until == null || it.until >= today.take(7)) }?.forEach { obj("oseli-home:${it.id}", it.name, "oseli", it.estKop, it.estUsdCents, it.estOn) }
        builds?.objects?.filter { !it.hidden }?.forEach { obj("remonty-obj:${it.id}", it.name, "remonty", it.estKop, it.estUsdCents, it.estOn) }
        return Wealth(liquid, illiquid)
    }

    /** This month's snapshot replaced (or added); earlier months never change. */
    fun snapshot(k: Koshel, w: Wealth, today: String, rate: Double? = null): Koshel {
        val m = today.substring(0, 7)
        val snap = WealthSnap(m, w.liquidKop, w.illiquidKop, basis = BASIS, usdCents = w.usdCents, rate = rate)
        return k.copy(wealth = (k.wealth.filter { it.month != m } + snap).sortedBy { it.month })
    }

    /** This month's total minus the previous snapshot's; null in the first month. */
    fun change(k: Koshel, today: String): Long? {
        val m = today.substring(0, 7)
        val cur = k.wealth.firstOrNull { it.month == m } ?: return null
        val prev = k.wealth.filter { it.month < m }.maxByOrNull { it.month } ?: return null
        // Counted another way (debts now subtracted): not a change of wealth.
        if (prev.basis != cur.basis) return null
        return cur.liquidKop + cur.illiquidKop - prev.liquidKop - prev.illiquidKop
    }

    /** This month's change and the part of it that is only the dollar rate moving: (change, from the rate). */
    fun changeSplit(k: Koshel, today: String): Pair<Long, Long>? {
        val total = change(k, today) ?: return null
        val m = today.substring(0, 7)
        val cur = k.wealth.first { it.month == m }
        val prev = k.wealth.filter { it.month < m }.maxBy { it.month }
        val fx = if (cur.rate != null && prev.rate != null) Math.round(prev.usdCents * (cur.rate - prev.rate)) else 0L
        return total to fx
    }
}

/**
 * «Готівкова кишеня»: a hand CASH asset. Its value is the latest typed one plus withdrawals put into it after that day,
 * minus cash records it paid for after that day. A $ pocket takes the dollar amount of a dollar operation.
 */
object KPocket {
    /** The ₴ pocket that pays for cash records no withdrawal covered: the first visible ₴ CASH asset. */
    fun uah(k: Koshel): Asset? = k.assets.firstOrNull { !it.hidden && it.kind == AssetKind.CASH && it.currency == "UAH" }

    /** The pocket's value now (dated by its last movement); null — never typed and nothing moved. */
    fun value(k: Koshel, a: Asset, spent: List<Entry>): AssetValue? {
        val base = a.latest
        val after = base?.date ?: ""
        val marked = k.marks.filter { it.pocket == a.id }.map { it.opId }.toSet()
        val ins = k.ops.filter { it.id in marked && it.date > after && it.kop < 0 }.mapNotNull { op ->
            val amt = if (a.currency == "UAH") -op.kop else if (a.currency == "USD" && op.origCurrency == 840) op.origAmount?.let { Math.abs(it) } else null
            amt?.let { op.date to it }
        }
        val handIns = k.manual.filter { it.pocket == a.id && it.kop > 0 && it.date > after }.map { it.date to it.kop }
        val outs = spent.filter { it.date > after }.map { it.date to it.kop } + handIns
        if (base == null && ins.isEmpty() && outs.isEmpty()) return null
        val sum = (base?.amount ?: 0) + ins.sumOf { it.second } + outs.sumOf { it.second }
        val on = (listOfNotNull(base?.date) + ins.map { it.first } + outs.map { it.first }).max()
        return AssetValue(on, sum)
    }
}
