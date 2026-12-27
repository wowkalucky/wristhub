package ua.wristhub.core.koshel

import ua.wristhub.core.builds.Builds
import ua.wristhub.core.builds.Deal
import ua.wristhub.core.kolesa.Kolesa
import ua.wristhub.core.kolesa.Op
import ua.wristhub.core.money.Planned
import ua.wristhub.core.oseli.CType
import ua.wristhub.core.oseli.Oseli
import java.time.LocalDate

/**
 * A plan of «Кошелі» moves into the app of its object and lives there from then on; «Кошелі» only shows it back
 * (KExpected). A vehicle takes any plan as a planned operation; a home — a monthly or yearly one as a fixed charge
 * type; a build object — a one-off as a deal with one planned payment.
 */
object PlanMove {
    enum class App { KOLESA, OSELI, BUILDS }

    /** Why [p] can't move to [app]; null — it can. */
    fun refusal(p: Plan, app: App): String? = when (app) {
        App.KOLESA -> null
        App.OSELI -> when {
            p.kind == PlanKind.MONTHLY -> null
            p.kind == PlanKind.EVERY_N && p.everyMonths == 12 -> null
            else -> "В «Оселях» плануються щомісячні й річні платежі — разовий лиши в «Кошелях»"
        }
        App.BUILDS -> if (p.kind == PlanKind.ONCE) null else "У «Будови» переносяться лише разові платежі — домовленість має скінченний перелік платежів"
    }

    /** The plan's next due on or after [today]; null when it has none. */
    fun next(p: Plan, today: String): LocalDate? {
        val t = LocalDate.parse(today)
        return when (p.kind) {
            PlanKind.ONCE -> p.date?.let { LocalDate.parse(it) }
            PlanKind.MONTHLY -> {
                val d = p.day ?: 1
                fun at(m: java.time.YearMonth) = m.atDay(d.coerceIn(1, m.lengthOfMonth()))
                at(java.time.YearMonth.from(t)).let { if (it.isBefore(t)) at(java.time.YearMonth.from(t).plusMonths(1)) else it }
            }
            PlanKind.EVERY_N -> {
                val start = LocalDate.parse(p.date ?: return null); val n = (p.everyMonths ?: 1).coerceAtLeast(1).toLong()
                generateSequence(0L) { it + 1 }.map { start.plusMonths(it * n) }.first { !it.isBefore(t) }
            }
        }
    }

    private val words = listOf("страх" to "insurance", "податок" to "tax", "збір" to "tax", "техогляд" to "inspect", "шин" to "tires", "мийк" to "wash", "парк" to "park", "кредит" to "credit", "лізинг" to "credit")

    /** «Колеса»' category for a «Кошелі» one: the reverse of the sources map, then words of the title, else service. */
    fun kolesaCat(p: Plan): String = KSources.KOLESA.entries.firstOrNull { it.value == p.category && it.value != "transport.service" && it.value != "transport.use" }?.key
        ?: words.firstOrNull { (w, _) -> p.title.lowercase().contains(w) }?.second
        ?: KSources.KOLESA.entries.firstOrNull { it.value == p.category }?.key ?: "service"

    fun toKolesa(k: Kolesa, p: Plan, vehicleId: String, id: String, today: String): Kolesa {
        val next = next(p, today)
        val n = when (p.kind) { PlanKind.ONCE -> null; PlanKind.MONTHLY -> 1; PlanKind.EVERY_N -> (p.everyMonths ?: 1).coerceAtLeast(1) }
        val op = Op(id, vehicleId, p.title, kolesaCat(p), everyMonths = n, lastDate = if (n != null) next?.minusMonths(n.toLong())?.toString() else null,
            dueDate = if (n == null) next?.toString() else null, estimateKop = Math.abs(p.kop))
        return k.copy(ops = k.ops + op)
    }

    fun toOseli(o: Oseli, p: Plan, homeId: String, id: String): Oseli {
        val yearly = p.kind == PlanKind.EVERY_N
        val d = p.date?.let { LocalDate.parse(it) }
        val t = CType(id, homeId, p.title, rateKop = Math.abs(p.kop),
            payDay = if (yearly) d?.dayOfMonth else p.day, yearMonth = if (yearly) d?.monthValue else null)
        return o.copy(types = o.types + t)
    }

    fun toBuilds(r: Builds, p: Plan, objId: String, id: String): Builds {
        val cat = r.categories.firstOrNull { it.id == "work" && !it.hidden } ?: r.categories.first { !it.hidden }
        val d = Deal(id, p.title, objId = objId, catId = cat.id, totalKop = Math.abs(p.kop), planned = listOf(Planned(p.date, kop = Math.abs(p.kop))))
        return r.copy(deals = r.deals + d)
    }

    /** The moved plan leaves «Кошелі», with the owner's links of its dues. */
    fun drop(k: Koshel, planId: String): Koshel = k.copy(plans = k.plans.filter { it.id != planId }, planLinks = k.planLinks.filter { it.planId != planId })
}
