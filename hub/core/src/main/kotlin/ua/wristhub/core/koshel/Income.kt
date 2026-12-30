package ua.wristhub.core.koshel

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/** A parsed «wristhub-income» file: one source and its statements (their sourceId is filled in on merge). */
data class ImportFile(val sourceName: String, val currency: String, val payers: List<String>, val statements: List<Statement>, val warnings: List<String>)
/** A source over [months]: gross by month, what was withheld by kind, compensations, what reached cards; details over all time. */
data class SourceStats(val grossByMonth: Map<String, Long>, val deductions: Map<LineKind, Long>, val compensations: Long, val paidOut: Long, val noRate: Int,
                       val details: Map<String, List<Pair<String, Double>>>, val changes: Map<String, List<Pair<String, Double>>>, val bankTaxMonths: Int = 0)
data class ImportSummary(val added: Int, val replaced: Int, val sourceCreated: Boolean, val warnings: List<String>)

/**
 * Income sources: statements in a universal JSON format (docs/income-format.md), merged without duplicates — a statement is
 * (source, id); the id falls back to the period, then the date.
 */
object KIncome {
    const val FORMAT = "wristhub-income"
    /** Hryvnias as they are, dollars at НБУ — the rates «Курси» keep. */
    val CURRENCIES = setOf("UAH", "USD")
    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.longOrNull

