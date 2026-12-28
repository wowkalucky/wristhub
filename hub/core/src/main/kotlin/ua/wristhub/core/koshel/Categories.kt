package ua.wristhub.core.koshel

/** «Кошелі» categories: groups and categories with ids; a category from a merchant code (MCC) or from words of a description. */
object KCats {
    data class Cat(val id: String, val name: String, val group: String)

    val GROUPS = listOf(
        "home" to "Житло", "transport" to "Транспорт", "food" to "Їжа й побут", "health" to "Здоров'я", "kids" to "Діти",
        "clothes" to "Одяг", "comm" to "Зв'язок і підписки", "fun" to "Розваги й кафе", "travel" to "Подорожі",
        "gifts" to "Подарунки", "tax" to "Податки й збори", "renovation" to "Ремонт і облаштування",
        "cash" to "Готівка", "people" to "Перекази людям", "good" to "Добрі справи", "army" to "Допомога армії", "safety" to "Безпека", "parents" to "Допомога батькам", "hobby" to "Хобі", "tech" to "Техніка", "shopping" to "Покупки",
        "transfer" to "Перекази", "income" to "Доходи", "other" to "Інше",
    )

    private fun c(id: String, name: String) = Cat(id, name, id.substringBefore('.'))

    val ALL = listOf(
        c("home.utilities", "Комуналка"), c("home.rent", "Оренда"), c("home.other", "Житло — інше"),
        c("transport.fuel", "Пальне й зарядка"), c("transport.use", "Паркування, мийка, дороги"), c("transport.service", "Обслуговування"),
        c("transport.mandatory", "Страхування, податки, штрафи"), c("transport.credit", "Кредит"), c("transport.public", "Таксі й громадський"),
        c("food.groceries", "Продукти"), c("food.household", "Побут і доставка"),
        c("health.pharmacy", "Аптека"), c("health.doctors", "Лікарі"), c("health.sport", "Спорт"), c("health.beauty", "Краса"),
        c("kids.all", "Діти"), c("kids.dev", "Розвиток дітей"), c("kids.pocket", "Кишенькові"), c("clothes.all", "Одяг і взуття"),
        c("comm.mobile", "Мобільний"), c("comm.internet", "Інтернет"), c("comm.subs", "Підписки"),
        c("fun.cafe", "Кафе й ресторани"), c("fun.leisure", "Розваги"),
        c("travel.all", "Подорожі"), c("gifts.all", "Подарунки"), c("tax.all", "Податки й збори"),
        c("renovation.all", "Ремонт і облаштування"),
        c("transfer.own", "Між своїми"), c("transfer.payout", "Виплата джерела"), c("income.source", "Дохід джерела"), c("cash.withdraw", "Зняття готівки"), c("cash.pocket", "У кишеню"), c("transfer.transit", "Транзит"), c("people.wife", "Дружині"), c("people.transfer", "Іншим людям"),
        c("tech.all", "Техніка"), c("good.deeds", "Добрі справи"), c("army.help", "Допомога армії"), c("safety.all", "Безпека"), c("parents.help", "Допомога батькам"), c("hobby.all", "Хобі"), c("hobby.tools", "Інструменти"), c("shopping.all", "Покупки"),
        c("income.salary", "Зарплата"), c("income.child", "Допомога на дітей"), c("income.rent", "Оренда (дохід)"), c("income.kind", "Натуральний дохід"), c("income.other", "Інші доходи"),
        c("other.other", "Інше"),
    )

    private val byIdMap = ALL.associateBy { it.id }
    fun byId(id: String): Cat? = byIdMap[id]
    fun groupName(group: String) = GROUPS.firstOrNull { it.first == group }?.second ?: group

