package ua.wristhub.core.money

import kotlinx.serialization.Serializable

/*
 * Money shared by «Будови» and «Колеса»: kopecks / US cents (Long), rates in ₴ per $ (Double), dates "YYYY-MM-DD".
 * Serial forms are those «Будови» always wrote (enum constants by name), so moving these here changes no file.
 */

@Serializable
/** [currency] — what the rate is ₴ per: every source counts dollars but [NBU_EUR] (НБУ for euro cards in «Кошелі»). */
enum class RateSource(val currency: String = "USD") { NBU, IF, KOLOMYIA, POLTAVA, KHARKIV, NBU_EUR("EUR") }

/**
 * A day's rate of a source: [rate] is what the apps count with — for a city since 0.11.1 the middle of [buy] and [sell]
 * (cash; [banks] — the banks' average when the city had no cash quote that day); before, a city's sell price alone.
 */
@Serializable
data class DayRate(val date: String, val source: RateSource, val rate: Double, val manual: Boolean = false,
                   val buy: Double? = null, val sell: Double? = null, val banks: Boolean = false)

/** An expected payment of a deal: a date (optional) and a sum in ₴ or in $. */
@Serializable
data class Planned(val date: String? = null, val kop: Long? = null, val usdCents: Long? = null)
