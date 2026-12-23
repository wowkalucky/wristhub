package ua.wristhub.core.kursy

import java.time.LocalDate
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import ua.wristhub.core.money.DayRate
import ua.wristhub.core.money.RateSource
import ua.wristhub.core.money.upsert

/** One source on the «Курси» screen: its latest rate (today's, or [approxFrom] an earlier day), the change against the day before it. */
data class Card(val source: RateSource, val rate: Double?, val approxFrom: String?, val change: Double?, val manual: Boolean)

/** A day in a source's history, with the change against the previous day it has. */
data class Day(val date: String, val rate: Double, val change: Double?, val manual: Boolean)

/** «Курси»: every source's day rates kept in one place, read by every app that counts in dollars. */
object Kursy {
    /** The screen's order: НБУ, then the cities. */
    val ALL = listOf(RateSource.NBU, RateSource.IF, RateSource.POLTAVA, RateSource.KHARKIV, RateSource.KOLOMYIA)

    private fun of(rates: List<DayRate>, s: RateSource, upTo: String) = rates.filter { it.source == s && it.date <= upTo }.sortedBy { it.date }

    fun cards(rates: List<DayRate>, today: String, shown: List<RateSource>): List<Card> = ALL.filter { it in shown }.map { s ->
        val days = of(rates, s, today)
        val last = days.lastOrNull()
        val prev = days.dropLast(1).lastOrNull()
        Card(s, last?.rate, last?.date?.takeIf { it != today }, prev?.let { last!!.rate - it.rate }, last?.manual == true)
    }

    /** The last [days] days of a source, newest first. */
    fun history(rates: List<DayRate>, s: RateSource, today: String, days: Int): List<Day> {
        val from = LocalDate.parse(today).minusDays(days.toLong() - 1).toString()
        val all = of(rates, s, today)
        return all.mapIndexed { i, d -> Day(d.date, d.rate, all.getOrNull(i - 1)?.let { d.rate - it.rate }, d.manual) }
            .filter { it.date >= from }.reversed()
    }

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
