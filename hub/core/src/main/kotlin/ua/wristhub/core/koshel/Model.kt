package ua.wristhub.core.koshel

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * «Кошелі»: the cost of living. Bank operations are the base (Monobank by API, PrivatBank by statement file); records of
 * «Колеса», «Будови», «Оселі» refine their pair; manual records for cash. The Monobank token never lives here.
 */
@Serializable
data class Koshel(
    val version: Int = KoshelCodec.VERSION,
    val ops: List<BankOp> = emptyList(),
    val manual: List<Manual> = emptyList(),
    val plans: List<Plan> = emptyList(),
    val rules: List<Rule> = emptyList(),
    val links: List<Link> = emptyList(),
    val marks: List<OpMark> = emptyList(),
    /** Parts of a cash withdrawal or a transfer to someone put on what they were really for. */
    val splits: List<Split> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val settings: KSettings = KSettings(),
    val usd: Boolean? = null,
    /** Where income comes from (an employer, a client) and its statements: the gross, what was withheld, details. */
    val sources: List<IncomeSource> = emptyList(),
    val statements: List<Statement> = emptyList(),
    /** Monobank jars, hand assets and the monthly «Статки» snapshots. */
    val jars: List<Jar> = emptyList(), val assets: List<Asset> = emptyList(), val wealth: List<WealthSnap> = emptyList(),
    /** The owner's word on which operation paid a plan's due (null — none did); beats the automatic match. */
    val planLinks: List<PlanLink> = emptyList(),
    /** Names of plans moved into an app (normalized): no longer offered as «Схоже на регулярні». */
    val moved: List<String> = emptyList(),
)

@Serializable
data class PlanLink(val planId: String, val date: String, val opId: String?)

enum class Bank { MONO, PRIVAT, CASH }

/** What a statement line does: withheld as a tax, a donation to the army, a good deed, another deduction — or a compensation that lowers spending. */
@Serializable enum class LineKind { TAX, ARMY, GOOD, COMPENSATION, OTHER_DEDUCTION }

/** [amount] > 0 in the statement's minor units; [kind] gives the sign. [category] — for OTHER_DEDUCTION and COMPENSATION. */
@Serializable data class StatementLine(val kind: LineKind, val label: String, val amount: Long, val category: String? = null)

/** Any number of a statement worth following in time (an hourly rate, hours worked). */
@Serializable data class Detail(val key: String, val label: String, val value: Double, val unit: String = "")

/** An income source; [payers] — words that mark its payouts in a bank statement (they are not income: the statement is). */
/** How a source's income is counted: by its accruals (inflows only realize them) or by the inflows themselves. */
@Serializable enum class SourceMode { ACCRUALS, RECEIPTS }
/** Built-in sources are always there: cash income and income in kind (valued, adds no money). */
@Serializable enum class SourceKind { OWN, CASH, KIND }

/**
 * An income source. [payers] — words of an inflow's description or counterparty, [ibans] — counterparty accounts: the
 * rules that put an inflow to it. [mode] null — by the data (accruals once it has any).
 */
@Serializable data class IncomeSource(val id: String, val name: String, val currency: String = "UAH", val payers: List<String> = emptyList(), val hidden: Boolean = false,
                                      val mode: SourceMode? = null, val kind: SourceKind = SourceKind.OWN, val ibans: List<String> = emptyList(),
                                      /** Kinds of statement lines the owner pays himself (a FOP's taxes): not withheld, not spending of the statement. */
                                      val selfPaid: Set<LineKind> = emptySet())

/** One accrual of a source: [date] — its month in «Кошелі»; [period] — the month it is for; [gross] in minor units of [currency]. */
@Serializable data class Statement(val id: String, val sourceId: String, val date: String, val period: String? = null, val currency: String,
    val gross: Long, val lines: List<StatementLine> = emptyList(), val details: List<Detail> = emptyList(), val note: String = "")
enum class PlanKind { MONTHLY, EVERY_N, ONCE }

@Serializable
data class Account(val id: String, val bank: Bank, val name: String, val currency: Int = 980, val own: Boolean = true,
                   val mask: String? = null, val sync: Boolean = true, val syncedTo: Long? = null,
                   /** Monobank: balance and credit limit in the account's minor units, when fetched ([balanceAt], epoch s); [reserve] — counts in reserves. */
                   val balance: Long? = null, val creditLimit: Long? = null, val balanceAt: Long? = null, val reserve: Boolean = true,
                   /** A FOP (business) account: income comes in, taxes go out, the rest moves to own cards. */
                   val fop: Boolean = false,
                   /** The day [balance] is for, when it comes from a statement (a FOP account's closing balance). */
                   val balanceDate: String? = null)

/** A Monobank jar: its balance (minor units of [currency]) as of [at]; [reserve] — counts in reserves. */
@Serializable
data class Jar(val id: String, val title: String, val currency: Int = 980, val balance: Long = 0, val at: Long? = null, val reserve: Boolean = true)

