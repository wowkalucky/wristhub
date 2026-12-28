package ua.wristhub.core.koshel

import java.time.YearMonth
import ua.wristhub.core.builds.Builds
import ua.wristhub.core.builds.Money
import ua.wristhub.core.kolesa.Dues
import ua.wristhub.core.kolesa.KForecast
import ua.wristhub.core.kolesa.Kolesa
import ua.wristhub.core.oseli.Basis
import ua.wristhub.core.oseli.Oseli
import ua.wristhub.core.oseli.Sign

/**
 * Something an app expects to be paid: [date] (null for a month's average), [kop] (null — the sum is unknown, not
 * counted), [average] — an estimate by the average, [capital] — a capital payment.
 */
data class ExpLine(val ref: String, val app: String, val date: String?, val month: String, val kop: Long?, val title: String,
                   val category: String, val average: Boolean, val capital: Boolean)

/** «Колеса», «Оселі», «Будови» expectations for «Кошелі» — read only, like their records. */
object KExpected {
    /** This month and the next two. */
    fun months(today: String, n: Int = 3): List<String> = YearMonth.parse(today.substring(0, 7)).let { m -> (0 until n).map { m.plusMonths(it.toLong()).toString() } }

    private fun endOf(months: List<String>) = YearMonth.parse(months.last()).atEndOfMonth().toString()

    fun kolesa(k: Kolesa, today: String, months: List<String>): List<ExpLine> {
        val vs = k.vehicles.filter { !it.sold && !it.hidden }; val ids = vs.map { it.id }.toSet(); val names = vs.associate { it.id to it.name }
        val end = endOf(months)
        val out = ArrayList<ExpLine>()
        k.ops.filter { it.on && it.vehicleId in ids }.forEach { op ->
            val kop = KForecast.opKop(k, op)
            Dues.next(k, op, today, end).filter { it.substring(0, 7) in months }.forEach { d ->
                out += ExpLine("kolesa-op:${op.id}:$d", "kolesa", d, d.substring(0, 7), kop, "Колеса · ${names[op.vehicleId]} · ${op.title}",
                    KSources.KOLESA[op.catId] ?: "transport.service", false, false)
            }
        }
        KForecast.payments(k, null, today).filter { (d, _, _) -> d.vehicleId in ids }.forEach { (d, p, v) ->
            val date = maxOf(p.date ?: return@forEach, today)
            if (date.substring(0, 7) !in months) return@forEach
            out += ExpLine("kolesa-pay:${d.id}:${p.date}", "kolesa", date, date.substring(0, 7), v, "Колеса · ${names[d.vehicleId]} · ${d.title}",
                KSources.KOLESA[d.catId] ?: "transport.credit", false, false)
        }
        // No rate today: dollar payments of a deal cannot be weighed — listed without a sum, not dropped.
        if (ua.wristhub.core.money.RateBook(k.rates).today(k.mainRate, today) == null) k.deals.filter { it.vehicleId in ids }.forEach { d ->
            d.planned.filter { it.kop == null && it.usdCents != null && it.date != null && it.date >= today && it.date.substring(0, 7) in months }.forEach { p ->
                out += ExpLine("kolesa-pay:${d.id}:${p.date}", "kolesa", p.date, p.date!!.substring(0, 7), null, "Колеса · ${names[d.vehicleId]} · ${d.title}",
                    KSources.KOLESA[d.catId] ?: "transport.credit", false, false)
            }
        }
        val now = today.substring(0, 7)
        vs.forEach { v ->
            val avg = KForecast.usageMonthly(k, v.id, today) ?: return@forEach
            val spentNow = k.records.filter { it.vehicleId == v.id && it.catId in setOf("fuel", "charge") && it.date.startsWith(now) }.sumOf { it.kop }
            months.forEach { m ->
                val kop = if (m == now) (avg - spentNow).coerceAtLeast(0) else avg
                if (kop > 0) out += ExpLine("kolesa-use:${v.id}:$m", "kolesa", YearMonth.parse(m).atEndOfMonth().toString(), m, kop, "Колеса · ${v.name} · пальне й зарядка", "transport.fuel", true, false)
            }
        }
        return out
    }

