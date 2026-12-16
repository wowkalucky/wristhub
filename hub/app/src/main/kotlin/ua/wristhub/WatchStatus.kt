package ua.wristhub

import android.content.Context
import ua.wristhub.core.WatchState

/** The last known watch state (written by [WearLink], shown in «Світло» settings and on the main screen). */
object WatchStatus {
    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences("watch", Context.MODE_PRIVATE)

    @Synchronized fun get(ctx: Context): WatchState = WatchState.decode(p(ctx).getString("state", null))

    @Synchronized fun update(ctx: Context, change: (WatchState) -> WatchState) {
        val cur = get(ctx); val next = change(cur)
        if (next != cur) { p(ctx).edit().putString("state", next.encode()).apply(); HubLog.changed() }
    }
}
