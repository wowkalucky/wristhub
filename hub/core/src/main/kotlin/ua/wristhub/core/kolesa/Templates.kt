package ua.wristhub.core.kolesa

import java.time.LocalDate

/** A typical operation for a vehicle type. [seasonMonth]: due every year on the 1st of that month (tyres, laying up). */
data class Template(val title: String, val catId: String, val everyKm: Long?, val everyMonths: Int?, val seasonMonth: Int? = null)

/** Typical intervals — a start, not a service book: the owner checks them against the vehicle's manual. */
object Templates {
    private fun t(title: String, cat: String, km: Long?, months: Int?) = Template(title, cat, km, months)
    private fun season(title: String, month: Int) = Template(title, "tires", null, 12, month)

    private val tyres = listOf(season("Шини: літні", 4), season("Шини: зимові", 11))
    private val common = listOf(t("Двірники", "parts", null, 12), t("Страховка", "insurance", null, 12))

    private fun ice(fuel: Fuel?) = listOfNotNull(
        t("Олива + масляний фільтр", "service", 10_000, 12),
        t("Повітряний фільтр", "service", 20_000, 24),
        t("Салонний фільтр", "service", 15_000, 12),
        if (fuel == Fuel.DIESEL) t("Паливний фільтр", "service", 30_000, null) else null,
        if (fuel == Fuel.PETROL || fuel == Fuel.GAS) t("Свічки", "service", 30_000, null) else null,
        t("Ремінь ГРМ", "service", 60_000, 60),
        t("Гальмівна рідина", "service", null, 24),
        t("Антифриз", "service", null, 60),
    )

    private val battery = t("Охолоджувальна рідина батареї", "service", null, 60)

    fun of(kind: Kind, fuel: Fuel?): List<Template> = when (kind) {
        Kind.ICE -> ice(fuel) + common + tyres
        Kind.HYBRID -> ice(fuel) + battery + common + tyres
        Kind.EV -> listOf(t("Салонний фільтр", "service", null, 12), t("Гальмівна рідина", "service", null, 24), battery,
            t("Перевірка гальм", "service", null, 12)) + common + tyres
        Kind.MOTO -> listOf(
            t("Олива + фільтр", "service", 6_000, 12), t("Ланцюг: змащення", "service", 1_000, null), t("Ланцюг: заміна", "parts", 20_000, null),
            t("Свічки", "service", 12_000, null), t("Гальмівна рідина", "service", null, 24), t("Страховка", "insurance", null, 12),
            Template("Консервація", "service", null, 12, 11), Template("Розконсервація", "service", null, 12, 3),
        )
    }

    /** The template as the vehicle's operation, counted from the purchase (or today, with no purchase date); a seasonal one from a year before its next 1st of the month. */
    fun apply(t: Template, v: Vehicle, today: String, newId: () -> String): Op {
        val base = Op(newId(), v.id, t.title, t.catId, t.everyKm, t.everyMonths)
        val m = t.seasonMonth ?: return base.copy(lastDate = v.boughtOn ?: today, lastKm = v.buyKm)
        val d = LocalDate.parse(today)
        var next = LocalDate.of(d.year, m, 1)
        if (!next.isAfter(d)) next = next.plusYears(1)
        return base.copy(lastDate = next.minusMonths(12).toString())
    }
}
