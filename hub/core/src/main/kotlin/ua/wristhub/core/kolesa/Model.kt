package ua.wristhub.core.kolesa

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ua.wristhub.core.money.DayRate
import ua.wristhub.core.money.Pay
import ua.wristhub.core.money.Planned
import ua.wristhub.core.money.RateSource

/*
 * «Колеса»: what each vehicle costs and when it needs service. Money in kopecks / US cents (Long), rates ₴ per $,
 * dates "YYYY-MM-DD", odometer in km. The ₴ amount of a record is the source of truth; $ comes from its day's rate.
 */

@Serializable enum class Kind { ICE, EV, HYBRID, MOTO }
@Serializable enum class Fuel { PETROL, DIESEL, GAS }
/** Category groups: using the vehicle, keeping it running, what the law asks, owning it. */
@Serializable enum class Group { USE, SERVICE, MANDATORY, OWNERSHIP }

/** A vehicle from purchase to sale. Purchase and sale are its own fields, not records. */
@Serializable
data class Vehicle(
    val id: String, val name: String, val kind: Kind, val fuel: Fuel? = null, val hidden: Boolean = false,
    val boughtOn: String? = null, val buyKop: Long? = null, val buyUsdCents: Long? = null, val buyKm: Long? = null,
    val soldOn: String? = null, val soldKop: Long? = null, val soldUsdCents: Long? = null, val soldKm: Long? = null,
    /** The owner's estimated sale price now, set on [estOn] — the capital kilometre of a vehicle still owned. */
    val estKop: Long? = null, val estUsdCents: Long? = null, val estOn: String? = null,
    /** Usable battery, kWh; [chargeEffPct] — wall-to-battery efficiency of home charging (null — [KCharge.DEFAULT_EFF]). */
    val batteryKwh: Double? = null, val chargeEffPct: Int? = null,
) { val sold: Boolean get() = soldOn != null }

/** [kinds]: the vehicle types that see it (null — all). */
@Serializable
data class KCategory(val id: String, val name: String, val group: Group, val kinds: Set<Kind>? = null, val hidden: Boolean = false)

/**
 * A spending record: a refuel, a service, a fine… [qty] — litres or kWh; [opId] — the planned operation it completed,
 * [opPrevDate]/[opPrevKm] — that operation's reference before, so removing the record takes the operation back.
 */
@Serializable
data class Rec(
    val id: String, val vehicleId: String, val date: String, val kop: Long, val usdCents: Long? = null, val catId: String,
    val km: Long? = null, val qty: Double? = null, val place: String = "", val note: String = "", val dealId: String? = null, val opId: String? = null,
    val opPrevDate: String? = null, val opPrevKm: Long? = null,
    /** «Чим оплачено»; [walletId] — the wallet when [pay] is WALLET. */
    val pay: Pay? = null, val walletId: String? = null,
    /** A home charge counted from battery % and time ([KCharge]); null — kWh as typed. */
    val session: ChargeSession? = null,
)

/** A charge known by battery % [fromPct] → [toPct] and wall-clock [start] → [end] ("YYYY-MM-DDTHH:MM"); [twoZone] — night half-price. */
@Serializable
data class ChargeSession(val fromPct: Int, val toPct: Int, val start: String, val end: String, val twoZone: Boolean = false)

/** A prepaid wallet (an EV charging network): top-ups are the spending, sessions paid from it are only analytics. */
@Serializable
data class Wallet(val id: String, val name: String, val hidden: Boolean = false)

/** Money put into a wallet: a «Кошелі» record. [pay] CARD — taken from a bank operation; null — typed by hand (counted as before). */
@Serializable
data class Topup(val id: String, val walletId: String, val date: String, val kop: Long, val note: String = "", val pay: Pay? = null)

/** An odometer reading with no money. */
@Serializable
data class Reading(val id: String, val vehicleId: String, val date: String, val km: Long)

/**
 * A planned operation: every [everyKm] km and/or every [everyMonths] months from the last time ([lastDate], [lastKm]);
 * with neither it is a one-off due by [dueDate] and/or [dueKm]. [remindDays]: null — the app's setting.
 */
@Serializable
data class Op(
    val id: String, val vehicleId: String, val title: String, val catId: String,
    val everyKm: Long? = null, val everyMonths: Int? = null, val lastDate: String? = null, val lastKm: Long? = null,
    val dueDate: String? = null, val dueKm: Long? = null, val estimateKop: Long? = null, val remindDays: Int? = null, val on: Boolean = true,
) { val repeats: Boolean get() = everyKm != null || everyMonths != null }

/** A credit, leasing or instalment: total in ₴ or $, payments are records with [Rec.dealId]. */
@Serializable
data class KDeal(
    val id: String, val vehicleId: String, val title: String, val party: String = "", val catId: String,
    val totalKop: Long? = null, val totalUsdCents: Long? = null, val planned: List<Planned> = emptyList(),
)

