package ua.wristhub.core.money

import kotlinx.serialization.Serializable

/*
 * Money shared by «Будови» and «Колеса»: kopecks / US cents (Long), rates in ₴ per $ (Double), dates "YYYY-MM-DD".
 * Serial forms are those «Будови» always wrote (enum constants by name), so moving these here changes no file.
 */

@Serializable
enum class RateSource { NBU, IF, KOLOMYIA, POLTAVA, KHARKIV }

@Serializable
data class DayRate(val date: String, val source: RateSource, val rate: Double, val manual: Boolean = false)

/** An expected payment of a deal: a date (optional) and a sum in ₴ or in $. */
@Serializable
data class Planned(val date: String? = null, val kop: Long? = null, val usdCents: Long? = null)
