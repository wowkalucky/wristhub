package ua.wristhub.core.remonty

import java.time.LocalDate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import ua.wristhub.core.Envelope
import ua.wristhub.core.HubContext
import ua.wristhub.core.HubModule
import ua.wristhub.core.errorPayload

/**
 * «Будови» on the watch: one object's summary in about a kilobyte —
 * {o (name), st ([2 done | 1 under way | 0 ahead] per stage, in schedule order, no «Придбання»),
 *  paid, com, exp, fc (whole ₴), usd (paid, whole $), m2 ([now, forecast] ₴/m², absent without an area),
 *  next ([{d «15.01» or «бер», t, k ₴, a (≈ — stage money, not a fixed payment)}] up to 3)}.
 */
object RemontyWatch {
    private val short = listOf("січ", "лют", "бер", "кві", "тра", "чер", "лип", "сер", "вер", "жов", "лис", "гру")

    fun summary(all: Remonty, objId: String, today: String): JsonObject {
        val r = RemontyScope.view(all, objId)
        val t = Forecast.totals(r, objId, today)
        val spans = Schedule.dates(r.stages, today)
        val stages = r.stages.filter { !it.capital }.sortedWith(compareBy({ spans[it.id]?.start ?: "9999" }, { it.workType }))
        fun state(s: Stage) = when {
            s.done -> 2
            s.factStart != null || (spans[s.id]?.start?.let { it <= today } ?: false) -> 1
            else -> 0
        }
        // Next outgoings: fixed deal payments by date, and stage money still to spend from the month it starts (≈).
        data class Next(val key: String, val label: String, val title: String, val kop: Long, val approx: Boolean)
        val capital = r.stages.filter { it.capital }.map { it.id }.toSet()
        val deals = r.deals.filter { it.stageId !in capital }.flatMap { d -> Money.openPlanned(d, r, today).mapNotNull { (p, kop) ->
            p.date?.let { Next(it, "${it.substring(8, 10)}.${it.substring(5, 7)}", d.title, kop, false) } } }
        val stageMoney = stages.filter { !it.done }.mapNotNull { s ->
            val start = spans[s.id]?.start ?: return@mapNotNull null
            val kop = Forecast.expectedOf(r, s, today).takeIf { it > 0 } ?: return@mapNotNull null
            val from = maxOf(start, today)
            Next(from, short[LocalDate.parse(from).monthValue - 1], s.workType, kop, true)
        }
        val next = (deals + stageMoney).sortedBy { it.key }.take(3)
        fun uah(kop: Long) = JsonPrimitive(Math.round(kop / 100.0))
        return buildJsonObject {
            put("o", JsonPrimitive(r.objects.firstOrNull()?.name ?: ""))
            put("st", JsonArray(stages.map { JsonPrimitive(state(it)) }))
            // The ring: [progress %, paid %] per stage. Progress — done 100, the owner's «готовність», else the share of its days gone.
            fun progress(st: Stage): Int = when {
                st.done -> 100
                st.progressPct != null -> st.progressPct!!.coerceIn(0, 100)
                else -> {
                    val sp = spans[st.id]; val a = st.factStart ?: sp?.start; val b = sp?.end ?: st.planEnd
                    if (a == null || b == null || today < a) 0
                    else (100.0 * Timing.span(a, minOf(today, b)) / Timing.span(a, maxOf(a, b))).toInt().coerceIn(0, 99)
                }
            }
            put("sg", JsonArray(stages.map { st -> JsonArray(listOf(JsonPrimitive(progress(st)), JsonPrimitive((Forecast.paidShare(r, st, today) * 100).toInt()))) }))
            // «Подвійний облік у USD» off: no dollars at all — the watch shows hryvnias.
            val dual = Dual.on(all)
            if (dual) Forecast.perM2NowUsd(r, objId)?.let { put("m2u", JsonPrimitive(Math.round(it.cents / 100.0))) }
            // The forecast against the object's total budget (none set — not over).
            put("ob", JsonPrimitive(r.objects.firstOrNull()?.budgetKop?.let { t.renovationForecastKop > it } ?: false))
            put("paid", uah(t.paidKop)); put("com", uah(t.committedKop)); put("exp", uah(t.expectedKop)); put("fc", uah(t.forecastKop))
            if (dual) {
                put("usd", JsonPrimitive(Math.round(Forecast.paidUsd(r, objId).cents / 100.0)))
                Forecast.forecastUsd(r, objId, today)?.let { put("fcu", JsonPrimitive(Math.round(it.cents / 100.0))) }
            }
            if (t.perM2NowKop != null) put("m2", JsonArray(listOf(uah(t.perM2NowKop!!), uah(t.perM2ForecastKop!!))))
            // Time: the span, how far today is into it, what is on now (days left) and next (from when); the longest when finished.
            val tm = Timing.of(all, objId, today)
            if (tm.start != null) put("tm", buildJsonObject {
                put("f", JsonPrimitive(tm.start)); put("t", JsonPrimitive(tm.end!!))
                put("n", JsonPrimitive(tm.days)); put("e", JsonPrimitive(tm.elapsedDays))
                tm.current?.let { c -> put("cur", JsonArray(listOf(JsonPrimitive(c.name), JsonPrimitive("${(Timing.span(today, c.end) - 1).coerceAtLeast(0)}")))) }
                tm.next?.let { x -> put("nx", JsonArray(listOf(JsonPrimitive(x.name), JsonPrimitive("${x.start.substring(8, 10)}.${x.start.substring(5, 7)}")))) }
                put("lg", JsonArray(tm.longest(3).map { JsonArray(listOf(JsonPrimitive(it.name), JsonPrimitive(it.days))) }))
            })
            put("next", JsonArray(next.map { n -> buildJsonObject {
                put("d", JsonPrimitive(n.label)); put("t", JsonPrimitive(n.title)); put("k", uah(n.kop)); put("a", JsonPrimitive(n.approx))
            } }))
        }
    }
}

/** What the watch's «Будови» needs from the phone. */
interface RemontySource {
    fun enabled(): Boolean
    fun data(): Remonty
    fun objId(): String?
    fun today(): String
}

class RemontyModule(private val src: RemontySource) : HubModule {
    override val app = "remonty"
    override val allowedHosts = emptySet<String>()

    override fun handle(env: Envelope, ctx: HubContext, reply: (JsonObject) -> Unit) {
        if (env.type != "remonty.state") { reply(errorPayload("unknown-type")); return }
        if (!src.enabled()) { reply(buildJsonObject { put("off", JsonPrimitive(true)) }); return }
        val r = src.data()
        val id = RemontyScope.current(r, src.objId()) ?: run { reply(buildJsonObject { put("o", JsonPrimitive("")); put("st", JsonArray(emptyList())) }); return }
        reply(RemontyWatch.summary(r, id, src.today()))
    }
}