    private val MCC: List<Pair<IntRange, String>> = listOf(
        5411..5411 to "food.groceries", 5422..5422 to "food.groceries", 5441..5441 to "food.groceries", 5451..5451 to "food.groceries", 5462..5462 to "food.groceries", 5499..5499 to "food.groceries",
        5541..5542 to "transport.fuel", 5552..5552 to "transport.fuel", 5983..5983 to "transport.fuel",
        7523..7523 to "transport.use", 7542..7542 to "transport.use", 4784..4784 to "transport.use",
        5531..5533 to "transport.service", 7531..7549 to "transport.service",
        4111..4131 to "transport.public", 4121..4121 to "transport.public",
        5812..5814 to "fun.cafe",
        4812..4814 to "comm.mobile", 4899..4899 to "comm.subs", 5815..5818 to "comm.subs",
        5732..5732 to "tech.all", 5722..5722 to "tech.all", 5912..5912 to "health.pharmacy", 8011..8099 to "health.doctors", 7997..7997 to "health.sport",
        5641..5641 to "kids.all", 5945..5945 to "kids.all",
        5611..5699 to "clothes.all", 5661..5661 to "clothes.all",
        3000..3999 to "travel.all", 4511..4511 to "travel.all", 7011..7011 to "travel.all", 4722..4722 to "travel.all",
        7832..7841 to "fun.leisure", 7991..7996 to "fun.leisure",
        5200..5261 to "renovation.all", 5712..5719 to "renovation.all", 5722..5722 to "renovation.all",
        4900..4900 to "home.utilities", 9311..9311 to "tax.all", 9399..9399 to "tax.all",
        5992..5992 to "gifts.all", 5947..5947 to "gifts.all",
        6010..6011 to "cash.withdraw", 4829..4829 to "people.transfer", 6012..6012 to "people.transfer",
        5300..5399 to "food.household", 5311..5311 to "food.household", 4215..4215 to "food.household",
    )

    fun fromMcc(mcc: Int): String? = MCC.firstOrNull { mcc in it.first }?.second

    private val WORDS: List<Pair<List<String>, String>> = listOf(
        listOf("атб", "сільпо", "novus", "новус", "фора", "varus", "варус", "metro", "ашан", "auchan", "наш край", "фуршет", "копійка") to "food.groceries",
        listOf("wog", "окко", "okko", "socar", "upg", "shell", "амік", "brsm", "go to-u", "toka") to "transport.fuel",
        listOf("ystok") to "clothes.all",
        listOf("uklon", "bolt", "uber", "укрзалізниця") to "transport.public",
        listOf("київстар", "kyivstar", "vodafone", "водафон", "lifecell", "лайфсел") to "comm.mobile",
        listOf("netflix", "spotify", "youtube", "apple.com", "google", "megogo", "sweet.tv") to "comm.subs",
        listOf("нова пошта", "nova poshta", "novapay", "укрпошта", "meest", "rozetka", "розетка", "prom.ua") to "food.household",
        listOf("аптека", "apteka", "подорожник", "доброго дня") to "health.pharmacy",
        listOf("епіцентр", "нова лінія", "leroy") to "renovation.all",
        listOf("mcdonald", "kfc", "пузата хата", "кафе", "coffee", "кава") to "fun.cafe",
    )

    /** PrivatBank's statement categories → ours (their transfer-like ones are handled as transfers). */
    private val BANK = mapOf(
        "супермаркети та продукти" to "food.groceries", "комуналка та інтернет" to "home.utilities", "дім та ремонт" to "renovation.all",
        "побутова техніка" to "tech.all", "ресторани, кафе, бари" to "fun.cafe", "одяг та взуття" to "clothes.all", "аптеки" to "health.pharmacy",
        "медичні послуги" to "health.doctors", "краса" to "health.beauty", "інтернет-магазини" to "food.household", "зняття готівки" to "cash.withdraw",
        "книги та канцтовари" to "fun.leisure", "цифрові товари" to "comm.subs", "розваги" to "fun.leisure", "кіно" to "fun.leisure", "азс" to "transport.fuel",
        "авто" to "transport.service", "транспорт" to "transport.public", "поповнення мобільного" to "comm.mobile", "платежі до бюджету" to "tax.all",
        "фонди та організації" to "good.deeds", "страхування" to "transport.mandatory", "перекази" to "people.transfer", "зарахування переказу" to "income.other", "зарахування" to "income.other",
        "подорожі" to "travel.all", "готелі" to "travel.all", "квіти" to "gifts.all", "освіта" to "kids.dev", "спорт" to "health.sport", "діти" to "kids.all", "тварини" to "food.household",
    )

