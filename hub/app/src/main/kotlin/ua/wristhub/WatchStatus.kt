package ua.wristhub

import android.content.Context
import ua.wristhub.core.WatchState

/**
 * The last known watch state (written by [WearLink], shown in «Світло» settings and on the main screen).
 * Each process keeps its own file — prefs are not shared safely between processes: «watch» for the hub (Svitlo),
 * «watch-boxes» for [BoxesLinkService]'s process; [boxes] reads the latter from the UI.
 */
object WatchStatus {
    private const val BOXES_FILE = "watch-boxes"
    private const val BUILD_FILE = "watch-build"
    private val file: String by lazy {
        val proc = if (android.os.Build.VERSION.SDK_INT >= 28) android.app.Application.getProcessName() else ""
        when { proc.endsWith(":boxes") -> BOXES_FILE; proc.endsWith(":build") -> BUILD_FILE; else -> "watch" }
    }
    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(file, Context.MODE_PRIVATE)

    /** «Бокси»'s link state as its own process last wrote it. */
    @Suppress("DEPRECATION")
    fun boxes(ctx: Context): WatchState =
        WatchState.decode(ctx.applicationContext.getSharedPreferences(BOXES_FILE, Context.MODE_MULTI_PROCESS).getString("state", null))

    /** «Ремонти»'s link state as its own process (`:build`) last wrote it. */
    @Suppress("DEPRECATION")
    fun build(ctx: Context): WatchState =
        WatchState.decode(ctx.applicationContext.getSharedPreferences(BUILD_FILE, Context.MODE_MULTI_PROCESS).getString("state", null))

    @Synchronized fun get(ctx: Context): WatchState = WatchState.decode(p(ctx).getString("state", null))

    @Synchronized fun update(ctx: Context, change: (WatchState) -> WatchState) {
        val cur = get(ctx); val next = change(cur)
        if (next != cur) { p(ctx).edit().putString("state", next.encode()).apply(); HubLog.changed() }
    }
}
