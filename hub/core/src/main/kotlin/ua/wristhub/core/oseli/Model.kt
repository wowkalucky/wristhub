package ua.wristhub.core.oseli

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * «Оселі»: what keeping each home costs. Charges belong to the month they arose in (from a bill or from memory);
 * payments are not tracked. Incomes are charges of an INCOME type.
 */
@Serializable
data class Oseli(
    val version: Int = OseliCodec.VERSION,
    val homes: List<Home> = emptyList(),
    val types: List<CType> = emptyList(),
    val charges: List<Charge> = emptyList(),
    val events: List<Event> = emptyList(),
    val calendar: Boolean = true,
    val remindDays: Int = 3,
    /** «Подвійний облік у USD»: null — not decided yet (on where dollars were entered). */
    val usd: Boolean? = null,
    /** The day utilities are planned for when a type has none of its own. */
    val payDay: Int = 20,
    /** When old charges were turned into facts (once); null — not yet. */
    val factsOn: String? = null,
    /** «Кошелі» operations the owner said are not about a home: left out of «З Кошелів». */
    val skipOps: Set<String> = emptySet(),
)

/** How a type's future is expected: by a planned sum, from the history of facts, or not at all. */
enum class Expect { PLAN, EXTRAPOLATE, NONE }

enum class Kind { FLAT, HOUSE, RENTED, OTHER }
enum class CapWhat { BUY, RENOVATION, OTHER }
enum class Sign { EXPENSE, INCOME }
enum class Basis { FIXED, PER_PERSON, METERED }

@Serializable
data class Home(
    val id: String, val name: String, val kind: Kind,
    /** Residents from a month on; the last one with from ≤ month counts. */
    val residents: List<Residents> = emptyList(),
    val capital: List<Capital> = emptyList(),
    val since: String? = null, val until: String? = null,
    val hidden: Boolean = false,
    /** The estimated market value now, set on [estOn] — part of «Статки» (not for a rented home). */
    val estKop: Long? = null, val estUsdCents: Long? = null, val estOn: String? = null,
    /** The incoming «Будова» (a «Будови» object): all its expenses are part of what was put into the home. */
    val buildId: String? = null,
)

@Serializable
data class Residents(val from: String, val count: Int)

@Serializable
data class Capital(val id: String, val date: String, val what: CapWhat, val kop: Long, val usdCents: Long? = null, val note: String = "")

/**
 * A kind of cost or income of one home. [sameQtyAs]: the quantity comes from another type (sewage = water);
 * [tariffPoint]: a «Тарифи» metering point the unit price comes from; [irregular]: no monthly expectation;
 * [yearMonth]: charged once a year in that month (1–12), one sum — property tax, land.
 */
@Serializable
data class CType(
    val id: String, val homeId: String, val name: String,
    val sign: Sign = Sign.EXPENSE, val basis: Basis = Basis.FIXED, val unit: String = "", val zones: Int = 1,
    val tariffPoint: String? = null, val sameQtyAs: String? = null, val rateKop: Long? = null,
    val payDay: Int? = null, val readFrom: Int? = null, val readTo: Int? = null,
    val irregular: Boolean = false, val hidden: Boolean = false,
    val yearMonth: Int? = null,
    /** null — PLAN when a rate is set and there are no facts, else EXTRAPOLATE (irregular, not yearly — NONE). */
    val expect: Expect? = null,
)

/**
 * What a type cost (or brought). A **fact** has [date] — the day money moved ([month] is its month), [opId] — the
 * «Кошелі» operation it is, [pay]. Without [date] — an old charge typed from a bill: history only.
 */
@Serializable
data class Charge(
    val id: String, val typeId: String, val month: String, val kop: Long, val usdCents: Long? = null,
    val qty: Double? = null, val qtyNight: Double? = null, val priceKop: Long? = null, val priceNightKop: Long? = null,
    val reading: Double? = null, val readingNight: Double? = null, val newMeter: Boolean = false, val note: String = "",
    val date: String? = null, val opId: String? = null, val pay: ua.wristhub.core.money.Pay? = null,
) { val isFact: Boolean get() = date != null }

/** A home's event in the calendar: meter check, boiler service, insurance… — repeated every [everyMonths]. */
@Serializable
data class Event(val id: String, val homeId: String, val name: String, val date: String, val everyMonths: Int? = null, val note: String = "")

object OseliCodec {
    const val VERSION = 1
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(o: Oseli): String = json.encodeToString(Oseli.serializer(), o)
    fun decode(s: String?): Oseli? = try { if (s == null) null else json.decodeFromString(Oseli.serializer(), s) } catch (e: Exception) { null }
}

object ODual {
    fun on(o: Oseli): Boolean = o.usd ?: has(o)
    fun has(o: Oseli): Boolean = o.charges.any { it.usdCents != null } || o.homes.any { h -> h.capital.any { it.usdCents != null } }
}
