package ua.wristhub

import android.content.Context
import ua.wristhub.core.svitlo.Day
import ua.wristhub.core.svitlo.DaysCodec
import ua.wristhub.core.svitlo.FetchResult

/** Last good Svitlo schedule for the phone screen. A failed fetch never overwrites it. */
class SvitloStore(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("svitlo", Context.MODE_PRIVATE)

    fun save(r: FetchResult) {
        val q = r.queue ?: return
        val days = r.days ?: return
        p.edit().putString("days", DaysCodec.encode(q, days)).putLong("fetchedAt", r.fetchedAt ?: System.currentTimeMillis()).apply()
    }

    /** Settings changed: the stored days belong to another queue/account. */
    fun clear() = p.edit().remove("days").remove("fetchedAt").remove("resolved").remove("error").apply()

    fun load(): Triple<String, List<Day>, Long>? {
        val (q, days) = DaysCodec.decode(p.getString("days", null)) ?: return null
        return Triple(q, days, p.getLong("fetchedAt", 0L))
    }

    /** When SvitloJob last finished (success or not): lets screens tell its result from other log lines. */
    fun markRun() = p.edit().putLong("ranAt", System.currentTimeMillis()).apply()
    val ranAt: Long get() = p.getLong("ranAt", 0L)

    val resolved: String? get() = p.getString("resolved", null)
    val error: String? get() = p.getString("error", null)
}