/** What a hand asset is: cash, a deposit, an account the banks don't show (the FOP account), other. */
@Serializable enum class AssetKind { CASH, DEPOSIT, ACCOUNT, OTHER }

/** A hand asset's value on a day, in minor units of the asset's currency. */
@Serializable data class AssetValue(val date: String, val amount: Long)

/** Money a bank does not show — typed by hand with a date; each update adds a value, the latest counts. */
@Serializable
data class Asset(val id: String, val name: String, val kind: AssetKind, val currency: String = "UAH", val values: List<AssetValue> = emptyList(),
                 val reserve: Boolean = true, val hidden: Boolean = false) {
    val latest: AssetValue? get() = values.maxByOrNull { it.date }
}

/** «Статки» of a month: liquid and illiquid totals (₴), with a note of what changed in how it is counted. */
@Serializable data class WealthSnap(val month: String, val liquidKop: Long, val illiquidKop: Long, val note: String = "",
    /** How «Статки» were counted (see [KWealth.BASIS]); months counted differently are not compared. */ val basis: Int = 1,
    /** Dollars inside the totals and the НБУ rate they were valued at — to tell a real change from the rate's. */
    val usdCents: Long = 0, val rate: Double? = null)

/** A bank operation; [kop] in hryvnias with a sign (spending < 0); [origAmount] in [origCurrency] when not UAH. */
@Serializable
data class BankOp(
    val id: String, val accountId: String, val time: Long, val date: String, val kop: Long, val currency: Int = 980,
    val origAmount: Long? = null, val origCurrency: Int? = null, val description: String,
    val counter: String? = null, val counterIban: String? = null, val mcc: Int? = null, val hold: Boolean = false,
    val source: Bank,
    /** The bank's own category (PrivatBank's statement has one) — a hint after the merchant code. */
    val bankCategory: String? = null,
)

@Serializable
data class Manual(val id: String, val date: String, val kop: Long, val category: String, val note: String = "", val capital: Boolean = false,
                  /** Income: the source it is from; cash income — the pocket it went into. */
                  val sourceId: String? = null, val pocket: String? = null)

/** A regular or planned payment; [match] — text in a bank operation's description that pays it. */
@Serializable
data class Plan(val id: String, val title: String, val category: String, val kop: Long, val kind: PlanKind,
                val day: Int? = null, val everyMonths: Int? = null, val date: String? = null, val until: String? = null, val match: String? = null)

/** Learned: operations of this counterparty/description go to [category]. */
@Serializable
data class Rule(val match: String, val category: String)

/** A person's decision on a pair: true — this operation is that app record; false — never offer it again. */
@Serializable
data class Link(val opId: String, val ref: String, val confirmed: Boolean)

/** «From this fund»: [parts] of operation [opId] go to their categories; the rest stays where the operation is. */
@Serializable
data class Split(val opId: String, val parts: List<SplitPart>)

@Serializable
data class SplitPart(val category: String, val kop: Long /* > 0 */, val note: String = "")

/** A person's corrections of one operation. */
@Serializable
data class OpMark(val opId: String, val category: String? = null, val transfer: Boolean? = null, val capital: Boolean? = null, val ignored: Boolean = false,
                  /** A cash withdrawal put into this hand cash asset («готівкова кишеня»): not spending, stays in «Статки». */
                  val pocket: String? = null,
                  /** Set automatically from the paired capital record (its ref); null — [capital] is the owner's own word. */
                  val capitalRef: String? = null,
                  /** An inflow that only passes through: neither income nor spending. */
                  val transit: Boolean = false,
                  /** An outflow that paid on the transit inflow with this id: out of spending too. */
                  val transitFor: String? = null,
                  /** An inflow put to this income source by hand; "" — to none (beats the sources' rules). */
                  val source: String? = null)

@Serializable
data class KSettings(
    val sources: Map<String, Boolean> = mapOf("kolesa" to true, "builds" to true, "oseli" to true),
    val hideIncome: Boolean = false, val calendar: Boolean = true, val remindDays: Int = 3,
    val myNames: List<String> = emptyList(), val myIbans: List<String> = emptyList(),
    /** Spending groups the owner counts as cuttable in hard times; null — the defaults ([KReserve.DEFAULT_CUTTABLE]). */
    val cuttable: Set<String>? = null,
    /** «Вести облік з»: nothing dated before it counts anywhere (it stays in the data); null — the whole history. */
    val since: String? = null,
)

object KoshelCodec {
    const val VERSION = 1
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(k: Koshel): String = json.encodeToString(Koshel.serializer(), k)
    fun decode(s: String?): Koshel? = try { if (s == null) null else json.decodeFromString(Koshel.serializer(), s) } catch (e: Exception) { null }
}

object KDualK {
    fun on(k: Koshel): Boolean = k.usd ?: has(k)
    fun has(k: Koshel): Boolean = k.ops.any { it.origCurrency == 840 }
}
