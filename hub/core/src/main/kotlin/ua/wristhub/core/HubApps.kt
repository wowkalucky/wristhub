package ua.wristhub.core

/** The main screen's micro-apps: in the owner's order, each on or off («Світло» and «Тарифи» are on until switched off). */
object HubApps {
    val ALL = listOf("svitlo", "tarify", "boxes", "remonty", "kolesa", "kursy", "oseli", "koshel")
    private val ON_BY_DEFAULT = setOf("svitlo", "tarify")

    fun on(key: String, stored: Boolean?): Boolean = stored ?: (key in ON_BY_DEFAULT)

    /** [saved] order with unknown keys dropped and apps it does not name yet appended. */
    fun ordered(saved: List<String>): List<String> = saved.filter { it in ALL }.distinct().let { it + ALL.filter { k -> k !in it } }

    /** The WristHub icon's long-press list: switched-on apps in the owner's order, as many as the launcher takes. */
    fun launcher(order: List<String>, on: (String) -> Boolean, max: Int): List<String> = order.filter(on).take(max)

    fun moveTo(order: List<String>, key: String, index: Int): List<String> {
        val i = order.indexOf(key); val j = index.coerceIn(0, order.size - 1)
        if (i < 0 || i == j) return order
        return order.toMutableList().apply { add(j, removeAt(i)) }
    }
}
