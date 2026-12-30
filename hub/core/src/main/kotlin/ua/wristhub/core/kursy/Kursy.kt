package ua.wristhub.core.kursy

import java.time.LocalDate
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import ua.wristhub.core.money.DayRate
import ua.wristhub.core.money.RateSource
import ua.wristhub.core.money.upsert

/** One source on the «Курси» screen: its latest rate (today's, or [approxFrom] an earlier day), the change against the day before it. */
data class Card(val source: RateSource, val rate: Double?, val approxFrom: String?, val change: Double?, val manual: Boolean,
                val buy: Double? = null, val sell: Double? = null, val banks: Boolean = false)

/** A day in a source's history, with the change against the previous day it has. */
data class Day(val date: String, val rate: Double, val change: Double?, val manual: Boolean, val buy: Double? = null, val sell: Double? = null)

/** «Курси»: every source's day rates kept in one place, read by every app that counts in dollars. */
object Kursy {
    /** The screen's order: НБУ, НБУ за євро, then the cities. */
    val ALL = listOf(RateSource.NBU, RateSource.NBU_EUR, RateSource.IF, RateSource.POLTAVA, RateSource.KHARKIV, RateSource.KOLOMYIA)

    private fun of(rates: List<DayRate>, s: RateSource, upTo: String) = rates.filter { it.source == s && it.date <= upTo }.sortedBy { it.date }

    fun cards(rates: List<DayRate>, today: String, shown: List<RateSource>): List<Card> = ALL.filter { it in shown }.map { s ->
        val days = of(rates, s, today)
        val last = days.lastOrNull()
        val prev = days.dropLast(1).lastOrNull()
        Card(s, last?.rate, last?.date?.takeIf { it != today }, prev?.let { last!!.rate - it.rate }, last?.manual == true, last?.buy, last?.sell, last?.banks == true)
    }

    /** The last [days] days of a source, newest first. */
    fun history(rates: List<DayRate>, s: RateSource, today: String, days: Int): List<Day> {
        val from = LocalDate.parse(today).minusDays(days.toLong() - 1).toString()
        val all = of(rates, s, today)
        return all.mapIndexed { i, d -> Day(d.date, d.rate, all.getOrNull(i - 1)?.let { d.rate - it.rate }, d.manual, d.buy, d.sell) }
            .filter { it.date >= from }.reversed()
    }

    /** Rates of an app's file that «Курси» lack (a day and source they have no rate for) — the one-way move of old rates. */
    fun missing(file: List<DayRate>, shared: List<DayRate>): List<DayRate> {
        val keys = shared.map { it.date to it.source }.toSet()
        return file.filter { (it.date to it.source) !in keys }
    }

    /** What an app works with: «Курси» first, its file's old rates only for days and sources «Курси» lack; dollar rates only. */
    fun model(shared: List<DayRate>, file: List<DayRate>): List<DayRate> =
        (shared + missing(file, shared)).filter { it.source.currency == "USD" }.sortedWith(compareBy({ it.date }, { it.source }))

    /** Rates an edit added or changed — what goes on to «Курси». */
    fun changed(before: List<DayRate>, after: List<DayRate>): List<DayRate> { val b = before.toSet(); return after.filter { it !in b } }

    /** [incoming] joined into [shared]; a typed-in rate is never replaced by a fetched one. */
    fun absorb(shared: List<DayRate>, incoming: List<DayRate>): List<DayRate> = incoming.fold(shared) { acc, r -> upsert(acc, r) }

    /** Rates of [model] new to [shared]: a day and source it lacks, or a typed-in rate that differs — what a write adds to «Курси». */
    fun fresh(model: List<DayRate>, shared: List<DayRate>): List<DayRate> {
        val byKey = shared.associateBy { it.date to it.source }
        return model.filter { r -> val s = byKey[r.date to r.source]; s == null || (r.manual && s != r) }
    }
}

object KursyCodec {
    private val json = Json { ignoreUnknownKeys = true }
    private val ser = ListSerializer(DayRate.serializer())
    fun encode(rates: List<DayRate>): String = json.encodeToString(ser, rates)
    fun decode(s: String?): List<DayRate>? = try { if (s == null) null else json.decodeFromString(ser, s).sortedWith(compareBy({ it.date }, { it.source })) } catch (e: Exception) { null }
}
