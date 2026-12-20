package ua.wristhub

import android.content.Context

/**
 * «Лабораторія»: hidden switches for personal and experimental features. Unlocked by 7 taps on the
 * version line on the main screen. A feature that proves itself loses its flag and becomes regular.
 */
object Lab {
    data class Feature(val key: String, val title: String, val note: String)

    val features = listOf(
        Feature("log", "Журнал хаба", "технічний журнал на головному екрані"),
        Feature("boxes", "Бокси", "розподіл рахунку гаража між боксами"),
        Feature("remonty", "Ремонти", "план і контроль витрат на ремонт"),
    )

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences("lab", Context.MODE_PRIVATE)
    fun unlocked(ctx: Context) = p(ctx).getBoolean("unlocked", false)
    fun setUnlocked(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("unlocked", v).apply()
    fun on(ctx: Context, key: String) = unlocked(ctx) && p(ctx).getBoolean(key, false)
    fun set(ctx: Context, key: String, v: Boolean) = p(ctx).edit().putBoolean(key, v).apply()
    fun raw(ctx: Context, key: String) = p(ctx).getBoolean(key, false)
}