@Serializable
data class Kolesa(
    val version: Int = KolesaCodec.VERSION,
    val vehicles: List<Vehicle> = emptyList(),
    val categories: List<KCategory> = KDefaults.categories(),
    val records: List<Rec> = emptyList(),
    val readings: List<Reading> = emptyList(),
    val ops: List<Op> = emptyList(),
    val deals: List<KDeal> = emptyList(),
    val rates: List<DayRate> = emptyList(),
    val mainRate: RateSource = RateSource.NBU,
    /** The «Колеса» calendar is kept in sync. */
    val calendar: Boolean = true,
    /** Remind this many days before (an operation may say otherwise). */
    val remindDays: Int = 7,
    /** «Подвійний облік у USD»: null — not decided yet (on when the data already holds dollars), then the owner's switch. */
    val usd: Boolean? = null,
    /** The main currency of every sum and chart: "UAH" or "USD". */
    val currency: String = "UAH",
    /** Capital (purchase, «Купівля» records, minus sale or estimate) counted in the charts and the kilometre. */
    val withCapital: Boolean = false,
    /** «Кошелі» operations the owner said are not about a vehicle: left out of «З Кошелів». */
    val skipOps: Set<String> = emptySet(),
    val wallets: List<Wallet> = emptyList(),
    val topups: List<Topup> = emptyList(),
)

val Kolesa.inUsd: Boolean get() = currency == "USD"

/** «Подвійний облік у USD» in «Колеса»: off by default; on by itself where dollars were already entered. */
object KDual {
    fun on(k: Kolesa): Boolean = k.usd ?: has(k)

    fun has(k: Kolesa): Boolean = k.records.any { it.usdCents != null } ||
        k.vehicles.any { it.buyUsdCents != null || it.soldUsdCents != null } ||
        k.deals.any { d -> d.totalUsdCents != null || d.planned.any { it.usdCents != null } }
}

object KolesaCodec {
    const val VERSION = 1
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(k: Kolesa): String = json.encodeToString(Kolesa.serializer(), k)
    fun decode(s: String?): Kolesa? = try { if (s == null) null else KDefaults.upgrade(json.decodeFromString(Kolesa.serializer(), s)) } catch (e: Exception) { null }
}

object KDefaults {
    private val fuel = setOf(Kind.ICE, Kind.HYBRID, Kind.MOTO)
    private val charge = setOf(Kind.EV, Kind.HYBRID)

    fun categories(): List<KCategory> = listOf(
        KCategory("fuel", "Пальне", Group.USE, fuel), KCategory("charge", "Зарядка", Group.USE, charge),
        KCategory("park", "Паркування", Group.USE), KCategory("wash", "Мийка", Group.USE), KCategory("toll", "Платні дороги", Group.USE),
        KCategory("service", "ТО", Group.SERVICE), KCategory("repair", "Ремонт", Group.SERVICE), KCategory("tires", "Колеса", Group.SERVICE),
        KCategory("parts", "Запчастини й розхідники", Group.SERVICE),
        KCategory("insurance", "Страхування", Group.MANDATORY), KCategory("tax", "Податки й збори", Group.MANDATORY),
        KCategory("inspect", "Техогляд", Group.MANDATORY), KCategory("fines", "Штрафи", Group.MANDATORY),
        KCategory("buy", "Купівля", Group.OWNERSHIP), KCategory("sell", "Продаж", Group.OWNERSHIP), KCategory("credit", "Кредит/лізинг", Group.OWNERSHIP),
    )

    /** Default names renamed since: a category still named the old way gets the new name; one the owner renamed stays. */
    private val renamed = mapOf("tires" to ("Шини" to "Колеса"))
    fun upgrade(k: Kolesa): Kolesa = k.copy(categories = k.categories.map { c ->
        renamed[c.id]?.takeIf { it.first == c.name }?.let { c.copy(name = it.second) } ?: c })

    /** What a vehicle's forms offer: not hidden, meant for its type. */
    fun visible(k: Kolesa, v: Vehicle): List<KCategory> = k.categories.filter { !it.hidden && (it.kinds == null || v.kind in it.kinds) }

    /** Group names as the screens show them. */
    val groupName = mapOf(Group.USE to "Користування", Group.SERVICE to "Обслуговування", Group.MANDATORY to "Обов'язкові", Group.OWNERSHIP to "Володіння")
}

object KRatesNeeded {
    /** Dates of ₴-only records and purchases/sales with no НБУ rate of their own — to fetch back. */
    fun nbuDates(k: Kolesa): List<String> {
        val have = k.rates.filter { it.source == RateSource.NBU }.map { it.date }.toSet()
        val dates = k.records.filter { it.usdCents == null }.map { it.date } +
            k.vehicles.flatMap { listOfNotNull(it.boughtOn, it.soldOn) }
        return dates.filter { it !in have }.distinct().sorted()
    }
}

/** Places typed before («Де»), offered back: this category's first, then the most used; the latest spelling of each. */
object KPlaces {
    fun suggest(k: Kolesa, catId: String?): List<String> {
        val recs = k.records.filter { it.place.isNotBlank() }.sortedByDescending { it.date }
        return recs.groupBy { it.place.trim().lowercase() }.values
            .sortedWith(compareBy({ g -> if (catId != null && g.any { it.catId == catId }) 0 else 1 }, { g -> -g.size }, { g -> -(g.first().date.replace("-", "").toLongOrNull() ?: 0) }))
            .map { it.first().place.trim() }
    }
}
