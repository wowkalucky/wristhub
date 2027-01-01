package ua.wristhub.core.money

import kotlinx.serialization.Serializable

/*
 * Rates of «Курси» and «Тарифи»: kopecks / US cents (Long), rates in ₴ per $ (Double), dates "YYYY-MM-DD".
 * Serial forms are enum constants by name, as in the files of earlier versions.
 */

@Serializable
/** [currency] — what the rate is ₴ per: every source counts dollars but [NBU_EUR] (НБУ for euro). */
enum class RateSource(val currency: String = "USD") { NBU, IF, KOLOMYIA, POLTAVA, KHARKIV, NBU_EUR("EUR") }

/**
 * A day's rate of a source: [rate] is what the apps count with — for a city since 0.11.1 the middle of [buy] and [sell]
 * (cash; [banks] — the banks' average when the city had no cash quote that day); before, a city's sell price alone.
 */
@Serializable
data class DayRate(val date: String, val source: RateSource, val rate: Double, val manual: Boolean = false,
                   val buy: Double? = null, val sell: Double? = null, val banks: Boolean = false)
