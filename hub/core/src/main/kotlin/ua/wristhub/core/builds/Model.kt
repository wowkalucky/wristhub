package ua.wristhub.core.builds

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * «Будови»: renovation plan and spending. Money in kopecks / US cents (Long), rates in ₴ per $ (Double),
 * dates "YYYY-MM-DD". The ₴ amount of an expense is the source of truth; USD is derived (see RateBook).
 */

@Serializable
data class Builds(
    val version: Int = BuildsCodec.VERSION,
    val objects: List<Obj>,
    val categories: List<Category>,
    val stages: List<Stage> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val deals: List<Deal> = emptyList(),
    val rates: List<DayRate> = emptyList(),
    val mainRate: RateSource = RateSource.NBU,
    val baseline: Baseline? = null,
    val history: List<PlanChange> = emptyList(),
    /** The dashboard's «Враховувати капітальні»: totals and price per m² with the purchase. */
    val includeCapital: Boolean = false,
    /** «Приховати бюджет»: budget and reserve stay counted but are left off the screens and the shared picture. */
    val hideBudget: Boolean = false,
    /** «Подвійний облік у USD»: null — not decided yet (on when the data already holds dollars), then the owner's switch. */
    val usd: Boolean? = null,
)

/** A place being renovated: квартира, комора, паркомісце… [budgetKop]: optional top-down total; [reserveKop]: the cushion. */
@Serializable
data class Obj(val id: String, val name: String, val areaM2: Double? = null, val rooms: List<Room> = emptyList(),
               val budgetKop: Long? = null, val reserveKop: Long? = null,
               /** Left out of the dashboard tabs; its data stays (settings, export). */
               val hidden: Boolean = false,
               /** The object's «Локальний» course: the city rate it goes by (Франківськ — automatic, Коломия — typed in). */
               val localRate: RateSource = RateSource.IF,
               /** The estimated market value now («орієнтовна ринкова ціна»), set on [estOn] — part of «Статки». */
               val estKop: Long? = null, val estUsdCents: Long? = null, val estOn: String? = null)

@Serializable
data class Room(val id: String, val name: String, val areaM2: Double? = null)

@Serializable
data class Category(val id: String, val name: String, val engineering: Boolean = false, val hidden: Boolean = false)

/** Work type over a set of rooms. [budget]: category id → kopecks; [after]: stages that must finish first. */
@Serializable
data class Stage(
    val id: String, val objId: String, val workType: String, val roomIds: List<String> = emptyList(),
    val planStart: String? = null, val planEnd: String? = null,
    val budget: Map<String, Long> = emptyMap(), val after: List<String> = emptyList(),
    val factStart: String? = null, val factEnd: String? = null, val done: Boolean = false,
    val progressPct: Int? = null, val notes: List<Note> = emptyList(),
    /** The object's «Придбання»: capital costs, not renovation — see [Acquisition]. */
    val capital: Boolean = false,
    /** A start-up stage (the first renovation before moving in): its expenses are capital in «Кошелі». */
    val startup: Boolean = false,
)

@Serializable
data class Note(val date: String, val text: String)

/** [usdCents]: set when paid or exchanged in dollars — then this expense's rate is kop / cents. [roomIds] empty = all rooms of the stage. */
@Serializable
data class Expense(
    val id: String, val date: String, val kop: Long, val usdCents: Long? = null, val catId: String,
    val objId: String? = null, val stageId: String? = null, val roomIds: List<String> = emptyList(),
    val note: String = "", val dealId: String? = null,
    /** «Чим оплачено» (card or cash); null — not said. */
    val pay: ua.wristhub.core.money.Pay? = null,
)

/** An agreement: total in ₴ or in $; payments made are expenses with [Expense.dealId]; [planned] — expected payments with dates. */
@Serializable
data class Deal(
    val id: String, val title: String, val party: String = "", val objId: String? = null, val stageId: String? = null,
    val catId: String, val totalKop: Long? = null, val totalUsdCents: Long? = null, val planned: List<Planned> = emptyList(),
)

/** The plan as fixed by the owner: compared against later. */
@Serializable
data class Baseline(val date: String, val objects: List<Obj>, val stages: List<Stage>)

@Serializable
data class PlanChange(val date: String, val text: String)

/**
 * Every object has one «Придбання» stage (purchase, re-registration, notary…): its expenses, deals and budget are capital
 * costs — left out of the renovation view, counted with «Враховувати капітальні». It cannot be deleted, merged or split.
 */
object Acquisition {
    const val NAME = "Придбання"
    fun stageId(objId: String) = "buy-$objId"

    /** Adds the missing «Придбання» stages (one per object); returns [r] itself when nothing is missing. */
    fun ensure(r: Builds): Builds {
        val missing = r.objects.filter { o -> r.stages.none { it.capital && it.objId == o.id } }
        if (missing.isEmpty()) return r
        return r.copy(stages = missing.map { Stage(stageId(it.id), it.id, NAME, capital = true) } + r.stages)
    }
}

object BuildsCodec {
    const val VERSION = 1
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(r: Builds): String = json.encodeToString(Builds.serializer(), r)
    fun decode(s: String?): Builds? = try { if (s == null) null else json.decodeFromString(Builds.serializer(), s) } catch (e: Exception) { null }
}

object Defaults {
    fun categories(): List<Category> = listOf(
        Category("elec", "Електрика", true), Category("light", "Освітлення", true), Category("heat", "Опалення", true),
        Category("hvac", "Кондиціонування й вентиляція", true), Category("plumb", "Сантехніка", true), Category("low", "Слабкострум", true),
        Category("work", "Робота"), Category("docs", "Документи"), Category("design", "Дизайн і нагляд"), Category("foreman", "Виконроб"), Category("mat", "Матеріали"),
        Category("doors", "Двері й вікна"), Category("furn", "Меблі"), Category("appl", "Побутова техніка"), Category("deco", "Текстиль і декор"),
        Category("deliv", "Доставка, вантажники, вивіз сміття"), Category("tools", "Інструмент"),
    )

    /** Usual work types, roughly in the order they happen; the owner can type any other. */
    /** Coarse stages, in the order work usually goes (Стіни = штукатурка, гіпсокартон, шпаклювання, фарбування). */
    fun workTypes(): List<String> = listOf("Демонтаж", "Стяжка", "Електрика", "Сантехніка", "Опалення й вентиляція", "Вікна й двері", "Стіни",
        "Стеля", "Плитка", "Підлога", "Меблі й кухня", "Прибирання")

    /**
     * Categories added after people already had data: each is put in once, where it stands in [categories]; a category
     * the person hid stays hidden (categories are only ever hidden, never deleted). [r] itself when nothing is missing.
     */
    fun upgrade(r: Builds): Builds {
        var cats = r.categories
        for (id in ADDED) {
            if (cats.any { it.id == id }) continue
            val c = categories().first { it.id == id }
            val after = categories().map { it.id }.let { ids -> ids.subList(0, ids.indexOf(id)) }.lastOrNull { a -> cats.any { it.id == a } }
            val at = after?.let { a -> cats.indexOfFirst { it.id == a } + 1 } ?: cats.size
            cats = cats.subList(0, at) + c + cats.subList(at, cats.size)
        }
        return if (cats === r.categories) r else r.copy(categories = cats)
    }

    private val ADDED = listOf("foreman") // 0.13.1

    fun empty(): Builds = Builds(objects = listOf(Obj("flat", "Квартира")), categories = categories())
}
