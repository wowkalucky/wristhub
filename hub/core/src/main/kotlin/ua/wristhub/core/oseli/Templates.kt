package ua.wristhub.core.oseli

/** The first set of types for a new home, by its kind; [catalog] — what can be added later. */
object OTemplates {
    private const val KWH = "кВт·год"
    private const val M3 = "м³"

    private fun electricity(h: String, id: String) = CType(id, h, "Світло", basis = Basis.METERED, unit = KWH)
    private fun gas(h: String, id: String) = CType(id, h, "Газ", basis = Basis.METERED, unit = M3)
    private fun water(h: String, id: String) = CType(id, h, "Вода", basis = Basis.METERED, unit = M3)
    private fun fixed(h: String, id: String, name: String, irregular: Boolean = false) = CType(id, h, name, irregular = irregular)

    fun types(homeId: String, kind: Kind, newId: () -> String): List<CType> {
        val h = homeId
        return when (kind) {
            Kind.FLAT -> {
                val w = water(h, newId())
                listOf(electricity(h, newId()), gas(h, newId()), fixed(h, newId(), "Розподіл газу"), w,
                    CType(newId(), h, "Каналізація", basis = Basis.METERED, unit = M3, sameQtyAs = w.id),
                    fixed(h, newId(), "Опалення"), fixed(h, newId(), "Утримання будинку"),
                    CType(newId(), h, "Сміття", basis = Basis.PER_PERSON), fixed(h, newId(), "Інтернет"))
            }
            Kind.HOUSE -> listOf(electricity(h, newId()), gas(h, newId()), fixed(h, newId(), "Розподіл газу"), water(h, newId()),
                CType(newId(), h, "Сміття", basis = Basis.PER_PERSON), fixed(h, newId(), "Інтернет"), fixed(h, newId(), "Охорона"),
                fixed(h, newId(), "Утримання території", irregular = true), fixed(h, newId(), "Ремонт техніки", irregular = true))
            Kind.RENTED -> listOf(fixed(h, newId(), "Оренда"), electricity(h, newId()), gas(h, newId()), water(h, newId()), fixed(h, newId(), "Інтернет"))
            Kind.OTHER -> emptyList()
        }
    }

    /** What can be added to a home (homeId and id are set when added). */
    val catalog: List<CType> = listOf(
        CType("", "", "Світло", basis = Basis.METERED, unit = KWH), CType("", "", "Газ", basis = Basis.METERED, unit = M3),
        CType("", "", "Розподіл газу"), CType("", "", "Вода", basis = Basis.METERED, unit = M3),
        CType("", "", "Каналізація", basis = Basis.METERED, unit = M3), CType("", "", "Опалення"),
        CType("", "", "Утримання будинку"), CType("", "", "Сміття", basis = Basis.PER_PERSON), CType("", "", "Інтернет"),
        CType("", "", "Домофон"), CType("", "", "Ліфт"), CType("", "", "Охорона"), CType("", "", "Оренда"),
        CType("", "", "Утримання території", irregular = true), CType("", "", "Вивіз снігу", irregular = true),
        CType("", "", "Ремонт техніки", irregular = true),
        CType("", "", "Оренда (дохід)", sign = Sign.INCOME),
        CType("", "", "Сонячна енергія", sign = Sign.INCOME, basis = Basis.METERED, unit = KWH),
    )
}