    fun parse(text: String): Result<ImportFile> = runCatching {
        val root = try { json.parseToJsonElement(text).jsonObject } catch (e: Exception) { error("це не JSON") }
        require(root.str("format") == FORMAT) { "не той формат: чекаю «$FORMAT»" }
        require(((root["version"] as? JsonPrimitive)?.intOrNull ?: 0) == 1) { "невідома версія формату" }
        val src = root["source"] as? JsonObject ?: error("немає «source»")
        val name = src.str("name")?.trim()?.takeIf { it.isNotEmpty() } ?: error("у джерела немає назви")
        val currency = (src.str("currency") ?: "UAH").uppercase()
        require(currency in CURRENCIES) { "валюта «$currency» не підтримується — лише UAH або USD" }
        val payers = (src["payers"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf { p -> p.isNotEmpty() } } ?: emptyList()
        val warnings = mutableListOf<String>()
        val sts = (root["statements"] as? JsonArray ?: error("немає «statements»")).mapIndexed { i, el ->
            val o = el as? JsonObject ?: error("виписка ${i + 1}: не об'єкт")
            val date = o.str("date")?.takeIf { Regex("""\d{4}-\d{2}-\d{2}""").matches(it) } ?: error("виписка ${i + 1}: дата має бути РРРР-ММ-ДД")
            val period = o.str("period")?.takeIf { Regex("""\d{4}-\d{2}""").matches(it) }
            val gross = o.long("gross") ?: error("виписка ${i + 1}: немає «gross»")
            require(gross >= 0) { "виписка ${i + 1}: «gross» від'ємний" }
            val lines = (o["lines"] as? JsonArray)?.mapIndexed { j, le ->
                val l = le.jsonObject
                val amount = l.long("amount") ?: error("виписка ${i + 1}, рядок ${j + 1}: немає «amount»")
                require(amount > 0) { "виписка ${i + 1}, рядок ${j + 1}: «amount» має бути більше нуля" }
                val kind = when (l.str("kind")?.lowercase()) {
                    "tax" -> LineKind.TAX; "army" -> LineKind.ARMY; "good" -> LineKind.GOOD; "compensation" -> LineKind.COMPENSATION
                    "other" -> LineKind.OTHER_DEDUCTION
                    else -> { warnings += "виписка ${i + 1}: невідомий вид «${l.str("kind")}» — як «інше утримання»"; LineKind.OTHER_DEDUCTION }
                }
                StatementLine(kind, l.str("label") ?: "", amount, l.str("category"))
            } ?: emptyList()
            val details = (o["details"] as? JsonArray)?.mapNotNull { de ->
                val d = de.jsonObject; val v = (d["value"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                val key = d.str("key") ?: return@mapNotNull null
                Detail(key, d.str("label") ?: key, v, d.str("unit") ?: "")
            } ?: emptyList()
            val cur = (o.str("currency") ?: currency).uppercase()
            require(cur in CURRENCIES) { "виписка ${i + 1}: валюта «$cur» не підтримується — лише UAH або USD" }
            Statement(o.str("id")?.takeIf { it.isNotBlank() } ?: period ?: date, "", date, period, cur,
                gross, lines, details, o.str("note") ?: "")
        }
        ImportFile(name, currency, payers, sts, warnings)
    }

    /** The source whose payer words are in the operation's description or counterparty (case aside); the first that fits. */
    const val CASH = "cash"
    const val KIND = "kind"

    /** The built-in sources, once each. */
    fun ensureBuiltins(k: Koshel): Koshel {
        val add = listOfNotNull(
            IncomeSource(CASH, "Готівковий", "UAH", kind = SourceKind.CASH, mode = SourceMode.RECEIPTS).takeIf { k.sources.none { s -> s.kind == SourceKind.CASH } },
            IncomeSource(KIND, "Натуральний", "UAH", kind = SourceKind.KIND, mode = SourceMode.RECEIPTS).takeIf { k.sources.none { s -> s.kind == SourceKind.KIND } })
        return if (add.isEmpty()) k else k.copy(sources = k.sources + add)
    }

    fun mode(k: Koshel, s: IncomeSource): SourceMode = s.mode ?: if (k.statements.any { it.sourceId == s.id }) SourceMode.ACCRUALS else SourceMode.RECEIPTS

    /**
     * The source an inflow belongs to: the owner's word first ([OpMark.source], "" — none), then the sources' rules
     * (words, counterparty accounts). An accrual source takes money only from its first accrual on: earlier money has
     * no accrual to realize, so it stays plain income.
     */
    fun sourceOf(k: Koshel, op: BankOp, mark: OpMark?): IncomeSource? {
        mark?.source?.let { id -> return if (id.isEmpty()) null else k.sources.firstOrNull { it.id == id } }
        if (k.sources.isEmpty()) return null
        val t = (op.description + " " + (op.counter ?: "")).lowercase()
        // Between sources whose rules both fit, the more exact rule wins (the longest word that fits; an IBAN — exact).
        return k.sources.filter { s ->
            s.kind == SourceKind.OWN && (s.payers.any { it.isNotBlank() && it.lowercase() in t } || (op.counterIban != null && op.counterIban in s.ibans)) &&
                (mode(k, s) == SourceMode.RECEIPTS || k.statements.filter { it.sourceId == s.id }.minOfOrNull { it.date.take(7) }?.let { op.date.take(7) >= it } == true)
        }.maxByOrNull { s -> if (op.counterIban != null && op.counterIban in s.ibans) Int.MAX_VALUE else s.payers.filter { it.isNotBlank() && it.lowercase() in t }.maxOf { it.length } }
    }

    /** An inflow realizing an accrual source (not income again); null — none. */
    fun payer(k: Koshel, op: BankOp, mark: OpMark? = null): IncomeSource? = sourceOf(k, op, mark)?.takeIf { mode(k, it) == SourceMode.ACCRUALS }

    fun merge(k: Koshel, f: ImportFile, newId: () -> String): Pair<Koshel, ImportSummary> {
        val existing = k.sources.firstOrNull { it.name.equals(f.sourceName, ignoreCase = true) }
        val src = existing?.let { s -> s.copy(payers = s.payers + f.payers.filter { p -> s.payers.none { it.equals(p, ignoreCase = true) } }) }
            ?: IncomeSource(newId(), f.sourceName, f.currency, f.payers.distinctBy { it.lowercase() })
        val sources = if (existing == null) k.sources + src else k.sources.map { if (it.id == src.id) src else it }
        var added = 0; var replaced = 0
        val statements = k.statements.toMutableList()
        for (s in f.statements.map { it.copy(sourceId = src.id) }) {
            val i = statements.indexOfFirst { it.sourceId == s.sourceId && it.id == s.id }
            if (i >= 0) { statements[i] = s; replaced++ } else { statements += s; added++ }
        }
        return k.copy(sources = sources, statements = statements.sortedBy { it.date }) to ImportSummary(added, replaced, existing == null, f.warnings)
    }

    /** Statements of a file go into the chosen existing source (channels never make sources); its payer words join the rules. */
    fun mergeInto(k: Koshel, f: ImportFile, sourceId: String): Pair<Koshel, ImportSummary> {
        val src = k.sources.firstOrNull { it.id == sourceId } ?: return k to ImportSummary(0, 0, false, listOf("джерела немає"))
        val withPayers = src.copy(payers = src.payers + f.payers.filter { p -> src.payers.none { it.equals(p, ignoreCase = true) } })
        var added = 0; var replaced = 0
        val statements = k.statements.toMutableList()
        for (s in f.statements.map { it.copy(sourceId = src.id) }) {
            val i = statements.indexOfFirst { it.sourceId == s.sourceId && it.id == s.id }
            if (i >= 0) { statements[i] = s; replaced++ } else { statements += s; added++ }
        }
        return k.copy(sources = k.sources.map { if (it.id == src.id) withPayers else it }, statements = statements.sortedBy { it.date }) to
            ImportSummary(added, replaced, false, f.warnings + listOfNotNull("валюта файлу ${f.currency}, джерела ${src.currency}".takeIf { f.currency != src.currency }))
    }

    /** month → source id («bank» for income not from a source) → kopiyky. */
    fun byMonthBySource(entries: List<Entry>, months: List<String>): Map<String, Map<String, Long>> =
        entries.filter { it.month in months && it.kind == EntryKind.NORMAL && it.kop > 0 && !it.transfer && !it.capital && !it.ignored }
            .groupBy { it.month }.mapValues { (_, l) -> l.groupBy { it.sourceId ?: "bank" }.mapValues { (_, g) -> g.sumOf { it.kop } } }

    fun source(k: Koshel, entries: List<Entry>, sourceId: String, months: List<String>): SourceStats {
        val mine = entries.filter { it.sourceId == sourceId && it.month in months && !it.ignored }
        val st = mine.filter { it.id.startsWith("st:") && it.kind != EntryKind.NO_RATE }
        // Receipts sources: their income is the inflows; accrual sources: their statements.
        val receipts = k.sources.firstOrNull { it.id == sourceId }?.let { KIncome.mode(k, it) == SourceMode.RECEIPTS } == true
        val gross = (if (receipts) mine.filter { KLife.isIncome(it) } else st.filter { it.category == "income.source" }).groupBy { it.month }.mapValues { (_, l) -> l.sumOf { it.kop } }
        val ded = st.filter { it.kind == EntryKind.NORMAL && it.kop < 0 }.groupBy {
            when (it.category) { "tax.all" -> LineKind.TAX; "army.help" -> LineKind.ARMY; "good.deeds" -> LineKind.GOOD; else -> LineKind.OTHER_DEDUCTION }
        }.mapValues { (_, l) -> -l.sumOf { it.kop } }
        val comp = st.filter { it.kind == EntryKind.REDUCTION }.sumOf { it.kop }
        val paid = mine.filter { it.kind == EntryKind.PAYOUT }.sumOf { it.kop }
        val noRate = mine.filter { it.kind == EntryKind.NO_RATE }.map { it.id.substringBefore('~') }.distinct().size
        val series = k.statements.filter { it.sourceId == sourceId }.sortedBy { it.date }
            .flatMap { s -> s.details.map { d -> d.key to (s.date to d.value) } }.groupBy({ it.first }, { it.second })
        val changes = series.mapValues { (_, l) -> l.filterIndexed { i, p -> i == 0 || p.second != l[i - 1].second } }
        val taxMonths = st.filter { it.category == "tax.all" }.map { it.month }.toSet()
        // Only what looks like a tax on income (single tax, ESV, military levy — words or budget codes): land, property, fees, fines never
        // duplicate a statement.
        val incomeTax = Regex("""єдин\p{L}* податок|єсв|військов\p{L}* збір|18050\d{3}|71040\d{3}|11011\d{3}|yedynyi|single tax""", RegexOption.IGNORE_CASE)
        val bankTax = entries.filter { it.month in taxMonths && it.category == "tax.all" && it.source != "income" && it.kind == EntryKind.NORMAL && it.kop < 0 && !it.ignored &&
            incomeTax.containsMatchIn(it.title) }.map { it.month }.distinct().size
        return SourceStats(gross, ded, comp, paid, noRate, series, changes, bankTax)
    }

    /** Income year by year (newest first): all of it, or one source's gross; the average is over the year's months with income data. */
    fun byYear(entries: List<Entry>, sourceId: String?, today: String? = null): List<YearRow> {
        val inc = entries.filter { KLife.isIncome(it) && (sourceId == null || (it.sourceId == sourceId && it.category == "income.source")) && (today == null || it.month < today.take(7)) }
        return inc.map { it.month.take(4).toInt() }.distinct().sortedDescending().map { y ->
            // Full months from the year's first with data: an empty month inside is zero, like every average.
            val ms = (1..12).map { "%d-%02d".format(y, it) }.filter { today == null || it < today.take(7) }
            val first = entries.filter { it.month in ms && KLife.hasData(it) }.minOfOrNull { it.month }
            val months = if (first == null) 0 else ms.count { it >= first }
            val total = inc.filter { it.month.startsWith("$y") }.sumOf { it.kop }
            YearRow(y, total, months, if (months == 0) 0 else Math.round(total.toDouble() / months))
        }
    }
}