    /** [forecast] — `OForecast.next` of every home over [months] (prices come from «Тарифи» on the app's side). */
    fun oseli(o: Oseli, forecast: List<ua.wristhub.core.oseli.Expected>, months: List<String>): List<ExpLine> {
        val homes = o.homes.filter { !it.hidden }.associateBy { it.id }
        val types = o.types.filter { !it.hidden && it.sign == Sign.EXPENSE && it.homeId in homes }.associateBy { it.id }
        val entered = ua.wristhub.core.oseli.OFacts.counted(o).map { it.typeId to it.month }.toSet()
        return forecast.filter { it.month in months && it.kop > 0 && it.typeId in types && (it.typeId to it.month) !in entered }.map { e ->
            val t = types.getValue(e.typeId)
            // Every line gets a day: the type's own, a yearly one the 30th, the rest the homes' utilities day (20th).
            val d = t.payDay ?: if (t.yearMonth != null) 30 else o.payDay
            val day = YearMonth.parse(e.month).let { m -> m.atDay(d.coerceIn(1, m.lengthOfMonth())).toString() }
            ExpLine("oseli-exp:${t.id}:${e.month}", "oseli", day, e.month, e.kop, "Оселі · ${homes.getValue(t.homeId).name} · ${t.name}",
                KSources.chargeCat(t.name), t.yearMonth == null && (t.irregular || ua.wristhub.core.oseli.OForecast.mode(o, t) == ua.wristhub.core.oseli.Expect.EXTRAPOLATE), false)
        }
    }

    fun builds(r: Builds, today: String, months: List<String>): List<ExpLine> {
        val hidden = r.objects.filter { it.hidden }.map { it.id }.toSet()
        val names = r.objects.associate { it.id to it.name }
        val stages = r.stages.associateBy { it.id }
        return r.deals.flatMap { d ->
            val obj = d.objId ?: d.stageId?.let { stages[it]?.objId }
            if (obj in hidden) return@flatMap emptyList()
            val capital = d.stageId?.let { stages[it]?.let { s -> s.capital || s.startup } } == true
            // No rate today: dollar payments cannot be weighed against what was paid — listed without a sum, not dropped.
            val noRate = ua.wristhub.core.money.RateBook(r.rates).today(r.mainRate, today) == null
            val dollars = if (!noRate) emptyList() else d.planned.filter { it.kop == null && it.usdCents != null && it.date != null && it.date >= today && it.date.substring(0, 7) in months }
                .map { p -> ExpLine("builds-pay:${d.id}:${p.date}", "builds", p.date, p.date!!.substring(0, 7), null, listOfNotNull("Будови", obj?.let { names[it] }, d.title).joinToString(" · "), "renovation.all", false, capital) }
            dollars + Money.openPlanned(d, r, today).mapNotNull { (p, v) ->
                val date = maxOf(p.date ?: return@mapNotNull null, today)
                if (date.substring(0, 7) !in months) return@mapNotNull null
                ExpLine("builds-pay:${d.id}:${p.date}", "builds", date, date.substring(0, 7), v, listOfNotNull("Будови", obj?.let { names[it] }, d.title).joinToString(" · "),
                    "renovation.all", false, capital)
            }
        }
    }

    /** Words of a title worth comparing: lowercase, 4+ letters, no app or object part. */
    private fun words(s: String) = KClassify.norm(s.substringAfterLast(" · ")).split(' ').filter { it.length >= 4 }.toSet()

    /**
     * Lines a plan already covers are dropped — the plan stays, nothing counts twice. Covered: same month, the plan paid or
     * not, sum within 5 %, and the same thing — the same spending group or a word of the title in common; the closest sum wins.
     */
    fun withoutPlans(lines: List<ExpLine>, dues: List<KPlans.Due>): List<ExpLine> {
        val free = dues.toMutableList()
        return lines.filter { l ->
            val kop = l.kop ?: return@filter true
            val hit = free.filter { d ->
                d.date.substring(0, 7) == l.month && Math.abs(Math.abs(d.kop) - kop) <= Math.abs(d.kop) * 0.05 &&
                    (d.plan.category.substringBefore('.') == l.category.substringBefore('.') || (words(d.plan.title) intersect words(l.title)).isNotEmpty())
            }.minByOrNull { Math.abs(Math.abs(it.kop) - kop) }
            if (hit != null) { free.remove(hit); false } else true
        }
    }

}
