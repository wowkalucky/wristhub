package ua.wristhub.core.koshel

/** «Вести облік з»: operations, hand records and accruals dated before [KSettings.since] are left out of every count. */
object KSince {
    fun cut(k: Koshel): Koshel {
        val s = k.settings.since ?: return k
        return k.copy(ops = k.ops.filter { it.date >= s }, manual = k.manual.filter { it.date >= s }, statements = k.statements.filter { it.date >= s })
    }
}
