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

    /** The plan's latest due on or before [today] (within 13 months), paid or not — what the move must respect. */
    fun lastDue(k: Koshel, p: Plan, today: String): KPlans.Due? {
        val t = LocalDate.parse(today)
        return KPlans.dues(k.copy(plans = k.plans.filter { it.id != p.id } + p), t.minusMonths(13).toString(), today).lastOrNull { it.plan.id == p.id }
    }

    /** Why [p] can't move to [app]; null — it can. [last]: its [lastDue]. */
    fun refusal(p: Plan, app: App, last: KPlans.Due? = null): String? = when {
        p.until != null -> "План із датою завершення лишається в «Кошелях»"
        p.kind == PlanKind.EVERY_N && p.date == null -> "Вкажи дату першого платежу"
        p.kind == PlanKind.ONCE && last?.paidBy != null -> "Разовий план уже сплачено — переносити нічого"
        else -> appRefusal(p, app)
    }

    private fun appRefusal(p: Plan, app: App): String? = when (app) {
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

    /**
     * A paid latest due counts as done (the next one follows it); an unpaid one within the last month stays overdue;
     * an older unpaid one is left behind — the next due starts the op.
     */
    fun toKolesa(k: Kolesa, p: Plan, vehicleId: String, id: String, today: String, last: KPlans.Due? = null): Kolesa {
        val next = next(p, today)
        val n = when (p.kind) { PlanKind.ONCE -> null; PlanKind.MONTHLY -> 1; PlanKind.EVERY_N -> (p.everyMonths ?: 1).coerceAtLeast(1) }
        val lastDate = if (n == null) null else {
            val l = last?.date?.let { LocalDate.parse(it) }
            when {
                l != null && last.paidBy != null -> l
                l != null && !l.isBefore(LocalDate.parse(today).minusMonths(1)) -> l.minusMonths(n.toLong())
                else -> next?.minusMonths(n.toLong())
            }?.toString()
        }
        val op = Op(id, vehicleId, p.title, kolesaCat(p), everyMonths = n, lastDate = lastDate,
            dueDate = if (n == null) next?.toString() else null, estimateKop = Math.abs(p.kop))
        return k.copy(ops = k.ops + op)
    }

    /** A paid latest due becomes the type's fact (the operation that paid it), so it isn't expected again. */
    fun toOseli(o: Oseli, p: Plan, homeId: String, id: String, last: KPlans.Due? = null, paidOp: BankOp? = null): Oseli {
        val yearly = p.kind == PlanKind.EVERY_N
        val d = p.date?.let { LocalDate.parse(it) }
        val t = CType(id, homeId, p.title, rateKop = Math.abs(p.kop), expect = ua.wristhub.core.oseli.Expect.PLAN,
            payDay = if (yearly) d?.dayOfMonth else (p.day ?: 1), yearMonth = if (yearly) d?.monthValue else null)
        // The fact is the operation that paid it — its day and sum (the plan's are only what was expected).
        val paid = last?.takeIf { it.paidBy != null }?.let { d -> val day = paidOp?.date ?: d.date
            ua.wristhub.core.oseli.Charge("$id-paid", id, day.substring(0, 7), paidOp?.kop?.let { Math.abs(it) } ?: Math.abs(p.kop), note = "з «Кошелів»",
                date = day, opId = d.paidBy, pay = ua.wristhub.core.money.Pay.CARD) }
        return o.copy(types = o.types + t, charges = o.charges + listOfNotNull(paid))
    }

    /** The operation that paid the moved due is now that fact's — linked, so «Кошелі» counts it once. */
    fun linkPaid(k: Koshel, last: KPlans.Due?, typeId: String): Koshel {
        val op = last?.paidBy ?: return k
        return k.copy(links = k.links.filter { it.opId != op } + Link(op, "oseli:$typeId-paid", true))
    }

    fun toBuilds(r: Builds, p: Plan, objId: String, id: String): Builds {
        val cat = r.categories.firstOrNull { it.id == "work" && !it.hidden } ?: r.categories.first { !it.hidden }
        val d = Deal(id, p.title, objId = objId, catId = cat.id, totalKop = Math.abs(p.kop), planned = listOf(Planned(p.date, kop = Math.abs(p.kop))))
        return r.copy(deals = r.deals + d)
    }

    /** The moved plan leaves «Кошелі», with the owner's links of its dues. */
    fun drop(k: Koshel, planId: String): Koshel {
        val p = k.plans.firstOrNull { it.id == planId } ?: return k
        // Its names stay known: «Схоже на регулярні» doesn't offer what now lives in an app.
        val names = listOfNotNull(p.match, p.title).map(KClassify::norm).filter { it.isNotEmpty() }
        return k.copy(plans = k.plans.filter { it.id != planId }, planLinks = k.planLinks.filter { it.planId != planId }, moved = (k.moved + names).distinct())
    }
}
