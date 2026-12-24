package ua.wristhub

import android.content.Context
import ua.wristhub.core.HubApps

/**
 * Which micro-apps are on and in what order (WristHub «Налаштування»), plus the hub journal switch.
 * «Світло» and «Тарифи» are on until switched off; «Бокси», «Будови» and «Колеса» (marked with the flask) until switched on.
 */
object Lab {
    data class App(val key: String, val title: String, val note: String, val experimental: Boolean)

    val apps = listOf(
        App("svitlo", "Світло", "графік відключень, календар, годинник", false),
        App("tarify", "Тарифи", "ціни на світло й газ", false),
        App("boxes", "Бокси", "розподіл рахунку гаража між боксами", true),
        App("remonty", "Будови", "план і контроль витрат на будову чи ремонт", true),
        App("kolesa", "Колеса", "витрати й обслуговування транспорту", true),
        App("kursy", "Курси", "курс долара: НБУ і міста, історія", true),
        App("oseli", "Оселі", "ціна утримання житла: комуналка, лічильники, доходи", true),
        App("koshel", "Кошелі", "ціна життя: банки, застосунки, плани", true),
    ).associateBy { it.key }

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences("lab", Context.MODE_PRIVATE)

    fun on(ctx: Context, key: String): Boolean {
        val p = p(ctx)
        return if (key == "log") p.getBoolean("log", false) else HubApps.on(key, if (p.contains(key)) p.getBoolean(key, false) else null)
    }

    fun set(ctx: Context, key: String, v: Boolean) = p(ctx).edit().putBoolean(key, v).apply()

    fun order(ctx: Context): List<String> = HubApps.ordered(p(ctx).getString("order", "")!!.split(',').filter { it.isNotBlank() })
    fun setOrder(ctx: Context, order: List<String>) = p(ctx).edit().putString("order", order.joinToString(",")).apply()
}