    /** Marketplaces: a purchase even when paid as a card-to-card transfer. */
    private val MARKETS = listOf("olx", "monoбазар", "мonoбазар", "aliexpress", "temu")
    /** Tool shops: «Інструменти», whatever the bank calls them. */
    private val TOOLS = listOf("дніпро-м", "днiпро-м", "dnipro-m", "dnipro m")
    /** Radio parts and maker shops: «Хобі». */
    private val HOBBY = listOf("радіомаг", "радиомаг", "radiomag", "voron.ua", "ркс компоненти", "rcscomponents", "rcs components", "arduino")
    fun market(s: String): String? = s.lowercase().let { t -> when { TOOLS.any { it in t } -> "hobby.tools"; HOBBY.any { it in t } -> "hobby.all"
        MARKETS.any { it in t } -> "shopping.all"; else -> null } }

    /** Words of military help — a jar, a foundation: «Допомога армії», not «Добрі справи». Whole words or stems, so «притулок»,
     *  «потреби», «навколо», «фронтенд» stay good deeds. */
    private val MILITARY = listOf("зсу", "fpv", "дрон\\p{L}*", "реб", "рэб", "бригад\\p{L}*", "батальйон\\p{L}*", "полк(у|ом|ові|и|ів)?", "азов\\p{L}*",
        "фронт(у|ом|ові)?", "армі[яїюєй]\\p{L}*", "тоннік\\p{L}*", "дробовик\\p{L}*", "мавік\\p{L}*", "mavic", "starlink", "kolo", "коло",
        "повернись живим", "come back alive", "притул[аиіо]").map { Regex("(?<![\\p{L}\\d])(?:$it)(?![\\p{L}\\d])", RegexOption.IGNORE_CASE) }
    fun military(text: String): Boolean = MILITARY.any { it.containsMatchIn(text) }

    /** Military foundations known by name — «Допомога армії» whatever the bank calls the payment. */
    private val FOUNDATIONS = listOf("стерненк\\p{L}*", "sternenko", "kolo", "повернись живим", "come back alive", "притул[аиіо]", "prytula").map {
        Regex("(?<![\\p{L}\\d])(?:$it)(?![\\p{L}\\d])", RegexOption.IGNORE_CASE) }
    fun foundation(text: String): Boolean = FOUNDATIONS.any { it.containsMatchIn(text) }

    private val CAR_INSURANCE = listOf("пзу", "pzu", "осаго", "osago", "автоцив", "assurance", "цивільн", "зелена карта")
    private val TRAVEL_INSURANCE = listOf("туристич", "travel", "подорож", "мандрів")
    /** An insurance belongs where it insures: the car, a trip; one that names neither — «Інше», for the owner to place. */
    fun insurance(text: String): String = text.lowercase().let { t -> when {
        CAR_INSURANCE.any { it in t } -> "transport.mandatory"
        TRAVEL_INSURANCE.any { it in t } -> "travel.all"
        else -> "other.other" } }

    fun fromBank(category: String?): String? = category?.trim()?.lowercase()?.let { BANK[it] }

    /** [WORDS] lowered once (they were lowered for every operation). */
    private val WORDS_LC by lazy { WORDS.map { (ws, c) -> ws.map { it.lowercase() } to c } }

    fun fromText(s: String): String? {
        val t = s.lowercase()
        return WORDS_LC.firstOrNull { (ws, _) -> ws.any { it in t } }?.second
    }
}
